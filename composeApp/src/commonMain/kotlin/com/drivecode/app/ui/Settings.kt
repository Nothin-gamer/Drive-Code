package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecode.app.chat.ChatUiState
import com.drivecode.app.model.AppSettings
import com.drivecode.app.model.DEFAULT_SYSTEM_PROMPT
import com.drivecode.app.model.ProviderKind
import com.drivecode.app.platform.supportsAgentTools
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

    Surface(
        color = Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Outline),
        modifier = modifier,
    ) {
        Column(
            Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Settings",
                        color = TextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Keys, chats and tool output stay on this device.",
                        color = TextMuted,
                        fontSize = 11.5.sp,
                    )
                }
                Text(
                    text = "close",
                    color = TextMuted,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onDismiss)
                        .padding(6.dp),
                )
            }

            Spacer(Modifier.height(20.dp))
            Label("provider")
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProviderKind.entries.forEach { kind ->
                    PillButton(
                        label = kind.label,
                        onClick = { draft = draft.copy(provider = kind) },
                        primary = draft.provider == kind,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Field(
                label = "api key",
                actionLabel = if (showKey) "hide" else "show",
                onAction = { showKey = !showKey },
                value = credential.apiKey,
                hint = draft.provider.keyHint,
                password = !showKey,
                mono = true,
                onChange = { draft = draft.withCredential(credential.copy(apiKey = it.trim())) },
            )

            Spacer(Modifier.height(12.dp))
            Field(
                label = "base url",
                actionLabel = if (credential.baseUrl != draft.provider.defaultBaseUrl) "default" else null,
                onAction = {
                    draft = draft.withCredential(credential.copy(baseUrl = draft.provider.defaultBaseUrl))
                },
                value = credential.baseUrl,
                hint = draft.provider.defaultBaseUrl,
                mono = true,
                onChange = { draft = draft.withCredential(credential.copy(baseUrl = it.trim())) },
            )
            if (draft.provider == ProviderKind.OPENAI) {
                Spacer(Modifier.height(6.dp))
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

            Spacer(Modifier.height(12.dp))
            Field(
                label = "model",
                value = credential.model,
                hint = draft.provider.modelHint,
                mono = true,
                onChange = { draft = draft.withCredential(credential.copy(model = it.trim())) },
            )
            Spacer(Modifier.height(6.dp))
            PresetRow(
                items = draft.provider.modelPresets.map { it to it },
                selected = credential.model,
                onSelect = { model -> draft = draft.withCredential(credential.copy(model = model)) },
            )

            Spacer(Modifier.height(14.dp))
            Field(
                label = "system prompt",
                actionLabel = if (draft.systemPrompt != DEFAULT_SYSTEM_PROMPT) "reset" else null,
                onAction = { draft = draft.copy(systemPrompt = DEFAULT_SYSTEM_PROMPT) },
                value = draft.systemPrompt,
                hint = "How the assistant should behave",
                multiline = true,
                onChange = { draft = draft.copy(systemPrompt = it) },
            )

            Spacer(Modifier.height(22.dp))
            HorizontalDivider(color = Outline)
            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "agent tools",
                        color = TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (supportsAgentTools) {
                            "Let the model list, search, read, edit files and run commands in a project folder."
                        } else {
                            "File and shell tools run in the desktop build. Android stays chat-only."
                        },
                        color = TextMuted,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = draft.agentEnabled && supportsAgentTools,
                    enabled = supportsAgentTools,
                    onCheckedChange = { draft = draft.copy(agentEnabled = it) },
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
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = draft.workspacePath.ifBlank { "No folder selected" },
                        color = if (draft.workspacePath.isBlank()) TextMuted else TextPrimary,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    if (draft.workspacePath.isNotBlank()) {
                        PillButton(
                            label = "clear",
                            onClick = { draft = draft.copy(workspacePath = "") },
                        )
                        Spacer(Modifier.width(6.dp))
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

                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "max tool steps per turn",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Stops long tool loops automatically (1–30).",
                            color = TextMuted,
                            fontSize = 11.sp,
                        )
                    }
                    PillButton(
                        label = "−",
                        enabled = draft.maxSteps > 1,
                        onClick = { draft = draft.copy(maxSteps = (draft.maxSteps - 1).coerceIn(1, 30)) },
                    )
                    Text(
                        text = draft.maxSteps.toString(),
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    PillButton(
                        label = "+",
                        enabled = draft.maxSteps < 30,
                        onClick = { draft = draft.copy(maxSteps = (draft.maxSteps + 1).coerceIn(1, 30)) },
                    )
                }

                Text(
                    text = "Edits, writes and commands always ask for approval. Reads and searches stay inside the folder.",
                    color = TextMuted.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }

            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillButton(label = "cancel", onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                PillButton(label = "save", onClick = { onSave(draft) }, primary = true)
            }
        }
    }
}

@Composable
private fun PresetRow(
    items: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { (label, value) ->
            val active = selected.equals(value, ignoreCase = true)
            Surface(
                onClick = { onSelect(value) },
                shape = RoundedCornerShape(7.dp),
                color = if (active) AccentDim else SurfaceRaised,
                border = BorderStroke(1.dp, if (active) Accent.copy(alpha = 0.45f) else Outline),
            ) {
                Text(
                    text = label,
                    color = if (active) Accent else TextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text = text.uppercase(),
        color = TextMuted,
        fontSize = 10.5.sp,
        fontFamily = FontFamily.Monospace,
        letterSpacing = 1.sp,
    )
}

@Composable
private fun Field(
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
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label(label)
            Spacer(Modifier.weight(1f))
            if (actionLabel != null && onAction != null) {
                Text(
                    text = actionLabel,
                    color = Accent,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .clickable(onClick = onAction)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(
                color = TextPrimary,
                fontSize = 13.sp,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            ),
            placeholder = {
                Text(
                    text = hint,
                    color = TextMuted.copy(alpha = 0.6f),
                    fontSize = 12.sp,
                    fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                )
            },
            singleLine = !multiline,
            minLines = if (multiline) 5 else 1,
            maxLines = if (multiline) 10 else 1,
            visualTransformation = if (password) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            shape = RoundedCornerShape(9.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent.copy(alpha = 0.55f),
                unfocusedBorderColor = Outline,
                focusedContainerColor = SurfaceRaised,
                unfocusedContainerColor = SurfaceRaised,
                cursorColor = Accent,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
            ),
        )
    }
}
