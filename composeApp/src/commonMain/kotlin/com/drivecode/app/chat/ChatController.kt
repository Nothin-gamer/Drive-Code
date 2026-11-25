package com.drivecode.app.chat

import com.drivecode.app.ai.LlmEvent
import com.drivecode.app.ai.LlmRequest
import com.drivecode.app.ai.providerFor
import com.drivecode.app.model.AppSettings
import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.Conversation
import com.drivecode.app.model.Role
import com.drivecode.app.model.ToolCall
import com.drivecode.app.model.newId
import com.drivecode.app.model.summarizeTitle
import com.drivecode.app.platform.nowMillis
import com.drivecode.app.storage.FileStore
import com.drivecode.app.storage.Store
import com.drivecode.app.tools.ToolResult
import com.drivecode.app.tools.ToolRunner
import com.drivecode.app.tools.Tools
import com.drivecode.app.tools.createToolRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingApproval(
    val call: ToolCall,
    val title: String,
    val detail: String,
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
)

class ChatController(
    private val store: Store = FileStore(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private val conversations = mutableListOf<Conversation>()
    private var active: Conversation? = null
    private var settings: AppSettings = store.loadSettings()
    private var toolRunner: ToolRunner? = null
    private var job: Job? = null
    private var approval: CompletableDeferred<Boolean>? = null

    init {
        conversations += store.loadConversations()
        active = conversations.maxByOrNull { it.updatedAt } ?: conversations.firstOrNull()
        refreshToolRunner()
        publish()
    }

    fun newChat() {
        if (_state.value.isStreaming) return
        active = null
        _state.update { it.copy(error = null, status = "") }
        publish()
    }

    fun selectConversation(id: String) {
        if (_state.value.isStreaming) return
        active = conversations.firstOrNull { it.id == id }
        _state.update { it.copy(error = null) }
        publish()
    }

    fun deleteConversation(id: String) {
        if (_state.value.isStreaming) return
        store.deleteConversation(id)
        conversations.removeAll { it.id == id }
        if (active?.id == id) active = conversations.maxByOrNull { it.updatedAt }
        publish()
    }

    fun updateSettings(next: AppSettings) {
        settings = next
        store.saveSettings(next)
        refreshToolRunner()
        _state.update { it.copy(error = null) }
        publish()
    }

    fun setWorkspace(path: String) {
        updateSettings(settings.copy(workspacePath = path))
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    fun resolveApproval(approved: Boolean) {
        approval?.complete(approved)
        approval = null
    }

    fun stop() {
        job?.cancel()
        job = null
        approval?.complete(false)
        approval = null
        _state.update { it.copy(isStreaming = false, pendingApproval = null, status = "") }
        publish()
    }

    fun send(raw: String) {
        val text = raw.trim()
        val current = _state.value
        if (text.isEmpty() || current.isStreaming) return

        val credential = settings.credential()
        if (credential.apiKey.isBlank()) {
            _state.update { it.copy(error = "Add your ${settings.provider.label} API key in Settings.") }
            return
        }
        if (credential.model.isBlank()) {
            _state.update { it.copy(error = "Set a model name in Settings.") }
            return
        }
        val userMessage = ChatMessage(
            id = newId("m"),
            role = Role.USER,
            content = text,
            createdAt = nowMillis(),
        )

        val conversation = active?.let { existing ->
            existing.copy(
                messages = existing.messages + userMessage,
                title = if (existing.messages.isEmpty()) summarizeTitle(text) else existing.title,
                updatedAt = nowMillis(),
            )
        } ?: Conversation(
            id = newId("c"),
            title = summarizeTitle(text),
            messages = listOf(userMessage),
            createdAt = nowMillis(),
            updatedAt = nowMillis(),
        )

        active = conversation
        replace(conversation)
        store.saveConversation(conversation)

        _state.update { it.copy(error = null, isStreaming = true, status = "") }
        publish()

        job = scope.launch {
            try {
                runAgent(conversation)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update {
                    it.copy(error = error.message?.take(800) ?: "Request failed")
                }
            } finally {
                _state.update { it.copy(isStreaming = false, pendingApproval = null, status = "") }
                approval = null
                job = null
                publish()
            }
        }
    }

    private suspend fun runAgent(start: Conversation) {
        var conversation = start
        val provider = providerFor(settings)
        val tooling = settings.agentEnabled && toolRunner != null
        val specs = if (tooling) Tools.specs else emptyList()
        val maxSteps = settings.maxSteps.coerceIn(1, 30)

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
            val calls = mutableListOf<ToolCall>()

            val history = conversation.messages
                .dropLast(1)
                .filter { it.content.isNotBlank() || it.toolCalls.isNotEmpty() }

            provider.stream(
                LlmRequest(
                    messages = history,
                    systemPrompt = settings.systemPrompt,
                    tools = specs,
                )
            ).collect { event ->
                when (event) {
                    is LlmEvent.Text -> {
                        text.append(event.delta)
                        conversation = conversation.replaceLast(
                            placeholder.copy(content = text.toString())
                        )
                        active = conversation
                        publish()
                    }

                    is LlmEvent.ToolCalls -> calls += event.calls
                    is LlmEvent.Done -> Unit
                }
            }

            conversation = conversation.replaceLast(
                placeholder.copy(content = text.toString(), toolCalls = calls)
            )
            active = conversation
            replace(conversation)
            store.saveConversation(conversation)
            publish()

            if (calls.isEmpty()) return

            for (call in calls) {
                if (call.name !in Tools.specs.map { it.name }) {
                    conversation = appendTool(
                        conversation,
                        call,
                        ToolResult("Unknown tool \"${call.name}\". Available: list_files, read_file, write_file, run_command.", true),
                    )
                    continue
                }
                if (call.name == Tools.WRITE_FILE || call.name == Tools.RUN_COMMAND) {
                    if (!awaitApproval(call)) {
                        conversation = appendTool(
                            conversation,
                            call,
                            ToolResult("The user denied this action. Ask what to do instead.", true),
                        )
                        continue
                    }
                }

                _state.update { it.copy(status = Tools.describe(call) + " ...") }
                val result = Tools.execute(toolRunner!!, call)
                _state.update { it.copy(status = "") }
                conversation = appendTool(conversation, call, result)
            }
        }

        appendNotice(
            conversation,
            "Stopped after $maxSteps steps without a final answer. Send a follow-up to continue.",
        )
    }

    private fun appendNotice(conversation: Conversation, text: String) {
        val updated = conversation.copy(
            messages = conversation.messages + ChatMessage(
                id = newId("m"),
                role = Role.ASSISTANT,
                content = text,
                createdAt = nowMillis(),
            ),
            updatedAt = nowMillis(),
        )
        active = updated
        replace(updated)
        store.saveConversation(updated)
        publish()
    }

    private suspend fun awaitApproval(call: ToolCall): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        approval = deferred
        _state.update {
            it.copy(
                pendingApproval = PendingApproval(
                    call = call,
                    title = if (call.name == Tools.RUN_COMMAND) "Run a command?" else "Write a file?",
                    detail = Tools.describe(call),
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

    private fun appendTool(
        conversation: Conversation,
        call: ToolCall,
        result: ToolResult,
    ): Conversation {
        val message = ChatMessage(
            id = newId("m"),
            role = Role.TOOL,
            content = result.output,
            toolCallId = call.id,
            toolName = call.name,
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

    private fun refreshToolRunner() {
        toolRunner = if (settings.agentEnabled) createToolRunner(settings.workspacePath) else null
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
        _state.update {
            it.copy(
                settings = settings,
                conversations = conversations.sortedByDescending { chat -> chat.updatedAt },
                activeId = conversation?.id.orEmpty(),
                messages = conversation?.messages.orEmpty(),
                toolsAvailable = toolRunner != null,
            )
        }
    }
}
