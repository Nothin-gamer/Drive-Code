package com.drivecode.app.platform

import android.content.Context
import android.content.Intent
import android.net.Uri

object AndroidApp {
    lateinit var context: Context
}

actual fun nowMillis(): Long = System.currentTimeMillis()

actual val platformLabel: String = "Android"

actual val supportsAgentTools: Boolean = false

actual val isTouchPlatform: Boolean = true

/** Android has no user-facing project folder, so the desktop agent tools stay off. */
actual suspend fun openDirectoryPicker(initialPath: String): String? = null

actual fun localNetworkAddresses(): List<String> = emptyList()

actual fun openUrl(url: String): Boolean = runCatching {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    AndroidApp.context.startActivity(intent)
    true
}.getOrDefault(false)

actual class PlatformStorage actual constructor() {

    private val prefs
        get() = AndroidApp.context.getSharedPreferences("drivecode", Context.MODE_PRIVATE)

    actual fun read(name: String): String? = prefs.getString(name, null)

    actual fun write(name: String, content: String) {
        prefs.edit().putString(name, content).apply()
    }

    actual fun delete(name: String) {
        prefs.edit().remove(name).apply()
    }

    actual fun list(): List<String> = prefs.all.keys.toList()
}
