package com.drivecode.app.storage

import com.drivecode.app.model.AppSettings
import com.drivecode.app.model.Conversation
import com.drivecode.app.platform.PlatformStorage
import com.drivecode.app.util.AppJson
import kotlinx.serialization.encodeToString

interface Store {
    fun loadSettings(): AppSettings
    fun saveSettings(settings: AppSettings)
    fun loadConversations(): List<Conversation>
    fun saveConversation(conversation: Conversation)
    fun deleteConversation(id: String)
}

/**
 * Settings and chats as JSON blobs on top of small platform key/value stores:
 * SharedPreferences on Android, files under the user profile on desktop.
 */
class FileStore(private val platform: PlatformStorage = PlatformStorage()) : Store {

    override fun loadSettings(): AppSettings {
        val raw = platform.read(SETTINGS_KEY) ?: return AppSettings()
        return runCatching { AppJson.decodeFromString<AppSettings>(raw) }.getOrElse { AppSettings() }
    }

    override fun saveSettings(settings: AppSettings) {
        runCatching { platform.write(SETTINGS_KEY, AppJson.encodeToString(settings)) }
    }

    override fun loadConversations(): List<Conversation> =
        platform.list()
            .filter { it.startsWith(CHAT_PREFIX) && it.endsWith(".json") }
            .mapNotNull { name -> platform.read(name)?.let { decode(it) } }
            .sortedByDescending { it.updatedAt }

    override fun saveConversation(conversation: Conversation) {
        runCatching {
            platform.write(CHAT_PREFIX + conversation.id + ".json", AppJson.encodeToString(conversation))
        }
    }

    override fun deleteConversation(id: String) {
        runCatching { platform.delete(CHAT_PREFIX + id + ".json") }
    }

    private fun decode(raw: String): Conversation? =
        runCatching { AppJson.decodeFromString<Conversation>(raw) }.getOrNull()

    private companion object {
        const val SETTINGS_KEY = "settings.json"
        const val CHAT_PREFIX = "chat-"
    }
}
