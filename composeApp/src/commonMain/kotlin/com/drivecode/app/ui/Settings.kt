package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.drivecode.app.model.ProviderKind
import com.drivecode.app.platform.supportsAgentTools

@Composable
fun SettingsPanel(
    state: ChatUiState,
    onDismiss: () -> Unit,
    onSave: (AppSettings) -> Unit,
    onPickFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by remember { mutableStateOf(state.settings) }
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
                        text = "Keys, chats and chats' tool output stay on this device.",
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
                        .clickable(onClick = onDismiss)
                        .padding(6.dp),
                )
            }

            Spacer(Modifier.height(20.dp))
            Label("provider")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                value = credential.apiKey,
                hint = draft.provider.keyHint,
                password = true,
                mono = true,
                onChange = { draft = draft.withCredential(credential.copy(apiKey = it.trim())) },
            )
            Spacer(Modifier.height(12.dp))
            Field(
                label = "base url",
                value = credential.baseUrl,
                hint = "https://...",
                mono = true,
                onChange = { draft = draft.withCredential(credential.copy(baseUrl = it.trim())) },
            )
            Spacer(Modifier.height(12.dp))
            Field(
                label = "model",
                value = credential.model,
                hint = draft.provider.modelHint,
                mono = true,
                onChange = { draft = draft.withCredential(credential.copy(model = it.trim())) },
            )

            Spacer(Modifier.height(12.dp))
            Field(
                label = "system prompt",
                value = draft.systemPrompt,
                hint = "How the agent should behave",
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
                            "Let the model list, read, and edit files and run commands in a project folder."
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
                    PillButton(label = "choose folder", onClick = onPickFolder)
                }
                Text(
                    text = "Writes and commands always ask for approval. Reads stay inside the folder.",
                    color = TextMuted.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 6.dp),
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
    password: Boolean = false,
    mono: Boolean = false,
    multiline: Boolean = false,
) {
    Column(Modifier.fillMaxWidth()) {
        Label(label)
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
