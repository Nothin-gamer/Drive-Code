package com.drivecode.app.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JFileChooser

actual fun nowMillis(): Long = System.currentTimeMillis()

actual val platformLabel: String = "Desktop"

actual val supportsAgentTools: Boolean = true

actual val isTouchPlatform: Boolean = false

actual suspend fun openDirectoryPicker(initialPath: String): String? = withContext(Dispatchers.Swing) {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogTitle = "Choose a project folder"
        isAcceptAllFileFilterUsed = false
        if (initialPath.isNotBlank()) {
            val start = File(initialPath)
            if (start.isDirectory) currentDirectory = start
        }
    }
    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile?.absolutePath
    } else {
        null
    }
}

actual fun localNetworkAddresses(): List<String> = runCatching {
    java.net.NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<java.net.Inet4Address>()
        .filter { it.isSiteLocalAddress }
        .mapNotNull { it.hostAddress }
        .filter { it.isNotBlank() }
        .distinct()
}.getOrDefault(emptyList())

actual fun openUrl(url: String): Boolean = runCatching {
    if (!java.awt.Desktop.isDesktopSupported()) {
        false
    } else {
        java.awt.Desktop.getDesktop().browse(java.net.URI(url))
        true
    }
}.getOrDefault(false)

/** App data folder shared by settings, chats and stored keys. */
internal fun dataDirectory(): File = run {
    val home = System.getProperty("user.home") ?: "."
    val onWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    val base = if (onWindows) {
        File(System.getenv("APPDATA") ?: home, "DriveCode")
    } else {
        File(home, ".drivecode")
    }
    base.apply { mkdirs() }
}

actual class PlatformStorage actual constructor() {

    private val dir: File = dataDirectory()

    actual fun read(name: String): String? =
        File(dir, name).takeIf { it.isFile }?.readText()

    actual fun write(name: String, content: String) {
        File(dir, name).writeText(content)
    }

    actual fun delete(name: String) {
        File(dir, name).delete()
    }

    actual fun list(): List<String> =
        dir.listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty()
}
