package com.drivecode.app.provider

import com.drivecode.app.model.AppSettings
import com.drivecode.app.model.ProviderKind
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Result of a key and endpoint check from Settings. */
sealed interface ConnectionTest {
    data class Ok(val models: List<String>) : ConnectionTest
    data class Failed(val message: String) : ConnectionTest
}

/**
 * Asks the provider for its model list, which needs the same key, base URL and
 * network path as a real request but does not spend tokens.
 */
suspend fun testProviderConnection(settings: AppSettings): ConnectionTest {
    val credential = settings.credential()
    return try {
        val response = httpClient.get(modelsEndpoint(settings.provider, credential.baseUrl)) {
            headersFor(settings.provider, credential.apiKey).forEach { (name, value) -> header(name, value) }
        }
        if (!response.status.isSuccess()) {
            ensureSuccess(response)
        }
        ConnectionTest.Ok(parseModels(response.bodyAsText()))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: ProviderException) {
        ConnectionTest.Failed(error.message ?: "Request failed")
    } catch (error: Throwable) {
        ConnectionTest.Failed(error.message ?: error::class.simpleName ?: "Request failed")
    }
}

private fun headersFor(provider: ProviderKind, apiKey: String): Map<String, String> = when (provider) {
    ProviderKind.OPENAI -> if (apiKey.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $apiKey")
    ProviderKind.GEMINI -> if (apiKey.isBlank()) emptyMap() else mapOf("x-goog-api-key" to apiKey)
    ProviderKind.ANTHROPIC -> buildMap {
        if (apiKey.isNotBlank()) put("x-api-key", apiKey)
        put("anthropic-version", "2023-06-01")
    }
}

private fun modelsEndpoint(provider: ProviderKind, rawBaseUrl: String): String {
    val base = rawBaseUrl.trim().ifEmpty { provider.defaultBaseUrl }
    val root = base.trimEnd('/')
        .removeSuffix("/chat/completions")
        .removeSuffix("/messages")
        .removeSuffix(":streamGenerateContent")
        .trimEnd('/')
    return when (provider) {
        ProviderKind.OPENAI -> "$root/models"
        ProviderKind.ANTHROPIC -> if (root.endsWith("/v1")) "$root/models" else "$root/v1/models"
        ProviderKind.GEMINI -> if (root.contains("/v1beta") || root.contains("/v1")) {
            "$root/models"
        } else {
            "$root/v1beta/models"
        }
    }
}

private fun parseModels(body: String): List<String> {
    val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return emptyList()
    val array = (root["data"] as? JsonArray) ?: (root["models"] as? JsonArray) ?: return emptyList()
    return array.mapNotNull { item ->
        val entry = item as? JsonObject ?: return@mapNotNull null
        val name = entry.string("id") ?: entry.string("name") ?: return@mapNotNull null
        name.substringAfterLast('/').takeIf { it.isNotBlank() }
    }
}
