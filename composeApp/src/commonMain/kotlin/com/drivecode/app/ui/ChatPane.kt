package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drivecode.app.chat.ChatController
import com.drivecode.app.chat.ChatUiState
import com.drivecode.app.chat.PendingApproval
import com.drivecode.app.chat.PendingQuestion
import com.drivecode.app.chat.QueuedPrompt
import com.drivecode.app.chat.SlashCommands
import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.ProviderKind
import com.drivecode.app.model.Role
import com.drivecode.app.model.TodoItem
import com.drivecode.app.model.isLocalBaseUrl
import com.drivecode.app.resources.*
import com.drivecode.app.platform.isTouchPlatform
import com.drivecode.app.platform.nowMillis
import com.drivecode.app.platform.readClipboardImage
import com.drivecode.app.platform.rememberImagePicker
import com.drivecode.app.tools.FileChange
import com.drivecode.app.tools.RunningCommand
import com.drivecode.app.util.formatBytes
import org.jetbrains.compose.resources.stringResource
import com.drivecode.app.platform.supportsAgentTools
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ChatPane(
    state: ChatUiState,
    controller: ChatController,
    onOpenSettings: () -> Unit,
    onPickFolder: () -> Unit,
    modifier: Modifier = Modifier,
    onConnectRemote: (() -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<ChatMessage?>(null) }
    val lastIndex = state.messages.lastIndex
    val lastLength = state.messages.lastOrNull()?.content?.length ?: 0

    val isNearBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 2
            }
        }
    }

    LaunchedEffect(state.activeId) {
        editing = null
    }

    LaunchedEffect(state.activeId, state.messages.size) {
        if (lastIndex >= 0 && (isNearBottom || state.messages.lastOrNull()?.role == Role.USER)) {
            listState.scrollToItem(lastIndex)
        }
    }

    LaunchedEffect(lastLength) {
        if (lastIndex >= 0 && isNearBottom) {
            listState.scrollToItem(lastIndex)
        }
    }

    val lastAssistantId = remember(state.messages) {
        state.messages.lastOrNull { it.role == Role.ASSISTANT && it.content.isNotBlank() }?.id
    }

    val credential = state.settings.credential()
    val isLocalOpenAi = state.settings.provider == ProviderKind.OPENAI && isLocalBaseUrl(credential.baseUrl)
    val needsSetup = (!isLocalOpenAi && credential.apiKey.isBlank()) || credential.model.isBlank()

    Column(modifier) {
        Box(
            Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (state.messages.isEmpty()) {
                EmptyState(
                    needsSetup = needsSetup,
                    toolsAvailable = state.toolsAvailable,
                    onSend = { text -> controller.send(text) },
                    onOpenSettings = onOpenSettings,
                    onPickFolder = onPickFolder,
                    onConnectRemote = onConnectRemote,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().widthIn(max = LayoutTokens.chatMaxWidth),
                    contentPadding = PaddingValues(
                        horizontal = if (isTouchPlatform) Spacing.lg else Spacing.xl,
                        vertical = Spacing.xl,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        MessageRow(
                            message = message,
                            streaming = state.isStreaming && message.id == state.messages.lastOrNull()?.id,
                            canRegenerate = !state.isStreaming && message.id == lastAssistantId,
                            canEdit = !state.isStreaming,
                            onRegenerate = controller::regenerate,
                            onEdit = { target ->
                                editing = target
                                controller.setDraftImages(target.images)
                            },
                        )
                    }
                }

                if (!isNearBottom) {
                    CompactTouchSurface(
                        onClick = {
                            scope.launch {
                                if (lastIndex >= 0) listState.animateScrollToItem(lastIndex)
                            }
                        },
                        shape = RoundedCornerShape(Radius.pill),
                        color = SurfaceRaised,
                        border = BorderStroke(Stroke.hairline, Outline),
                        minTouchWidth = TouchTokens.buttonMinSize,
                        minTouchHeight = TouchTokens.buttonMinSize,
                        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.xs),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (isTouchPlatform) Spacing.xs else Spacing.md),
                    ) {
                        Text(
                            text = stringResource(Res.string.chat_jump_latest),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
        BottomArea(
            state = state,
            controller = controller,
            onOpenSettings = onOpenSettings,
            onPickFolder = onPickFolder,
            editing = editing,
            onCancelEdit = {
                editing = null
                controller.setDraftImages(emptyList())
            },
        )
    }
}

@Composable
private fun BottomArea(
    state: ChatUiState,
    controller: ChatController,
    onOpenSettings: () -> Unit,
    onPickFolder: () -> Unit,
    editing: ChatMessage?,
    onCancelEdit: () -> Unit,
) {
    val canRetry = !state.isStreaming && state.messages.any { it.role == Role.USER }
    var workingSeconds by remember { mutableStateOf(0L) }

    LaunchedEffect(state.isStreaming) {
        workingSeconds = 0
        if (!state.isStreaming) return@LaunchedEffect
        val started = nowMillis()
        while (true) {
            workingSeconds = (nowMillis() - started) / 1000
            delay(1000)
        }
    }

    Box(Modifier.fillMaxWidth().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = LayoutTokens.chatMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = if (isTouchPlatform) Spacing.lg else Spacing.xl)
                .padding(bottom = Spacing.md),
        ) {
            state.error?.let { message ->
                ErrorBanner(
                    message = message,
                    showSettings = message.contains("Settings", ignoreCase = true),
                    showRetry = canRetry && !message.contains("Settings", ignoreCase = true),
                    onOpenSettings = onOpenSettings,
                    onRetry = controller::regenerate,
                    onDismiss = controller::dismissError,
                )
                Spacer(Modifier.height(Spacing.sm))
            }

            if (state.isStreaming || state.status.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = Spacing.xs, start = Spacing.xxs),
                ) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(Accent))
                    Spacer(Modifier.width(Spacing.sm))
                    Text(
                        text = if (state.isStreaming) {
                            val working = stringResource(
                                Res.string.chat_working_for,
                                elapsedLabel(workingSeconds),
                            )
                            if (state.status.isBlank()) working else "$working · ${state.status}"
                        } else {
                            state.status
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            state.pendingApproval?.let { approval ->
                ApprovalCard(approval, controller)
                Spacer(Modifier.height(Spacing.sm))
            }

            state.pendingQuestion?.let { question ->
                QuestionCard(question, controller)
                Spacer(Modifier.height(Spacing.sm))
            }

            if (state.todos.isNotEmpty()) {
                TodoPlanBar(todos = state.todos)
                Spacer(Modifier.height(Spacing.sm))
            }

            state.queued?.let { queued ->
                QueuedBar(
                    queued = queued,
                    streaming = state.isStreaming,
                    onSendNow = controller::sendQueued,
                    onDiscard = controller::discardQueued,
                )
                Spacer(Modifier.height(Spacing.sm))
            }

            if (!state.isStreaming && state.lastTurnChanges.isNotEmpty()) {
                TurnChangesBar(
                    changes = state.lastTurnChanges,
                    onUndo = controller::undoLastTurn,
                    onOpen = controller::reviewChange,
                )
                Spacer(Modifier.height(Spacing.sm))
            }

            if (!state.isStreaming && state.lastTurnChanges.isEmpty() && state.undoRemaining > 0) {
                UndoBar(remaining = state.undoRemaining, onUndo = controller::undoLastTurn)
                Spacer(Modifier.height(Spacing.sm))
            }

            if (state.runningCommands.isNotEmpty()) {
                BackgroundBar(
                    commands = state.runningCommands,
                    onStop = controller::stopBackgroundCommand,
                )
                Spacer(Modifier.height(Spacing.sm))
            }

            if (state.planMode) {
                PlanModeBar(onTurnOff = { controller.runCommand(SlashCommands.PLAN) })
                Spacer(Modifier.height(Spacing.sm))
            }

            if (state.showCommands) {
                CommandCard(
                    onRun = { name -> controller.runCommand(name) },
                    onClose = { controller.showCommands(false) },
                )
                Spacer(Modifier.height(Spacing.sm))
            }

            Composer(state, controller, onOpenSettings, onPickFolder, editing, onCancelEdit)

            Text(
                text = if (supportsAgentTools) {
                    stringResource(Res.string.chat_footer_agent)
                } else {
                    stringResource(Res.string.chat_footer_plain)
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSubtle,
                modifier = Modifier.padding(top = Spacing.xs, start = Spacing.xs),
            )
        }
    }
}

/** A follow-up typed mid-turn, with the two ways out of waiting for the turn to end. */
@Composable
private fun QueuedBar(
    queued: QueuedPrompt,
    streaming: Boolean,
    onSendNow: () -> Unit,
    onDiscard: () -> Unit,
) {
    val preview = when {
        queued.text.isNotBlank() -> queued.text
        queued.images.size == 1 -> stringResource(Res.string.chat_image)
        else -> stringResource(Res.string.chat_image_count, queued.images.size)
    }

    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.sm),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (streaming) {
                        stringResource(Res.string.chat_queued_waiting)
                    } else {
                        stringResource(Res.string.chat_queued_ready)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = preview,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!streaming) {
                Spacer(Modifier.width(Spacing.xs))
                CompactTextAction(
                    label = stringResource(Res.string.chat_send_now),
                    onClick = onSendNow,
                    color = Accent,
                    style = MaterialTheme.typography.labelMedium,
                    minTouchWidth = TouchTokens.actionMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                )
            }
            Spacer(Modifier.width(Spacing.xxs))
            CompactTextAction(
                label = "×",
                onClick = onDiscard,
                color = TextMuted,
                style = MaterialTheme.typography.labelMedium,
                minTouchWidth = TouchTokens.actionMinSize,
                minTouchHeight = TouchTokens.actionMinSize,
                visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
            )
        }
    }
}

/** The agent's plan for this chat, kept in view while it works through the steps. */
@Composable
private fun TodoPlanBar(todos: List<TodoItem>) {
    val done = todos.count { it.isDone }
    val shown = todos.take(PLAN_ROWS)

    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.sm),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs)) {
            Text(
                text = stringResource(Res.string.chat_plan_progress, done, todos.size),
                style = MaterialTheme.typography.labelMedium,
                color = if (done == todos.size) TextSubtle else Accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Spacing.xxs))
            shown.forEach { item -> TodoPlanRow(item) }
            if (todos.size > shown.size) {
                Text(
                    text = stringResource(Res.string.chat_plan_more, todos.size - shown.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSubtle,
                    modifier = Modifier.padding(start = PLAN_MARKER_WIDTH, top = Spacing.xxs),
                )
            }
        }
    }
}

@Composable
private fun TodoPlanRow(item: TodoItem) {
    Row(
        modifier = Modifier.padding(top = Spacing.xxs),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = when {
                item.isDone -> "✓"
                item.isActive -> "›"
                else -> "·"
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (item.isActive) Accent else TextSubtle,
            maxLines = 1,
            modifier = Modifier.width(PLAN_MARKER_WIDTH),
        )
        Text(
            text = item.content,
            style = MaterialTheme.typography.labelMedium,
            color = when {
                item.isDone -> TextSubtle
                item.isActive -> TextPrimary
                else -> TextSecondary
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Steps shown before the rest are folded into a count. */
private const val PLAN_ROWS = 4
private val PLAN_MARKER_WIDTH = 14.dp

/** What the last turn changed, with the one action that matters after a bad edit. */
@Composable
private fun TurnChangesBar(
    changes: List<FileChange>,
    onUndo: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val added = changes.sumOf { it.added }
    val removed = changes.sumOf { it.removed }
    val title = if (changes.size == 1) {
        stringResource(Res.string.chat_turn_changes_one, added, removed)
    } else {
        stringResource(Res.string.chat_turn_changes_many, changes.size, added, removed)
    }

    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.sm),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Spacing.sm))
                CompactTextAction(
                    label = stringResource(Res.string.chat_undo_turn),
                    onClick = onUndo,
                    color = Accent,
                    style = MaterialTheme.typography.labelMedium,
                    minTouchWidth = TouchTokens.actionMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                )
            }
            changes.take(4).forEach { change ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (isTouchPlatform) TouchTokens.actionMinSize else 24.dp)
                        .clickable(role = SemanticsRole.Button) { onOpen(change.path) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = change.path,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSubtle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "+${change.added} −${change.removed}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                    )
                }
            }
            if (changes.size > 4) {
                Text(
                    text = stringResource(Res.string.chat_turn_changes_rest, changes.size - 4),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSubtle,
                )
            }
        }
    }
}

/** Offers to keep walking back through the turns this session changed. */
@Composable
private fun UndoBar(remaining: Int, onUndo: () -> Unit) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.sm),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (remaining == 1) {
                    stringResource(Res.string.chat_undo_earlier_one, remaining)
                } else {
                    stringResource(Res.string.chat_undo_earlier_many, remaining)
                },
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.sm))
            CompactTextAction(
                label = stringResource(Res.string.chat_undo_turn),
                onClick = onUndo,
                color = Accent,
                style = MaterialTheme.typography.labelMedium,
                minTouchWidth = TouchTokens.actionMinSize,
                minTouchHeight = TouchTokens.actionMinSize,
                visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
            )
        }
    }
}

/** Servers, watch builds and other long jobs the agent left running, each with a way out. */
@Composable
private fun BackgroundBar(commands: List<RunningCommand>, onStop: (String) -> Unit) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.sm),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs)) {
            commands.forEach { command ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(Res.string.chat_background_running, command.id),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = command.command,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSubtle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(Spacing.sm))
                    CompactTextAction(
                        label = stringResource(Res.string.chat_background_stop),
                        onClick = { onStop(command.id) },
                        color = Accent,
                        style = MaterialTheme.typography.labelMedium,
                        minTouchWidth = TouchTokens.actionMinSize,
                        minTouchHeight = TouchTokens.actionMinSize,
                        visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                    )
                }
            }
        }
    }
}

@Composable
private fun Composer(
    state: ChatUiState,
    controller: ChatController,
    onOpenSettings: () -> Unit,
    onPickFolder: () -> Unit,
    editing: ChatMessage?,
    onCancelEdit: () -> Unit,
) {
    var value by remember { mutableStateOf("") }
    val streaming = state.isStreaming
    val scope = rememberCoroutineScope()
    val pickImages = rememberImagePicker { controller.addDraftImages(it) }

    fun submit() {
        if (controller.runCommand(value)) {
            value = ""
            onCancelEdit()
            return
        }
        if (streaming) return
        if (value.isBlank() && state.draftImages.isEmpty()) return
        val target = editing
        when {
            target != null -> {
                controller.editAndResend(target.id, value, state.draftImages)
                onCancelEdit()
            }
            // Typing during a turn holds the prompt for the moment it ends.
            streaming -> controller.queue(value, state.draftImages)
            else -> controller.send(value, state.draftImages)
        }
        value = ""
    }

    LaunchedEffect(editing?.id) {
        if (editing != null) value = editing.content
    }

    Surface(
        color = Surface,
        shape = RoundedCornerShape(Radius.lg),
        border = BorderStroke(
            Stroke.standard,
            if (streaming) Accent.copy(alpha = 0.5f) else Outline,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (state.modelPicker) {
                ModelPickerPanel(
                    models = remember(state.availableModels, state.settings.credential().model) {
                        (
                            state.settings.provider.modelPresets +
                                state.availableModels +
                                listOf(state.settings.credential().model)
                            ).map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                    },
                    current = state.settings.credential().model,
                    loading = state.modelsLoading,
                    error = state.modelsError,
                    onPick = controller::chooseModel,
                    onRefresh = controller::loadModels,
                    onSettings = {
                        controller.closeModelPicker()
                        onOpenSettings()
                    },
                )
            }
            if (editing != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.chat_editing),
                        style = MaterialTheme.typography.labelSmall,
                        color = Accent,
                        modifier = Modifier.weight(1f),
                    )
                    CompactTextAction(
                        label = stringResource(Res.string.chat_cancel),
                        onClick = onCancelEdit,
                        color = TextMuted,
                        style = MaterialTheme.typography.labelSmall,
                        minTouchWidth = TouchTokens.buttonMinSize,
                        minTouchHeight = TouchTokens.actionMinSize,
                    )
                }
            }
            if (state.draftImages.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.draftImages.forEach { image ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.xs))
                                .background(Surface)
                                .border(Stroke.hairline, Outline, RoundedCornerShape(Radius.xs))
                                .padding(start = Spacing.sm, end = Spacing.xxs),
                        ) {
                            Text(
                                text = stringResource(
                                    Res.string.chat_image_chip,
                                    image.name,
                                    formatBytes(image.byteCount),
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                            )
                            CompactTextAction(
                                label = "×",
                                onClick = { controller.removeDraftImage(image.id) },
                                color = TextMuted,
                                style = MaterialTheme.typography.labelMedium,
                                minTouchWidth = TouchTokens.actionMinSize,
                                minTouchHeight = TouchTokens.actionMinSize,
                                visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = 0.dp),
                            )
                        }
                    }
                }
            }
            Column(
                Modifier.padding(
                    start = if (isTouchPlatform) Spacing.md else Spacing.lg,
                    end = if (isTouchPlatform) Spacing.xs else Spacing.sm,
                    top = if (isTouchPlatform) Spacing.xs else Spacing.sm,
                    bottom = if (isTouchPlatform) Spacing.xs else Spacing.sm,
                )
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 30.dp)
                        .padding(
                            vertical = if (isTouchPlatform) Spacing.sm else Spacing.xxs,
                            horizontal = if (isTouchPlatform) Spacing.xs else Spacing.xxs,
                        ),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = if (state.toolsAvailable) {
                                stringResource(Res.string.chat_placeholder_tools)
                            } else {
                                stringResource(Res.string.chat_placeholder)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextSubtle,
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = { value = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary),
                        cursorBrush = SolidColor(Accent),
                        maxLines = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown &&
                                    (event.isCtrlPressed || event.isMetaPressed) &&
                                    event.key == Key.V
                                ) {
                                    scope.launch {
                                        readClipboardImage()?.let { image ->
                                            controller.addDraftImages(listOf(image))
                                        }
                                    }
                                }
                                if (event.type == KeyEventType.KeyDown &&
                                    event.key == Key.Enter &&
                                    !event.isShiftPressed
                                ) {
                                    submit()
                                    true
                                } else {
                                    false
                                }
                            },
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        IconAction(
                            glyph = Glyph.Plus,
                            label = if (state.draftImages.isEmpty()) {
                                stringResource(Res.string.chat_image)
                            } else {
                                stringResource(Res.string.chat_image_count, state.draftImages.size)
                            },
                            onClick = pickImages,
                            boxSize = 24.dp,
                            iconSize = 15.dp,
                        )
                        ComposerChip(
                            label = stringResource(Res.string.chat_plan_chip),
                            active = state.planMode,
                            onClick = { controller.runCommand(SlashCommands.PLAN) },
                        )
                        ComposerChip(
                            label = state.settings.credential().model.ifBlank {
                                stringResource(Res.string.app_no_model)
                            },
                            active = state.modelPicker,
                            onClick = controller::openModelPicker,
                        )
                        ComposerChip(
                            label = workspaceLabel(state.settings.workspacePath)
                                ?: stringResource(Res.string.chat_local),
                            active = state.toolsAvailable,
                            onClick = onPickFolder,
                        )
                        if (streaming && (value.isNotBlank() || state.draftImages.isNotEmpty())) {
                            ComposerChip(
                                label = stringResource(Res.string.chat_queue),
                                active = false,
                                onClick = { submit() },
                            )
                        }
                    }
                    Spacer(Modifier.width(Spacing.xs))
                    SendControl(
                        streaming = streaming,
                        enabled = value.isNotBlank() || state.draftImages.isNotEmpty(),
                        onSend = { submit() },
                        onStop = controller::stop,
                    )
                }
            }
        }
    }
}

/** A model's own notes, folded away until the reader asks for them. */
@Composable
private fun ReasoningBlock(text: String, streaming: Boolean) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.xs)) {
        Row(
            Modifier
                .heightIn(min = if (isTouchPlatform) TouchTokens.actionMinSize else 24.dp)
                .clickable(role = SemanticsRole.Button) { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (streaming) {
                    stringResource(Res.string.chat_thinking)
                } else {
                    stringResource(Res.string.chat_reasoning)
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSubtle,
            )
            Spacer(Modifier.width(Spacing.xs))
            Text(
                text = if (open) "▾" else "▸",
                style = MaterialTheme.typography.labelSmall,
                color = TextSubtle,
            )
        }
        if (open) {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(Radius.sm),
                border = BorderStroke(Stroke.hairline, OutlineSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = text,
                    style = CodeTypography.codeSmall,
                    color = TextMuted,
                    modifier = Modifier
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(Spacing.md),
                )
            }
        }
    }
}

/** Quick model switch under the composer, fed by the provider's own list. */
@Composable
private fun ModelPickerPanel(
    models: List<String>,
    current: String,
    loading: Boolean,
    error: String?,
    onPick: (String) -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.md, top = Spacing.xs)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.chat_model_heading),
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                modifier = Modifier.weight(1f),
            )
            if (loading) {
                Text(
                    text = stringResource(Res.string.chat_model_loading),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSubtle,
                )
            } else {
                CompactTextAction(
                    label = stringResource(Res.string.chat_model_refresh),
                    onClick = onRefresh,
                    color = TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                    minTouchWidth = TouchTokens.actionMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
                )
            }
            CompactTextAction(
                label = stringResource(Res.string.chat_model_all_settings),
                onClick = onSettings,
                color = Accent,
                style = MaterialTheme.typography.labelSmall,
                minTouchWidth = TouchTokens.actionMinSize,
                minTouchHeight = TouchTokens.actionMinSize,
                visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
            )
        }
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.labelSmall,
                color = Danger,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = Spacing.xxs),
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState())
        ) {
            models.forEach { model ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (isTouchPlatform) TouchTokens.actionMinSize else 30.dp)
                        .clickable(role = SemanticsRole.Button) { onPick(model) }
                        .padding(horizontal = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = model,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (model == current) Accent else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (model == current) {
                        Text(
                            text = "✓",
                            style = MaterialTheme.typography.labelMedium,
                            color = Accent,
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
    }
}

/** One of the quiet controls along the composer's bottom edge. */
@Composable
private fun ComposerChip(label: String, active: Boolean, onClick: () -> Unit) {
    CompactTouchSurface(
        onClick = onClick,
        shape = RoundedCornerShape(Radius.sm),
        color = if (active) AccentDim else Color.Transparent,
        minTouchWidth = TouchTokens.actionMinSize,
        minTouchHeight = TouchTokens.actionMinSize,
        contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = 3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) Accent else TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

/** The round send button, which becomes a stop button while a turn runs. */
@Composable
private fun SendControl(
    streaming: Boolean,
    enabled: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val active = streaming || enabled
    CompactTouchSurface(
        onClick = { if (streaming) onStop() else onSend() },
        enabled = active,
        shape = RoundedCornerShape(Radius.sm),
        color = if (active) Accent else SurfaceHover,
        minTouchWidth = TouchTokens.actionMinSize,
        minTouchHeight = TouchTokens.actionMinSize,
        contentPadding = PaddingValues(0.dp),
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            GlyphIcon(
                glyph = if (streaming) Glyph.Stop else Glyph.Send,
                tint = if (active) AccentInk else TextSubtle,
                size = 15.dp,
                strokeWidth = 1.6.dp,
            )
        }
    }
}

private fun elapsedLabel(seconds: Long): String {
    val minutes = seconds / 60
    val rest = seconds % 60
    return if (minutes > 0) "${minutes}m ${rest}s" else "${rest}s"
}

private fun workspaceLabel(path: String): String? = path
    .takeIf { it.isNotBlank() }
    ?.trimEnd('/', '\\')
    ?.substringAfterLast('/')
    ?.substringAfterLast('\\')
    ?.takeIf { it.isNotBlank() }

@Composable
private fun EmptyState(
    needsSetup: Boolean,
    toolsAvailable: Boolean,
    onSend: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onPickFolder: () -> Unit,
    modifier: Modifier = Modifier,
    onConnectRemote: (() -> Unit)? = null,
) {
    val suggestions = if (toolsAvailable) {
        listOf(
            stringResource(Res.string.chat_idea_tools_1),
            stringResource(Res.string.chat_idea_tools_2),
            stringResource(Res.string.chat_idea_tools_3),
        )
    } else {
        listOf(
            stringResource(Res.string.chat_idea_chat_1),
            stringResource(Res.string.chat_idea_chat_2),
            stringResource(Res.string.chat_idea_chat_3),
        )
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = if (isTouchPlatform) Spacing.xl else Spacing.xxl,
                vertical = Spacing.xl,
            ),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LogoMark(38)
        Spacer(Modifier.height(Spacing.lg))
        Text(
            text = stringResource(Res.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = if (onConnectRemote != null) {
                stringResource(Res.string.chat_empty_tools)
            } else {
                stringResource(Res.string.chat_empty_chat)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 440.dp),
        )

        onConnectRemote?.let { connect ->
            Spacer(Modifier.height(Spacing.lg))
            CompactTouchSurface(
                onClick = connect,
                color = AccentDim,
                shape = RoundedCornerShape(Radius.sm),
                border = BorderStroke(Stroke.hairline, Accent.copy(alpha = 0.35f)),
                minTouchWidth = TouchTokens.buttonMinSize,
                minTouchHeight = TouchTokens.buttonMinSize,
                contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
            ) {
                Text(
                    text = stringResource(Res.string.chat_control_pc),
                    style = MaterialTheme.typography.labelLarge,
                    color = Accent,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        if (needsSetup || (supportsAgentTools && !toolsAvailable)) {
            Spacer(Modifier.height(if (isTouchPlatform) Spacing.md else Spacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (needsSetup) {
                    CompactTouchSurface(
                        onClick = onOpenSettings,
                        color = AccentDim,
                        shape = RoundedCornerShape(Radius.sm),
                        border = BorderStroke(Stroke.hairline, Accent.copy(alpha = 0.35f)),
                        minTouchWidth = TouchTokens.buttonMinSize,
                        minTouchHeight = TouchTokens.buttonMinSize,
                        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
                    ) {
                        Text(
                            text = stringResource(Res.string.chat_configure),
                            style = MaterialTheme.typography.labelLarge,
                            color = Accent,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                if (supportsAgentTools && !toolsAvailable) {
                    CompactTouchSurface(
                        onClick = onPickFolder,
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(Radius.sm),
                        border = BorderStroke(Stroke.hairline, Outline),
                        minTouchWidth = TouchTokens.buttonMinSize,
                        minTouchHeight = TouchTokens.buttonMinSize,
                        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
                    ) {
                        Text(
                            text = stringResource(Res.string.chat_pick_folder),
                            style = MaterialTheme.typography.labelLarge,
                            color = TextSecondary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(if (isTouchPlatform) Spacing.lg else Spacing.xxl))
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            modifier = Modifier.widthIn(max = 480.dp),
        ) {
            suggestions.forEach { suggestion ->
                Surface(
                    color = Surface,
                    shape = RoundedCornerShape(Radius.md),
                    border = BorderStroke(Stroke.hairline, Outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 0.dp)
                            .clickable(role = SemanticsRole.Button, onClick = { onSend(suggestion) })
                            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "›",
                            style = MaterialTheme.typography.labelMedium,
                            color = Accent,
                        )
                        Spacer(Modifier.width(Spacing.md))
                        Text(
                            text = suggestion,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageRow(
    message: ChatMessage,
    streaming: Boolean,
    canRegenerate: Boolean,
    canEdit: Boolean,
    onRegenerate: () -> Unit,
    onEdit: (ChatMessage) -> Unit,
) {
    when (message.role) {
        Role.USER -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Surface(
                color = SurfaceHover,
                shape = RoundedCornerShape(Radius.lg),
                modifier = Modifier.widthIn(max = 600.dp),
            ) {
                Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)) {
                    if (message.content.isNotBlank()) {
                        SelectionContainer {
                            Text(
                                text = message.content,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                            )
                        }
                    }
                    message.images.forEach { image ->
                        Text(
                            text = stringResource(
                                Res.string.chat_image_chip,
                                image.name,
                                formatBytes(image.byteCount),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            modifier = Modifier.padding(top = Spacing.xs),
                        )
                    }
                }
            }
            if (canEdit) {
                CompactTextAction(
                    label = stringResource(Res.string.chat_edit),
                    onClick = { onEdit(message) },
                    color = TextSubtle,
                    style = MaterialTheme.typography.labelSmall,
                    minTouchWidth = TouchTokens.actionMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
                    contentAlignment = Alignment.CenterEnd,
                )
            }
        }

        Role.ASSISTANT -> {
            if (message.content.isBlank() && message.toolCalls.isEmpty()) {
                if (streaming) {
                    Text(
                        text = stringResource(Res.string.chat_thinking),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted,
                    )
                }
            } else {
                val clipboard = LocalClipboardManager.current
                var copied by remember(message.id) { mutableStateOf(false) }

                LaunchedEffect(copied) {
                    if (copied) {
                        delay(2000)
                        copied = false
                    }
                }

                Column(Modifier.fillMaxWidth()) {
                    if (message.reasoning.isNotBlank()) {
                        ReasoningBlock(
                            text = message.reasoning,
                            streaming = streaming,
                        )
                    }
                    if (message.content.isNotBlank()) {
                        MarkdownText(message.content, Modifier.fillMaxWidth())
                    }
                    if (streaming && message.content.isNotBlank()) {
                        Spacer(Modifier.height(Spacing.xxs))
                        Text(
                            text = "▍",
                            style = MaterialTheme.typography.labelMedium,
                            color = Accent,
                        )
                    } else if (!streaming && message.content.isNotBlank()) {
                        if (!isTouchPlatform) {
                            Spacer(Modifier.height(Spacing.xs))
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(
                                if (isTouchPlatform) Spacing.xs else Spacing.sm
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompactTextAction(
                                label = if (copied) {
                                    stringResource(Res.string.chat_copied)
                                } else {
                                    stringResource(Res.string.chat_copy)
                                },
                                onClick = {
                                    clipboard.setText(AnnotatedString(message.content))
                                    copied = true
                                },
                                color = if (copied) Accent else TextSubtle,
                                style = MaterialTheme.typography.labelSmall,
                                minTouchWidth = TouchTokens.actionMinSize,
                                minTouchHeight = TouchTokens.actionMinSize,
                                visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
                                contentAlignment = Alignment.CenterStart,
                            )
                            if (canRegenerate) {
                                CompactTextAction(
                                    label = stringResource(Res.string.chat_regenerate),
                                    onClick = onRegenerate,
                                    color = TextSubtle,
                                    style = MaterialTheme.typography.labelSmall,
                                    minTouchWidth = TouchTokens.actionMinSize,
                                    minTouchHeight = TouchTokens.actionMinSize,
                                    visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
                                    contentAlignment = Alignment.CenterStart,
                                )
                            }
                        }
                    }
                }
            }
        }

        Role.TOOL -> ToolCard(message)

        Role.SYSTEM -> Unit
    }
}

@Composable
private fun ToolCard(message: ChatMessage) {
    var expanded by remember(message.id) { mutableStateOf(false) }
    var copied by remember(message.id) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val name = message.toolName ?: stringResource(Res.string.chat_tool)
    val headerLabel = message.toolSummary.ifBlank { name }
    val indicator = if (message.isError) Danger else Accent

    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(Radius.sm),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 0.dp)
                .clickable(role = SemanticsRole.Button, onClick = { expanded = !expanded })
                .padding(horizontal = if (isTouchPlatform) Spacing.sm else Spacing.xxs, vertical = Spacing.xxs)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(indicator))
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (message.isError) Danger else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Spacing.md))
                if (expanded) {
                    CompactTextAction(
                        label = if (copied) {
                            stringResource(Res.string.chat_copied)
                        } else {
                            stringResource(Res.string.chat_copy)
                        },
                        onClick = {
                            clipboard.setText(AnnotatedString(message.content))
                            copied = true
                        },
                        color = if (copied) Accent else TextMuted,
                        style = MaterialTheme.typography.labelSmall,
                        minTouchWidth = TouchTokens.actionMinSize,
                        minTouchHeight = TouchTokens.actionMinSize,
                        visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = 1.dp),
                    )
                    Spacer(Modifier.width(Spacing.sm))
                }
                GlyphIcon(
                    glyph = Glyph.Chevron,
                    tint = TextSubtle,
                    size = 12.dp,
                )
            }
            if (expanded) {
                Spacer(Modifier.height(Spacing.xs))
                SelectionContainer {
                    Text(
                        text = message.content,
                        style = CodeTypography.codeSmall,
                        color = if (message.isError) Danger.copy(alpha = 0.9f) else TextMuted,
                        maxLines = 200,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlanModeBar(onTurnOff: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.sm))
            .background(AccentDim)
            .border(Stroke.hairline, Accent.copy(alpha = 0.35f), RoundedCornerShape(Radius.sm))
            .padding(start = Spacing.md, end = Spacing.xxs, top = Spacing.xxs, bottom = Spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(Res.string.chat_plan_mode),
            style = MaterialTheme.typography.labelSmall,
            color = Accent,
            modifier = Modifier.weight(1f),
        )
        CompactTextAction(
            label = stringResource(Res.string.chat_plan_mode_off),
            onClick = onTurnOff,
            color = Accent,
            style = MaterialTheme.typography.labelSmall,
            minTouchWidth = TouchTokens.buttonMinSize,
            minTouchHeight = TouchTokens.actionMinSize,
        )
    }
}

@Composable
private fun CommandCard(onRun: (String) -> Unit, onClose: () -> Unit) {
    val entries = listOf(
        SlashCommands.HELP to stringResource(Res.string.chat_command_help),
        SlashCommands.NEW to stringResource(Res.string.chat_command_new),
        SlashCommands.COMPACT to stringResource(Res.string.chat_command_compact),
        SlashCommands.RESTORE to stringResource(Res.string.chat_command_restore),
        SlashCommands.UNDO to stringResource(Res.string.chat_command_undo),
        SlashCommands.REGENERATE to stringResource(Res.string.chat_command_regenerate),
        SlashCommands.STOP to stringResource(Res.string.chat_command_stop),
        SlashCommands.PLAN to stringResource(Res.string.chat_command_plan),
        SlashCommands.RENAME to stringResource(Res.string.chat_command_rename),
    )
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.md),
        border = BorderStroke(Stroke.hairline, Accent.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.chat_commands_title).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Accent,
                    modifier = Modifier.weight(1f),
                )
                CompactTextAction(
                    label = stringResource(Res.string.chat_dismiss),
                    onClick = onClose,
                    color = TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                    minTouchWidth = TouchTokens.buttonMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                )
            }
            Spacer(Modifier.height(Spacing.xs))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                entries.forEach { (name, detail) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = TouchTokens.actionMinSize)
                            .clip(RoundedCornerShape(Radius.xs))
                            .clickable { onRun(name) }
                            .padding(vertical = Spacing.xxs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = name,
                            style = CodeTypography.codeSmall,
                            color = TextPrimary,
                            modifier = Modifier.widthIn(min = 96.dp),
                        )
                        Spacer(Modifier.width(Spacing.md))
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionCard(question: PendingQuestion, controller: ChatController) {
    var reply by remember(question.call.id) { mutableStateOf("") }
    val submit = { if (reply.isNotBlank()) controller.answerQuestion(reply) }
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.md),
        border = BorderStroke(Stroke.hairline, Accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.chat_question_label).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Accent,
                    modifier = Modifier.weight(1f),
                )
                PillButton(
                    label = stringResource(Res.string.chat_skip),
                    onClick = controller::skipQuestion,
                )
            }
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = question.question,
                style = MaterialTheme.typography.bodyLarge,
                color = TextPrimary,
            )
            if (question.options.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.sm))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        question.options.forEach { option ->
                            PillButton(
                                label = option,
                                onClick = { controller.answerQuestion(option) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val shape = RoundedCornerShape(Radius.sm)
                Box(
                    Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(CodeBg)
                        .border(Stroke.hairline, OutlineSubtle, shape)
                        .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                ) {
                    if (reply.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.chat_question_placeholder),
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextSubtle,
                        )
                    }
                    BasicTextField(
                        value = reply,
                        onValueChange = { reply = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary),
                        cursorBrush = SolidColor(Accent),
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { event ->
                                if (
                                    event.type == KeyEventType.KeyDown &&
                                    event.key == Key.Enter &&
                                    !event.isShiftPressed
                                ) {
                                    submit()
                                    true
                                } else {
                                    false
                                }
                            },
                    )
                }
                Spacer(Modifier.width(Spacing.sm))
                PillButton(
                    label = stringResource(Res.string.chat_answer),
                    onClick = submit,
                    primary = true,
                    enabled = reply.isNotBlank(),
                )
            }
        }
    }
}

@Composable
private fun ApprovalCard(approval: PendingApproval, controller: ChatController) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.md),
        border = BorderStroke(Stroke.hairline, Accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
        ) {
            val stacked = maxWidth < 520.dp
            Column(Modifier.fillMaxWidth()) {
                if (stacked) {
                    Text(
                        text = approval.title.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Accent,
                    )
                    Spacer(Modifier.height(Spacing.xxs))
                    Text(
                        text = approval.detail,
                        style = CodeTypography.codeSmall,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(if (isTouchPlatform) Spacing.xs else Spacing.md))
                    Box(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PillButton(
                                label = stringResource(Res.string.chat_deny),
                                onClick = { controller.resolveApproval(false) },
                            )
                            PillButton(
                                label = stringResource(Res.string.chat_approve_turn),
                                onClick = { controller.resolveApproval(approved = true, approveTurn = true) },
                            )
                            if (approval.canRemember) {
                                PillButton(
                                    label = stringResource(Res.string.chat_approve_always),
                                    onClick = { controller.resolveApproval(approved = true, remember = true) },
                                )
                            }
                            PillButton(
                                label = stringResource(Res.string.chat_approve),
                                onClick = { controller.resolveApproval(approved = true, approveTurn = false) },
                                primary = true,
                            )
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = approval.title.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = Accent,
                            )
                            Spacer(Modifier.height(Spacing.xxs))
                            Text(
                                text = approval.detail,
                                style = CodeTypography.codeSmall,
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(Spacing.md))
                        PillButton(
                            label = stringResource(Res.string.chat_deny),
                            onClick = { controller.resolveApproval(false) },
                        )
                        Spacer(Modifier.width(Spacing.sm))
                        PillButton(
                            label = stringResource(Res.string.chat_approve_turn),
                            onClick = { controller.resolveApproval(approved = true, approveTurn = true) },
                        )
                        if (approval.canRemember) {
                            Spacer(Modifier.width(Spacing.sm))
                            PillButton(
                                label = stringResource(Res.string.chat_approve_always),
                                onClick = { controller.resolveApproval(approved = true, remember = true) },
                            )
                        }
                        Spacer(Modifier.width(Spacing.sm))
                        PillButton(
                            label = stringResource(Res.string.chat_approve),
                            onClick = { controller.resolveApproval(approved = true, approveTurn = false) },
                            primary = true,
                        )
                    }
                }

                if (approval.preview.isNotBlank()) {
                    Spacer(Modifier.height(Spacing.md))
                    val previewShape = RoundedCornerShape(Radius.sm)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(previewShape)
                            .background(CodeBg)
                            .border(Stroke.hairline, OutlineSubtle, previewShape)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                    ) {
                        Column {
                            approval.preview.lines().forEach { line ->
                                val lineColor = when {
                                    line.startsWith("+ ") -> CodeString
                                    line.startsWith("- ") -> Danger
                                    else -> TextMuted
                                }
                                Text(
                                    text = line,
                                    style = CodeTypography.codeSmall,
                                    color = lineColor,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    showSettings: Boolean,
    showRetry: Boolean,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = DangerSurface,
        shape = RoundedCornerShape(Radius.sm),
        border = BorderStroke(Stroke.hairline, Danger.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .padding(
                    start = Spacing.lg,
                    end = if (isTouchPlatform) Spacing.sm else Spacing.lg,
                    top = Spacing.md,
                    bottom = if (isTouchPlatform) Spacing.xs else Spacing.md,
                )
        ) {
            val stacked = maxWidth < 460.dp
            if (stacked) {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = Danger,
                        modifier = Modifier.padding(end = Spacing.sm),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showSettings) {
                            CompactTextAction(
                                label = stringResource(Res.string.app_settings),
                                onClick = onOpenSettings,
                                color = Accent,
                                style = MaterialTheme.typography.labelMedium,
                                minTouchWidth = TouchTokens.actionMinSize,
                                minTouchHeight = TouchTokens.actionMinSize,
                                visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                            )
                        }
                        if (showRetry) {
                            CompactTextAction(
                                label = stringResource(Res.string.chat_retry),
                                onClick = onRetry,
                                color = Accent,
                                style = MaterialTheme.typography.labelMedium,
                                minTouchWidth = TouchTokens.actionMinSize,
                                minTouchHeight = TouchTokens.actionMinSize,
                                visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                            )
                        }
                        CompactTextAction(
                            label = stringResource(Res.string.chat_dismiss),
                            onClick = onDismiss,
                            color = Danger,
                            style = MaterialTheme.typography.labelMedium,
                            minTouchWidth = TouchTokens.actionMinSize,
                            minTouchHeight = TouchTokens.actionMinSize,
                            visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                        )
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = Danger,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(Spacing.md))
                    if (showSettings) {
                        CompactTextAction(
                            label = stringResource(Res.string.app_settings),
                            onClick = onOpenSettings,
                            color = Accent,
                            style = MaterialTheme.typography.labelMedium,
                            minTouchWidth = TouchTokens.actionMinSize,
                            minTouchHeight = TouchTokens.actionMinSize,
                            visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xxs),
                        )
                    }
                    if (showRetry) {
                        CompactTextAction(
                            label = stringResource(Res.string.chat_retry),
                            onClick = onRetry,
                            color = Accent,
                            style = MaterialTheme.typography.labelMedium,
                            minTouchWidth = TouchTokens.actionMinSize,
                            minTouchHeight = TouchTokens.actionMinSize,
                            visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xxs),
                        )
                    }
                    CompactTextAction(
                        label = stringResource(Res.string.chat_dismiss),
                        onClick = onDismiss,
                        color = Danger,
                        style = MaterialTheme.typography.labelMedium,
                        minTouchWidth = TouchTokens.actionMinSize,
                        minTouchHeight = TouchTokens.actionMinSize,
                        visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xxs),
                    )
                }
            }
        }
    }
}
