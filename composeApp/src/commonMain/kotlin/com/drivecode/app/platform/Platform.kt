package com.drivecode.app.platform

/** Wall clock, implemented per platform. */
expect fun nowMillis(): Long

/** Human readable platform name, used in settings copy. */
expect val platformLabel: String

/** Desktop builds can read, write and run commands inside a project folder. */
expect val supportsAgentTools: Boolean

/** Touch-first mobile platforms reserve larger hit areas around compact controls. */
expect val isTouchPlatform: Boolean

/** A single user-visible terminal/desktop shell. */
expect suspend fun openDirectoryPicker(initialPath: String): String?

/** IPv4 addresses this machine answers on from the local network. */
expect fun localNetworkAddresses(): List<String>

/** Persistent key/value text storage (settings + conversations). */
expect class PlatformStorage() {
    fun read(name: String): String?
    fun write(name: String, content: String)
    fun delete(name: String)
    fun list(): List<String>
}

/** Hands a web address to the platform browser; false when it could not open. */
expect fun openUrl(url: String): Boolean
