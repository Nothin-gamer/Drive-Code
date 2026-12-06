package com.drivecode.app.provider

import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.Role
import com.drivecode.app.model.ToolCall
import com.drivecode.app.model.newId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

class AnthropicProvider(
    private val apiKey: String,
    baseUrl: String,
    private val model: String,
) : LlmProvider {

    private val endpoint: String = run {
        val trimmed = baseUrl.trim().trimEnd('/').ifEmpty { "https://api.anthropic.com" }
        when {
            trimmed.endsWith("/messages") -> trimmed
            trimmed.endsWith("/v1") -> "$trimmed/messages"
            else -> "$trimmed/v1/messages"
        }
    }

    override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
        val payload = anthropicRequestBody(
            model = model,
            systemPrompt = request.systemPrompt,
            messages = request.messages,
            tools = request.tools,
        ).toString()

        val calls = LinkedHashMap<Int, AnthropicCallAccumulator>()
        var stopReason: String? = null
        var inputTokens = 0
        var outputTokens = 0
        var cachedInputTokens = 0

        streamSse(
            url = endpoint,
            body = payload,
            headers = mapOf(
                "x-api-key" to apiKey,
                "anthropic-version" to "2023-06-01",
            ),
            onRetry = { attempt, seconds -> emit(LlmEvent.Retry(attempt, seconds)) },
        ) { data ->
            val event = parseSseJson(data) ?: return@streamSse
            when (event.string("type")) {
                "message_start" -> {
                    val usage = event["message"]?.jsonObject?.get("usage")?.jsonObject
                    if (usage != null) {
                        // Cached and cache-writing tokens are prompt tokens too.
                        val read = usage.int("cache_read_input_tokens") ?: 0
                        val created = usage.int("cache_creation_input_tokens") ?: 0
                        cachedInputTokens = read
                        inputTokens = (usage.int("input_tokens") ?: inputTokens) + read + created
                        outputTokens = usage.int("output_tokens") ?: outputTokens
                    }
                }

                "content_block_start" -> {
                    val index = event.int("index") ?: 0
                    val block = event["content_block"]?.jsonObject
                    if (block?.string("type") == "tool_use") {
                        calls[index] = AnthropicCallAccumulator(
                            id = block.string("id") ?: "",
                            name = block.string("name") ?: "",
                        )
                    }
                }

                "content_block_delta" -> {
                    val index = event.int("index") ?: 0
                    val delta = event["delta"]?.jsonObject ?: return@streamSse
                    when (delta.string("type")) {
                        "text_delta" -> {
                            val text = delta.string("text")
                            if (!text.isNullOrEmpty()) emit(LlmEvent.Text(text))
                        }

                        "input_json_delta" -> {
                            val partial = delta.string("partial_json") ?: ""
                            calls.getOrPut(index) { AnthropicCallAccumulator() }.arguments.append(partial)
                        }

                        "thinking_delta" -> {
                            val thought = delta.string("thinking") ?: ""
                            if (thought.isNotEmpty()) emit(LlmEvent.Reasoning(thought))
                        }
                    }
                }

                "message_delta" -> {
                    stopReason = event["delta"]?.jsonObject?.string("stop_reason")
                    event["usage"]?.jsonObject?.let { usage ->
                        outputTokens = usage.int("output_tokens") ?: outputTokens
                    }
                }

                "error" -> {
                    val message = event["error"]?.jsonObject?.string("message")
                    throw ProviderException("Provider error: ${message ?: data.take(300)}")
                }
            }
        }

        if (inputTokens > 0 || outputTokens > 0) {
            emit(LlmEvent.Usage(inputTokens, outputTokens, cachedInputTokens))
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
}

/**
 * Body for a messages request. The system prompt and the newest two turns carry
 * cache breakpoints, so a long thread reads its shared prefix from the cache on
 * later steps instead of paying for it again.
 */
internal fun anthropicRequestBody(
    model: String,
    systemPrompt: String,
    messages: List<ChatMessage>,
    tools: List<ToolSpec>,
    maxTokens: Int = 8192,
): JsonObject = buildJsonObject {
    put("model", model)
    put("max_tokens", maxTokens)
    put("stream", true)
    if (systemPrompt.isNotBlank()) {
        put("system", buildJsonArray {
            addJsonObject {
                put("type", "text")
                put("text", systemPrompt)
                put("cache_control", cacheMark())
            }
        })
    }
    put("messages", buildTurns(messages))
    if (tools.isNotEmpty()) {
        put("tools", buildJsonArray {
            tools.forEach { spec ->
                addJsonObject {
                    put("name", spec.name)
                    put("description", spec.description)
                    put("input_schema", spec.parameters)
                }
            }
        })
    }
}

private fun cacheMark(): JsonObject = buildJsonObject { put("type", "ephemeral") }

internal fun buildTurns(messages: List<ChatMessage>): JsonArray {
    val turns = mutableListOf<AnthropicTurn>()

    fun append(role: String, block: JsonObject) {
        val last = turns.lastOrNull()
        if (last != null && last.role == role) last.blocks += block
        else turns += AnthropicTurn(role, mutableListOf(block))
    }

    messages.forEach { message ->
        when (message.role) {
            Role.USER -> {
                if (message.content.isNotBlank()) append("user", textBlock(message.content))
                message.images.forEach { image ->
                    append(
                        "user",
                        buildJsonObject {
                            put("type", "image")
                            put("source", buildJsonObject {
                                put("type", "base64")
                                put("media_type", image.mimeType)
                                put("data", image.base64)
                            })
                        },
                    )
                }
            }

            Role.TOOL -> append(
                "user",
                buildJsonObject {
                    put("type", "tool_result")
                    put("tool_use_id", message.toolCallId ?: "")
                    if (message.isError) {
                        put("content", "Error: ${message.content}")
                        put("is_error", true)
                    } else {
                        put("content", message.content.ifBlank { "(no output)" })
                    }
                },
            )

            Role.ASSISTANT -> {
                if (message.content.isNotBlank()) append("assistant", textBlock(message.content))
                message.toolCalls.forEach { call ->
                    append(
                        "assistant",
                        buildJsonObject {
                            put("type", "tool_use")
                            put("id", call.id)
                            put("name", call.name)
                            put("input", jsonObjectOf(call.argumentsJson))
                        },
                    )
                }
            }

            Role.SYSTEM -> Unit
        }
    }

    // Three breakpoints at most, the older one letting the next request read the
    // cached prefix rather than writing it again.
    turns.takeLast(2).forEach { turn ->
        val index = turn.blocks.lastIndex
        if (index >= 0) {
            turn.blocks[index] = JsonObject(
                turn.blocks[index].toMutableMap().apply { put("cache_control", cacheMark()) }
            )
        }
    }

    return buildJsonArray {
        turns.forEach { turn ->
            addJsonObject {
                put("role", turn.role)
                put("content", buildJsonArray { turn.blocks.forEach { add(it) } })
            }
        }
    }
}

private data class AnthropicTurn(val role: String, val blocks: MutableList<JsonObject>)

private class AnthropicCallAccumulator(val id: String = "", val name: String = "") {
    val arguments = StringBuilder()
}
