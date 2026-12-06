package com.drivecode.app.chat

import com.drivecode.app.provider.LlmEvent
import com.drivecode.app.provider.LlmRequest
import com.drivecode.app.provider.ConnectionTest
import com.drivecode.app.provider.providerFor
import com.drivecode.app.provider.testProviderConnection
import com.drivecode.app.model.AppSettings
import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.Conversation
import com.drivecode.app.model.Credential
import com.drivecode.app.model.ImageAttachment
import com.drivecode.app.model.MAX_IMAGE_BASE64
import com.drivecode.app.model.MAX_IMAGES_PER_MESSAGE
import com.drivecode.app.model.ProviderKind
import com.drivecode.app.model.Role
import com.drivecode.app.model.TodoItem
import com.drivecode.app.model.ToolCall
import com.drivecode.app.model.isLocalBaseUrl
import com.drivecode.app.model.newId
import com.drivecode.app.model.summarizeTitle
import com.drivecode.app.platform.nowMillis
import com.drivecode.app.platform.supportsAgentTools
import com.drivecode.app.remote.DEFAULT_REMOTE_PORT
import com.drivecode.app.remote.RemoteHost
import com.drivecode.app.remote.RemoteHostStatus
import com.drivecode.app.remote.newPairCode
import com.drivecode.app.storage.FileStore
import com.drivecode.app.storage.Store
import com.drivecode.app.tools.ChangePreview
import com.drivecode.app.tools.FileChange
import com.drivecode.app.tools.McpTools
import com.drivecode.app.tools.RunningCommand
import com.drivecode.app.tools.ToolResult
import com.drivecode.app.tools.ToolRunner
import com.drivecode.app.tools.Tools
import com.drivecode.app.tools.createToolRunner
import com.drivecode.app.tools.isMcpTool
import com.drivecode.app.tools.openMcpTools
import com.drivecode.app.update.UpdateCheck
import com.drivecode.app.update.checkForUpdates as checkReleaseFeed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

data class PendingApproval(
    val call: ToolCall,
    val title: String,
    val detail: String,
    val preview: String = "",
    /** Only a command can be allowed for good, because it matches exactly. */
    val canRemember: Boolean = false,
)

private data class ApprovalDecision(
    val approved: Boolean,
    val approveTurn: Boolean = false,
    val remember: Boolean = false,
)

/** A follow-up typed while a turn runs, sent as soon as that turn ends. */
data class QueuedPrompt(
    val text: String = "",
    val images: List<ImageAttachment> = emptyList(),
)

/** A question the agent asked mid-turn, waiting for the user's answer. */
data class PendingQuestion(
    val call: ToolCall,
    val question: String,
    val options: List<String> = emptyList(),
)

data class ChatUiState(
    val settings: AppSettings = AppSettings(),
    val conversations: List<Conversation> = emptyList(),
    val activeId: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val isStreaming: Boolean = false,
    val status: String = "",
    val error: String? = null,
    val pendingApproval: PendingApproval? = null,
    val toolsAvailable: Boolean = false,
    val context: ContextInfo = ContextInfo(),
    val phoneControl: RemoteHostStatus = RemoteHostStatus(),
    val draftImages: List<ImageAttachment> = emptyList(),
    /** Rules loaded from the project folder, shown in the context panel. */
    val projectInstructions: ProjectInstructions? = null,
    /** Tooling and language mix found in the folder. */
    val projectProfile: ProjectProfile? = null,
    /** Procedures found in the folder's skills folder. */
    val projectSkills: ProjectSkills? = null,
    /** Tool servers connected for this workspace. */
    val mcpServers: List<String> = emptyList(),
    /** Servers that could not start, with the reason. */
    val mcpProblems: List<String> = emptyList(),
    /** Files the most recent turn changed, still restorable in this session. */
    val lastTurnChanges: List<FileChange> = emptyList(),
    /** Turns that can be undone after this one, within the current session. */
    val undoRemaining: Int = 0,
    /** Chats open in the tab strip, oldest first. */
    val openIds: List<String> = emptyList(),
    /** The model list under the composer is open. */
    val modelPicker: Boolean = false,
    /** Models the provider listed, kept while the key and endpoint stay the same. */
    val availableModels: List<String> = emptyList(),
    val modelsLoading: Boolean = false,
    val modelsError: String? = null,
    /** One of those files opened for review, with its two sides. */
    val changePreview: ChangePreview? = null,
    /** Commands this workspace started that are still attached to a log. */
    val runningCommands: List<RunningCommand> = emptyList(),
    /** Plan the agent reported for the open chat. */
    val todos: List<TodoItem> = emptyList(),
    /** Follow-up typed mid-turn, waiting for the current turn to finish. */
    val queued: QueuedPrompt? = null,
    /** Question the agent asked and this turn is waiting on. */
    val pendingQuestion: PendingQuestion? = null,
    /** The command card is open above the composer. */
    val showCommands: Boolean = false,
    /** Reads only this session: no edits, patches or commands. */
    val planMode: Boolean = false,
)

class ChatController(
    private val store: Store = FileStore(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private val conversations = mutableListOf<Conversation>()
    private val openChats = mutableListOf<String>()
    private var active: Conversation? = null
    private var settings: AppSettings = store.loadSettings().normalizedPhoneSettings()
    private val phoneHost: RemoteHost by lazy { RemoteHost(this) }
    private var phoneConfig: Triple<Boolean, Int, String>? = null
    private var toolRunner: ToolRunner? = null
    private var mcp: McpTools? = null
    private var mcpFor: String? = null
    private var instructions: ProjectInstructions? = null
    private var instructionsFor: String? = null
    private var profile: ProjectProfile? = null
    private var profileFor: String? = null
    private var modelsFor: Pair<ProviderKind, Credential>? = null
    private var skills: ProjectSkills? = null
    private var skillsFor: String? = null
    private var job: Job? = null
    private var approval: CompletableDeferred<ApprovalDecision>? = null
    private var answer: CompletableDeferred<String?>? = null
    private var turnGuard = TurnGuard()
    private var contextInfo: ContextInfo = ContextInfo()

    init {
        conversations += store.loadConversations()
        active = conversations.maxByOrNull { it.updatedAt } ?: conversations.firstOrNull()
        refreshToolRunner()
        measureContext()
        publish()
        applyPhoneControl()
        scope.launch {
            reloadInstructions(force = true)
            reloadSkills(force = true)
            reloadProfile()
            measureContext()
            publish()
        }
        scope.launch {
            while (true) {
                delay(2_500)
                refreshRunningCommands()
            }
        }
    }

    fun newChat() {
        if (_state.value.isStreaming) return
        active = null
        measureContext()
        _state.update {
            it.copy(
                error = null,
                status = "",
                lastTurnChanges = emptyList(),
                queued = null,
                showCommands = false,
            )
        }
        publish()
    }

    /** Opens the chat from the sidebar or a tab; the tab strip keeps the last few. */
    fun selectConversation(id: String) {
        if (_state.value.isStreaming) return
        if (conversations.none { it.id == id }) return
        openChats.remove(id)
        openChats += id
        while (openChats.size > MAX_OPEN_CHATS) openChats.removeAt(0)
        active = conversations.firstOrNull { it.id == id }
        measureContext()
        _state.update {
            it.copy(error = null, lastTurnChanges = emptyList(), queued = null, showCommands = false)
        }
        publish()
    }

    fun renameConversation(id: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        val index = conversations.indexOfFirst { it.id == id }
        if (index < 0) return
        val updated = conversations[index].copy(title = clean, updatedAt = nowMillis())
        conversations[index] = updated
        if (active?.id == id) active = updated
        store.saveConversation(updated)
        publish()
    }

    /** Closes one tab without deleting its chat. */
    fun closeChatTab(id: String) {
        if (_state.value.isStreaming) return
        openChats.remove(id)
        if (active?.id == id) {
            active = conversations.firstOrNull { it.id == openChats.lastOrNull() }
            measureContext()
            _state.update {
                it.copy(
                    lastTurnChanges = emptyList(),
                    changePreview = null,
                    queued = null,
                    showCommands = false,
                )
            }
        }
        publish()
    }

    fun deleteConversation(id: String) {
        if (_state.value.isStreaming) return
        store.deleteConversation(id)
        conversations.removeAll { it.id == id }
        openChats.remove(id)
        if (active?.id == id) active = conversations.maxByOrNull { it.updatedAt }
        measureContext()
        _state.update { it.copy(lastTurnChanges = emptyList()) }
        publish()
    }

    /** Opens the quick model list and asks the provider once for its catalogue. */
    fun openModelPicker() {
        _state.update { it.copy(modelPicker = true) }
        val credential = settings.credential()
        if (modelsFor != (settings.provider to credential) || _state.value.availableModels.isEmpty()) {
            loadModels()
        }
    }

    fun closeModelPicker() {
        if (_state.value.modelPicker) _state.update { it.copy(modelPicker = false) }
    }

    /** Lists the provider's models; a failed check leaves the current one in place. */
    fun loadModels() {
        if (_state.value.modelsLoading) return
        val provider = settings.provider
        val credential = settings.credential()
        _state.update { it.copy(modelsLoading = true, modelsError = null) }
        scope.launch {
            when (val result = testProviderConnection(settings)) {
                is ConnectionTest.Ok -> {
                    modelsFor = provider to credential
                    _state.update {
                        it.copy(
                            modelsLoading = false,
                            availableModels = result.models,
                            modelsError = if (result.models.isEmpty()) {
                                "The provider listed no models; type one in Settings."
                            } else {
                                null
                            },
                        )
                    }
                }

                is ConnectionTest.Failed -> _state.update {
                    it.copy(modelsLoading = false, modelsError = result.message)
                }
            }
        }
    }

    /** Switches the model without leaving the chat; the key and endpoint stay as set. */
    fun chooseModel(model: String) {
        val clean = model.trim()
        if (clean.isEmpty()) return
        val credential = settings.credential()
        if (credential.model == clean) {
            closeModelPicker()
            return
        }
        updateSettings(settings.withCredential(credential.copy(model = clean)))
        _state.update { it.copy(modelPicker = false) }
    }

    fun updateSettings(next: AppSettings) {
        if (next.workspacePath != settings.workspacePath || next.mcpEnabled != settings.mcpEnabled) {
            closeMcp()
        }
        settings = next.normalizedPhoneSettings().withRecentWorkspace(settings.workspacePath)
        store.saveSettings(settings)
        refreshToolRunner()
        applyPhoneControl()
        measureContext()
        _state.update { it.copy(error = null) }
        publish()
        scope.launch {
            reloadInstructions(force = true)
            reloadSkills(force = true)
            reloadProfile()
            measureContext()
            publish()
        }
    }

    fun setWorkspace(path: String) {
        updateSettings(settings.copy(workspacePath = path))
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    /** Checks an unsaved draft from Settings without touching the live settings. */
    suspend fun testConnection(candidate: AppSettings): ConnectionTest =
        testProviderConnection(candidate)

    /** Reads the newest release for the version stamped into this build. */
    suspend fun checkForUpdates(token: String): UpdateCheck = checkReleaseFeed(token)

    fun resolveApproval(
        approved: Boolean,
        approveTurn: Boolean = false,
        remember: Boolean = false,
    ) {
        approval?.complete(ApprovalDecision(approved, approveTurn, remember))
        approval = null
    }

    /** Answers the question the agent is waiting on. */
    fun answerQuestion(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val pending = answer ?: return
        answer = null
        pending.complete(clean)
    }

    /** Lets the agent continue with its own assumption instead of answering. */
    fun skipQuestion() {
        val pending = answer ?: return
        answer = null
        pending.complete(null)
    }

    /** True when this exact command was allowed earlier and needs no prompt. */
    private fun isAllowedCommand(call: ToolCall): Boolean {
        val command = Tools.argument(call, "command")?.trim().orEmpty()
        return command.isNotEmpty() && command in settings.allowedCommands
    }

    /** Remembers one exact command so it runs without asking next time. */
    private fun rememberCommand(call: ToolCall) {
        val command = Tools.argument(call, "command")?.trim().orEmpty()
        if (command.isEmpty() || command in settings.allowedCommands) return
        settings = settings.copy(
            allowedCommands = (settings.allowedCommands + command).takeLast(MAX_ALLOWED_COMMANDS)
        )
        store.saveSettings(settings)
        publish()
    }

    fun stop() {
        job?.cancel()
        job = null
        approval?.complete(ApprovalDecision(false))
        approval = null
        answer?.complete(null)
        answer = null
        _state.update {
            it.copy(isStreaming = false, pendingApproval = null, pendingQuestion = null, status = "")
        }
        publish()
    }

    /** Ends a server or watch build the agent started, from its row above the composer. */
    fun stopBackgroundCommand(id: String) {
        val runner = toolRunner ?: return
        scope.launch {
            runner.stopCommand(id)
            refreshRunningCommands()
        }
    }

    /** Keeps the composer row matching the sessions the runner still holds. */
    private fun refreshRunningCommands() {
        val list = toolRunner?.runningCommands().orEmpty()
        if (list == _state.value.runningCommands) return
        _state.update { it.copy(runningCommands = list) }
    }

    /** Puts back every file the newest turn wrote; repeat to walk back further. */
    fun undoLastTurn() {
        val runner = toolRunner ?: return
        val current = _state.value
        if (current.isStreaming) return
        if (current.lastTurnChanges.isEmpty() && current.undoRemaining == 0) return
        _state.update { it.copy(lastTurnChanges = emptyList(), changePreview = null) }
        scope.launch {
            val outcome = runner.undoChanges()
            _state.update { it.copy(undoRemaining = outcome.remaining) }
            val conversation = active ?: return@launch
            if (outcome.restored.isEmpty()) return@launch
            val what = if (outcome.restored.size == 1) {
                "Restored ${outcome.restored.first().path}."
            } else {
                "Restored ${outcome.restored.size} files."
            }
            val more = if (outcome.remaining > 0) {
                " ${outcome.remaining} earlier turn" +
                    (if (outcome.remaining == 1) "" else "s") +
                    " can still be undone with /undo."
            } else {
                ""
            }
            appendNotice(conversation, what + more)
        }
    }

    /** Opens the two sides of one file the last turn changed, for review. */
    fun reviewChange(path: String) {
        val preview = toolRunner?.previewChange(path) ?: return
        _state.update { it.copy(changePreview = preview) }
    }

    fun closeChangePreview() {
        if (_state.value.changePreview != null) {
            _state.update { it.copy(changePreview = null) }
        }
    }

    /**
     * Holds a prompt typed while the agent is working so the reply is not cut short.
     * With nothing running this is an ordinary send.
     */
    fun queue(raw: String, images: List<ImageAttachment> = emptyList()) {
        val text = raw.trim()
        val accepted = acceptedImages(images)
        if (text.isEmpty() && accepted.isEmpty()) return
        if (!_state.value.isStreaming) {
            send(text, accepted)
            return
        }
        _state.update { it.copy(queued = QueuedPrompt(text, accepted), draftImages = emptyList()) }
        publish()
    }

    /** Sends a held follow-up now, for when the user stopped the turn instead. */
    fun sendQueued() {
        val queued = _state.value.queued ?: return
        if (_state.value.isStreaming) return
        _state.update { it.copy(queued = null) }
        if (!send(queued.text, queued.images)) {
            _state.update { it.copy(queued = queued) }
        }
    }

    fun discardQueued() {
        if (_state.value.queued == null) return
        _state.update { it.copy(queued = null) }
        publish()
    }

    /** Opens or closes the command card without running anything. */
    fun showCommands(show: Boolean = true) {
        _state.update { it.copy(showCommands = show) }
        publish()
    }

    /**
     * Runs a slash command typed in the composer. Returns false for an ordinary
     * prompt, so the caller can send it to the model as usual.
     */
    fun runCommand(raw: String): Boolean {
        val (name, argument) = SlashCommands.parse(raw) ?: return false
        val streaming = _state.value.isStreaming
        if (streaming && name != SlashCommands.STOP && name != SlashCommands.HELP) {
            commandNotice("Stop the running turn before using $name.")
            return true
        }

        _state.update { it.copy(showCommands = false, error = null) }
        when (name) {
            SlashCommands.HELP -> _state.update { it.copy(showCommands = true) }

            SlashCommands.NEW -> newChat()

            SlashCommands.COMPACT -> {
                val conversation = active
                when {
                    conversation == null -> commandNotice("Start a chat before compacting one.")
                    conversation.messages.isEmpty() -> commandNotice("Nothing to compact yet.")
                    else -> compactThread()
                }
            }

            SlashCommands.RESTORE -> {
                val conversation = active
                when {
                    conversation == null -> commandNotice("Start a chat before restoring one.")
                    conversation.compactedMessages == 0 -> commandNotice("Nothing is archived in this chat.")
                    else -> restoreCompacted()
                }
            }

            SlashCommands.UNDO -> {
                when {
                    toolRunner == null -> commandNotice("File tools are off in this build.")
                    _state.value.lastTurnChanges.isEmpty() && _state.value.undoRemaining == 0 ->
                        commandNotice("No file changes to undo.")

                    else -> undoLastTurn()
                }
            }

            SlashCommands.REGENERATE -> {
                if (active == null) commandNotice("There is no prompt to repeat.") else regenerate()
            }

            SlashCommands.STOP -> stop()

            SlashCommands.PLAN -> togglePlanMode()

            SlashCommands.RENAME -> {
                val conversation = active
                when {
                    conversation == null -> commandNotice("Start a chat before naming one.")
                    argument.isBlank() -> commandNotice("Write the new name after /rename.")
                    else -> renameConversation(conversation.id, argument)
                }
            }
        }
        publish()
        return true
    }

    /** Turns the read-only plan mode on or off for this session. */
    fun togglePlanMode() {
        if (_state.value.isStreaming) {
            commandNotice("Stop the running turn before changing plan mode.")
            return
        }
        val next = !_state.value.planMode
        _state.update { it.copy(planMode = next, showCommands = false) }
        publish()
    }

    /** Command feedback lands in the chat when there is one, otherwise on the status line. */
    private fun commandNotice(text: String) {
        val conversation = active
        if (conversation == null) {
            _state.update { it.copy(status = text) }
            publish()
        } else {
            appendNotice(conversation, text)
        }
    }

    /** True when the message was accepted and the turn started. */
    fun send(raw: String, images: List<ImageAttachment> = emptyList()): Boolean {
        val text = raw.trim()
        val current = _state.value
        val accepted = acceptedImages(images)
        if ((text.isEmpty() && accepted.isEmpty()) || current.isStreaming) return false
        if (!validateConfiguration()) return false

        val userMessage = ChatMessage(
            id = newId("m"),
            role = Role.USER,
            content = text,
            images = accepted,
            createdAt = nowMillis(),
        )
        val promptTitle = text.ifBlank { accepted.firstOrNull()?.name ?: "Image" }

        val conversation = active?.let { existing ->
            existing.copy(
                messages = existing.messages + userMessage,
                title = if (existing.messages.isEmpty()) summarizeTitle(promptTitle) else existing.title,
                updatedAt = nowMillis(),
            )
        } ?: Conversation(
            id = newId("c"),
            title = summarizeTitle(promptTitle),
            messages = listOf(userMessage),
            createdAt = nowMillis(),
            updatedAt = nowMillis(),
            workspace = settings.workspacePath,
        )

        clearDrafts()
        startRun(conversation)
        return true
    }

    /** Replaces an earlier prompt, drops what came after it, and answers the edit. */
    fun editAndResend(messageId: String, raw: String, images: List<ImageAttachment> = emptyList()) {
        val text = raw.trim()
        val accepted = acceptedImages(images)
        if (text.isEmpty() && accepted.isEmpty()) return
        if (_state.value.isStreaming) return
        val existing = active ?: return
        val index = existing.messages.indexOfFirst { it.id == messageId && it.role == Role.USER }
        if (index < 0) return
        if (!validateConfiguration()) return

        val replacement = ChatMessage(
            id = newId("m"),
            role = Role.USER,
            content = text,
            images = accepted,
            createdAt = nowMillis(),
        )
        val promptTitle = text.ifBlank { accepted.firstOrNull()?.name ?: "Image" }
        val updated = existing.copy(
            messages = existing.messages.take(index) + replacement,
            title = if (index == 0) summarizeTitle(promptTitle) else existing.title,
            updatedAt = nowMillis(),
            compactedMessages = existing.compactedMessages.coerceAtMost(index),
        )

        clearDrafts()
        startRun(updated)
    }

    /** Holds picked or dropped images until the next send. */
    fun addDraftImages(images: List<ImageAttachment>) {
        val accepted = acceptedImages(images)
        if (accepted.isEmpty()) return
        _state.update { it.copy(draftImages = acceptedImages(it.draftImages + accepted)) }
    }

    fun removeDraftImage(id: String) {
        _state.update { it.copy(draftImages = it.draftImages.filterNot { image -> image.id == id }) }
    }

    /** Replaces the pending images, used when an earlier prompt is opened for editing. */
    fun setDraftImages(images: List<ImageAttachment>) {
        _state.update { it.copy(draftImages = acceptedImages(images)) }
    }

    private fun clearDrafts() {
        if (_state.value.draftImages.isNotEmpty()) {
            _state.update { it.copy(draftImages = emptyList()) }
        }
    }

    private fun acceptedImages(images: List<ImageAttachment>): List<ImageAttachment> =
        images.asSequence()
            .filter { image -> image.base64.isNotBlank() && image.base64.length <= MAX_IMAGE_BASE64 }
            .distinctBy { image -> image.id }
            .take(MAX_IMAGES_PER_MESSAGE)
            .toList()

    /** Drops assistant/tool messages after the last user message and re-runs the turn. */
    fun regenerate() {
        if (_state.value.isStreaming) return
        val existing = active ?: return
        val lastUserIdx = existing.messages.indexOfLast { it.role == Role.USER }
        if (lastUserIdx < 0) return
        if (!validateConfiguration()) return

        val trimmed = existing.copy(
            messages = existing.messages.take(lastUserIdx + 1),
            updatedAt = nowMillis(),
        )
        startRun(trimmed)
    }

    private fun validateConfiguration(): Boolean {
        val credential = settings.credential()
        val keyOptional = settings.provider == ProviderKind.OPENAI && isLocalBaseUrl(credential.baseUrl)
        if (!keyOptional && credential.apiKey.isBlank()) {
            _state.update { it.copy(error = "Add your ${settings.provider.label} API key in Settings.") }
            return false
        }
        if (credential.model.isBlank()) {
            _state.update { it.copy(error = "Set a model name in Settings.") }
            return false
        }
        return true
    }

    private fun startRun(conversation: Conversation) {
        active = conversation
        replace(conversation)
        store.saveConversation(conversation)

        toolRunner?.beginTurn()
        turnGuard = TurnGuard()
        _state.update {
            it.copy(
                error = null,
                isStreaming = true,
                status = "",
                lastTurnChanges = emptyList(),
                changePreview = null,
                modelPicker = false,
            )
        }
        publish()

        var finished = false
        job = scope.launch {
            try {
                runAgent(conversation)
                finished = true
            } catch (cancelled: CancellationException) {
                finalizeCurrentConversation()
                throw cancelled
            } catch (error: Throwable) {
                finalizeCurrentConversation()
                _state.update {
                    it.copy(error = error.message?.take(800) ?: "Request failed")
                }
            } finally {
                val changes = toolRunner?.turnChanges().orEmpty()
                val sessions = toolRunner?.runningCommands().orEmpty()
                _state.update {
                    it.copy(
                        isStreaming = false,
                        pendingApproval = null,
                        pendingQuestion = null,
                        status = "",
                        lastTurnChanges = changes,
                        undoRemaining = toolRunner?.undoRemaining() ?: 0,
                        runningCommands = sessions,
                    )
                }
                approval = null
                answer = null
                job = null
                measureContext()
                publish()
                // A prompt queued during the turn runs now; a stopped turn waits for the user.
                val queued = _state.value.queued
                if (finished && queued != null) {
                    _state.update { it.copy(queued = null) }
                    if (!send(queued.text, queued.images)) {
                        _state.update { it.copy(queued = queued) }
                    }
                }
            }
        }
    }

    /** Removes a trailing empty placeholder or persists partial streamed text cleanly. */
    private fun finalizeCurrentConversation() {
        val current = active ?: return
        val last = current.messages.lastOrNull()
        val cleaned = if (
            last != null &&
            last.role == Role.ASSISTANT &&
            last.content.isBlank() &&
            last.toolCalls.isEmpty()
        ) {
            current.copy(messages = current.messages.dropLast(1), updatedAt = nowMillis())
        } else {
            current.copy(updatedAt = nowMillis())
        }
        active = cleaned
        replace(cleaned)
        store.saveConversation(cleaned)
    }

    private suspend fun runAgent(start: Conversation) {
        var conversation = start
        reloadInstructions(force = true)
        reloadSkills(force = true)
        val mcpProblems = ensureMcpTools()
        if (mcpProblems.isNotEmpty()) {
            conversation = withNotice(conversation, "MCP: " + mcpProblems.joinToString(" · "))
            active = conversation
            replace(conversation)
            store.saveConversation(conversation)
            publish()
        }
        val planMode = _state.value.planMode
        val basePrompt = effectiveSystemPrompt()
        val prompt = if (planMode) basePrompt + "\n\n" + PLAN_MODE_PROMPT else basePrompt
        val provider = providerFor(settings)
        val runner = if (settings.agentEnabled) toolRunner else null
        val specs = when {
            runner == null -> emptyList()
            planMode -> Tools.specs.filterNot { it.name in Tools.changeNames }
            else -> Tools.specs + mcp?.specs.orEmpty()
        }
        val maxSteps = settings.maxSteps.coerceIn(1, 30)
        var turnAutoApproved = false
        var trimmedThisRun = false

        var step = 0
        while (step < maxSteps) {
            step++

            val placeholder = ChatMessage(
                id = newId("m"),
                role = Role.ASSISTANT,
                createdAt = nowMillis(),
            )
            conversation = conversation.copy(messages = conversation.messages + placeholder)
            active = conversation
            replace(conversation)
            publish()

            val text = StringBuilder()
            val reasoning = StringBuilder()
            val calls = mutableListOf<ToolCall>()

            val archived = conversation.compactedMessages.coerceIn(0, conversation.messages.size)
            val history = conversation.messages
                .drop(archived)
                .dropLast(1)
                .filter { it.content.isNotBlank() || it.images.isNotEmpty() || it.toolCalls.isNotEmpty() }

            val plan = ContextWindow.build(history, prompt, resolvedLimit())
            if (!trimmedThisRun && (plan.info.stubbed > 0 || plan.info.dropped > 0)) {
                trimmedThisRun = true
                conversation = conversation.copy(
                    compactions = conversation.compactions + 1,
                    lastCompaction = compactionSummary(plan.info),
                )
                active = conversation
                replace(conversation)
            }
            contextInfo = plan.info.copy(
                lastInput = conversation.lastInputTokens,
                lastOutput = conversation.lastOutputTokens,
                totalInput = conversation.inputTokens,
                totalOutput = conversation.outputTokens,
                totalCached = conversation.cachedInputTokens,
                totalReasoning = conversation.reasoningOutputTokens,
                compactions = conversation.compactions,
                lastCompaction = conversation.lastCompaction,
                archived = archived,
                measured = conversation.lastInputTokens > 0,
            )
            publish()

            // The last step answers without tools, so the turn never ends mid-action.
            val lastStep = step == maxSteps
            val stepPrompt = if (lastStep) {
                prompt + "\n\nThis is the last step of the turn. Answer with what you have; no more tools are available."
            } else {
                prompt
            }
            var stopReason: String? = null

            suspend fun read(request: LlmRequest) {
                provider.stream(request).collect { event ->
                when (event) {
                    is LlmEvent.Text -> {
                        text.append(event.delta)
                        conversation = conversation.replaceLast(
                            placeholder.copy(content = text.toString())
                        )
                        active = conversation
                        contextInfo = contextInfo.copy(
                            used = contextInfo.used + ContextWindow.estimateTokens(event.delta)
                        )
                        if (_state.value.status.isNotEmpty()) {
                            _state.update { it.copy(status = "") }
                        }
                        publish()
                    }

                    is LlmEvent.Reasoning -> {
                        reasoning.append(event.delta)
                        conversation = conversation.replaceLast(
                            placeholder.copy(reasoning = reasoning.toString())
                        )
                        active = conversation
                        publish()
                    }

                    is LlmEvent.ToolCalls -> calls += event.calls

                    is LlmEvent.Retry -> {
                        _state.update {
                            it.copy(
                                status = "Provider is busy. Retrying in ${event.seconds}s (attempt ${event.attempt})."
                            )
                        }
                        publish()
                    }

                    is LlmEvent.Usage -> {
                        conversation = conversation.copy(
                            inputTokens = conversation.inputTokens + event.inputTokens,
                            outputTokens = conversation.outputTokens + event.outputTokens,
                            cachedInputTokens = conversation.cachedInputTokens + event.cachedInputTokens,
                            reasoningOutputTokens = conversation.reasoningOutputTokens + event.reasoningTokens,
                            lastInputTokens = event.inputTokens,
                            lastOutputTokens = event.outputTokens,
                        )
                        active = conversation
                        replace(conversation)
                        // The step saves once the stream ends; usage can arrive on
                        // many chunks and the file write would repeat each time.
                        contextInfo = contextInfo.copy(
                            lastInput = event.inputTokens,
                            lastOutput = event.outputTokens,
                            totalInput = conversation.inputTokens,
                            totalOutput = conversation.outputTokens,
                            totalCached = conversation.cachedInputTokens,
                            totalReasoning = conversation.reasoningOutputTokens,
                            measured = true,
                            used = maxOf(contextInfo.used, event.inputTokens),
                        )
                        publish()
                    }

                    is LlmEvent.Done -> stopReason = event.stopReason
                    }
                }
            }

            read(
                LlmRequest(
                    messages = plan.messages,
                    systemPrompt = stepPrompt,
                    tools = if (lastStep) emptyList() else specs,
                )
            )

            // A reply cut at the model's output limit finishes in the same bubble.
            var continuations = 0
            while (
                !lastStep &&
                calls.isEmpty() &&
                continuations < 2 &&
                stopReasonHitLimit(stopReason)
            ) {
                continuations++
                stopReason = null
                _state.update { it.copy(status = "Continuing the reply ...") }
                publish()
                read(
                    LlmRequest(
                        messages = plan.messages + listOf(
                            ChatMessage(
                                id = placeholder.id + "-partial",
                                role = Role.ASSISTANT,
                                content = text.toString(),
                                createdAt = nowMillis(),
                            ),
                            ChatMessage(
                                id = newId("m"),
                                role = Role.USER,
                                content = CONTINUE_REPLY_PROMPT,
                                createdAt = nowMillis(),
                            ),
                        ),
                        systemPrompt = stepPrompt,
                        tools = emptyList(),
                    )
                )
            }
            if (continuations > 0) {
                _state.update { it.copy(status = "") }
                publish()
            }

            if (text.isEmpty() && calls.isEmpty()) {
                conversation = conversation.copy(
                    messages = conversation.messages.dropLast(1),
                    updatedAt = nowMillis(),
                )
                active = conversation
                replace(conversation)
                store.saveConversation(conversation)
                publish()
                return
            }

            conversation = conversation.replaceLast(
                placeholder.copy(
                    content = text.toString(),
                    reasoning = reasoning.toString(),
                    toolCalls = calls,
                )
            )
            active = conversation
            replace(conversation)
            store.saveConversation(conversation)
            publish()

            if (calls.isEmpty()) return

            var batched = 0
            for ((index, call) in calls.withIndex()) {
                // Reads already run together with an earlier call in this step.
                if (index < batched) continue
                if (call.name !in Tools.names && !isMcpTool(call.name)) {
                    val available = Tools.names + mcp?.specs.orEmpty().map { it.name }
                    conversation = appendTool(
                        conversation,
                        call,
                        ToolResult(
                            "Unknown tool \"${call.name}\". Available: ${available.joinToString(", ")}.",
                            true,
                        ),
                    )
                    continue
                }
                // The same call with the same arguments is refused once it has circled twice.
                val repeated = turnGuard.check(call)
                if (repeated != null) {
                    conversation = appendTool(conversation, call, ToolResult(repeated, true))
                    continue
                }
                // The plan lives in the conversation, so it needs no folder access.
                if (call.name == Tools.WRITE_TODOS) {
                    conversation = recordTodos(conversation, call)
                    continue
                }
                if (runner == null) {
                    conversation = appendTool(
                        conversation,
                        call,
                        ToolResult("Tools are disabled or no workspace folder is selected.", true),
                    )
                    continue
                }
                // Reads back to back in one step run side by side; nothing they do
                // depends on each other, and the results still land in call order.
                if (call.name in Tools.readOnlyNames) {
                    val end = readBatchEnd(calls, index)
                    batched = end
                    val batch = calls.subList(index, end)
                    _state.update {
                        it.copy(
                            status = if (batch.size == 1) {
                                Tools.describe(call) + " ..."
                            } else {
                                "Reading ${batch.size} places at once ..."
                            }
                        )
                    }
                    val results = runReads(runner, batch)
                    _state.update { it.copy(status = "") }
                    for (i in batch.indices) {
                        conversation = appendTool(conversation, batch[i], results[i])
                    }
                    continue
                }
                // A helper only reads, so it needs neither approval nor a slot in this thread.
                if (call.name == Tools.SPAWN_AGENT) {
                    val task = Tools.argument(call, "task")?.trim().orEmpty()
                    val result = if (task.isEmpty()) {
                        ToolResult("Missing task argument.", true)
                    } else {
                        val helper = SubAgent(provider, runner, profile?.detail.orEmpty())
                        _state.update { it.copy(status = "Helper is reading the project ...") }
                        try {
                            helper.run(task) { note -> _state.update { it.copy(status = note) } }
                        } finally {
                            _state.update { it.copy(status = "") }
                        }
                    }
                    conversation = appendTool(conversation, call, result)
                    continue
                }
                // Routing a task to files needs the folder listing but no approval.
                if (call.name == Tools.FIND_FILES) {
                    _state.update { it.copy(status = "Finding files ...") }
                    val found = findFiles(runner, call)
                    _state.update { it.copy(status = "") }
                    conversation = appendTool(conversation, call, found)
                    continue
                }
                // A question stops the turn until the user answers, skips or stops.
                if (call.name == Tools.ASK_USER) {
                    val asked = askUserQuestion(call)
                    if (asked == null) {
                        conversation = appendTool(
                            conversation,
                            call,
                            ToolResult("Missing question argument.", true),
                        )
                        continue
                    }
                    val reply = awaitAnswer(asked)
                    val result = if (reply == null) {
                        ToolResult(
                            "The user skipped the question. Continue with your best assumption " +
                                "and say what you assumed."
                        )
                    } else {
                        ToolResult("The user answered: $reply")
                    }
                    conversation = appendTool(conversation, call, result)
                    continue
                }
                // Plan mode never changes the folder or runs outside code.
                if (planMode && (call.name in Tools.changeNames || isMcpTool(call.name))) {
                    conversation = appendTool(
                        conversation,
                        call,
                        ToolResult("Plan mode is on, so nothing was changed. Describe the change instead.", true),
                    )
                    continue
                }

                val alreadyAllowed = call.name == Tools.RUN_COMMAND && isAllowedCommand(call)
                val needsApproval = Tools.requiresApproval(call.name) || isMcpTool(call.name)
                if (needsApproval && !turnAutoApproved && !alreadyAllowed) {
                    val decision = awaitApproval(call)
                    if (!decision.approved) {
                        conversation = appendTool(
                            conversation,
                            call,
                            ToolResult("The user denied this action. Ask what to do instead.", true),
                        )
                        continue
                    }
                    if (decision.approveTurn) turnAutoApproved = true
                    if (decision.remember) rememberCommand(call)
                }

                _state.update { it.copy(status = Tools.describe(call) + " ...") }
                val result = if (isMcpTool(call.name)) {
                    mcp?.call(call.name, call.argumentsJson)
                        ?: ToolResult("MCP tools are no longer loaded. Start the turn again.", true)
                } else {
                    Tools.execute(runner, call)
                }
                _state.update { it.copy(status = "") }
                if (call.name == Tools.START_COMMAND || call.name == Tools.STOP_COMMAND) {
                    refreshRunningCommands()
                }
                conversation = appendTool(conversation, call, result)
            }
        }

        appendNotice(
            conversation,
            "Stopped after $maxSteps steps without a final answer. Send a follow-up to continue.",
        )
    }

    /**
     * A single helper request that names the files worth reading for a task. Costs one
     * provider call; when that call is unusable the closest name matches are returned
     * instead, so the tool never leaves the agent with nothing.
     */
    private suspend fun findFiles(runner: ToolRunner, call: ToolCall): ToolResult {
        val query = Tools.argument(call, "query")?.trim().orEmpty()
        if (query.isEmpty()) return ToolResult("Missing query argument.", true)

        val paths = runner.projectFiles(FIND_FILES_SCAN)
        if (paths.isEmpty()) return ToolResult("No files to search in this folder.", true)

        val terms = query.lowercase()
            .split(Regex("[^\\p{L}\\p{N}_]+"))
            .filter { it.length > 2 }
            .distinct()
        val ranked = paths
            .map { path -> path to nameScore(path, terms) }
            .sortedByDescending { it.second }
            .map { it.first }
        val candidates = ranked.take(FIND_FILES_PROMPT_MAX)

        val request = LlmRequest(
            messages = listOf(
                ChatMessage(
                    id = "find-files",
                    role = Role.USER,
                    content = "Task: $query\n\nProject files:\n" + candidates.joinToString("\n"),
                )
            ),
            systemPrompt = FIND_FILES_PROMPT,
        )

        val answer = StringBuilder()
        val failure = try {
            withTimeout(FIND_FILES_TIMEOUT_MS) {
                providerFor(settings).stream(request).collect { event ->
                    if (event is LlmEvent.Text) answer.append(event.delta)
                }
            }
            null
        } catch (timeout: TimeoutCancellationException) {
            "the helper timed out"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            error.message?.take(160) ?: "the helper failed"
        }

        val known = candidates.toSet()
        val picked = answer.toString()
            .lines()
            .map { it.trim().trim('`', '*', '-', '"', ' ') }
            .filter { it in known }
            .distinct()
            .take(FIND_FILES_RESULTS)

        if (picked.isNotEmpty()) {
            return ToolResult("Most relevant files:\n" + picked.joinToString("\n"))
        }

        val reason = failure ?: "the helper named no files"
        return ToolResult(
            "Could not rank by meaning ($reason). Closest names:\n" +
                ranked.take(FIND_FILES_RESULTS).joinToString("\n"),
        )
    }

    /** Name matches count for more than matches deeper in the path. */
    private fun nameScore(path: String, terms: List<String>): Int {
        val lower = path.lowercase()
        val name = lower.substringAfterLast('/')
        var score = 0
        for (term in terms) {
            score += when {
                name.contains(term) -> 3
                lower.contains(term) -> 1
                else -> 0
            }
        }
        return score
    }

    /** Stores the plan the agent just sent and echoes a one-line confirmation. */
    private fun recordTodos(conversation: Conversation, call: ToolCall): Conversation {
        val items = Tools.todoItems(call)
        val updated = conversation.copy(todos = items, updatedAt = nowMillis())
        active = updated
        replace(updated)
        return appendTool(updated, call, ToolResult(Tools.todoSummary(items)))
    }

    private fun withNotice(conversation: Conversation, text: String): Conversation =
        conversation.copy(
            messages = conversation.messages + ChatMessage(
                id = newId("m"),
                role = Role.ASSISTANT,
                content = text,
                createdAt = nowMillis(),
            ),
            updatedAt = nowMillis(),
        )

    private fun appendNotice(conversation: Conversation, text: String) {
        val updated = withNotice(conversation, text)
        active = updated
        replace(updated)
        store.saveConversation(updated)
        publish()
    }

    private suspend fun awaitApproval(call: ToolCall): ApprovalDecision {
        val deferred = CompletableDeferred<ApprovalDecision>()
        approval = deferred
        val outsideTool = isMcpTool(call.name)
        _state.update {
            it.copy(
                pendingApproval = PendingApproval(
                    call = call,
                    title = if (outsideTool) "Use this MCP tool?" else Tools.approvalTitle(call.name),
                    detail = if (outsideTool) mcpDescription(call.name) else Tools.describe(call),
                    preview = if (outsideTool) {
                        call.argumentsJson.take(1200)
                    } else {
                        Tools.preview(call)
                    },
                    canRemember = call.name == Tools.RUN_COMMAND,
                )
            )
        }
        return try {
            deferred.await()
        } finally {
            approval = null
            _state.update { it.copy(pendingApproval = null) }
        }
    }

    /** The question an ask_user call carries, clipped so the card stays readable. */
    private fun askUserQuestion(call: ToolCall): PendingQuestion? {
        val question = Tools.argument(call, "question")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        if (question.isEmpty()) return null
        return PendingQuestion(
            call = call,
            question = if (question.length <= QUESTION_CHARS) question
            else question.take(QUESTION_CHARS).trimEnd() + "...",
            options = Tools.askUserOptions(call),
        )
    }

    /** Shows the question card and suspends this turn until it is answered. */
    private suspend fun awaitAnswer(question: PendingQuestion): String? {
        val deferred = CompletableDeferred<String?>()
        answer = deferred
        _state.update { it.copy(pendingQuestion = question, status = "") }
        publish()
        return try {
            deferred.await()
        } finally {
            answer = null
            _state.update { it.copy(pendingQuestion = null) }
            publish()
        }
    }

    /** Where the run of read-only calls that starts at [start] ends. */
    private fun readBatchEnd(calls: List<ToolCall>, start: Int): Int {
        var end = start + 1
        while (end < calls.size && calls[end].name in Tools.readOnlyNames) end++
        return end
    }

    /**
     * Runs a run of read-only calls at once. They only read the folder, so none can
     * change what another sees, and a step holding several of them costs the slowest
     * one instead of their sum. Results keep the order the calls were made in.
     */
    private suspend fun runReads(runner: ToolRunner, calls: List<ToolCall>): List<ToolResult> =
        coroutineScope {
            val results = ArrayList<ToolResult>(calls.size)
            for (group in calls.chunked(MAX_PARALLEL_READS)) {
                results += group.map { call ->
                    async(Dispatchers.Default) {
                        val repeated = turnGuard.check(call)
                        if (repeated != null) {
                            ToolResult(repeated, true)
                        } else {
                            Tools.execute(runner, call)
                        }
                    }
                }.awaitAll()
            }
            results
        }

    private fun appendTool(
        conversation: Conversation,
        call: ToolCall,
        result: ToolResult,
    ): Conversation {
        turnGuard.record(call, result)
        // A failure that already happened the same way is answered with a nudge to
        // change approach, before the model spends another step repeating the call.
        val hint = turnGuard.recoveryHint(call, result)
        val output = if (hint == null) result.output else result.output.trimEnd() + "\n\n" + hint
        val message = ChatMessage(
            id = newId("m"),
            role = Role.TOOL,
            content = output,
            toolCallId = call.id,
            toolName = call.name,
            toolSummary = Tools.describe(call),
            isError = result.isError,
            createdAt = nowMillis(),
        )
        val updated = conversation.copy(
            messages = conversation.messages + message,
            updatedAt = nowMillis(),
        )
        active = updated
        replace(updated)
        store.saveConversation(updated)
        publish()
        return updated
    }

    private fun AppSettings.withRecentWorkspace(previous: String): AppSettings {
        val path = workspacePath.trim()
        if (path.isBlank() || path == previous.trim()) return this
        val next = (listOf(path) + recentWorkspaces.filter { it != path }).take(8)
        return if (next == recentWorkspaces) this else copy(recentWorkspaces = next)
    }

    private fun refreshToolRunner() {
        toolRunner = if (settings.agentEnabled) createToolRunner(settings.workspacePath) else null
    }

    /** Starts the folder's MCP servers once per workspace; failures come back as text. */
    private suspend fun ensureMcpTools(): List<String> {
        if (!settings.mcpEnabled || !settings.agentEnabled) {
            closeMcp()
            return emptyList()
        }
        val workspace = settings.workspacePath.trim()
        if (workspace.isNotBlank() && workspace == mcpFor) return emptyList()
        closeMcp()
        if (workspace.isBlank()) return emptyList()
        _state.update { it.copy(status = "Starting MCP servers ...") }
        val opened = try {
            openMcpTools(workspace)
        } catch (error: Throwable) {
            null
        } finally {
            _state.update { it.copy(status = "") }
        }
        mcp = opened
        mcpFor = workspace
        val problems = opened?.problems.orEmpty()
        _state.update {
            it.copy(
                mcpServers = opened?.servers.orEmpty(),
                mcpProblems = problems,
            )
        }
        return problems
    }

    private fun closeMcp() {
        mcp?.close()
        mcp = null
        mcpFor = null
        _state.update { it.copy(mcpServers = emptyList(), mcpProblems = emptyList()) }
    }

    private fun mcpDescription(name: String): String = mcp?.specs
        ?.firstOrNull { it.name == name }
        ?.description
        ?.lineSequence()
        ?.firstOrNull()
        ?.take(180)
        ?: name

    /** Loads the project's own rules; re-read each turn so edits are picked up. */
    private suspend fun reloadInstructions(force: Boolean) {
        val workspace = settings.workspacePath.trim()
        if (!settings.useProjectInstructions || workspace.isBlank()) {
            instructions = null
            instructionsFor = workspace
            return
        }
        if (!force && workspace == instructionsFor && instructions != null) return
        instructions = readProjectInstructions(workspace)
        instructionsFor = workspace
    }

    /** Re-reads the skills folder each turn so edits to a procedure apply at once. */
    private suspend fun reloadSkills(force: Boolean) {
        val workspace = settings.workspacePath.trim()
        if (!settings.useProjectInstructions || workspace.isBlank()) {
            skills = null
            skillsFor = workspace
            return
        }
        if (!force && workspace == skillsFor && skills != null) return
        skills = readProjectSkills(workspace)
        skillsFor = workspace
    }

    /** Scans the folder once per workspace change for its tooling and language mix. */
    private suspend fun reloadProfile() {
        val workspace = settings.workspacePath.trim()
        if (workspace == profileFor) return
        profileFor = workspace
        profile = if (workspace.isBlank()) null else readProjectProfile(workspace)
    }

    private fun effectiveSystemPrompt(): String =
        composeSystemPrompt(settings.systemPrompt, instructions, profile, skills)

    private fun compactionSummary(info: ContextInfo): String {
        val parts = mutableListOf<String>()
        if (info.stubbed > 0) {
            parts += "${info.stubbed} output" + if (info.stubbed == 1) " shortened" else "s shortened"
        }
        if (info.dropped > 0) {
            parts += "${info.dropped} turn" + if (info.dropped == 1) " left out" else "s left out"
        }
        val text = if (parts.isEmpty()) "nothing to compact" else parts.joinToString(" · ")
        return "$text · ${formatUsage(info.used)}"
    }

    private fun resolvedLimit(): Int {
        val override = settings.contextLimit
        if (override in 1_000..2_000_000) return override
        return ContextWindow.AUTO_LIMIT
    }

    /** Re-measures the stored thread so the meter matches the next request. */
    private fun measureContext() {
        val conversation = active
        val messages = conversation?.messages.orEmpty()
        val archived = conversation?.compactedMessages?.coerceIn(0, messages.size) ?: 0
        val plan = ContextWindow.build(
            messages = messages.drop(archived),
            systemPrompt = effectiveSystemPrompt(),
            limit = resolvedLimit(),
        )
        val lastInput = conversation?.lastInputTokens ?: 0
        contextInfo = plan.info.copy(
            lastInput = lastInput,
            lastOutput = conversation?.lastOutputTokens ?: 0,
            totalInput = conversation?.inputTokens ?: 0L,
            totalOutput = conversation?.outputTokens ?: 0L,
            totalCached = conversation?.cachedInputTokens ?: 0L,
            totalReasoning = conversation?.reasoningOutputTokens ?: 0L,
            compactions = conversation?.compactions ?: 0,
            lastCompaction = conversation?.lastCompaction.orEmpty(),
            archived = archived,
            measured = lastInput > 0,
        )
    }

    /** Rewrites the stored thread now so the next request fits the window. */
    fun compactThread() {
        if (_state.value.isStreaming) return
        val conversation = active ?: return
        if (conversation.messages.isEmpty()) return

        val all = conversation.messages
        val archivedBefore = conversation.compactedMessages.coerceIn(0, all.size)
        val remaining = all.drop(archivedBefore)
        if (remaining.isEmpty()) return

        // Leave at most half the window for the model, so the action frees room.
        val target = (resolvedLimit() * COMPACT_TARGET_SHARE).toInt().coerceAtLeast(2_000)
        val plan = ContextWindow.build(remaining, effectiveSystemPrompt(), target)
        val archivedNow = remaining.size - plan.messages.size

        val updated = if (archivedNow <= 0) {
            conversation.copy(
                lastCompaction = "nothing to compact · ${formatUsage(plan.info.used)}",
                updatedAt = nowMillis(),
            )
        } else {
            val label = "$archivedNow message" + if (archivedNow == 1) "" else "s"
            conversation.copy(
                compactedMessages = archivedBefore + archivedNow,
                compactions = conversation.compactions + 1,
                lastCompaction = "$label archived · ${formatUsage(plan.info.used)}",
                updatedAt = nowMillis(),
            )
        }
        active = updated
        replace(updated)
        store.saveConversation(updated)
        measureContext()
        publish()
    }

    /** Brings archived messages back into requests without touching the transcript. */
    fun restoreCompacted() {
        if (_state.value.isStreaming) return
        val conversation = active ?: return
        if (conversation.compactedMessages == 0) return

        val updated = conversation.copy(
            compactedMessages = 0,
            lastCompaction = "restored · full thread",
            updatedAt = nowMillis(),
        )
        active = updated
        replace(updated)
        store.saveConversation(updated)
        measureContext()
        publish()
    }

    /** Starts or stops the desktop control server when the phone settings change. */
    private fun applyPhoneControl() {
        if (!supportsAgentTools) {
            _state.update { it.copy(phoneControl = RemoteHostStatus()) }
            return
        }
        val enabled = settings.phoneControlEnabled && settings.phoneControlCode.isNotBlank()
        val config = Triple(enabled, settings.phoneControlPort, settings.phoneControlCode)
        if (config == phoneConfig) return
        phoneConfig = config
        if (!enabled) {
            phoneHost.stop()
            _state.update { it.copy(phoneControl = RemoteHostStatus()) }
            return
        }
        val failure = phoneHost.start(config.second, config.third) { status ->
            _state.update { it.copy(phoneControl = status) }
        }
        if (failure != null) {
            _state.update { it.copy(phoneControl = RemoteHostStatus(error = failure)) }
        }
    }

    private fun replace(conversation: Conversation) {
        val index = conversations.indexOfFirst { it.id == conversation.id }
        if (index >= 0) conversations[index] = conversation else conversations += conversation
    }

    private fun Conversation.replaceLast(message: ChatMessage): Conversation = copy(
        messages = messages.map { if (it.id == message.id) message else it },
        updatedAt = nowMillis(),
    )

    private fun publish() {
        val conversation = active
        conversation?.id?.takeIf { it.isNotBlank() && it !in openChats }?.let { id ->
            openChats += id
            while (openChats.size > MAX_OPEN_CHATS) openChats.removeAt(0)
        }
        _state.update {
            it.copy(
                settings = settings,
                openIds = openChats.toList(),
                conversations = conversations.sortedByDescending { chat -> chat.updatedAt },
                activeId = conversation?.id.orEmpty(),
                messages = conversation?.messages.orEmpty(),
                toolsAvailable = toolRunner != null,
                context = contextInfo,
                projectInstructions = instructions,
                projectProfile = profile,
                projectSkills = skills,
                todos = conversation?.todos.orEmpty(),
            )
        }
    }
}

/** Keeps the control server on a usable port and gives it a code the first time it is on. */
private fun AppSettings.normalizedPhoneSettings(): AppSettings {
    val port = phoneControlPort.takeIf { it in 1024..65535 } ?: DEFAULT_REMOTE_PORT
    val code = phoneControlCode.trim().filter { it.isDigit() }.take(6)
    val fixedCode = if (phoneControlEnabled && code.length < 4) newPairCode() else code
    return if (port == phoneControlPort && fixedCode == phoneControlCode) {
        this
    } else {
        copy(phoneControlPort = port, phoneControlCode = fixedCode)
    }
}

/** Chats that can share the tab strip before the oldest tab closes. */
private const val MAX_OPEN_CHATS = 6

/** Told to the model when a reply ran into its output limit and must resume. */
private const val CONTINUE_REPLY_PROMPT =
    "Continue from the exact point where the reply stopped. Do not repeat what you already " +
        "wrote, do not restart, and do not add a greeting."

/** Whether a provider's stop reason means the reply ran out of room. */
internal fun stopReasonHitLimit(reason: String?): Boolean = when (reason?.lowercase()) {
    "length", "max_tokens", "max_output_tokens" -> true
    else -> false
}

/** Share of the window a manual compact leaves for the thread. */
private const val COMPACT_TARGET_SHARE = 0.5

/** Files walked when narrowing a search, and how many of them the helper sees. */
/** A question card holds one paragraph, not an essay. */
private const val QUESTION_CHARS = 500

/** Remembered commands are a short list, not a history. */
private const val MAX_ALLOWED_COMMANDS = 20

/** Reads share file handles, so one step reads a few at a time, not fifty. */
private const val MAX_PARALLEL_READS = 4

/** Appended to the system prompt while plan mode is on. */
private val PLAN_MODE_PROMPT = """
Plan mode is on. Read, search and explain only: do not edit or write files, apply patches, or run commands. Propose the change step by step and wait for the user to turn plan mode off.
""".trimIndent()

private const val FIND_FILES_SCAN = 1200
private const val FIND_FILES_PROMPT_MAX = 160
private const val FIND_FILES_RESULTS = 8
private const val FIND_FILES_TIMEOUT_MS = 45_000L

private val FIND_FILES_PROMPT = """
You pick the files a coding agent should read for a task. Answer with one project path per line, most useful first, at most 8, copied exactly from the list you were given. No prose, no code fences, no numbering.
""".trimIndent()
