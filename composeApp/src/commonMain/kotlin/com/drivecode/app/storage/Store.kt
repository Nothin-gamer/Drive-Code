package com.drivecode.app.storage

import com.drivecode.app.model.AppSettings
import com.drivecode.app.model.Conversation
import com.drivecode.app.model.ProviderKind
import com.drivecode.app.platform.PlatformStorage
import com.drivecode.app.platform.SecretStore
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
 * API keys are kept in the platform secret store, never in the settings JSON.
 */
class FileStore(
    private val platform: PlatformStorage = PlatformStorage(),
    private val secrets: SecretStore = SecretStore(),
) : Store {

    override fun loadSettings(): AppSettings {
        val raw = platform.read(SETTINGS_KEY) ?: return AppSettings()
        val decoded = runCatching { AppJson.decodeFromString<AppSettings>(raw) }.getOrElse { AppSettings() }
        val restored = decoded.withSecretKeys()
        // Keys written by an older build are moved into the secret store right away.
        if (restored != decoded) saveSettings(restored)
        return restored
    }

    override fun saveSettings(settings: AppSettings) {
        runCatching {
            ProviderKind.entries.forEach { kind ->
                val key = settings.keyFor(kind)
                if (key.isBlank()) secrets.delete(kind.secretName) else secrets.write(kind.secretName, key)
            }
            if (settings.githubToken.isBlank()) {
                secrets.delete(UPDATE_TOKEN)
            } else {
                secrets.write(UPDATE_TOKEN, settings.githubToken)
            }
            platform.write(SETTINGS_KEY, AppJson.encodeToString(settings.withoutKeys()))
        }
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

    /** Pulls the keys kept in the secret store back into the decoded settings. */
    private fun AppSettings.withSecretKeys(): AppSettings {
        var merged = this
        ProviderKind.entries.forEach { kind ->
            val stored = secrets.read(kind.secretName)
            if (!stored.isNullOrBlank()) merged = merged.withKey(kind, stored)
        }
        secrets.read(UPDATE_TOKEN)?.takeIf { it.isNotBlank() }?.let { token ->
            merged = merged.copy(githubToken = token)
        }
        return merged
    }

    private fun decode(raw: String): Conversation? =
        runCatching { AppJson.decodeFromString<Conversation>(raw) }.getOrNull()

    private companion object {
        const val SETTINGS_KEY = "settings.json"
        const val CHAT_PREFIX = "chat-"
        const val UPDATE_TOKEN = "updates.token"
    }
}

private val ProviderKind.secretName: String get() = "key." + name.lowercase()

private fun AppSettings.keyFor(kind: ProviderKind): String = when (kind) {
    ProviderKind.OPENAI -> openai.apiKey
    ProviderKind.GEMINI -> gemini.apiKey
    ProviderKind.ANTHROPIC -> anthropic.apiKey
}

private fun AppSettings.withKey(kind: ProviderKind, key: String): AppSettings = when (kind) {
    ProviderKind.OPENAI -> copy(openai = openai.copy(apiKey = key))
    ProviderKind.GEMINI -> copy(gemini = gemini.copy(apiKey = key))
    ProviderKind.ANTHROPIC -> copy(anthropic = anthropic.copy(apiKey = key))
}

private fun AppSettings.withoutKeys(): AppSettings = copy(
    openai = openai.copy(apiKey = ""),
    gemini = gemini.copy(apiKey = ""),
    anthropic = anthropic.copy(apiKey = ""),
    githubToken = "",
)
