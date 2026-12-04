package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drivecode.app.chat.ChatUiState
import com.drivecode.app.chat.ContextWindow
import com.drivecode.app.chat.formatTokens
import com.drivecode.app.model.AppSettings
import com.drivecode.app.model.DEFAULT_SYSTEM_PROMPT
import com.drivecode.app.model.ProviderKind
import com.drivecode.app.platform.isTouchPlatform
import com.drivecode.app.platform.localNetworkAddresses
import com.drivecode.app.platform.supportsAgentTools
import com.drivecode.app.remote.newPairCode
import kotlinx.coroutines.launch

@Composable
fun SettingsPanel(
    state: ChatUiState,
    onDismiss: () -> Unit,
    onSave: (AppSettings) -> Unit,
    onPickFolder: suspend (String) -> String?,
    modifier: Modifier = Modifier,
) {
    var draft by remember(state.settings) { mutableStateOf(state.settings) }
    var showKey by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val credential = draft.credential()

    val sheetHorizontal = if (isTouchPlatform) Spacing.lg else Spacing.xl

    Surface(
        color = Surface,
        shape = RoundedCornerShape(Radius.lg),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxHeight()) {
            // Sticky compact header
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = sheetHorizontal,
                        vertical = if (isTouchPlatform) Spacing.md else Spacing.lg,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                    )
                    Text(
                        text = "Keys, chats and tool output stay on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
                CompactTextAction(
                    label = "close",
                    onClick = onDismiss,
                    color = TextMuted,
                    style = MaterialTheme.typography.labelMedium,
                    minTouchWidth = TouchTokens.buttonMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                    contentAlignment = Alignment.CenterEnd,
                )
            }

            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)

            // Scrollable form body
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = sheetHorizontal, vertical = Spacing.lg),
            ) {
                Label("provider")
                if (!isTouchPlatform) {
                    Spacer(Modifier.height(Spacing.sm))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    ProviderKind.entries.forEach { kind ->
                        PillButton(
                            label = kind.label,
                            onClick = { draft = draft.copy(provider = kind) },
                            primary = draft.provider == kind,
                        )
                    }
                }

                Spacer(Modifier.height(if (isTouchPlatform) Spacing.xs else Spacing.lg))
                CompactField(
                    label = "api key",
                    actionLabel = if (showKey) "hide" else "show",
                    onAction = { showKey = !showKey },
                    value = credential.apiKey,
                    hint = draft.provider.keyHint,
                    password = !showKey,
                    mono = true,
                    onChange = { draft = draft.withCredential(credential.copy(apiKey = it.trim())) },
                )

                val hasBaseUrlReset = credential.baseUrl != draft.provider.defaultBaseUrl
                Spacer(Modifier.height(if (isTouchPlatform && hasBaseUrlReset) Spacing.xs else Spacing.md))
                CompactField(
                    label = "base url",
                    actionLabel = if (hasBaseUrlReset) "default" else null,
                    onAction = {
                        draft = draft.withCredential(credential.copy(baseUrl = draft.provider.defaultBaseUrl))
                    },
                    value = credential.baseUrl,
                    hint = draft.provider.defaultBaseUrl,
                    mono = true,
                    onChange = { draft = draft.withCredential(credential.copy(baseUrl = it.trim())) },
                )
                if (draft.provider == ProviderKind.OPENAI) {
                    if (!isTouchPlatform) {
                        Spacer(Modifier.height(Spacing.sm))
                    }
                    PresetRow(
                        items = listOf(
                            "OpenAI" to "https://api.openai.com/v1",
                            "OpenRouter" to "https://openrouter.ai/api/v1",
                            "Ollama" to "http://localhost:11434/v1",
                            "LM Studio" to "http://localhost:1234/v1",
                        ),
                        selected = credential.baseUrl,
                        onSelect = { url -> draft = draft.withCredential(credential.copy(baseUrl = url)) },
                    )
                }

                Spacer(Modifier.height(if (isTouchPlatform && draft.provider == ProviderKind.OPENAI) Spacing.xs else Spacing.md))
                CompactField(
                    label = "model",
                    value = credential.model,
                    hint = draft.provider.modelHint,
                    mono = true,
                    onChange = { draft = draft.withCredential(credential.copy(model = it.trim())) },
                )
                if (!isTouchPlatform) {
                    Spacer(Modifier.height(Spacing.sm))
                }
                PresetRow(
                    items = draft.provider.modelPresets.map { it to it },
                    selected = credential.model,
                    onSelect = { model -> draft = draft.withCredential(credential.copy(model = model)) },
                )

                val autoLimit = ContextWindow.limitFor(draft.provider, credential.model)
                Spacer(Modifier.height(if (isTouchPlatform) Spacing.xs else Spacing.md))
                CompactField(
                    label = "context window",
                    value = if (draft.contextLimit > 0) draft.contextLimit.toString() else "",
                    hint = "auto · ${formatTokens(autoLimit)}",
                    mono = true,
                    onChange = { typed ->
                        val digits = typed.filter { it.isDigit() }.take(9)
                        draft = draft.copy(contextLimit = digits.toIntOrNull() ?: 0)
                    },
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = "Auto uses ${formatTokens(autoLimit)} tokens for this model. Older tool output is shortened first, then the oldest turns are left out of the request.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSubtle,
                )

                val hasPromptReset = draft.systemPrompt != DEFAULT_SYSTEM_PROMPT
                Spacer(Modifier.height(if (isTouchPlatform) Spacing.xs else Spacing.md))
                CompactField(
                    label = "system prompt",
                    actionLabel = if (hasPromptReset) "reset" else null,
                    onAction = { draft = draft.copy(systemPrompt = DEFAULT_SYSTEM_PROMPT) },
                    value = draft.systemPrompt,
                    hint = "How the assistant should behave",
                    multiline = true,
                    onChange = { draft = draft.copy(systemPrompt = it) },
                )

                Spacer(Modifier.height(Spacing.xl))
                HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
                Spacer(Modifier.height(Spacing.lg))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Agent tools",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = if (supportsAgentTools) {
                                "List, search, read, edit files and run commands in a project folder."
                            } else {
                                "File and shell tools run in the desktop build. Android stays chat-only."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                    Spacer(Modifier.width(Spacing.md))
                    Switch(
                        checked = draft.agentEnabled && supportsAgentTools,
                        enabled = supportsAgentTools,
                        onCheckedChange = { draft = draft.copy(agentEnabled = it) },
                        modifier = Modifier.scale(0.82f),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = AccentInk,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = SurfaceHover,
                            uncheckedBorderColor = Outline,
                        ),
                    )
                }

                if (supportsAgentTools) {
                    Spacer(Modifier.height(Spacing.md))
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(Radius.sm),
                        border = BorderStroke(Stroke.hairline, Outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = draft.workspacePath.ifBlank { "No folder selected" },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (draft.workspacePath.isBlank()) TextSubtle else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(Spacing.sm))
                            if (draft.workspacePath.isNotBlank()) {
                                PillButton(
                                    label = "clear",
                                    onClick = { draft = draft.copy(workspacePath = "") },
                                )
                                Spacer(Modifier.width(Spacing.xs))
                            }
                            PillButton(
                                label = "choose folder",
                                onClick = {
                                    scope.launch {
                                        onPickFolder(draft.workspacePath)?.let { picked ->
                                            draft = draft.copy(workspacePath = picked)
                                        }
                                    }
                                },
                            )
                        }
                    }

                    if (draft.recentWorkspaces.isNotEmpty()) {
                        Spacer(Modifier.height(Spacing.sm))
                        Text(
                            text = "recent folders",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                        Spacer(Modifier.height(Spacing.xs))
                        PresetRow(
                            items = draft.recentWorkspaces.take(6).map { path -> folderName(path) to path },
                            selected = draft.workspacePath,
                            onSelect = { path -> draft = draft.copy(workspacePath = path) },
                        )
                    }

                    Spacer(Modifier.height(Spacing.md))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Max tool steps per turn",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = "Stops long tool loops automatically (1–30).",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                        }
                        PillButton(
                            label = "−",
                            enabled = draft.maxSteps > 1,
                            onClick = { draft = draft.copy(maxSteps = (draft.maxSteps - 1).coerceIn(1, 30)) },
                        )
                        Text(
                            text = draft.maxSteps.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = Spacing.md),
                        )
                        PillButton(
                            label = "+",
                            enabled = draft.maxSteps < 30,
                            onClick = { draft = draft.copy(maxSteps = (draft.maxSteps + 1).coerceIn(1, 30)) },
                        )
                    }

                    Text(
                        text = "Edits, writes and commands always ask for approval. Reads and searches stay inside the folder.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSubtle,
                        modifier = Modifier.padding(top = Spacing.sm),
                    )

                    Spacer(Modifier.height(Spacing.xl))
                    HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
                    Spacer(Modifier.height(Spacing.lg))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Phone control",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = "Your phone sends prompts and approves edits over the local network.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                        }
                        Spacer(Modifier.width(Spacing.md))
                        Switch(
                            checked = draft.phoneControlEnabled,
                            onCheckedChange = { enabled ->
                                draft = draft.copy(
                                    phoneControlEnabled = enabled,
                                    phoneControlCode = if (enabled && draft.phoneControlCode.length < 4) {
                                        newPairCode()
                                    } else {
                                        draft.phoneControlCode
                                    },
                                )
                            },
                            modifier = Modifier.scale(0.82f),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AccentInk,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = SurfaceHover,
                                uncheckedBorderColor = Outline,
                            ),
                        )
                    }

                    if (draft.phoneControlEnabled) {
                        Spacer(Modifier.height(Spacing.md))
                        Surface(
                            color = SurfaceRaised,
                            shape = RoundedCornerShape(Radius.sm),
                            border = BorderStroke(Stroke.hairline, Outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Label("pair code")
                                    Text(
                                        text = draft.phoneControlCode,
                                        style = CodeTypography.code.copy(color = Accent),
                                    )
                                }
                                PillButton(
                                    label = "new code",
                                    onClick = { draft = draft.copy(phoneControlCode = newPairCode()) },
                                )
                            }
                        }

                        Spacer(Modifier.height(Spacing.md))
                        CompactField(
                            label = "port",
                            value = draft.phoneControlPort.toString(),
                            hint = "8790",
                            mono = true,
                            onChange = { typed ->
                                val digits = typed.filter { it.isDigit() }.take(5)
                                val parsed = digits.toIntOrNull()
                                draft = if (parsed == null || parsed in 1024..65535) {
                                    draft.copy(phoneControlPort = parsed ?: draft.phoneControlPort)
                                } else {
                                    draft
                                }
                            },
                        )

                        val addresses = remember(draft.phoneControlEnabled) { localNetworkAddresses() }
                        if (addresses.isNotEmpty()) {
                            Spacer(Modifier.height(Spacing.md))
                            Label("phone connects to")
                            Spacer(Modifier.height(Spacing.xs))
                            addresses.forEach { address ->
                                Text(
                                    text = "$address:${draft.phoneControlPort}",
                                    style = CodeTypography.codeSmall.copy(color = TextSecondary),
                                )
                            }
                        }

                        Spacer(Modifier.height(Spacing.md))
                        Text(
                            text = when {
                                state.phoneControl.error != null -> state.phoneControl.error ?: ""
                                state.phoneControl.running && state.phoneControl.clients > 0 ->
                                    "${state.phoneControl.clients} phone connected on port ${state.phoneControl.port}."

                                state.phoneControl.running ->
                                    "Waiting for a phone on port ${state.phoneControl.port}."

                                else -> "Saved settings start the server. Save to apply changes."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = when {
                                state.phoneControl.error != null -> Danger
                                state.phoneControl.running -> Accent
                                else -> TextSubtle
                            },
                        )
                    }
                }
            }

            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)

            // Sticky compact footer
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = sheetHorizontal,
                        vertical = if (isTouchPlatform) Spacing.xs else Spacing.md,
                    ),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillButton(label = "cancel", onClick = onDismiss)
                Spacer(Modifier.width(Spacing.sm))
                PillButton(label = "save", onClick = { onSave(draft) }, primary = true)
            }
        }
    }
}

@Composable
private fun folderName(path: String): String =
    path.trimEnd('/', '\\')
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .ifBlank { path }

private fun PresetRow(
    items: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        items.forEach { (label, value) ->
            val active = selected.equals(value, ignoreCase = true)
            CompactTouchSurface(
                onClick = { onSelect(value) },
                shape = RoundedCornerShape(Radius.xs),
                color = if (active) AccentDim else SurfaceRaised,
                border = BorderStroke(Stroke.hairline, if (active) Accent.copy(alpha = 0.45f) else Outline),
                minTouchWidth = TouchTokens.buttonMinSize,
                minTouchHeight = TouchTokens.actionMinSize,
                contentPadding = PaddingValues(horizontal = Spacing.md, vertical = 4.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) Accent else TextMuted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted,
        modifier = modifier,
    )
}

@Composable
private fun CompactField(
    label: String,
    value: String,
    hint: String,
    onChange: (String) -> Unit,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    password: Boolean = false,
    mono: Boolean = false,
    multiline: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val hasAction = actionLabel != null && onAction != null
    val textStyle = if (mono) {
        CodeTypography.code.copy(color = TextPrimary)
    } else {
        MaterialTheme.typography.bodyMedium.copy(color = TextPrimary)
    }
    val hintStyle = if (mono) {
        CodeTypography.code.copy(color = TextSubtle)
    } else {
        MaterialTheme.typography.bodyMedium.copy(color = TextSubtle)
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = if (isTouchPlatform && hasAction) Spacing.xs else 0.dp),
            verticalAlignment = if (isTouchPlatform && hasAction) Alignment.Bottom else Alignment.CenterVertically,
        ) {
            Label(
                text = label,
                modifier = if (isTouchPlatform && hasAction) Modifier.padding(bottom = Spacing.xxs) else Modifier,
            )
            Spacer(Modifier.weight(1f))
            if (hasAction) {
                CompactTextAction(
                    label = actionLabel!!,
                    onClick = onAction!!,
                    color = Accent,
                    style = MaterialTheme.typography.labelSmall,
                    minTouchWidth = TouchTokens.buttonMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
                    contentAlignment = if (isTouchPlatform) Alignment.BottomEnd else Alignment.CenterEnd,
                )
            }
        }
        if (!(isTouchPlatform && hasAction)) {
            Spacer(Modifier.height(Spacing.xs))
        }
        Surface(
            color = SurfaceRaised,
            shape = RoundedCornerShape(Radius.sm),
            border = BorderStroke(
                Stroke.hairline,
                if (focused) Accent.copy(alpha = 0.55f) else Outline,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isTouchPlatform && !multiline) 42.dp else 0.dp)
                    .padding(horizontal = Spacing.md, vertical = if (multiline) Spacing.md else 8.dp),
                contentAlignment = if (multiline) Alignment.TopStart else Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = hint,
                        style = hintStyle,
                        maxLines = if (multiline) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onChange,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(Accent),
                    singleLine = !multiline,
                    minLines = if (multiline) 4 else 1,
                    maxLines = if (multiline) 8 else 1,
                    visualTransformation = if (password) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused },
                )
            }
        }
    }
}
