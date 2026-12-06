package com.drivecode.app.chat

import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.Role
import com.drivecode.app.model.ToolCall
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ContextWindowTest {

    private fun turn(index: Int): List<ChatMessage> {
        val call = ToolCall(
            id = "call-$index",
            name = "read_file",
            argumentsJson = """{"path":"src/File$index.kt"}""",
        )
        return listOf(
            ChatMessage(id = "user-$index", role = Role.USER, content = "fix file $index"),
            ChatMessage(
                id = "assistant-$index",
                role = Role.ASSISTANT,
                content = "planning the change\n".repeat(90),
                toolCalls = listOf(call),
            ),
            ChatMessage(
                id = "tool-$index",
                role = Role.TOOL,
                content = "source line\n".repeat(300),
                toolName = "read_file",
                toolCallId = "call-$index",
            ),
        )
    }

    @Test
    fun trimmedTurnsLeaveADigestInFront() {
        val messages = (1..10).flatMap { turn(it) }
        val plan = ContextWindow.build(messages, "", 12_000)

        assertTrue(plan.info.dropped > 0)
        assertEquals("context-digest", plan.messages.first().id)
        assertEquals(Role.USER, plan.messages.first().role)
        val digest = plan.messages.first().content
        assertTrue(digest.contains("asked:"), digest)
        assertTrue(digest.contains("read_file"), digest)
        assertTrue(digest.contains("File"), digest)
        assertTrue(plan.info.used <= 12_000)
    }

    @Test
    fun theNewestTurnIsAlwaysKept() {
        val messages = (1..10).flatMap { turn(it) }
        val plan = ContextWindow.build(messages, "", 12_000)
        assertTrue(plan.messages.any { it.id == "user-10" })
        assertTrue(plan.messages.any { it.id == "tool-10" })
    }

    @Test
    fun aThreadThatFitsIsUntouched() {
        val messages = listOf(
            ChatMessage(id = "u1", role = Role.USER, content = "hello"),
            ChatMessage(id = "a1", role = Role.ASSISTANT, content = "hi"),
        )
        val plan = ContextWindow.build(messages, "system", 100_000)
        assertEquals(listOf("u1", "a1"), plan.messages.map { it.id })
        assertEquals(0, plan.info.dropped)
    }
}
