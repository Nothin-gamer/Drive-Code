package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drivecode.app.chat.ChatController
import com.drivecode.app.chat.ChatUiState
import com.drivecode.app.chat.PendingApproval
import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.ProviderKind
import com.drivecode.app.model.Role
import com.drivecode.app.model.isLocalBaseUrl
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
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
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
                    onSend = controller::send,
                    onOpenSettings = onOpenSettings,
                    onPickFolder = onPickFolder,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().widthIn(max = LayoutTokens.chatMaxWidth),
                    contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.xl),
                    verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        MessageRow(
                            message = message,
                            streaming = state.isStreaming && message.id == state.messages.lastOrNull()?.id,
                            canRegenerate = !state.isStreaming && message.id == lastAssistantId,
                            onRegenerate = controller::regenerate,
                        )
                    }
                }

                if (!isNearBottom) {
                    Surface(
                        onClick = {
                            scope.launch {
                                if (lastIndex >= 0) listState.animateScrollToItem(lastIndex)
                            }
                        },
                        shape = RoundedCornerShape(Radius.pill),
                        color = SurfaceRaised,
                        border = BorderStroke(Stroke.hairline, Outline),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = Spacing.md),
                    ) {
                        Text(
                            text = "↓ latest",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                        )
                    }
                }
            }
        }
        BottomArea(state, controller, onOpenSettings)
    }
}

@Composable
private fun BottomArea(
    state: ChatUiState,
    controller: ChatController,
    onOpenSettings: () -> Unit,
) {
    val canRetry = !state.isStreaming && state.messages.any { it.role == Role.USER }

    Box(Modifier.fillMaxWidth().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = LayoutTokens.chatMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = Spacing.xl)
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

            if (state.status.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = Spacing.xs, start = Spacing.xxs),
                ) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(Accent))
                    Spacer(Modifier.width(Spacing.sm))
                    Text(
                        text = state.status,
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

            Composer(state, controller)

            Text(
                text = if (supportsAgentTools) {
                    "enter send · shift+enter newline · edits, writes and commands require approval"
                } else {
                    "enter send · shift+enter newline"
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSubtle,
                modifier = Modifier.padding(top = Spacing.xs, start = Spacing.xs),
            )
        }
    }
}

@Composable
private fun Composer(state: ChatUiState, controller: ChatController) {
    var value by remember { mutableStateOf("") }
    val streaming = state.isStreaming

    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.lg),
        border = BorderStroke(Stroke.hairline, if (streaming) Accent.copy(alpha = 0.4f) else Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.sm),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.weight(1f).padding(vertical = Spacing.xs)) {
                if (value.isEmpty()) {
                    Text(
                        text = if (state.toolsAvailable) {
                            "Ask to explore, fix, or build in your project"
                        } else {
                            "Ask for a feature, a fix, or paste an error"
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
                                event.key == Key.Enter &&
                                !event.isShiftPressed
                            ) {
                                if (value.isNotBlank() && !streaming) {
                                    controller.send(value)
                                    value = ""
                                }
                                true
                            } else {
                                false
                            }
                        },
                )
            }
            Spacer(Modifier.width(Spacing.sm))
            if (streaming) {
                PillButton(label = "stop", onClick = controller::stop)
            } else {
                PillButton(
                    label = "send",
                    onClick = {
                        controller.send(value)
                        value = ""
                    },
                    primary = true,
                    enabled = value.isNotBlank(),
                )
            }
        }
    }
}

@Composable
private fun EmptyState(
    needsSetup: Boolean,
    toolsAvailable: Boolean,
    onSend: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onPickFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val suggestions = remember(toolsAvailable) {
        if (toolsAvailable) {
            listOf(
                "Inspect the project layout and summarize how the pieces fit together",
                "Search the codebase for TODOs or error-handling gaps",
                "Explain the main entry point and suggest one concrete cleanup",
            )
        } else {
            listOf(
                "Write a Kotlin function that parses ISO-8601 dates without extra libraries",
                "Build a Compose screen with a searchable list and empty state",
                "Explain coroutine scopes with a leak example and the fix",
            )
        }
    }

    Column(
        modifier.padding(horizontal = Spacing.xxl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LogoMark(38)
        Spacer(Modifier.height(Spacing.lg))
        Text(
            text = "Drive Code",
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = "Compact coding workspace for Windows and Android. Chat, write code, and inspect or edit local projects on desktop.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 440.dp),
        )

        if (needsSetup || (supportsAgentTools && !toolsAvailable)) {
            Spacer(Modifier.height(Spacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (needsSetup) {
                    Surface(
                        onClick = onOpenSettings,
                        color = AccentDim,
                        shape = RoundedCornerShape(Radius.sm),
                        border = BorderStroke(Stroke.hairline, Accent.copy(alpha = 0.35f)),
                    ) {
                        Text(
                            text = "Configure provider & model →",
                            style = MaterialTheme.typography.labelLarge,
                            color = Accent,
                            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                        )
                    }
                }
                if (supportsAgentTools && !toolsAvailable) {
                    Surface(
                        onClick = onPickFolder,
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(Radius.sm),
                        border = BorderStroke(Stroke.hairline, Outline),
                    ) {
                        Text(
                            text = "Pick project folder",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(Spacing.xxl))
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            modifier = Modifier.widthIn(max = 480.dp),
        ) {
            suggestions.forEach { suggestion ->
                Surface(
                    color = Surface,
                    shape = RoundedCornerShape(Radius.md),
                    border = BorderStroke(Stroke.hairline, Outline),
                    onClick = { onSend(suggestion) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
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
    onRegenerate: () -> Unit,
) {
    when (message.role) {
        Role.USER -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(Radius.lg, Radius.lg, Radius.xs, Radius.lg),
                border = BorderStroke(Stroke.hairline, Outline),
                modifier = Modifier.widthIn(max = 560.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary,
                        modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    )
                }
            }
        }

        Role.ASSISTANT -> {
            if (message.content.isBlank() && message.toolCalls.isEmpty()) {
                if (streaming) {
                    Text(
                        text = "thinking...",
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
                        Spacer(Modifier.height(Spacing.xs))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Text(
                                text = if (copied) "copied" else "copy",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (copied) Accent else TextSubtle,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.xs))
                                    .clickable {
                                        clipboard.setText(AnnotatedString(message.content))
                                        copied = true
                                    }
                                    .padding(horizontal = Spacing.xs, vertical = Spacing.xxs),
                            )
                            if (canRegenerate) {
                                Text(
                                    text = "regenerate",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSubtle,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.xs))
                                        .clickable(onClick = onRegenerate)
                                        .padding(horizontal = Spacing.xs, vertical = Spacing.xxs),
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
    val name = message.toolName ?: "tool"
    val headerLabel = message.toolSummary.ifBlank { name }
    val indicator = if (message.isError) Danger else Accent
    val summary = message.content.lineSequence().firstOrNull().orEmpty().take(120)

    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    Surface(
        color = if (message.isError) DangerSurface else Surface,
        shape = RoundedCornerShape(Radius.sm),
        border = BorderStroke(Stroke.hairline, if (message.isError) Danger.copy(alpha = 0.3f) else Outline),
        modifier = Modifier.fillMaxWidth(),
        onClick = { expanded = !expanded },
    ) {
        Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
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
                    Text(
                        text = if (copied) "copied" else "copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copied) Accent else TextMuted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.xs))
                            .clickable {
                                clipboard.setText(AnnotatedString(message.content))
                                copied = true
                            }
                            .padding(horizontal = Spacing.xs, vertical = 1.dp),
                    )
                    Spacer(Modifier.width(Spacing.sm))
                }
                Text(
                    text = if (expanded) "hide" else "show",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = "${message.content.length}c",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSubtle,
                )
            }
            Spacer(Modifier.height(Spacing.xs))
            SelectionContainer {
                Text(
                    text = if (expanded) message.content else summary,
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
private fun ApprovalCard(approval: PendingApproval, controller: ChatController) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(Radius.md),
        border = BorderStroke(Stroke.hairline, Accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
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
                PillButton(label = "deny", onClick = { controller.resolveApproval(false) })
                Spacer(Modifier.width(Spacing.sm))
                PillButton(
                    label = "approve turn",
                    onClick = { controller.resolveApproval(approved = true, approveTurn = true) },
                )
                Spacer(Modifier.width(Spacing.sm))
                PillButton(
                    label = "approve",
                    onClick = { controller.resolveApproval(approved = true, approveTurn = false) },
                    primary = true,
                )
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
        Row(
            Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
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
                Text(
                    text = "settings",
                    style = MaterialTheme.typography.labelMedium,
                    color = Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.xs))
                        .clickable(onClick = onOpenSettings)
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
                )
            }
            if (showRetry) {
                Text(
                    text = "retry",
                    style = MaterialTheme.typography.labelMedium,
                    color = Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.xs))
                        .clickable(onClick = onRetry)
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
                )
            }
            Text(
                text = "dismiss",
                style = MaterialTheme.typography.labelMedium,
                color = Danger,
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.xs))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
            )
        }
    }
}
