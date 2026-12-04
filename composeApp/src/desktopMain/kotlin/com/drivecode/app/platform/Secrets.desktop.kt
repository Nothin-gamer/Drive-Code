package com.drivecode.app.platform

import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.Base64
import java.util.Properties

/**
 * Windows DPAPI keeps the key material in the user profile, so only this
 * Windows account can decrypt the stored keys. Other systems fall back to a
 * file only the owner can read.
 */
actual class SecretStore actual constructor() {

    private val dpapi: Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("win")

    private val file: File
        get() = File(dataDirectory(), SECRETS_FILE)

    actual fun read(name: String): String? {
        val stored = load().getProperty(name) ?: return null
        val raw = runCatching { Base64.getDecoder().decode(stored) }.getOrNull() ?: return null
        return runCatching { String(unprotect(raw), Charsets.UTF_8) }.getOrNull()
    }

    actual fun write(name: String, value: String) {
        val entries = load()
        if (value.isEmpty()) {
            entries.remove(name)
        } else {
            entries.setProperty(name, Base64.getEncoder().encodeToString(protect(value.toByteArray(Charsets.UTF_8))))
        }
        save(entries)
    }

    actual fun delete(name: String) {
        write(name, "")
    }

    private fun protect(bytes: ByteArray): ByteArray =
        if (dpapi) Crypt32Util.cryptProtectData(bytes) else bytes

    private fun unprotect(bytes: ByteArray): ByteArray =
        if (dpapi) Crypt32Util.cryptUnprotectData(bytes) else bytes

    private fun load(): Properties = Properties().apply {
        runCatching {
            file.takeIf { it.isFile }?.inputStream()?.use { load(it) }
        }
    }

    private fun save(entries: Properties) {
        runCatching {
            file.outputStream().use { entries.store(it, null) }
            if (!dpapi) {
                Files.setPosixFilePermissions(
                    file.toPath(),
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                )
            }
        }
    }

    private companion object {
        const val SECRETS_FILE = "secrets.properties"
    }
}
