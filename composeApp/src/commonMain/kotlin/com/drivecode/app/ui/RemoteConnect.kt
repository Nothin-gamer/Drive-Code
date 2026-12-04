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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drivecode.app.platform.isTouchPlatform
import com.drivecode.app.remote.RemoteChat
import com.drivecode.app.remote.RemoteConnection
import com.drivecode.app.remote.RemoteSnapshot
import com.drivecode.app.remote.RemoteUiState
import com.drivecode.app.resources.*
import org.jetbrains.compose.resources.stringResource

/** Address + pair code entry for the link between the phone and the computer. */
@Composable
fun RemoteConnectPanel(
    remote: RemoteUiState,
    initialHost: String,
    initialCode: String,
    onConnect: (String, String) -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var address by remember(initialHost) { mutableStateOf(initialHost) }
    var code by remember(initialCode) { mutableStateOf(initialCode) }
    val connected = remote.connection == RemoteConnection.CONNECTED

    Surface(
        color = Surface,
        shape = RoundedCornerShape(Radius.lg),
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxHeight()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isTouchPlatform) Spacing.lg else Spacing.xl,
                        vertical = if (isTouchPlatform) Spacing.md else Spacing.lg,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.connect_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                    )
                    Text(
                        text = stringResource(Res.string.connect_subtitle),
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

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(
                        horizontal = if (isTouchPlatform) Spacing.lg else Spacing.xl,
                        vertical = Spacing.lg,
                    ),
            ) {
                Text(
                    text = stringResource(Res.string.connect_steps),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )

                Spacer(Modifier.height(Spacing.lg))
                RemoteField(
                    label = stringResource(Res.string.connect_address),
                    value = address,
                    hint = "192.168.1.20:8790",
                    onChange = { address = it },
                    keyboard = KeyboardType.Uri,
                )
                Spacer(Modifier.height(Spacing.md))
                RemoteField(
                    label = stringResource(Res.string.settings_pair_code),
                    value = code,
                    hint = "123456",
                    onChange = { code = it },
                    keyboard = KeyboardType.NumberPassword,
                )

                Spacer(Modifier.height(Spacing.lg))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    connected -> Accent
                                    remote.error != null -> Danger
                                    remote.connection == RemoteConnection.CONNECTING -> Accent.copy(alpha = 0.4f)
                                    else -> TextSubtle
                                }
                            )
                    )
                    Spacer(Modifier.width(Spacing.sm))
                    Text(
                        text = when {
                            connected -> stringResource(
                                Res.string.connect_connected,
                                remote.snapshot?.host ?: remote.host,
                            )

                            remote.connection == RemoteConnection.CONNECTING ->
                                stringResource(Res.string.connect_connecting, remote.host)

                            remote.error != null -> remote.error ?: ""
                            else -> stringResource(Res.string.connect_not_connected)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            connected -> Accent
                            remote.error != null -> Danger
                            else -> TextMuted
                        },
                    )
                }

                val snapshot = remote.snapshot
                if (connected && snapshot != null) {
                    Spacer(Modifier.height(Spacing.md))
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(Radius.sm),
                        border = BorderStroke(Stroke.hairline, Outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm)) {
                            Text(
                                text = snapshot.workspace.ifBlank {
                                    stringResource(Res.string.connect_no_folder)
                                },
                                style = CodeTypography.codeSmall,
                                color = if (snapshot.workspace.isBlank()) TextSubtle else TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(Spacing.xxs))
                            Text(
                                text = "${snapshot.provider} / " + snapshot.model.ifBlank {
                                    stringResource(Res.string.app_no_model)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isTouchPlatform) Spacing.lg else Spacing.xl,
                        vertical = if (isTouchPlatform) Spacing.xs else Spacing.md,
                    ),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (connected || remote.connection == RemoteConnection.CONNECTING) {
                    PillButton(label = stringResource(Res.string.connect_disconnect), onClick = onDisconnect)
                } else {
                    PillButton(
                        label = if (remote.connection == RemoteConnection.FAILED) {
                            stringResource(Res.string.chat_retry)
                        } else {
                            stringResource(Res.string.connect_connect)
                        },
                        onClick = { onConnect(address, code) },
                        primary = true,
                        enabled = address.isNotBlank() && code.isNotBlank(),
                    )
                }
            }
        }
    }
}

@Composable
fun RemoteChatsPanel(
    snapshot: RemoteSnapshot,
    onSelect: (String) -> Unit,
    onNewChat: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Surface,
        border = BorderStroke(Stroke.hairline, Outline),
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxHeight()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            Res.string.connect_chats_on,
                            snapshot.host.ifBlank { stringResource(Res.string.connect_the_computer) },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = snapshot.workspace.ifBlank {
                            stringResource(Res.string.connect_no_folder_short)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                )
            }

            HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)

            Box(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm)) {
                PillButton(
                    label = stringResource(Res.string.app_new_chat),
                    onClick = {
                        onNewChat()
                        onDismiss()
                    },
                    primary = true,
                    fillWidth = true,
                )
            }

            if (snapshot.chats.isEmpty()) {
                Text(
                    text = stringResource(Res.string.connect_no_chats),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                )
                Spacer(Modifier.weight(1f))
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
                ) {
                    items(snapshot.chats, key = { it.id }) { chat ->
                        RemoteChatRow(
                            chat = chat,
                            active = chat.id == snapshot.chatId,
                            onClick = {
                                onSelect(chat.id)
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteChatRow(chat: RemoteChat, active: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) SurfaceHover else Color.Transparent,
        shape = RoundedCornerShape(Radius.sm),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 0.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (active) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(Accent)
                )
                Spacer(Modifier.width(Spacing.sm))
            }
            Text(
                text = chat.title.ifBlank { stringResource(Res.string.app_new_chat_title) },
                style = MaterialTheme.typography.bodyMedium,
                color = if (active) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RemoteField(
    label: String,
    value: String,
    hint: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardType,
) {
    var focused by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(Spacing.xs))
        Surface(
            color = SurfaceRaised,
            shape = RoundedCornerShape(Radius.sm),
            border = BorderStroke(Stroke.hairline, if (focused) Accent.copy(alpha = 0.55f) else Outline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isTouchPlatform) 46.dp else 0.dp)
                    .padding(horizontal = Spacing.md, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(text = hint, style = CodeTypography.code.copy(color = TextSubtle))
                }
                BasicTextField(
                    value = value,
                    onValueChange = onChange,
                    textStyle = CodeTypography.code.copy(color = TextPrimary),
                    cursorBrush = SolidColor(Accent),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = keyboard,
                        autoCorrectEnabled = false,
                        capitalization = KeyboardCapitalization.None,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused },
                )
            }
        }
    }
}
