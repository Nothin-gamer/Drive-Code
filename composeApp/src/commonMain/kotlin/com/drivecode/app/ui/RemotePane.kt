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
import com.drivecode.app.model.ImageAttachment
import com.drivecode.app.model.MAX_IMAGES_PER_MESSAGE
import com.drivecode.app.resources.*
import com.drivecode.app.platform.isTouchPlatform
import com.drivecode.app.platform.readClipboardImage
import com.drivecode.app.platform.rememberImagePicker
import com.drivecode.app.remote.RemoteApproval
import com.drivecode.app.remote.RemoteQuestion
import com.drivecode.app.remote.RemoteMessage
import com.drivecode.app.util.formatBytes
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.launch
import com.drivecode.app.remote.RemoteSnapshot
import kotlinx.coroutines.delay

/**
 * The chat surface for a phone driving a computer. It renders the snapshot the
 * desktop pushes and sends prompts, stops and approvals back over the socket.
 */
@Composable
fun RemotePane(
    snapshot: RemoteSnapshot,
    onSend: (String, List<ImageAttachment>) -> Unit,
    onEdit: (String, String, List<ImageAttachment>) -> Unit,
    onStop: () -> Unit,
    onRegenerate: () -> Unit,
    onApprove: (approved: Boolean, approveTurn: Boolean, remember: Boolean) -> Unit,
    onAnswer: (String) -> Unit,
    onTogglePlan: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<RemoteMessage?>(null) }
    val last = snapshot.messages.lastOrNull()
    val lastIndex = snapshot.messages.lastIndex
    val lastAssistantId = remember(snapshot.messages) {
        snapshot.messages.lastOrNull { it.role == "assistant" && it.text.isNotBlank() }?.id
    }

    // Follow new tokens only while the reader is already at the end of the chat.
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

    LaunchedEffect(snapshot.chatId) {
        editing = null
    }

    LaunchedEffect(snapshot.chatId, snapshot.messages.size) {
        if (lastIndex >= 0 && (isNearBottom || snapshot.messages.lastOrNull()?.role == "user")) {
            listState.scrollToItem(lastIndex)
        }
    }

    LaunchedEffect(last?.text?.length) {
        if (lastIndex >= 0 && isNearBottom) listState.scrollToItem(lastIndex)
    }

    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            if (snapshot.messages.isEmpty()) {
                RemoteEmptyState(snapshot)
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
                    items(snapshot.messages, key = { it.id }) { message ->
                        RemoteMessageRow(
                            message = message,
                            streaming = snapshot.streaming && message.id == last?.id,
                            canRegenerate = !snapshot.streaming && message.id == lastAssistantId,
                            canEdit = !snapshot.streaming,
                            onRegenerate = onRegenerate,
                            onEdit = { target -> editing = target },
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

        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = if (isTouchPlatform) Spacing.lg else Spacing.xl)
                .padding(bottom = Spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = LayoutTokens.chatMaxWidth).fillMaxWidth()) {
                snapshot.error?.let { message ->
                    Surface(
                        color = DangerSurface,
                        shape = RoundedCornerShape(Radius.sm),
                        border = BorderStroke(Stroke.hairline, Danger.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = Danger,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(Spacing.sm))
                            CompactTextAction(
                                label = stringResource(Res.string.chat_dismiss),
                                onClick = onDismissError,
                                color = Danger.copy(alpha = 0.8f),
                                style = MaterialTheme.typography.labelSmall,
                                minTouchWidth = TouchTokens.buttonMinSize,
                                minTouchHeight = TouchTokens.actionMinSize,
                                visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xxs),
                            )
                        }
                    }
                    Spacer(Modifier.height(Spacing.sm))
                }

                if (snapshot.status.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = Spacing.xs, start = Spacing.xxs),
                    ) {
                        Box(Modifier.size(5.dp).clip(CircleShape).background(Accent))
                        Spacer(Modifier.width(Spacing.sm))
                        Text(
                            text = snapshot.status,
                            style = MaterialTheme.typography.labelMedium,
                            color = Accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                snapshot.approval?.let { approval ->
                    RemoteApprovalCard(approval, onApprove)
                    Spacer(Modifier.height(Spacing.sm))
                }

                snapshot.question?.let { question ->
                    RemoteQuestionCard(question, onAnswer)
                    Spacer(Modifier.height(Spacing.sm))
                }

                if (snapshot.planMode) {
                    PlanModeBar(onTurnOff = onTogglePlan)
                    Spacer(Modifier.height(Spacing.sm))
                }

                RemoteComposer(
                    snapshot = snapshot,
                    editing = editing,
                    onSend = onSend,
                    onEdit = onEdit,
                    onStop = onStop,
                    onCancelEdit = { editing = null },
                )

                Text(
                    text = if (snapshot.ready) {
                        stringResource(Res.string.remote_footer_ready, snapshot.host)
                    } else {
                        stringResource(Res.string.remote_footer_setup)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSubtle,
                    modifier = Modifier.padding(top = Spacing.xs, start = Spacing.xs),
                )
            }
        }
    }
}

@Composable
private fun RemoteComposer(
    snapshot: RemoteSnapshot,
    editing: RemoteMessage?,
    onSend: (String, List<ImageAttachment>) -> Unit,
    onEdit: (String, String, List<ImageAttachment>) -> Unit,
    onStop: () -> Unit,
    onCancelEdit: () -> Unit,
) {
    var value by remember { mutableStateOf("") }
    var images by remember { mutableStateOf<List<ImageAttachment>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val pickImages = rememberImagePicker { picked ->
        images = (images + picked).take(MAX_IMAGES_PER_MESSAGE)
    }

    fun submit() {
        if (snapshot.streaming) return
        if (value.isBlank() && images.isEmpty()) return
        val target = editing
        if (target != null) {
            onEdit(target.id, value, images)
            onCancelEdit()
        } else {
            onSend(value, images)
        }
        value = ""
        images = emptyList()
    }

    LaunchedEffect(editing?.id) {
        if (editing != null) {
            value = editing.text
            images = emptyList()
        }
    }

    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.lg),
        border = BorderStroke(Stroke.hairline, if (snapshot.streaming) Accent.copy(alpha = 0.4f) else Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth()) {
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
            if (images.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    images.forEach { image ->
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
                                onClick = { images = images.filterNot { it.id == image.id } },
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
            Row(
                Modifier.padding(
                    start = Spacing.lg,
                    end = if (isTouchPlatform) Spacing.xs else Spacing.sm,
                    top = if (isTouchPlatform) Spacing.xxs else Spacing.sm,
                    bottom = if (isTouchPlatform) Spacing.xxs else Spacing.sm,
                ),
                verticalAlignment = Alignment.Bottom,
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 0.dp)
                        .padding(vertical = if (isTouchPlatform) Spacing.md else Spacing.xs),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.remote_placeholder),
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
                                            images = (images + image).take(MAX_IMAGES_PER_MESSAGE)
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
                Spacer(Modifier.width(if (isTouchPlatform) Spacing.xs else Spacing.sm))
                CompactTextAction(
                    label = if (images.isEmpty()) {
                        stringResource(Res.string.chat_image)
                    } else {
                        stringResource(Res.string.chat_image_count, images.size)
                    },
                    onClick = pickImages,
                    color = TextMuted,
                    style = MaterialTheme.typography.labelMedium,
                    minTouchWidth = TouchTokens.actionMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xs),
                )
                Spacer(Modifier.width(Spacing.xxs))
                if (snapshot.streaming) {
                    PillButton(label = stringResource(Res.string.chat_stop), onClick = onStop)
                } else {
                    PillButton(
                        label = stringResource(Res.string.chat_send),
                        onClick = { submit() },
                        primary = true,
                        enabled = value.isNotBlank() || images.isNotEmpty(),
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteEmptyState(snapshot: RemoteSnapshot) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.xl, vertical = Spacing.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val host = snapshot.host.ifBlank { stringResource(Res.string.remote_your_computer) }
        val workspace = snapshot.workspace.ifBlank { stringResource(Res.string.remote_empty_workspace) }
        val model = snapshot.model.ifBlank { stringResource(Res.string.app_no_model) }
        LogoMark(34)
        Spacer(Modifier.height(Spacing.lg))
        Text(
            text = stringResource(Res.string.remote_empty_title, host),
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = workspace,
            style = CodeTypography.codeSmall,
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Spacer(Modifier.height(Spacing.md))
        Text(
            text = "${snapshot.provider} / $model",
            style = MaterialTheme.typography.labelMedium,
            color = TextSubtle,
        )
    }
}

@Composable
private fun RemoteMessageRow(
    message: RemoteMessage,
    streaming: Boolean,
    canRegenerate: Boolean,
    canEdit: Boolean,
    onRegenerate: () -> Unit,
    onEdit: (RemoteMessage) -> Unit,
) {
    when (message.role) {
        "user" -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(Radius.lg, Radius.lg, Radius.xs, Radius.lg),
                border = BorderStroke(Stroke.hairline, Outline),
                modifier = Modifier.widthIn(max = 560.dp),
            ) {
                Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
                    if (message.text.isNotBlank()) {
                        SelectionContainer {
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                            )
                        }
                    }
                    message.images.forEach { name ->
                        Text(
                            text = name,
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

        "tool" -> RemoteToolCard(message)

        else -> {
            if (message.text.isBlank() && message.tools.isEmpty()) {
                if (streaming) {
                    Text(
                        text = stringResource(Res.string.chat_working),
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
                    if (message.text.isNotBlank()) {
                        MarkdownText(message.text, Modifier.fillMaxWidth())
                    }
                    if (message.tools.isNotEmpty()) {
                        Spacer(Modifier.height(Spacing.xs))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            message.tools.forEach { tool ->
                                Surface(
                                    color = SurfaceRaised,
                                    shape = RoundedCornerShape(Radius.xs),
                                    border = BorderStroke(Stroke.hairline, Outline),
                                ) {
                                    Text(
                                        text = tool,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (streaming && message.text.isNotBlank()) {
                        Spacer(Modifier.height(Spacing.xxs))
                        Text(
                            text = "▍",
                            style = MaterialTheme.typography.labelMedium,
                            color = Accent,
                        )
                    } else if (!streaming && message.text.isNotBlank()) {
                        Spacer(Modifier.height(Spacing.xs))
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
                                    clipboard.setText(AnnotatedString(message.text))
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
                                    label = stringResource(Res.string.chat_retry),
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
    }
}

@Composable
private fun RemoteToolCard(message: RemoteMessage) {
    var expanded by remember(message.id) { mutableStateOf(false) }
    val indicator = if (message.isError) Danger else Accent
    val fallback = stringResource(Res.string.chat_tool_result)
    val header = message.summary.ifBlank { fallback }
    val summary = message.text.lineSequence().firstOrNull().orEmpty().take(120)

    Surface(
        color = if (message.isError) DangerSurface else Surface,
        shape = RoundedCornerShape(Radius.sm),
        border = BorderStroke(Stroke.hairline, if (message.isError) Danger.copy(alpha = 0.3f) else Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 0.dp)
                .clickable(role = SemanticsRole.Button, onClick = { expanded = !expanded })
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(indicator))
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = header,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (message.isError) Danger else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Spacing.md))
                Text(
                    text = if (expanded) {
                        stringResource(Res.string.chat_hide)
                    } else {
                        stringResource(Res.string.chat_show)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }
            Spacer(Modifier.height(Spacing.xs))
            SelectionContainer {
                Text(
                    text = if (expanded) message.text else summary,
                    style = CodeTypography.codeSmall,
                    color = if (message.isError) Danger.copy(alpha = 0.9f) else TextMuted,
                    maxLines = if (expanded) 200 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RemoteQuestionCard(
    question: RemoteQuestion,
    onAnswer: (String) -> Unit,
) {
    var reply by remember(question.callId) { mutableStateOf("") }
    val submit = { if (reply.isNotBlank()) onAnswer(reply) }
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
                    onClick = { onAnswer("") },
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
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    question.options.forEach { option ->
                        PillButton(label = option, onClick = { onAnswer(option) })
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
                        modifier = Modifier.fillMaxWidth(),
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
private fun RemoteApprovalCard(
    approval: RemoteApproval,
    onApprove: (Boolean, Boolean, Boolean) -> Unit,
) {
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
                    Column {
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
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PillButton(
                            label = stringResource(Res.string.chat_deny),
                            onClick = { onApprove(false, false, false) },
                        )
                        PillButton(
                            label = stringResource(Res.string.chat_approve_turn),
                            onClick = { onApprove(true, true, false) },
                        )
                        if (approval.canRemember) {
                            PillButton(
                                label = stringResource(Res.string.chat_approve_always),
                                onClick = { onApprove(true, false, true) },
                            )
                        }
                        PillButton(
                            label = stringResource(Res.string.chat_approve),
                            onClick = { onApprove(true, false, false) },
                            primary = true,
                        )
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
                            onClick = { onApprove(false, false, false) },
                        )
                        Spacer(Modifier.width(Spacing.sm))
                        PillButton(
                            label = stringResource(Res.string.chat_approve_turn),
                            onClick = { onApprove(true, true, false) },
                        )
                        if (approval.canRemember) {
                            Spacer(Modifier.width(Spacing.sm))
                            PillButton(
                                label = stringResource(Res.string.chat_approve_always),
                                onClick = { onApprove(true, false, true) },
                            )
                        }
                        Spacer(Modifier.width(Spacing.sm))
                        PillButton(
                            label = stringResource(Res.string.chat_approve),
                            onClick = { onApprove(true, false, false) },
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
                        Text(
                            text = approval.preview,
                            style = CodeTypography.codeSmall,
                            color = TextMuted,
                        )
                    }
                }
            }
        }
    }
}
