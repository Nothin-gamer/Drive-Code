package com.drivecode.app.remote

import com.drivecode.app.chat.ChatController
import com.drivecode.app.model.ImageAttachment
import com.drivecode.app.model.newId
import com.drivecode.app.util.AppJson
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.net.InetAddress
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

actual class RemoteHost actual constructor(private val controller: ChatController) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessions: MutableSet<DefaultWebSocketServerSession> =
        Collections.newSetFromMap(ConcurrentHashMap())

    private var server: EmbeddedServer<*, *>? = null
    private var watcher: Job? = null
    private var pairCode: String = ""
    private var listenPort: Int = DEFAULT_REMOTE_PORT
    private var listener: ((RemoteHostStatus) -> Unit)? = null

    private val machineName: String by lazy {
        System.getenv("COMPUTERNAME")
            ?: runCatching { InetAddress.getLocalHost().hostName }.getOrNull()
            ?: "PC"
    }

    actual fun start(port: Int, code: String, onStatus: (RemoteHostStatus) -> Unit): String? {
        stop()
        listener = onStatus
        pairCode = code
        listenPort = port

        val started = runCatching {
            embeddedServer(CIO, port = port, host = "0.0.0.0") {
                install(WebSockets)
                routing {
                    webSocket("/control") {
                        val supplied = call.request.queryParameters["code"].orEmpty()
                        if (supplied != pairCode) {
                            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Wrong pair code"))
                            return@webSocket
                        }
                        sessions += this
                        publishStatus()
                        send(Frame.Text(AppJson.encodeToString(controller.state.value.toRemoteSnapshot(machineName))))
                        try {
                            for (frame in incoming) {
                                if (frame !is Frame.Text) continue
                                val command = runCatching {
                                    AppJson.decodeFromString<RemoteCommand>(frame.readText())
                                }.getOrNull() ?: continue
                                handle(command)
                            }
                        } finally {
                            sessions -= this
                            publishStatus()
                        }
                    }
                }
            }.start(wait = false)
        }.getOrElse { error ->
            return when (error) {
                is java.net.BindException -> "Port $port is already in use."
                else -> error.message ?: error::class.simpleName ?: "Could not start the control server."
            }
        }

        server = started
        watcher = scope.launch {
            controller.state.collect { state ->
                val payload = AppJson.encodeToString(state.toRemoteSnapshot(machineName))
                sessions.toList().forEach { session ->
                    runCatching { session.send(Frame.Text(payload)) }
                }
            }
        }
        publishStatus()
        return null
    }

    actual fun stop() {
        watcher?.cancel()
        watcher = null
        sessions.clear()
        val current = server
        server = null
        listener?.invoke(RemoteHostStatus())
        if (current != null) {
            scope.launch { runCatching { current.stop(200, 400) } }
        }
    }

    private fun RemoteCommand.attachments(): List<ImageAttachment> = images.map { image ->
        ImageAttachment(
            id = newId("img"),
            mimeType = image.mimeType,
            base64 = image.base64,
            name = image.name,
        )
    }

    private fun handle(command: RemoteCommand) {
        when (command.type) {
            RemoteCommand.SEND -> controller.send(command.text, command.attachments())
            RemoteCommand.EDIT -> controller.editAndResend(command.id, command.text, command.attachments())
            RemoteCommand.STOP -> controller.stop()
            RemoteCommand.PLAN -> controller.togglePlanMode()
            RemoteCommand.NEW_CHAT -> controller.newChat()
            RemoteCommand.SELECT -> if (command.id.isNotBlank()) controller.selectConversation(command.id)
            RemoteCommand.REGENERATE -> controller.regenerate()
            RemoteCommand.APPROVAL -> controller.resolveApproval(
                command.approved,
                command.approveTurn,
                command.remember,
            )
            RemoteCommand.ANSWER -> if (command.text.isBlank()) {
                controller.skipQuestion()
            } else {
                controller.answerQuestion(command.text)
            }
            RemoteCommand.DISMISS -> controller.dismissError()
            RemoteCommand.COMPACT -> controller.compactThread()
            RemoteCommand.RESTORE -> controller.restoreCompacted()
            else -> Unit
        }
    }

    private fun publishStatus() {
        listener?.invoke(
            RemoteHostStatus(
                running = server != null,
                port = listenPort,
                clients = sessions.size,
            )
        )
    }
}
