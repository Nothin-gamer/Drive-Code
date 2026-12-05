package com.drivecode.app.remote

import com.drivecode.app.model.ImageAttachment
import com.drivecode.app.util.AppJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

internal expect fun createRemoteHttpClient(): HttpClient

enum class RemoteConnection { IDLE, CONNECTING, CONNECTED, FAILED }

data class RemoteUiState(
    val connection: RemoteConnection = RemoteConnection.IDLE,
    val host: String = "",
    val snapshot: RemoteSnapshot? = null,
    val error: String? = null,
) {
    val connected: Boolean get() = connection == RemoteConnection.CONNECTED && snapshot != null
}

/**
 * Phone side of the link. Holds one web socket to the desktop app and mirrors the
 * snapshot it pushes, so the phone screen shows exactly what the PC is doing.
 */
class RemoteClient {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(RemoteUiState())
    val state: StateFlow<RemoteUiState> = _state.asStateFlow()

    private val client: HttpClient by lazy { createRemoteHttpClient() }
    private var job: Job? = null
    private var outbound: Channel<String>? = null

    fun connect(rawAddress: String, code: String) {
        val address = parseRemoteAddress(rawAddress)
        disconnect()
        when {
            address == null -> {
                fail("Enter the computer address, for example 192.168.1.20:$DEFAULT_REMOTE_PORT")
                return
            }

            code.trim().length < 4 -> {
                fail("Enter the pair code shown on the computer.")
                return
            }
        }

        _state.value = RemoteUiState(connection = RemoteConnection.CONNECTING, host = address.label)
        val channel = Channel<String>(Channel.BUFFERED)
        outbound = channel

        job = scope.launch {
            try {
                client.webSocket(urlString = address.controlUrl(code.trim())) {
                    _state.update { it.copy(connection = RemoteConnection.CONNECTED, error = null) }
                    launch {
                        for (payload in channel) send(Frame.Text(payload))
                    }
                    for (frame in incoming) {
                        if (frame !is Frame.Text) continue
                        val snapshot = runCatching {
                            AppJson.decodeFromString<RemoteSnapshot>(frame.readText())
                        }.getOrNull() ?: continue
                        _state.update {
                            it.copy(connection = RemoteConnection.CONNECTED, snapshot = snapshot, error = null)
                        }
                    }
                }
                fail("The computer closed the session. Check that Drive Code is still running there.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                fail(reasonOf(error, address))
            }
        }
    }

    fun disconnect() {
        job?.cancel()
        job = null
        outbound?.close()
        outbound = null
        _state.value = RemoteUiState(connection = RemoteConnection.IDLE, host = _state.value.host)
    }

    fun send(text: String, images: List<ImageAttachment> = emptyList()) =
        enqueue(RemoteCommand(RemoteCommand.SEND, text = text, images = images.toRemoteImages()))

    fun editAndResend(id: String, text: String, images: List<ImageAttachment> = emptyList()) =
        enqueue(RemoteCommand(RemoteCommand.EDIT, id = id, text = text, images = images.toRemoteImages()))

    fun stop() = enqueue(RemoteCommand(RemoteCommand.STOP))

    fun togglePlan() = enqueue(RemoteCommand(RemoteCommand.PLAN))

    fun newChat() = enqueue(RemoteCommand(RemoteCommand.NEW_CHAT))

    fun select(id: String) = enqueue(RemoteCommand(RemoteCommand.SELECT, id = id))

    fun regenerate() = enqueue(RemoteCommand(RemoteCommand.REGENERATE))

    fun dismissError() = enqueue(RemoteCommand(RemoteCommand.DISMISS))

    fun compact() = enqueue(RemoteCommand(RemoteCommand.COMPACT))

    fun restore() = enqueue(RemoteCommand(RemoteCommand.RESTORE))

    fun resolveApproval(approved: Boolean, approveTurn: Boolean = false, remember: Boolean = false) {
        enqueue(
            RemoteCommand(
                RemoteCommand.APPROVAL,
                approved = approved,
                approveTurn = approveTurn,
                remember = remember,
            )
        )
    }

    /** Empty text skips the question. */
    fun answer(text: String) = enqueue(RemoteCommand(RemoteCommand.ANSWER, text = text))

    private fun List<ImageAttachment>.toRemoteImages(): List<RemoteImage> = map { image ->
        RemoteImage(mimeType = image.mimeType, base64 = image.base64, name = image.name)
    }

    private fun enqueue(command: RemoteCommand) {
        outbound?.trySend(AppJson.encodeToString(command))
    }

    private fun fail(message: String) {
        _state.update {
            if (it.connection == RemoteConnection.IDLE) it.copy(error = message)
            else it.copy(connection = RemoteConnection.FAILED, error = message)
        }
    }

    private fun reasonOf(error: Throwable, address: RemoteAddress): String {
        val text = error.message.orEmpty()
        val unwrapped = text.substringAfter("Caused by: ", text)
        return when {
            unwrapped.contains("Failed to connect", ignoreCase = true) ||
                unwrapped.contains("Connection refused", ignoreCase = true) ||
                unwrapped.contains("timeout", ignoreCase = true) ->
                "No answer from ${address.label}. Check the address, the port, and that both devices share the network."

            unwrapped.contains("Wrong pair code", ignoreCase = true) ->
                "The computer rejected that code. Use the code shown under Settings, Phone control."

            unwrapped.isBlank() -> "Could not connect to ${address.label}."
            else -> unwrapped.take(220)
        }
    }
}
