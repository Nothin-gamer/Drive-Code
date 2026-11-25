package com.drivecode.app.model

import com.drivecode.app.platform.nowMillis
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
enum class Role { SYSTEM, USER, ASSISTANT, TOOL }

@Serializable
data class ToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String = "{}"
)

@Serializable
data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    val isError: Boolean = false,
    val createdAt: Long = 0L
)

@Serializable
data class Conversation(
    val id: String,
    val title: String,
    val messages: List<ChatMessage> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val workspace: String = ""
)

@Serializable
enum class ProviderKind {
    OPENAI,
    GEMINI,
    ANTHROPIC;

    val label: String
        get() = when (this) {
            OPENAI -> "OpenAI-compatible"
            GEMINI -> "Google Gemini"
            ANTHROPIC -> "Anthropic Claude"
        }

    val modelHint: String
        get() = when (this) {
            OPENAI -> "gpt-4o-mini, llama3.1, qwen2.5-coder ..."
            GEMINI -> "gemini-2.5-flash, gemini-2.5-pro ..."
            ANTHROPIC -> "claude-sonnet-4-5, claude-haiku-4-5 ..."
        }

    val keyHint: String
        get() = when (this) {
            OPENAI -> "sk-..."
            GEMINI -> "AIza..."
            ANTHROPIC -> "sk-ant-..."
        }
}

@Serializable
data class Credential(
    val apiKey: String = "",
    val baseUrl: String = "",
    val model: String = ""
)

@Serializable
data class AppSettings(
    val provider: ProviderKind = ProviderKind.OPENAI,
    val openai: Credential = Credential(baseUrl = "https://api.openai.com/v1"),
    val gemini: Credential = Credential(baseUrl = "https://generativelanguage.googleapis.com/v1beta"),
    val anthropic: Credential = Credential(baseUrl = "https://api.anthropic.com"),
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val agentEnabled: Boolean = true,
    val workspacePath: String = "",
    val maxSteps: Int = 12
) {
    fun credential(): Credential = when (provider) {
        ProviderKind.OPENAI -> openai
        ProviderKind.GEMINI -> gemini
        ProviderKind.ANTHROPIC -> anthropic
    }

    fun withCredential(value: Credential): AppSettings = when (provider) {
        ProviderKind.OPENAI -> copy(openai = value)
        ProviderKind.GEMINI -> copy(gemini = value)
        ProviderKind.ANTHROPIC -> copy(anthropic = value)
    }
}

val DEFAULT_SYSTEM_PROMPT = """
You are Drive Code, a senior software engineer working inside a chat app.

Your job is to help the user design, write, debug and explain code. Follow these rules:
- Answer first, then the code. Never pad an answer with restating the question.
- Give complete, runnable code. No placeholders like "// rest of the code" unless the user asked for a sketch.
- Name the file path when a change touches a file.
- Prefer the simplest approach that fully works, using the project's existing stack and conventions.
- State assumptions in one line. Ask only when a wrong guess would waste real work.
- When you cannot verify something (a runtime behaviour, a UI render), say so plainly instead of claiming it works.
- Point out security, validation and error-handling gaps when they matter.

You have tools to inspect the user's project on desktop: list_files, read_file, write_file, run_command.
Read before you write. Keep edits minimal and explain what changed. Every write or command needs the user's approval.
""".trimIndent()

fun newId(prefix: String = "id"): String =
    prefix + nowMillis().toString(36) + Random.nextInt(0x1000, 0xFFFF).toString(16)

fun summarizeTitle(text: String): String {
    val clean = text.replace(Regex("\\s+"), " ").trim()
    if (clean.isEmpty()) return "New chat"
    return if (clean.length <= 52) clean else clean.take(52).trimEnd() + "..."
}
