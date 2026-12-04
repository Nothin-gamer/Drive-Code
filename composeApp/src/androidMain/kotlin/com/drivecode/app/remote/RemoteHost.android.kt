package com.drivecode.app.remote

import com.drivecode.app.chat.ChatController

/** Android never hosts the control server; the phone is always the client. */
actual class RemoteHost actual constructor(private val controller: ChatController) {

    actual fun start(port: Int, code: String, onStatus: (RemoteHostStatus) -> Unit): String? {
        onStatus(RemoteHostStatus())
        return null
    }

    actual fun stop() = Unit
}
