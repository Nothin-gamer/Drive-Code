package com.drivecode.app.remote

import com.drivecode.app.chat.ChatController

data class RemoteHostStatus(
    val running: Boolean = false,
    val port: Int = 0,
    val clients: Int = 0,
    val error: String? = null,
)

/**
 * Runs a small control server on this machine so a phone on the same network can
 * read the chat, send prompts and answer tool approvals. Only the desktop build
 * starts one; the Android actual does nothing.
 */
expect class RemoteHost(controller: ChatController) {

    /** Starts or restarts the server. Returns null on success, or a message on failure. */
    fun start(port: Int, code: String, onStatus: (RemoteHostStatus) -> Unit): String?

    fun stop()
}
