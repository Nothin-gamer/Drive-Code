package com.drivecode.app.provider

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json

internal expect fun createHttpClient(): HttpClient

internal val httpClient: HttpClient by lazy { createHttpClient() }

internal suspend fun ensureSuccess(response: HttpResponse) {
    if (response.status.isSuccess()) return
    val body = runCatching { response.bodyAsText() }.getOrDefault("")
    val parsed = extractErrorMessage(body)
    val detail = parsed ?: body.take(700).ifBlank { response.status.description }
    throw ProviderException("HTTP ${response.status.value}: $detail")
}

private fun extractErrorMessage(body: String): String? {
    val root = runCatching {
        Json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject
    }.getOrNull() ?: return null
    val err = root["error"]
    if (err is kotlinx.serialization.json.JsonObject) {
        err.string("message")?.takeIf { it.isNotBlank() }?.let { return it }
    }
    if (err is kotlinx.serialization.json.JsonPrimitive && err.isString && err.content.isNotBlank()) {
        return err.content
    }
    return root.string("message")?.takeIf { it.isNotBlank() }
}

/** Yields each `data:` payload of a server-sent-event stream. */
internal fun HttpResponse.sseData(): Flow<String> = flow {
    val channel = bodyAsChannel()
    while (true) {
        val line = channel.readUTF8Line() ?: break
        if (line.isEmpty() || !line.startsWith("data:")) continue
        val payload = line.removePrefix("data:").trim()
        if (payload.isNotEmpty()) emit(payload)
    }
}

/**
 * Posts a streaming JSON body and runs [onData] for every SSE payload, closing
 * the connection afterwards.
 */
internal suspend fun streamSse(
    url: String,
    body: String,
    headers: Map<String, String> = emptyMap(),
    onData: suspend (String) -> Unit,
) {
    httpClient.preparePost(url) {
        contentType(ContentType.Application.Json)
        header(HttpHeaders.Accept, ContentType.Text.EventStream.toString())
        headers.forEach { (name, value) -> header(name, value) }
        setBody(body)
    }.execute { response ->
        ensureSuccess(response)
        response.sseData().collect { onData(it) }
    }
}

internal fun parseSseJson(payload: String): kotlinx.serialization.json.JsonObject? =
    runCatching {
        Json.parseToJsonElement(payload).let { it as? kotlinx.serialization.json.JsonObject }
    }.getOrNull()
