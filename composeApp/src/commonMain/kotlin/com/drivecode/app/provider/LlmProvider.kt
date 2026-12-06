package com.drivecode.app.provider

import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.Role
import com.drivecode.app.model.ToolCall
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A tool the model may call, with a JSON-schema parameter description. */
data class ToolSpec(
    val name: String,
    val description: String,
    val parameters: JsonObject,
)

data class LlmRequest(
    val messages: List<ChatMessage>,
    val systemPrompt: String,
    val tools: List<ToolSpec> = emptyList(),
)

sealed interface LlmEvent {
    data class Text(val delta: String) : LlmEvent

    /** A model's private reasoning, shown to the reader but never sent back. */
    data class Reasoning(val delta: String) : LlmEvent
    data class ToolCalls(val calls: List<ToolCall>) : LlmEvent
    data class Retry(val attempt: Int, val seconds: Long) : LlmEvent
    data class Usage(
        val inputTokens: Int,
        val outputTokens: Int,
        val cachedInputTokens: Int = 0,
        val reasoningTokens: Int = 0,
    ) : LlmEvent
    data class Done(val stopReason: String? = null) : LlmEvent
}

interface LlmProvider {
    fun stream(request: LlmRequest): Flow<LlmEvent>
}

class ProviderException(
    message: String,
    val statusCode: Int? = null,
    val retryAfterSeconds: Long? = null,
) : Exception(message)

internal fun textOf(element: JsonElement?): String? =
    (element as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.string(key: String): String? = textOf(this[key])

internal fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

internal fun jsonObjectOf(raw: String): JsonObject =
    runCatching { kotlinx.serialization.json.Json.parseToJsonElement(raw).jsonObject }.getOrNull()
        ?: buildJsonObject { }

internal fun JsonObjectBuilder.putString(key: String, value: String?) {
    if (value != null) put(key, value)
}

internal fun textBlock(text: String): JsonObject = buildJsonObject {
    put("type", "text")
    put("text", text)
}

internal fun emptyArray(): JsonArray = buildJsonArray { }

internal fun ChatMessage.isVisible(): Boolean =
    role != Role.SYSTEM && (content.isNotBlank() || toolCalls.isNotEmpty())
