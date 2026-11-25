package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecode.app.chat.ChatController
import com.drivecode.app.chat.ChatUiState
import com.drivecode.app.chat.PendingApproval
import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.Role
import com.drivecode.app.platform.supportsAgentTools

@Composable
fun ChatPane(state: ChatUiState, controller: ChatController, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val lastIndex = state.messages.lastIndex
    val lastLength = state.messages.lastOrNull()?.content?.length ?: 0

    LaunchedEffect(state.messages.size, lastLength) {
        if (lastIndex >= 0) listState.scrollToItem(lastIndex)
    }

    Column(modifier) {
        Box(
            Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (state.messages.isEmpty()) {
                EmptyState(
                    hasKey = state.settings.credential().apiKey.isNotBlank(),
                    onSend = controller::send,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().widthIn(max = 940.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        MessageRow(
                            message = message,
                            streaming = state.isStreaming && message.id == state.messages.lastOrNull()?.id,
                        )
                    }
                }
            }
        }
        BottomArea(state, controller)
    }
}

@Composable
private fun BottomArea(state: ChatUiState, controller: ChatController) {
    Box(Modifier.fillMaxWidth().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 940.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 12.dp),
        ) {
            state.error?.let { message ->
                ErrorBanner(message, onDismiss = controller::dismissError)
                Spacer(Modifier.height(8.dp))
            }

            if (state.status.isNotBlank()) {
                Text(
                    text = state.status,
                    color = Accent,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }

            state.pendingApproval?.let { approval ->
                ApprovalCard(approval, controller)
                Spacer(Modifier.height(8.dp))
            }

            Composer(state, controller)

            Text(
                text = if (supportsAgentTools) {
                    "enter sends · shift+enter newline · writes and commands need approval"
                } else {
                    "enter sends · shift+enter newline"
                },
                color = TextMuted.copy(alpha = 0.65f),
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(top = 7.dp, start = 2.dp),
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
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (streaming) Accent.copy(alpha = 0.35f) else Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (value.isEmpty()) {
                    Text(
                        text = "Ask for a feature, a fix, or paste an error",
                        color = TextMuted.copy(alpha = 0.75f),
                        fontSize = 14.sp,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    textStyle = TextStyle(
                        color = TextPrimary,
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp,
                    ),
                    cursorBrush = SolidColor(Accent),
                    maxLines = 10,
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
            Spacer(Modifier.width(8.dp))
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
    hasKey: Boolean,
    onSend: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val suggestions = listOf(
        "Write a Kotlin function that parses ISO-8601 dates without extra libraries",
        "Build a Compose screen with a searchable list and empty state",
        "Explain coroutine scopes with a leak example and the fix",
    )

    Column(
        modifier.padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LogoMark(54)
        Spacer(Modifier.height(18.dp))
        Text(
            text = "Drive Code",
            color = TextPrimary,
            fontSize = 30.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "A coding agent for Windows and Android. Chat, generate code, and on desktop let it read and edit your project.",
            color = TextMuted,
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
            modifier = Modifier.widthIn(max = 480.dp),
        )

        if (!hasKey) {
            Spacer(Modifier.height(14.dp))
            Surface(
                color = AccentDim,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, Accent.copy(alpha = 0.3f)),
            ) {
                Text(
                    text = "Add your API key in settings to start",
                    color = Accent,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }

        Spacer(Modifier.height(30.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.widthIn(max = 520.dp),
        ) {
            suggestions.forEach { suggestion ->
                Surface(
                    color = Surface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Outline),
                    onClick = { onSend(suggestion) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "›",
                            color = Accent,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = suggestion,
                            color = TextPrimary.copy(alpha = 0.9f),
                            fontSize = 12.5.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageRow(message: ChatMessage, streaming: Boolean) {
    when (message.role) {
        Role.USER -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp),
                border = BorderStroke(1.dp, Outline),
                modifier = Modifier.widthIn(max = 620.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = message.content,
                        color = TextPrimary,
                        fontSize = 14.5.sp,
                        lineHeight = 22.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        Role.ASSISTANT -> {
            if (message.content.isBlank() && message.toolCalls.isEmpty()) {
                if (streaming) {
                    Text(
                        text = "thinking...",
                        color = TextMuted,
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    if (message.content.isNotBlank()) {
                        MarkdownText(message.content, Modifier.fillMaxWidth())
                    }
                    if (streaming && message.content.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "▍",
                            color = Accent,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                        )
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
    val name = message.toolName ?: "tool"
    val accent = if (message.isError) Danger else Accent
    val summary = message.content.lineSequence().firstOrNull().orEmpty().take(110)

    Surface(
        color = if (message.isError) Color(0xFF241315) else Surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (message.isError) Danger.copy(alpha = 0.35f) else Outline),
        modifier = Modifier.fillMaxWidth(),
        onClick = { expanded = !expanded },
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    color = accent,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (expanded) "hide output" else "show output",
                    color = TextMuted,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${message.content.length} chars",
                    color = TextMuted.copy(alpha = 0.7f),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (expanded) message.content else summary,
                color = if (message.isError) Danger.copy(alpha = 0.9f) else TextMuted,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 17.sp,
                maxLines = if (expanded) 200 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)),
            )
        }
    }
}

@Composable
private fun ApprovalCard(approval: PendingApproval, controller: ChatController) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = approval.title,
                    color = Accent,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.6.sp,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = approval.detail,
                    color = TextPrimary,
                    fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            PillButton(label = "deny", onClick = { controller.resolveApproval(false) })
            Spacer(Modifier.width(8.dp))
            PillButton(label = "approve", onClick = { controller.resolveApproval(true) }, primary = true)
        }
    }
}

@Composable
private fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        color = Color(0xFF241315),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Danger.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                color = Danger,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "dismiss",
                color = Danger,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }
    }
}
