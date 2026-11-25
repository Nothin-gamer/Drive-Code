package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecode.app.chat.ChatController
import com.drivecode.app.chat.ChatUiState
import com.drivecode.app.model.Conversation
import com.drivecode.app.platform.openDirectoryPicker
import com.drivecode.app.platform.platformLabel
import com.drivecode.app.platform.supportsAgentTools
import kotlinx.coroutines.launch

@Composable
fun DriveCodeApp(controller: ChatController = remember { ChatController() }) {
    val state by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    var showSettings by remember { mutableStateOf(false) }
    var showChats by remember { mutableStateOf(false) }

    fun pickFolder() {
        scope.launch {
            openDirectoryPicker(state.settings.workspacePath)?.let { controller.setWorkspace(it) }
        }
    }

    DriveCodeTheme {
        Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Bg)
                .systemBarsPadding()
        ) {
            val wide = maxWidth >= 900.dp

            Row(Modifier.fillMaxSize()) {
                if (wide) {
                    ChatListPanel(
                        state = state,
                        controller = controller,
                        modifier = Modifier.width(266.dp).fillMaxHeight(),
                    )
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Outline))
                }

                Column(Modifier.weight(1f).fillMaxHeight()) {
                    TopBar(
                        state = state,
                        compact = !wide,
                        onOpenChats = { showChats = true },
                        onNewChat = controller::newChat,
                        onOpenSettings = { showSettings = true },
                        onPickFolder = ::pickFolder,
                    )
                    ChatPane(
                        state = state,
                        controller = controller,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }

            if (!wide && showChats) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .clickable { showChats = false }
                )
                Surface(
                    color = Surface,
                    modifier = Modifier.widthIn(max = 300.dp).fillMaxHeight().imePadding(),
                ) {
                    ChatListPanel(
                        state = state,
                        controller = controller,
                        modifier = Modifier.fillMaxHeight(),
                        onNavigate = { showChats = false },
                    )
                }
            }
        }

        if (showSettings) {
            Box(Modifier.fillMaxSize().imePadding()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.68f))
                        .clickable { showSettings = false }
                )
                SettingsPanel(
                    state = state,
                    onDismiss = { showSettings = false },
                    onSave = { updated ->
                        controller.updateSettings(updated)
                        showSettings = false
                    },
                    onPickFolder = ::pickFolder,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(0.94f)
                        .widthIn(max = 660.dp)
                        .fillMaxHeight(0.92f),
                )
            }
        }
        }
    }
}

@Composable
fun LogoMark(size: Int = 26) {
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size / 4).dp))
            .background(Accent),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "D",
            color = AccentInk,
            fontWeight = FontWeight.Bold,
            fontSize = (size * 0.55).sp,
        )
    }
}

@Composable
fun PillButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(9.dp),
        color = when {
            primary && enabled -> Accent
            primary -> Accent.copy(alpha = 0.4f)
            else -> SurfaceRaised
        },
        border = if (primary) null else BorderStroke(1.dp, Outline),
    ) {
        Text(
            text = label,
            color = when {
                primary && enabled -> AccentInk
                primary -> AccentInk.copy(alpha = 0.6f)
                enabled -> TextPrimary
                else -> TextMuted.copy(alpha = 0.6f)
            },
            fontSize = 12.5.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun TopBar(
    state: ChatUiState,
    compact: Boolean,
    onOpenChats: () -> Unit,
    onNewChat: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickFolder: () -> Unit,
) {
    val credential = state.settings.credential()
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (compact) {
                Text(
                    text = "chats",
                    color = TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenChats)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(12.dp))
            }

            Column(Modifier.widthIn(max = 260.dp)) {
                Text(
                    text = state.settings.provider.label,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = credential.model.ifBlank { "no model set" },
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.weight(1f))

            if (supportsAgentTools) {
                val folderName = remember(state.settings.workspacePath) {
                    state.settings.workspacePath
                        .takeIf { it.isNotBlank() }
                        ?.trimEnd('/', '\\')
                        ?.substringAfterLast('/')
                        ?.substringAfterLast('\\')
                }
                Text(
                    text = if (folderName.isNullOrBlank()) "no folder" else folderName,
                    color = if (state.toolsAvailable) TextPrimary else TextMuted,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 150.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onPickFolder)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(8.dp))
            }

            Text(
                text = "＋ new chat",
                color = Accent,
                fontSize = 12.5.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onNewChat)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            )
            Text(
                text = "settings",
                color = TextMuted,
                fontSize = 12.5.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            )
        }
        HorizontalDivider(color = Outline)
    }
}

@Composable
fun ChatListPanel(
    state: ChatUiState,
    controller: ChatController,
    modifier: Modifier = Modifier,
    onNavigate: () -> Unit = {},
) {
    Column(modifier.background(Surface)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LogoMark(26)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = "Drive Code",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "coding agent",
                    color = TextMuted,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        Box(Modifier.padding(horizontal = 12.dp)) {
            PillButton(
                label = "＋  New chat",
                onClick = {
                    controller.newChat()
                    onNavigate()
                },
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(18.dp))
        Text(
            text = "CHATS",
            color = TextMuted,
            fontSize = 10.5.sp,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
        )

        if (state.conversations.isEmpty()) {
            Text(
                text = "No chats yet.",
                color = TextMuted,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
            Spacer(Modifier.weight(1f))
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 10.dp,
                    vertical = 4.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(state.conversations, key = { it.id }) { conversation ->
                    ConversationRow(
                        conversation = conversation,
                        selected = conversation.id == state.activeId,
                        onClick = {
                            controller.selectConversation(conversation.id)
                            onNavigate()
                        },
                        onDelete = { controller.deleteConversation(conversation.id) },
                    )
                }
            }
        }

        HorizontalDivider(color = Outline)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = platformLabel.lowercase() + " · " + if (state.toolsAvailable) "agent tools on" else "chat only",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                text = "keys and chats stay on this device",
                color = TextMuted.copy(alpha = 0.7f),
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: Conversation,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        color = if (selected) SurfaceHover else Color.Transparent,
        shape = RoundedCornerShape(9.dp),
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Row(
            Modifier.padding(start = 11.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = conversation.title.ifBlank { "New chat" },
                    color = if (selected) TextPrimary else TextPrimary.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${conversation.messages.count { it.role != com.drivecode.app.model.Role.TOOL }} messages",
                    color = TextMuted,
                    fontSize = 10.5.sp,
                )
            }
            Text(
                text = "×",
                color = TextMuted,
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onDelete)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}
