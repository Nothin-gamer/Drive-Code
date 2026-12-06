package com.drivecode.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
                        ChatListPanel(
                            state = state,
                            controller = controller,
                            modifier = Modifier.width(LayoutTokens.sidebarWidth).fillMaxHeight(),
                        )
                        Box(Modifier.width(Stroke.hairline).fillMaxHeight().background(Outline))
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
    val credential = state.settings.credential()
    val providerLabel = snapshot?.host?.takeIf { it.isNotBlank() }
        ?: if (compact) state.settings.provider.shortLabel else state.settings.provider.label
    val noFolder = stringResource(Res.string.app_no_folder)
    val noModel = stringResource(Res.string.app_no_model)
    val modelLabel = snapshot?.let { folderNameOf(it.workspace) ?: noFolder }
        ?: credential.model.ifBlank { noModel }
    val providerStyle = MaterialTheme.typography.titleSmall.toSpanStyle().copy(color = TextPrimary)
    val slashStyle = MaterialTheme.typography.labelMedium.toSpanStyle().copy(color = TextSubtle)
    val modelStyle = MaterialTheme.typography.labelMedium.toSpanStyle().copy(color = TextMuted)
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
                CompactTouchSurface(
                    onClick = if (snapshot != null) onOpenRemoteChats else onOpenChats,
                    shape = RoundedCornerShape(Radius.sm),
                    color = SurfaceRaised,
                    border = BorderStroke(Stroke.hairline, Outline),
                    minTouchWidth = TouchTokens.buttonMinSize,
                    minTouchHeight = TouchTokens.buttonMinSize,
                    contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.xs),
                ) {
                    Text(
                        text = stringResource(Res.string.app_chats),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.width(Spacing.xs))
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                CompactTouchSurface(
                    onClick = if (snapshot != null) onOpenConnect else onOpenSettings,
                    shape = RoundedCornerShape(Radius.sm),
                    color = Color.Transparent,
                    minTouchWidth = TouchTokens.buttonMinSize,
                    minTouchHeight = TouchTokens.buttonMinSize,
                    contentAlignment = Alignment.CenterStart,
                    contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs),
                    modifier = Modifier.widthIn(max = 300.dp),
                ) {
                    Text(
                        text = buildAnnotatedString {
                            pushStyle(providerStyle)
                            append(providerLabel)
                            pop()
                            pushStyle(slashStyle)
                            append(" / ")
                            pop()
                            pushStyle(modelStyle)
                            append(modelLabel)
                            pop()
                        },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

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
                CompactTouchSurface(
                    onClick = onPickFolder,
                    shape = RoundedCornerShape(Radius.sm),
                    color = if (state.toolsAvailable) SurfaceRaised else Color.Transparent,
                    border = BorderStroke(Stroke.hairline, if (state.toolsAvailable) Outline else OutlineSubtle),
                    contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.xs),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.widthIn(max = 160.dp),
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (state.toolsAvailable) Accent else TextSubtle)
                        )
                        Spacer(Modifier.width(Spacing.sm))
                        Text(
                            text = if (folderName.isNullOrBlank()) stringResource(Res.string.app_no_folder) else folderName,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.toolsAvailable) TextSecondary else TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(Spacing.sm))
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
            CompactTextAction(
                label = stringResource(Res.string.app_new),
                onClick = onNewChat,
                color = Accent,
                style = MaterialTheme.typography.labelLarge,
                minTouchWidth = TouchTokens.buttonMinSize,
                minTouchHeight = TouchTokens.buttonMinSize,
                visualPadding = PaddingValues(
                    horizontal = if (compact) Spacing.sm else Spacing.md,
                    vertical = Spacing.xs,
                ),
                visualShape = RoundedCornerShape(Radius.sm),
            )
            CompactTextAction(
                label = stringResource(Res.string.app_settings),
                onClick = onOpenSettings,
                color = TextMuted,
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
        HorizontalDivider(thickness = Stroke.hairline, color = Outline)
    }
}

@Composable
fun ChatListPanel(
    state: ChatUiState,
    controller: ChatController,
    modifier: Modifier = Modifier,
    onNavigate: () -> Unit = {},
) {
    var search by remember { mutableStateOf("") }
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

    val headerHeight = if (isTouchPlatform) LayoutTokens.topBarTouchHeight else LayoutTokens.topBarHeight

    Column(modifier.background(Surface)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(headerHeight)
                .padding(horizontal = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LogoMark(20)
            Spacer(Modifier.width(Spacing.md))
            Text(
                text = stringResource(Res.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
        }

        HorizontalDivider(thickness = Stroke.hairline, color = OutlineSubtle)

        Box(
            Modifier.padding(
                horizontal = Spacing.md,
                vertical = if (isTouchPlatform) Spacing.xs else Spacing.md,
            )
        ) {
            PillButton(
                label = stringResource(Res.string.app_new_chat),
                onClick = {
                    controller.newChat()
                    onNavigate()
                },
                primary = true,
                fillWidth = true,
            )
        }

        if (state.conversations.size >= 2) {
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
            text = stringResource(Res.string.app_chats_heading).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = TextSubtle,
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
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
                items(filtered, key = { it.id }) { conversation ->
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

private fun folderNameOf(path: String): String? = path
    .takeIf { it.isNotBlank() }
    ?.trimEnd('/', '\\')
    ?.substringAfterLast('/')
    ?.substringAfterLast('\\')
    ?.takeIf { it.isNotBlank() }

@Composable
private fun ConversationRow(
    conversation: Conversation,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        color = if (selected) SurfaceHover else Color.Transparent,
        shape = RoundedCornerShape(Radius.sm),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (isTouchPlatform) TouchTokens.buttonMinSize else 0.dp)
                .clickable(role = SemanticsRole.Button, onClick = onClick)
                .padding(
                    start = Spacing.md,
                    end = if (isTouchPlatform) Spacing.xxs else Spacing.xs,
                    top = if (isTouchPlatform) Spacing.xs else 7.dp,
                    bottom = if (isTouchPlatform) Spacing.xs else 7.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(22.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(Accent)
                )
                Spacer(Modifier.width(Spacing.md))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = conversation.title.ifBlank { stringResource(Res.string.app_new_chat_title) },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) TextPrimary else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        Res.string.app_messages_count,
                        conversation.messages.count { it.role != Role.TOOL },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSubtle,
                )
            }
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
