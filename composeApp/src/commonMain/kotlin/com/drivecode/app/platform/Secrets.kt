package com.drivecode.app.platform

/**
 * At-rest storage for API keys. Each platform keeps values behind its own key
 * store (Android Keystore, Windows DPAPI) so the settings file never holds a
 * usable key.
 */
expect class SecretStore() {
    fun read(name: String): String?
    fun write(name: String, value: String)
    fun delete(name: String)
}
