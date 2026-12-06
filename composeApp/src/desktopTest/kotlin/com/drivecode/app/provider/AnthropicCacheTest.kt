package com.drivecode.app.provider

import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.Role
import com.drivecode.app.model.ToolCall
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnthropicCacheTest {

    private fun message(
        role: Role,
        text: String = "",
        toolCalls: List<ToolCall> = emptyList(),
        toolCallId: String? = null,
    ) = ChatMessage(
        id = "m-${role.name}-${text.hashCode()}",
        role = role,
        content = text,
        toolCalls = toolCalls,
        toolCallId = toolCallId,
    )

    private fun cacheType(block: JsonObject): String? =
        block["cache_control"]?.jsonObject?.get("type")?.jsonPrimitive?.content

    private val history = listOf(
        message(Role.USER, "look at the build"),
        message(
            Role.ASSISTANT,
            "reading",
            toolCalls = listOf(ToolCall(id = "c1", name = "read_file", argumentsJson = "{}")),
        ),
        message(Role.TOOL, "gradle output", toolCallId = "c1"),
        message(Role.USER, "now fix it"),
    )

    @Test
    fun marksSystemPromptForCaching() {
        val body = anthropicRequestBody(
            model = "claude",
            systemPrompt = "You are a coding agent.",
            messages = history,
            tools = emptyList(),
        )
        val system = body["system"] as JsonArray
        assertEquals("text", system[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("ephemeral", cacheType(system[0].jsonObject))
    }

    @Test
    fun marksOnlyTheNewestTurns() {
        val turns = buildTurns(history)
        // user, assistant+tool result merged, user
        assertEquals(3, turns.size)

        val last = turns[2].jsonObject
        val lastBlocks = last["content"] as JsonArray
        assertEquals("ephemeral", cacheType(lastBlocks.last().jsonObject))

        val middle = turns[1].jsonObject
        val middleBlocks = middle["content"] as JsonArray
        assertEquals("ephemeral", cacheType(middleBlocks.last().jsonObject))

        val first = turns[0].jsonObject
        val firstBlocks = first["content"] as JsonArray
        assertNull(cacheType(firstBlocks.last().jsonObject))
    }

    @Test
    fun keepsToolSchemasAndRoles() {
        val body = anthropicRequestBody(
            model = "claude",
            systemPrompt = "",
            messages = history,
            tools = listOf(
                ToolSpec(
                    name = "read_file",
                    description = "read",
                    parameters = buildJsonObject { put("type", "object") },
                )
            ),
        )
        assertTrue(body["system"] == null)
        val tools = body["tools"] as JsonArray
        assertEquals("read_file", tools[0].jsonObject["name"]?.jsonPrimitive?.content)
        val turns = body["messages"] as JsonArray
        assertEquals("user", turns[0].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("assistant", turns[1].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("user", turns[2].jsonObject["role"]?.jsonPrimitive?.content)
    }
}
