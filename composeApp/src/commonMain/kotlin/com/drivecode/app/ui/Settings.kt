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
import androidx.compose.runtime.LaunchedEffect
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
import com.drivecode.app.APP_VERSION
import com.drivecode.app.chat.ChatUiState
import com.drivecode.app.chat.ContextWindow
import com.drivecode.app.chat.formatTokens
import com.drivecode.app.model.AppSettings
import com.drivecode.app.model.DEFAULT_SYSTEM_PROMPT
import com.drivecode.app.model.ProviderKind
import com.drivecode.app.platform.isTouchPlatform
import com.drivecode.app.platform.localNetworkAddresses
import com.drivecode.app.platform.openUrl
import com.drivecode.app.platform.supportsAgentTools
import com.drivecode.app.provider.ConnectionTest
import com.drivecode.app.remote.newPairCode
import com.drivecode.app.resources.*
import com.drivecode.app.update.UpdateCheck
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.launch

@Composable
fun SettingsPanel(
    state: ChatUiState,
    onDismiss: () -> Unit,
    onSave: (AppSettings) -> Unit,
    onPickFolder: suspend (String) -> String?,
    onTestConnection: suspend (AppSettings) -> ConnectionTest,
    onCheckUpdates: suspend (String) -> UpdateCheck,
    modifier: Modifier = Modifier,
) {
    var draft by remember(state.settings) { mutableStateOf(state.settings) }
    var showKey by remember { mutableStateOf(false) }
    var showUpdateToken by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ConnectionTest?>(null) }
    var checkingUpdates by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateCheck?>(null) }
    val scope = rememberCoroutineScope()
    val credential = draft.credential()

    LaunchedEffect(draft.provider, credential.apiKey, credential.baseUrl, credential.model) {
        testResult = null
    }

    LaunchedEffect(draft.githubToken) {
        updateResult = null
    }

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
                        text = stringResource(Res.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                    )
                    Text(
                        text = stringResource(Res.string.settings_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
                CompactTextAction(
                    label = stringResource(Res.string.settings_close),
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
                Label(stringResource(Res.string.settings_provider))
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
                    label = stringResource(Res.string.settings_api_key),
                    actionLabel = if (showKey) {
                        stringResource(Res.string.settings_hide)
                    } else {
                        stringResource(Res.string.settings_show)
                    },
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
                    label = stringResource(Res.string.settings_base_url),
                    actionLabel = if (hasBaseUrlReset) stringResource(Res.string.settings_default) else null,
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
                    label = stringResource(Res.string.settings_model),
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

                Spacer(Modifier.height(if (isTouchPlatform) Spacing.xs else Spacing.sm))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    PillButton(
                        label = if (testing) {
                            stringResource(Res.string.settings_testing)
                        } else {
                            stringResource(Res.string.settings_test_connection)
                        },
                        enabled = !testing,
                        onClick = {
                            testing = true
                            scope.launch {
                                testResult = onTestConnection(draft)
                                testing = false
                            }
                        },
                    )
                    val outcome = testResult
                    if (outcome != null) {
                        Spacer(Modifier.width(Spacing.md))
                        Text(
                            text = connectionMessage(outcome, credential.model),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (outcome is ConnectionTest.Ok) Accent else Danger,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                val autoLimit = ContextWindow.AUTO_LIMIT
                Spacer(Modifier.height(if (isTouchPlatform) Spacing.xs else Spacing.md))
                CompactField(
                    label = stringResource(Res.string.settings_context_window),
                    value = if (draft.contextLimit > 0) draft.contextLimit.toString() else "",
                    hint = stringResource(Res.string.settings_auto, formatTokens(autoLimit)),
                    mono = true,
                    onChange = { typed ->
                        val digits = typed.filter { it.isDigit() }.take(9)
                        draft = draft.copy(contextLimit = digits.toIntOrNull() ?: 0)
                    },
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = stringResource(Res.string.settings_context_help, formatTokens(autoLimit)),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSubtle,
                )

                val hasPromptReset = draft.systemPrompt != DEFAULT_SYSTEM_PROMPT
                Spacer(Modifier.height(if (isTouchPlatform) Spacing.xs else Spacing.md))
                CompactField(
                    label = stringResource(Res.string.settings_system_prompt),
                    actionLabel = if (hasPromptReset) stringResource(Res.string.settings_reset) else null,
                    onAction = { draft = draft.copy(systemPrompt = DEFAULT_SYSTEM_PROMPT) },
                    value = draft.systemPrompt,
                    hint = stringResource(Res.string.settings_system_hint),
                    multiline = true,
                    onChange = { draft = draft.copy(systemPrompt = it) },
                )

                Spacer(Modifier.height(Spacing.md))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(Res.string.settings_project_instructions),
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = stringResource(Res.string.settings_project_instructions_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                        state.projectInstructions?.let { found ->
                            Spacer(Modifier.height(Spacing.xxs))
                            Text(
                                text = stringResource(
                                    Res.string.settings_project_instructions_found,
                                    found.fileName,
                                    found.lines,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSubtle,
                            )
                        }
                    }
                    Spacer(Modifier.width(Spacing.md))
                    Switch(
                        checked = draft.useProjectInstructions,
                        enabled = supportsAgentTools,
                        onCheckedChange = { draft = draft.copy(useProjectInstructions = it) },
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

                Spacer(Modifier.height(Spacing.xl))
                HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
                Spacer(Modifier.height(Spacing.lg))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(Res.string.settings_agent_tools),
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = if (supportsAgentTools) {
                                stringResource(Res.string.settings_agent_desc)
                            } else {
                                stringResource(Res.string.settings_agent_desc_phone)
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
                                text = draft.workspacePath.ifBlank {
                                    stringResource(Res.string.settings_no_folder)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (draft.workspacePath.isBlank()) TextSubtle else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(Spacing.sm))
                            if (draft.workspacePath.isNotBlank()) {
                                PillButton(
                                    label = stringResource(Res.string.settings_clear),
                                    onClick = { draft = draft.copy(workspacePath = "") },
                                )
                                Spacer(Modifier.width(Spacing.xs))
                            }
                            PillButton(
                                label = stringResource(Res.string.settings_choose_folder),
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
                            text = stringResource(Res.string.settings_recent_folders),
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
                                text = stringResource(Res.string.settings_mcp),
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = stringResource(Res.string.settings_mcp_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                        }
                        Spacer(Modifier.width(Spacing.md))
                        Switch(
                            checked = draft.mcpEnabled,
                            onCheckedChange = { draft = draft.copy(mcpEnabled = it) },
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

                    Spacer(Modifier.height(Spacing.md))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(Res.string.settings_max_steps),
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = stringResource(Res.string.settings_max_steps_help),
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
                        text = stringResource(Res.string.settings_tools_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSubtle,
                        modifier = Modifier.padding(top = Spacing.sm),
                    )

                    if (draft.allowedCommands.isNotEmpty()) {
                        Spacer(Modifier.height(Spacing.md))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(Res.string.settings_allowed_commands),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = stringResource(
                                        Res.string.settings_allowed_commands_count,
                                        draft.allowedCommands.size,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted,
                                )
                            }
                            Spacer(Modifier.width(Spacing.md))
                            PillButton(
                                label = stringResource(Res.string.settings_clear),
                                onClick = { draft = draft.copy(allowedCommands = emptyList()) },
                            )
                        }
                    }

                    Spacer(Modifier.height(Spacing.xl))
                    HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
                    Spacer(Modifier.height(Spacing.lg))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(Res.string.settings_phone_control),
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = stringResource(Res.string.settings_phone_control_help),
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
                                    Label(stringResource(Res.string.settings_pair_code))
                                    Text(
                                        text = draft.phoneControlCode,
                                        style = CodeTypography.code.copy(color = Accent),
                                    )
                                }
                                PillButton(
                                    label = stringResource(Res.string.settings_new_code),
                                    onClick = { draft = draft.copy(phoneControlCode = newPairCode()) },
                                )
                            }
                        }

                        Spacer(Modifier.height(Spacing.md))
                        CompactField(
                            label = stringResource(Res.string.settings_port),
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
                            Label(stringResource(Res.string.settings_phone_addresses))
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
                                state.phoneControl.running && state.phoneControl.clients > 0 -> stringResource(
                                    Res.string.settings_phone_clients,
                                    state.phoneControl.clients,
                                    state.phoneControl.port,
                                )

                                state.phoneControl.running -> stringResource(
                                    Res.string.settings_phone_waiting,
                                    state.phoneControl.port,
                                )

                                else -> stringResource(Res.string.settings_phone_saved)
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

                Spacer(Modifier.height(Spacing.xl))
                HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
                Spacer(Modifier.height(Spacing.lg))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(Res.string.settings_updates),
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = stringResource(Res.string.settings_updates_version, APP_VERSION),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                    Spacer(Modifier.width(Spacing.md))
                    PillButton(
                        label = if (checkingUpdates) {
                            stringResource(Res.string.settings_updates_checking)
                        } else {
                            stringResource(Res.string.settings_updates_check)
                        },
                        enabled = !checkingUpdates,
                        onClick = {
                            checkingUpdates = true
                            scope.launch {
                                updateResult = onCheckUpdates(draft.githubToken)
                                checkingUpdates = false
                            }
                        },
                    )
                }

                val update = updateResult
                if (update != null) {
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = updateMessage(update),
                        style = MaterialTheme.typography.bodySmall,
                        color = when (update) {
                            is UpdateCheck.Failed -> Danger
                            is UpdateCheck.Available -> Accent
                            is UpdateCheck.UpToDate -> TextMuted
                        },
                    )
                    if (update is UpdateCheck.Available) {
                        Spacer(Modifier.height(Spacing.xs))
                        PillButton(
                            label = stringResource(Res.string.settings_updates_open),
                            onClick = { openUrl(update.url) },
                        )
                    }
                }

                Spacer(Modifier.height(Spacing.md))
                CompactField(
                    label = stringResource(Res.string.settings_updates_token),
                    actionLabel = if (showUpdateToken) {
                        stringResource(Res.string.settings_hide)
                    } else {
                        stringResource(Res.string.settings_show)
                    },
                    onAction = { showUpdateToken = !showUpdateToken },
                    value = draft.githubToken,
                    hint = stringResource(Res.string.settings_updates_token_hint),
                    password = !showUpdateToken,
                    mono = true,
                    onChange = { draft = draft.copy(githubToken = it.trim()) },
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = stringResource(Res.string.settings_updates_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSubtle,
                )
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
                PillButton(label = stringResource(Res.string.settings_cancel), onClick = onDismiss)
                Spacer(Modifier.width(Spacing.sm))
                PillButton(
                    label = stringResource(Res.string.settings_save),
                    onClick = { onSave(draft) },
                    primary = true,
                )
            }
        }
    }
}

@Composable
private fun connectionMessage(result: ConnectionTest, model: String): String = when (result) {
    is ConnectionTest.Failed -> result.message
    is ConnectionTest.Ok -> {
        val count = result.models.size
        when {
            count == 0 -> stringResource(Res.string.settings_test_no_models)
            model.isBlank() -> stringResource(Res.string.settings_test_ok, count)
            result.models.none { it.equals(model, ignoreCase = true) } ->
                stringResource(Res.string.settings_test_missing_model, count, model)

            else -> stringResource(Res.string.settings_test_ok_model, count)
        }
    }
}

@Composable
private fun updateMessage(result: UpdateCheck): String = when (result) {
    is UpdateCheck.UpToDate -> stringResource(Res.string.settings_updates_latest, result.version)
    is UpdateCheck.Available -> stringResource(Res.string.settings_updates_available, result.version, APP_VERSION)
    is UpdateCheck.Failed -> result.message
}

private fun folderName(path: String): String =
    path.trimEnd('/', '\\')
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .ifBlank { path }

@Composable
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
