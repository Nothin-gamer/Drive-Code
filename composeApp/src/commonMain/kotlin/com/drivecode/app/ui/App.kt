package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecode.app.chat.ChatController
import com.drivecode.app.chat.ChatUiState
import com.drivecode.app.chat.ContextInfo
import com.drivecode.app.chat.formatTokens
import com.drivecode.app.model.Conversation
import com.drivecode.app.model.Role
import com.drivecode.app.platform.isTouchPlatform
import com.drivecode.app.platform.openDirectoryPicker
import com.drivecode.app.platform.platformLabel
import com.drivecode.app.platform.supportsAgentTools
import com.drivecode.app.resources.*
import com.drivecode.app.remote.RemoteClient
import com.drivecode.app.remote.RemoteUiState
import com.drivecode.app.remote.toContextInfo
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.launch

@Composable
fun DriveCodeApp(controller: ChatController = remember { ChatController() }) {
    val state by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    var showSettings by remember { mutableStateOf(false) }
    var showChats by remember { mutableStateOf(false) }
    var showConnect by remember { mutableStateOf(false) }
    var showRemoteChats by remember { mutableStateOf(false) }
    var showContext by remember { mutableStateOf(false) }
    val remote = remember { RemoteClient() }
    val remoteState by remote.state.collectAsState()
    val activeSnapshot = remoteState.takeIf { it.connected }?.snapshot
    val contextInfo = activeSnapshot?.toContextInfo() ?: state.context

    LaunchedEffect(Unit) {
        val saved = state.settings
        if (!supportsAgentTools && saved.remoteHost.isNotBlank() && saved.remoteCode.isNotBlank()) {
            remote.connect(saved.remoteHost, saved.remoteCode)
        }
    }

    fun pickFolder() {
        scope.launch {
            openDirectoryPicker(state.settings.workspacePath)?.let { controller.setWorkspace(it) }
        }
    }

    DriveCodeTheme {
        Box(
            Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val mod = event.isCtrlPressed || event.isMetaPressed
                    when {
                        event.key == Key.Escape && showSettings -> {
                            showSettings = false
                            true
                        }

                        event.key == Key.Escape && showChats -> {
                            showChats = false
                            true
                        }

                        event.key == Key.Escape && showConnect -> {
                            showConnect = false
                            true
                        }

                        event.key == Key.Escape && showRemoteChats -> {
                            showRemoteChats = false
                            true
                        }

                        event.key == Key.Escape && showContext -> {
                            showContext = false
                            true
                        }

                        mod && event.key == Key.N -> {
                            controller.newChat()
                            true
                        }

                        mod && event.key == Key.Comma -> {
                            showSettings = !showSettings
                            true
                        }

                        else -> false
                    }
                }
        ) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .systemBarsPadding()
            ) {
                val wide = maxWidth >= 860.dp

                Row(Modifier.fillMaxSize()) {
                    if (wide) {
                        GlyphRail(
                            onNewChat = controller::newChat,
                            onPickFolder = ::pickFolder,
                            onOpenSettings = { showSettings = true },
                        )
                        ChatListPanel(
                            state = state,
                            controller = controller,
                            modifier = Modifier.width(LayoutTokens.sidebarWidth).fillMaxHeight(),
                            onPickFolder = ::pickFolder,
                        )
                        Box(Modifier.width(Stroke.hairline).fillMaxHeight().background(OutlineSubtle))
                    }

                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        TopBar(
                            state = state,
                            remote = remoteState,
                            context = contextInfo,
                            compact = !wide,
                            onOpenChats = { showChats = true },
                            onNewChat = controller::newChat,
                            onOpenSettings = { showSettings = true },
                            onPickFolder = ::pickFolder,
                            onOpenConnect = { showConnect = true },
                            onOpenRemoteChats = { showRemoteChats = true },
                            onOpenContext = { showContext = true },
                        )
                        val snapshot = remoteState.snapshot
                        if (snapshot == null) ChatTabs(state = state, controller = controller)
                        if (remoteState.connected && snapshot != null) {
                            RemotePane(
                                snapshot = snapshot,
                                onSend = remote::send,
                                onEdit = remote::editAndResend,
                                onStop = remote::stop,
                                onRegenerate = remote::regenerate,
                                onApprove = { approved, approveTurn, remember ->
                                    remote.resolveApproval(approved, approveTurn, remember)
                                },
                                onAnswer = remote::answer,
                                onTogglePlan = remote::togglePlan,
                                onDismissError = remote::dismissError,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        } else {
                            ChatPane(
                                state = state,
                                controller = controller,
                                onOpenSettings = { showSettings = true },
                                onPickFolder = ::pickFolder,
                                onConnectRemote = if (supportsAgentTools) null else ({ showConnect = true }),
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        }
                    }
                }

                if (!wide && showChats) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.56f))
                            .clickable { showChats = false }
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.widthIn(max = 272.dp).fillMaxHeight().imePadding(),
                    ) {
                        ChatListPanel(
                            state = state,
                            controller = controller,
                            modifier = Modifier.fillMaxHeight(),
                            onNavigate = { showChats = false },
                            onPickFolder = ::pickFolder,
                        )
                    }
                }

                val remoteSnapshot = remoteState.snapshot
                if (showRemoteChats && remoteSnapshot != null) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.56f))
                            .clickable { showRemoteChats = false }
                    )
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        RemoteChatsPanel(
                            snapshot = remoteSnapshot,
                            onSelect = remote::select,
                            onNewChat = remote::newChat,
                            onDismiss = { showRemoteChats = false },
                            modifier = Modifier
                                .widthIn(min = 240.dp, max = 300.dp)
                                .fillMaxHeight()
                                .imePadding(),
                        )
                    }
                }
            }

            if (showSettings) {
                Box(Modifier.fillMaxSize().imePadding()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.64f))
                            .clickable { showSettings = false }
                    )
                    SettingsPanel(
                        state = state,
                        onDismiss = { showSettings = false },
                        onSave = { updated ->
                            controller.updateSettings(updated)
                            showSettings = false
                        },
                        onPickFolder = { initial -> openDirectoryPicker(initial) },
                        onTestConnection = { draft -> controller.testConnection(draft) },
                        onCheckUpdates = { token -> controller.checkForUpdates(token) },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(0.94f)
                            .widthIn(max = LayoutTokens.settingsMaxWidth)
                            .fillMaxHeight(0.90f),
                    )
                }
            }

            if (showConnect) {
                Box(Modifier.fillMaxSize().imePadding()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.64f))
                            .clickable { showConnect = false }
                    )
                    RemoteConnectPanel(
                        remote = remoteState,
                        initialHost = state.settings.remoteHost,
                        initialCode = state.settings.remoteCode,
                        onConnect = { address, code ->
                            remote.connect(address, code)
                            controller.updateSettings(
                                state.settings.copy(
                                    remoteHost = address.trim(),
                                    remoteCode = code.trim(),
                                )
                            )
                        },
                        onDisconnect = { remote.disconnect() },
                        onDismiss = { showConnect = false },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(0.94f)
                            .widthIn(max = 460.dp)
                            .fillMaxHeight(0.86f),
                    )
                }
            }

            if (showContext) {
                Box(Modifier.fillMaxSize().imePadding()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.64f))
                            .clickable { showContext = false }
                    )
                    ContextPanel(
                        info = contextInfo,
                        instructions = state.projectInstructions,
                        profile = state.projectProfile,
                        skills = state.projectSkills,
                        mcpServers = state.mcpServers,
                        mcpProblems = state.mcpProblems,
                        canCompact = if (activeSnapshot != null) {
                            activeSnapshot.chatId.isNotBlank() && !activeSnapshot.streaming
                        } else {
                            state.activeId.isNotBlank() && !state.isStreaming
                        },
                        onCompact = {
                            if (activeSnapshot != null) remote.compact() else controller.compactThread()
                        },
                        onRestore = {
                            if (activeSnapshot != null) remote.restore() else controller.restoreCompacted()
                        },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(0.92f)
                            .widthIn(max = 420.dp)
                            .padding(vertical = Spacing.xxl),
                    )
                }
            }

            state.changePreview?.let { preview ->
                Box(Modifier.fillMaxSize().imePadding()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.64f))
                            .clickable { controller.closeChangePreview() }
                    )
                    ChangePreviewPanel(
                        preview = preview,
                        onClose = { controller.closeChangePreview() },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(0.94f)
                            .widthIn(max = 760.dp)
                            .fillMaxHeight(0.84f)
                            .padding(vertical = Spacing.xxl),
                    )
                }
            }
        }
    }
}

@Composable
fun LogoMark(size: Int = 22) {
    val corner = (size * 0.28f).dp
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(corner))
            .background(Accent),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "D",
            color = AccentInk,
            fontWeight = FontWeight.Bold,
            fontSize = (size * 0.54f).sp,
        )
    }
}

@Composable
fun PillButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true,
    fillWidth: Boolean = false,
    minTouchWidth: Dp = TouchTokens.buttonMinSize,
    minTouchHeight: Dp = TouchTokens.buttonMinSize,
    modifier: Modifier = Modifier,
) {
    CompactTouchSurface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(Radius.sm),
        color = when {
            primary && enabled -> Accent
            primary -> Accent.copy(alpha = 0.35f)
            else -> SurfaceRaised
        },
        border = if (primary) null else BorderStroke(Stroke.hairline, Outline),
        fillVisualWidth = fillWidth,
        minTouchWidth = minTouchWidth,
        minTouchHeight = minTouchHeight,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
        modifier = if (fillWidth) modifier.fillMaxWidth() else modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                primary && enabled -> AccentInk
                primary -> AccentInk.copy(alpha = 0.55f)
                enabled -> TextPrimary
                else -> TextMuted.copy(alpha = 0.5f)
            },
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ContextMeter(
    info: ContextInfo,
    compact: Boolean,
    onClick: () -> Unit,
) {
    if (info.limit <= 0) return
    val color = when {
        info.fraction >= 0.85f -> Danger
        info.fraction >= 0.65f -> CodeNumber
        else -> Accent
    }
    CompactTouchSurface(
        onClick = onClick,
        shape = RoundedCornerShape(Radius.sm),
        color = Color.Transparent,
        minTouchWidth = TouchTokens.actionMinSize,
        minTouchHeight = TouchTokens.actionMinSize,
        contentPadding = PaddingValues(
            horizontal = if (compact) Spacing.xs else Spacing.sm,
            vertical = Spacing.xs,
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(if (compact) 26.dp else 36.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(Outline)
            ) {
                if (info.used > 0) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(info.fraction.coerceIn(0.02f, 1f))
                            .background(color)
                    )
                }
            }
            if (!compact) {
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = "${formatTokens(info.used)}/${formatTokens(info.limit)}",
                    style = CodeTypography.codeSmall,
                    color = if (info.fraction >= 0.85f) Danger else TextMuted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** Slim column of icon actions beside the chat list. */
@Composable
private fun GlyphRail(
    onNewChat: () -> Unit,
    onPickFolder: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        Modifier
            .width(LayoutTokens.railWidth)
            .fillMaxHeight()
            .background(Bg)
            .padding(vertical = Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        LogoMark(22)
        Spacer(Modifier.height(Spacing.lg))
        IconAction(
            glyph = Glyph.Plus,
            label = stringResource(Res.string.app_new_chat_title),
            onClick = onNewChat,
            tint = TextPrimary,
            background = SurfaceRaised,
            border = BorderStroke(Stroke.hairline, Outline),
            boxSize = 32.dp,
        )
        IconAction(
            glyph = Glyph.Folder,
            label = stringResource(Res.string.app_folder),
            onClick = onPickFolder,
        )
        IconAction(
            glyph = Glyph.Settings,
            label = stringResource(Res.string.app_settings),
            onClick = onOpenSettings,
        )
    }
}

/** The chats open right now, so switching between two of them takes one tap. */
@Composable
private fun ChatTabs(state: ChatUiState, controller: ChatController) {
    if (state.openIds.size < 2) return
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.sm, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xxs),
    ) {
        state.openIds.forEach { id ->
            val chat = state.conversations.firstOrNull { it.id == id } ?: return@forEach
            val selected = id == state.activeId
            Surface(
                color = if (selected) SurfaceRaised else Color.Transparent,
                shape = RoundedCornerShape(Radius.sm),
                border = if (selected) BorderStroke(Stroke.hairline, Outline) else null,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = chat.title.ifBlank {
                            stringResource(Res.string.app_new_chat_title)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) TextPrimary else TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 180.dp)
                            .clickable(role = SemanticsRole.Button) {
                                controller.selectConversation(id)
                            }
                            .padding(
                                start = Spacing.md,
                                end = Spacing.sm,
                                top = Spacing.xxs,
                                bottom = Spacing.xxs,
                            ),
                    )
                    CompactTextAction(
                        label = "×",
                        onClick = { controller.closeChatTab(id) },
                        color = TextSubtle,
                        style = MaterialTheme.typography.labelLarge,
                        minTouchWidth = TouchTokens.actionMinSize,
                        minTouchHeight = TouchTokens.actionMinSize,
                        visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
                    )
                }
            }
        }
    }
}

@Composable
private fun TopBar(
    state: ChatUiState,
    remote: RemoteUiState,
    context: ContextInfo,
    compact: Boolean,
    onOpenChats: () -> Unit,
    onNewChat: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickFolder: () -> Unit,
    onOpenConnect: () -> Unit,
    onOpenRemoteChats: () -> Unit,
    onOpenContext: () -> Unit,
) {
    val snapshot = if (remote.connected) remote.snapshot else null
    val chatTitle = snapshot?.let { folderNameOf(it.workspace) }
        ?: state.conversations.firstOrNull { it.id == state.activeId }?.title?.takeIf { it.isNotBlank() }
        ?: stringResource(Res.string.app_new_chat_title)
    val barHeight = if (isTouchPlatform) LayoutTokens.topBarTouchHeight else LayoutTokens.topBarHeight

    Column(Modifier.background(Bg)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(barHeight)
                .padding(horizontal = if (compact) Spacing.md else Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (compact) {
                IconAction(
                    glyph = Glyph.Chat,
                    label = stringResource(Res.string.app_chats),
                    onClick = if (snapshot != null) onOpenRemoteChats else onOpenChats,
                )
                Spacer(Modifier.width(Spacing.xs))
            }

            Text(
                text = chatTitle,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.md))

            if (state.messages.isNotEmpty() || snapshot != null) {
                ContextMeter(
                    info = context,
                    compact = compact,
                    onClick = onOpenContext,
                )
                Spacer(Modifier.width(Spacing.xs))
            }

            if (supportsAgentTools) {
                val folderName = remember(state.settings.workspacePath) {
                    folderNameOf(state.settings.workspacePath)
                }
                IconAction(
                    glyph = Glyph.Folder,
                    label = folderName ?: stringResource(Res.string.app_folder),
                    onClick = onPickFolder,
                    tint = if (state.toolsAvailable) Accent else TextMuted,
                )
                Spacer(Modifier.width(Spacing.xxs))
            }

            if (!supportsAgentTools) {
                CompactTextAction(
                    label = stringResource(Res.string.app_pc),
                    onClick = onOpenConnect,
                    color = if (snapshot != null) Accent else TextMuted,
                    style = MaterialTheme.typography.labelLarge,
                    minTouchWidth = TouchTokens.buttonMinSize,
                    minTouchHeight = TouchTokens.buttonMinSize,
                    visualPadding = PaddingValues(
                        horizontal = if (compact) Spacing.sm else Spacing.md,
                        vertical = Spacing.xs,
                    ),
                    visualShape = RoundedCornerShape(Radius.sm),
                )
            }
            if (!compact) {
                IconAction(
                    glyph = Glyph.Plus,
                    label = stringResource(Res.string.app_new_chat_title),
                    onClick = onNewChat,
                )
                Spacer(Modifier.width(Spacing.xxs))
            }
            IconAction(
                glyph = Glyph.Settings,
                label = stringResource(Res.string.app_settings),
                onClick = onOpenSettings,
            )
        }
        HorizontalDivider(thickness = Stroke.hairline, color = Outline)
    }
}

@Composable
fun ChatListPanel(
    state: ChatUiState,
    controller: ChatController,
    modifier: Modifier = Modifier,
    onNavigate: () -> Unit = {},
    onPickFolder: () -> Unit = {},
) {
    var search by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val filtered = remember(state.conversations, search) {
        val q = search.trim()
        if (q.isEmpty()) {
            state.conversations
        } else {
            state.conversations.filter { chat ->
                chat.title.contains(q, ignoreCase = true) ||
                    chat.messages.any { it.role != Role.TOOL && it.content.contains(q, ignoreCase = true) }
            }
        }
    }

    // Chats from different folders sit under a folder row, newest folder first.
    val groups = remember(filtered) {
        val ordered = LinkedHashMap<String, MutableList<Conversation>>()
        filtered.forEach { chat ->
            ordered.getOrPut(chat.workspace.trim()) { mutableListOf() } += chat
        }
        ordered
    }
    val collapsed = remember { mutableStateMapOf<String, Boolean>() }

    val headerHeight = if (isTouchPlatform) LayoutTokens.topBarTouchHeight else LayoutTokens.topBarHeight

    Column(modifier.background(Surface)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(headerHeight)
                .padding(horizontal = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LogoMark(18)
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = stringResource(Res.string.app_name),
                style = MaterialTheme.typography.titleSmall,
                color = TextSecondary,
            )
        }

        Column(Modifier.padding(horizontal = Spacing.sm)) {
            SideAction(
                glyph = Glyph.Plus,
                label = stringResource(Res.string.app_new_chat_title),
                onClick = {
                    controller.newChat()
                    onNavigate()
                },
            )
            SideAction(
                glyph = Glyph.Search,
                label = stringResource(Res.string.app_search),
                onClick = { searching = !searching },
            )
            val folderName = remember(state.settings.workspacePath) {
                folderNameOf(state.settings.workspacePath)
            }
            SideAction(
                glyph = Glyph.Folder,
                label = folderName ?: stringResource(Res.string.app_open_folder),
                tint = if (state.toolsAvailable) Accent else TextMuted,
                onClick = onPickFolder,
            )
        }

        if (searching || search.isNotEmpty()) {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(Radius.sm),
                border = BorderStroke(Stroke.hairline, Outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md)
                    .padding(bottom = Spacing.md),
            ) {
                Row(
                    Modifier
                        .heightIn(min = if (isTouchPlatform) 40.dp else 0.dp)
                        .padding(
                            start = Spacing.md,
                            end = if (search.isNotEmpty() && isTouchPlatform) 0.dp else Spacing.md,
                            top = if (isTouchPlatform) 0.dp else Spacing.sm,
                            bottom = if (isTouchPlatform) 0.dp else Spacing.sm,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (search.isEmpty()) {
                            Text(
                                text = stringResource(Res.string.app_search_chats),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSubtle,
                            )
                        }
                        BasicTextField(
                            value = search,
                            onValueChange = { search = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = TextPrimary),
                            cursorBrush = SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (search.isNotEmpty()) {
                        CompactTextAction(
                            label = "×",
                            onClick = { search = "" },
                            color = TextMuted,
                            style = MaterialTheme.typography.labelLarge,
                            minTouchWidth = TouchTokens.actionMinSize,
                            minTouchHeight = 40.dp,
                            visualPadding = PaddingValues(horizontal = Spacing.xs, vertical = Spacing.xxs),
                        )
                    }
                }
            }
        }

        Text(
            text = stringResource(Res.string.app_chats_heading),
            style = MaterialTheme.typography.labelSmall,
            color = TextSubtle,
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
        )

        if (filtered.isEmpty()) {
            Text(
                text = if (state.conversations.isEmpty()) {
                    stringResource(Res.string.app_no_chats)
                } else {
                    stringResource(Res.string.app_no_matching_chats)
                },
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
                val chatRow: @Composable (Conversation, Boolean) -> Unit = { conversation, nested ->
                    ConversationRow(
                        conversation = conversation,
                        selected = conversation.id == state.activeId,
                        nested = nested,
                        onClick = {
                            controller.selectConversation(conversation.id)
                            onNavigate()
                        },
                        onDelete = { controller.deleteConversation(conversation.id) },
                    )
                }
                if (groups.size <= 1) {
                    items(filtered, key = { it.id }) { conversation ->
                        chatRow(conversation, false)
                    }
                } else {
                    groups.forEach { (path, chats) ->
                        val open = collapsed[path] != true
                        item(key = "project:$path") {
                            ProjectRow(
                                label = folderNameOf(path)
                                    ?: stringResource(Res.string.app_no_project),
                                count = chats.size,
                                open = open,
                                onClick = { collapsed[path] = open },
                            )
                        }
                        if (open) {
                            items(chats, key = { it.id }) { conversation ->
                                chatRow(conversation, true)
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)
        Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (state.toolsAvailable) Accent else TextSubtle)
                )
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    text = platformLabel.lowercase() + " · " + if (state.toolsAvailable) {
                        stringResource(Res.string.app_tools_on)
                    } else {
                        stringResource(Res.string.app_chat_only)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }
            Spacer(Modifier.height(Spacing.xxs))
            Text(
                text = stringResource(Res.string.app_stored_locally),
                style = MaterialTheme.typography.labelSmall,
                color = TextSubtle,
            )
        }
    }
}

/** One icon-and-label row in the sidebar: new chat, search, folder. */
@Composable
private fun SideAction(
    glyph: Glyph,
    label: String,
    onClick: () -> Unit,
    tint: Color = TextMuted,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 34.dp)
            .clip(RoundedCornerShape(Radius.sm))
            .clickable(role = SemanticsRole.Button, onClick = onClick)
            .padding(horizontal = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(glyph, tint, size = 15.dp)
        Spacer(Modifier.width(Spacing.md))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun folderNameOf(path: String): String? = path
    .takeIf { it.isNotBlank() }
    ?.trimEnd('/', '\\')
    ?.substringAfterLast('/')
    ?.substringAfterLast('\\')
    ?.takeIf { it.isNotBlank() }

/** A folder that holds chats, with a count and a chevron that folds the group. */
@Composable
private fun ProjectRow(
    label: String,
    count: Int,
    open: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 32.dp)
            .clip(RoundedCornerShape(Radius.sm))
            .clickable(role = SemanticsRole.Button, onClick = onClick)
            .padding(horizontal = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(Glyph.Folder, TextSubtle, size = 14.dp)
        Spacer(Modifier.width(Spacing.md))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = TextSubtle,
        )
        Spacer(Modifier.width(Spacing.xs))
        Box(Modifier.rotate(if (open) 0f else -90f)) {
            GlyphIcon(Glyph.Chevron, TextSubtle, size = 12.dp)
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: Conversation,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    nested: Boolean = false,
) {
    Surface(
        color = if (selected) SurfaceHover else Color.Transparent,
        shape = RoundedCornerShape(Radius.sm),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 34.dp)
                .clickable(role = SemanticsRole.Button, onClick = onClick)
                .padding(
                    start = Spacing.sm + if (nested) Spacing.lg else 0.dp,
                    end = if (isTouchPlatform) Spacing.xxs else 0.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphIcon(
                glyph = Glyph.Chat,
                tint = when {
                    selected -> TextSecondary
                    nested -> Accent
                    else -> TextSubtle
                },
                size = 14.dp,
            )
            Spacer(Modifier.width(Spacing.md))
            Text(
                text = conversation.title.ifBlank { stringResource(Res.string.app_new_chat_title) },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = if (selected) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                CompactTextAction(
                    label = "×",
                    onClick = onDelete,
                    color = TextSubtle,
                    style = MaterialTheme.typography.bodyLarge,
                    minTouchWidth = TouchTokens.actionMinSize,
                    minTouchHeight = TouchTokens.actionMinSize,
                    visualPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xxs),
                )
            }
        }
    }
}
