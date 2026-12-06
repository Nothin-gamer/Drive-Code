package com.drivecode.app.provider

import com.drivecode.app.model.Role
import com.drivecode.app.model.ToolCall
import com.drivecode.app.model.isLocalBaseUrl
import com.drivecode.app.model.newId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Works with any OpenAI-compatible `/chat/completions` endpoint: hosted APIs,
 * proxies, and local servers such as Ollama or LM Studio.
 */
class OpenAiProvider(
    private val apiKey: String,
    baseUrl: String,
    private val model: String,
) : LlmProvider {

    private val endpoint: String = run {
        val trimmed = baseUrl.trim().trimEnd('/').ifEmpty { "https://api.openai.com/v1" }
        if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
    }

    // Ask hosted endpoints for a usage block. Local servers often reject the field.
    private val includeUsage: Boolean =
        baseUrl.trim().startsWith("https://", ignoreCase = true) && !isLocalBaseUrl(baseUrl)

    override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
        val payload = buildJsonObject {
            put("model", model)
            put("stream", true)
            if (includeUsage) {
                put("stream_options", buildJsonObject { put("include_usage", true) })
            }
            put("messages", buildMessages(request))
            if (request.tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    request.tools.forEach { spec ->
                        addJsonObject {
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", spec.name)
                                put("description", spec.description)
                                put("parameters", spec.parameters)
                            })
                        }
                    }
                })
            }
        }.toString()

        val headers = buildMap {
            if (apiKey.isNotBlank()) put("Authorization", "Bearer $apiKey")
        }

        val calls = LinkedHashMap<Int, OpenAiCallAccumulator>()
        var stopReason: String? = null

        streamSse(
            url = endpoint,
            body = payload,
            headers = headers,
            onRetry = { attempt, seconds -> emit(LlmEvent.Retry(attempt, seconds)) },
        ) { data ->
            if (data == "[DONE]") return@streamSse
            val chunk = parseSseJson(data) ?: return@streamSse
            chunk["error"]?.let { err ->
                throw ProviderException(errorMessage(err))
            }
            chunk["usage"]?.let { element ->
                val usage = runCatching { element.jsonObject }.getOrNull()
                if (usage != null) {
                    val input = usage.int("prompt_tokens") ?: 0
                    val output = usage.int("completion_tokens") ?: 0
                    val cached = usage["prompt_tokens_details"]
                        ?.let { runCatching { it.jsonObject.int("cached_tokens") }.getOrNull() } ?: 0
                    val reasoning = usage["completion_tokens_details"]
                        ?.let { runCatching { it.jsonObject.int("reasoning_tokens") }.getOrNull() } ?: 0
                    if (input > 0 || output > 0) {
                        emit(LlmEvent.Usage(input, output, cached, reasoning))
                    }
                }
            }
            val choice = chunk["choices"]?.let { runCatching { it.jsonArray.firstOrNull() }.getOrNull() }
                ?.jsonObject ?: return@streamSse

            choice.string("finish_reason")?.let { stopReason = it }
            val delta = choice["delta"]?.jsonObject ?: return@streamSse

            delta.string("content")?.let { text ->
                if (text.isNotEmpty()) emit(LlmEvent.Text(text))
            }

            (delta.string("reasoning_content") ?: delta.string("reasoning"))?.let { text ->
                if (text.isNotEmpty()) emit(LlmEvent.Reasoning(text))
            }

            delta["tool_calls"]?.let { element ->
                val array = runCatching { element.jsonArray }.getOrNull() ?: return@let
                array.forEach { item ->
                    val call = item.jsonObject
                    val index = call.int("index") ?: 0
                    val acc = calls.getOrPut(index) { OpenAiCallAccumulator() }
                    call.string("id")?.let { if (it.isNotBlank()) acc.id = it }
                    val fn = call["function"]?.jsonObject
                    fn?.string("name")?.let { if (it.isNotBlank()) acc.name = it }
                    fn?.string("arguments")?.let { acc.arguments.append(it) }
                }
            }
        }

        if (calls.isNotEmpty()) {
            emit(
                LlmEvent.ToolCalls(
                    calls.entries.sortedBy { it.key }.map { (_, acc) ->
                        ToolCall(
                            id = acc.id.ifBlank { newId("call") },
                            name = acc.name,
                            argumentsJson = acc.arguments.toString().ifBlank { "{}" },
                        )
                    }
                )
            )
        }
        emit(LlmEvent.Done(stopReason))
    }

    private fun buildMessages(request: LlmRequest): JsonArray = buildJsonArray {
        if (request.systemPrompt.isNotBlank()) {
            addJsonObject {
                put("role", "system")
                put("content", request.systemPrompt)
            }
        }
        request.messages.forEach { message ->
            when (message.role) {
                Role.USER -> addJsonObject {
                    put("role", "user")
                    if (message.images.isEmpty()) {
                        put("content", message.content)
                    } else {
                        put("content", buildJsonArray {
                            if (message.content.isNotBlank()) {
                                addJsonObject {
                                    put("type", "text")
                                    put("text", message.content)
                                }
                            }
                            message.images.forEach { image ->
                                addJsonObject {
                                    put("type", "image_url")
                                    put("image_url", buildJsonObject {
                                        put("url", "data:${image.mimeType};base64,${image.base64}")
                                    })
                                }
                            }
                        })
                    }
                }

                Role.ASSISTANT -> addJsonObject {
                    put("role", "assistant")
                    if (message.content.isBlank()) put("content", JsonNull) else put("content", message.content)
                    if (message.toolCalls.isNotEmpty()) {
                        put("tool_calls", buildJsonArray {
                            message.toolCalls.forEach { call ->
                                addJsonObject {
                                    put("id", call.id)
                                    put("type", "function")
                                    put("function", buildJsonObject {
                                        put("name", call.name)
                                        put("arguments", call.argumentsJson.ifBlank { "{}" })
                                    })
                                }
                            }
                        })
                    }
                }

                Role.TOOL -> addJsonObject {
                    put("role", "tool")
                    put("tool_call_id", message.toolCallId ?: "")
                    put("content", message.content.ifBlank { "(no output)" })
                }

                Role.SYSTEM -> Unit
            }
        }
    }

    private fun errorMessage(element: kotlinx.serialization.json.JsonElement): String {
        val obj = runCatching { element.jsonObject }.getOrNull()
        val msg = obj?.string("message")
            ?: obj?.get("error")?.let { runCatching { it.jsonObject.string("message") }.getOrNull() }
        return msg?.takeIf { it.isNotBlank() } ?: element.toString().take(400)
    }
}

private class OpenAiCallAccumulator {
    var id: String = ""
    var name: String = ""
    val arguments = StringBuilder()
}
