package com.drivecode.app.provider

import com.drivecode.app.model.Role
import com.drivecode.app.model.ToolCall
import com.drivecode.app.model.newId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

class GeminiProvider(
    private val apiKey: String,
    baseUrl: String,
    private val model: String,
) : LlmProvider {

    private val endpoint: String = run {
        var root = baseUrl.trim().trimEnd('/')
        if (root.isEmpty()) root = "https://generativelanguage.googleapis.com"
        if (!root.contains("/v1beta") && !root.contains("/v1")) root = "$root/v1beta"
        "$root/models/$model:streamGenerateContent?alt=sse"
    }

    override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
        val payload = buildJsonObject {
            if (request.systemPrompt.isNotBlank()) {
                put("systemInstruction", buildJsonObject {
                    put("parts", buildJsonArray { addJsonObject { put("text", request.systemPrompt) } })
                })
            }
            put("contents", buildContents(request))
            if (request.tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    addJsonObject {
                        put("functionDeclarations", buildJsonArray {
                            request.tools.forEach { spec ->
                                addJsonObject {
                                    put("name", spec.name)
                                    put("description", spec.description)
                                    put("parameters", spec.parameters)
                                }
                            }
                        })
                    }
                })
            }
            put("generationConfig", buildJsonObject {
                put("temperature", 0.2)
            })
        }.toString()

        val calls = mutableListOf<ToolCall>()
        var stopReason: String? = null
        var inputTokens = 0
        var outputTokens = 0
        var cachedTokens = 0
        var reasoningTokens = 0

        streamSse(
            url = endpoint,
            body = payload,
            headers = mapOf("x-goog-api-key" to apiKey),
            onRetry = { attempt, seconds -> emit(LlmEvent.Retry(attempt, seconds)) },
        ) { data ->
            val chunk = parseSseJson(data) ?: return@streamSse
            chunk["error"]?.let { err ->
                val msg = runCatching { err.jsonObject.string("message") }.getOrNull()
                throw ProviderException("Provider error: ${msg ?: err.toString().take(400)}")
            }
            chunk["usageMetadata"]?.let { element ->
                val usage = runCatching { element.jsonObject }.getOrNull()
                if (usage != null) {
                    inputTokens = usage.int("promptTokenCount") ?: inputTokens
                    outputTokens = usage.int("candidatesTokenCount") ?: outputTokens
                    cachedTokens = usage.int("cachedContentTokenCount") ?: cachedTokens
                    reasoningTokens = usage.int("thoughtsTokenCount") ?: reasoningTokens
                }
            }
            val candidate = chunk["candidates"]?.let { runCatching { it.jsonArray.firstOrNull() }.getOrNull() }
                ?.jsonObject ?: return@streamSse

            candidate.string("finishReason")?.let { stopReason = it }
            val parts = candidate["content"]?.jsonObject?.get("parts")?.let {
                runCatching { it.jsonArray }.getOrNull()
            } ?: return@streamSse

            parts.forEach { part ->
                val obj = part.jsonObject
                val thought = obj["thought"]
                    ?.let { (it as? JsonPrimitive)?.booleanOrNull } == true
                obj.string("text")?.let { text ->
                    if (text.isNotEmpty()) {
                        emit(if (thought) LlmEvent.Reasoning(text) else LlmEvent.Text(text))
                    }
                }
                obj["functionCall"]?.jsonObject?.let { call ->
                    val name = call.string("name") ?: return@forEach
                    val id = call.string("id")?.takeIf { it.isNotBlank() } ?: newId("call")
                    val args = call["args"]?.toString()?.ifBlank { "{}" } ?: "{}"
                    calls += ToolCall(id = id, name = name, argumentsJson = args)
                }
            }
        }

        if (inputTokens > 0 || outputTokens > 0) {
            emit(LlmEvent.Usage(inputTokens, outputTokens, cachedTokens, reasoningTokens))
        }
        if (calls.isNotEmpty()) emit(LlmEvent.ToolCalls(calls))
        emit(LlmEvent.Done(stopReason))
    }

    private fun buildContents(request: LlmRequest): JsonArray {
        val turns = mutableListOf<GeminiTurn>()

        fun append(role: String, part: JsonObject) {
            val last = turns.lastOrNull()
            if (last != null && last.role == role) last.parts += part
            else turns += GeminiTurn(role, mutableListOf(part))
        }

        request.messages.forEach { message ->
            when (message.role) {
                Role.USER -> {
                    if (message.content.isNotBlank()) {
                        append("user", buildJsonObject { put("text", message.content) })
                    }
                    message.images.forEach { image ->
                        append(
                            "user",
                            buildJsonObject {
                                put("inlineData", buildJsonObject {
                                    put("mimeType", image.mimeType)
                                    put("data", image.base64)
                                })
                            },
                        )
                    }
                }

                Role.TOOL -> append(
                    "user",
                    buildJsonObject {
                        put("functionResponse", buildJsonObject {
                            put("name", message.toolName ?: "tool")
                            put(
                                "response",
                                buildJsonObject {
                                    if (message.isError) put("error", message.content)
                                    else put("result", message.content)
                                },
                            )
                        })
                    },
                )

                Role.ASSISTANT -> {
                    if (message.content.isNotBlank()) {
                        append("model", buildJsonObject { put("text", message.content) })
                    }
                    message.toolCalls.forEach { call ->
                        append(
                            "model",
                            buildJsonObject {
                                put("functionCall", buildJsonObject {
                                    put("name", call.name)
                                    put("args", jsonObjectOf(call.argumentsJson))
                                })
                            },
                        )
                    }
                }

                Role.SYSTEM -> Unit
            }
        }

        return buildJsonArray {
            turns.forEach { turn ->
                addJsonObject {
                    put("role", turn.role)
                    put("parts", buildJsonArray { turn.parts.forEach { add(it) } })
                }
            }
        }
    }
}

private data class GeminiTurn(val role: String, val parts: MutableList<JsonObject>)
