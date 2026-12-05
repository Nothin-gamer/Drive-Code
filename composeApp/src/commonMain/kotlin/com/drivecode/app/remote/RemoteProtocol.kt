package com.drivecode.app.remote

import com.drivecode.app.chat.ChatUiState
import com.drivecode.app.chat.ContextInfo
import com.drivecode.app.model.ProviderKind
import com.drivecode.app.model.Role
import com.drivecode.app.model.isLocalBaseUrl
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** Default port the desktop control server listens on. */
const val DEFAULT_REMOTE_PORT = 8790

@Serializable
data class RemoteMessage(
    val id: String,
    val role: String,
    val text: String = "",
    val summary: String = "",
    val tools: List<String> = emptyList(),
    val isError: Boolean = false,
    /** Attachment names only; image bytes stay on the computer. */
    val images: List<String> = emptyList(),
)

@Serializable
data class RemoteChat(
    val id: String,
    val title: String,
    val updatedAt: Long = 0L,
)

@Serializable
data class RemoteApproval(
    val callId: String,
    val title: String,
    val detail: String,
    val preview: String = "",
    val canRemember: Boolean = false,
)

/** A question the desktop agent is waiting on; the phone can answer or skip it. */
@Serializable
data class RemoteQuestion(
    val callId: String,
    val question: String,
    val options: List<String> = emptyList(),
)

/** An image picked on the phone and sent once with a prompt. */
@Serializable
data class RemoteImage(
    val mimeType: String = "image/png",
    val base64: String = "",
    val name: String = "image",
)

/** Everything the phone needs to draw the current desktop turn. */
@Serializable
data class RemoteSnapshot(
    val host: String = "",
    val workspace: String = "",
    val provider: String = "",
    val model: String = "",
    val ready: Boolean = false,
    val chatId: String = "",
    val title: String = "",
    val streaming: Boolean = false,
    val status: String = "",
    val error: String? = null,
    val messages: List<RemoteMessage> = emptyList(),
    val chats: List<RemoteChat> = emptyList(),
    val approval: RemoteApproval? = null,
    val question: RemoteQuestion? = null,
    val planMode: Boolean = false,
    val contextLimit: Int = 0,
    val contextUsed: Int = 0,
    val contextReserve: Int = 0,
    val contextMessages: Int = 0,
    val contextArchived: Int = 0,
    val contextStubbed: Int = 0,
    val contextDropped: Int = 0,
    val contextLastInput: Int = 0,
    val contextLastOutput: Int = 0,
    val contextTotalInput: Long = 0L,
    val contextTotalOutput: Long = 0L,
    val contextCached: Long = 0L,
    val contextReasoning: Long = 0L,
    val contextCompactions: Int = 0,
    val contextLastCompaction: String = "",
    val contextMeasured: Boolean = false,
)

/** A phone instruction for the desktop app. */
@Serializable
data class RemoteCommand(
    val type: String,
    val text: String = "",
    val id: String = "",
    val approved: Boolean = false,
    val approveTurn: Boolean = false,
    val remember: Boolean = false,
    val images: List<RemoteImage> = emptyList(),
) {
    companion object {
        const val SEND = "send"
        const val EDIT = "edit"
        const val STOP = "stop"
        const val PLAN = "plan"
        const val APPROVAL = "approval"
        const val ANSWER = "answer"
        const val NEW_CHAT = "new_chat"
        const val SELECT = "select"
        const val REGENERATE = "regenerate"
        const val DISMISS = "dismiss"
        const val COMPACT = "compact"
        const val RESTORE = "restore"
    }
}

fun ChatUiState.toRemoteSnapshot(host: String): RemoteSnapshot {
    val credential = settings.credential()
    val keyOptional = settings.provider == ProviderKind.OPENAI && isLocalBaseUrl(credential.baseUrl)
    return RemoteSnapshot(
        host = host,
        workspace = settings.workspacePath,
        provider = settings.provider.shortLabel,
        model = credential.model,
        ready = (keyOptional || credential.apiKey.isNotBlank()) && credential.model.isNotBlank(),
        chatId = activeId,
        title = conversations.firstOrNull { it.id == activeId }?.title.orEmpty(),
        streaming = isStreaming,
        status = status,
        error = error,
        messages = messages
            .filter { it.role != Role.SYSTEM }
            .map { message ->
                RemoteMessage(
                    id = message.id,
                    role = when (message.role) {
                        Role.USER -> "user"
                        Role.ASSISTANT -> "assistant"
                        else -> "tool"
                    },
                    text = message.content,
                    summary = message.toolSummary,
                    tools = message.toolCalls.map { it.name },
                    isError = message.isError,
                    images = message.images.map { image -> image.name },
                )
            },
        chats = conversations.take(40).map { RemoteChat(it.id, it.title, it.updatedAt) },
        approval = pendingApproval?.let {
            RemoteApproval(it.call.id, it.title, it.detail, it.preview, it.canRemember)
        },
        question = pendingQuestion?.let {
            RemoteQuestion(it.call.id, it.question, it.options)
        },
        planMode = planMode,
        contextLimit = context.limit,
        contextUsed = context.used,
        contextReserve = context.reserve,
        contextMessages = context.messages,
        contextArchived = context.archived,
        contextStubbed = context.stubbed,
        contextDropped = context.dropped,
        contextLastInput = context.lastInput,
        contextLastOutput = context.lastOutput,
        contextTotalInput = context.totalInput,
        contextTotalOutput = context.totalOutput,
        contextCached = context.totalCached,
        contextReasoning = context.totalReasoning,
        contextCompactions = context.compactions,
        contextLastCompaction = context.lastCompaction,
        contextMeasured = context.measured,
    )
}

/** Turns the context numbers carried in a snapshot back into the meter model. */
fun RemoteSnapshot.toContextInfo(): ContextInfo = ContextInfo(
    limit = contextLimit,
    used = contextUsed,
    reserve = contextReserve,
    messages = contextMessages,
    archived = contextArchived,
    stubbed = contextStubbed,
    dropped = contextDropped,
    lastInput = contextLastInput,
    lastOutput = contextLastOutput,
    totalInput = contextTotalInput,
    totalOutput = contextTotalOutput,
    totalCached = contextCached,
    totalReasoning = contextReasoning,
    compactions = contextCompactions,
    lastCompaction = contextLastCompaction,
    measured = contextMeasured,
)

/** Six digits the desktop shows once and the phone types in. */
fun newPairCode(): String = Random.nextInt(0, 1_000_000).toString().padStart(6, '0')

/** Parsed `host:port` pair, tolerant of a pasted scheme or path. */
data class RemoteAddress(val host: String, val port: Int) {
    val label: String get() = "$host:$port"

    fun controlUrl(code: String): String = "ws://$host:$port/control?code=$code"
}

fun parseRemoteAddress(raw: String): RemoteAddress? {
    var text = raw.trim().lowercase()
    if (text.isEmpty()) return null
    listOf("ws://", "wss://", "http://", "https://").forEach { scheme ->
        if (text.startsWith(scheme)) text = text.removePrefix(scheme)
    }
    text = text.substringBefore('/').substringBefore(' ').trim()
    if (text.isEmpty()) return null
    val host = text.substringBefore(':')
    if (host.isEmpty()) return null
    val portText = text.substringAfter(':', "")
    val port = if (portText.isEmpty()) DEFAULT_REMOTE_PORT else portText.toIntOrNull() ?: return null
    if (port !in 1..65535) return null
    return RemoteAddress(host, port)
}
