package com.drivecode.app.model

import com.drivecode.app.util.AppJson
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatMessageCompatTest {

    @Test
    fun chatSavedBeforeReasoningStillDecodes() {
        val old = """{"id":"m1","role":"ASSISTANT","content":"hello"}"""
        val message = AppJson.decodeFromString<ChatMessage>(old)
        assertEquals("hello", message.content)
        assertEquals("", message.reasoning)
    }

    @Test
    fun reasoningSurvivesASaveAndLoad() {
        val message = ChatMessage(
            id = "m2",
            role = Role.ASSISTANT,
            content = "answer",
            reasoning = "weighing two options",
        )
        val decoded = AppJson.decodeFromString<ChatMessage>(AppJson.encodeToString(message))
        assertEquals("weighing two options", decoded.reasoning)
        assertEquals("answer", decoded.content)
    }
}
