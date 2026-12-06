package com.drivecode.app.model

import com.drivecode.app.platform.nowMillis
import com.drivecode.app.remote.DEFAULT_REMOTE_PORT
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
data class ImageAttachment(
    val id: String,
    val mimeType: String = "image/png",
    val base64: String,
    val name: String = "image",
) {
    /** Decoded size, used for the chip label. */
    val byteCount: Int get() = (base64.length * 3) / 4
}

/** Keeps a single message small enough to store and send over the phone link. */
const val MAX_IMAGES_PER_MESSAGE = 2
const val MAX_IMAGE_BASE64 = 1_400_000

@Serializable
data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String = "",
    /** Reasoning a model streamed for this message, kept for reading only. */
    val reasoning: String = "",
    val images: List<ImageAttachment> = emptyList(),
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolSummary: String = "",
    val isError: Boolean = false,
    val createdAt: Long = 0L
)

/** One step of the agent's plan for a chat. */
@Serializable
data class TodoItem(
    val content: String,
    /** pending, active or done; unknown values fall back to pending. */
    val status: String = TODO_PENDING,
) {
    val isDone: Boolean get() = status == TODO_DONE
    val isActive: Boolean get() = status == TODO_ACTIVE
}

@Serializable
data class Conversation(
    val id: String,
    val title: String,
    val messages: List<ChatMessage> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val workspace: String = "",
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val cachedInputTokens: Long = 0L,
    val reasoningOutputTokens: Long = 0L,
    val lastInputTokens: Int = 0,
    val lastOutputTokens: Int = 0,
    val compactions: Int = 0,
    val lastCompaction: String = "",
    /** Leading messages kept in the chat but left out of model requests. */
    val compactedMessages: Int = 0,
    /** The plan the agent last reported for this chat. */
    val todos: List<TodoItem> = emptyList(),
)

const val TODO_PENDING = "pending"
const val TODO_ACTIVE = "active"
const val TODO_DONE = "done"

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

    val shortLabel: String
        get() = when (this) {
            OPENAI -> "OpenAI"
            GEMINI -> "Gemini"
            ANTHROPIC -> "Claude"
        }

    val modelHint: String
        get() = when (this) {
            OPENAI -> "gpt-4o-mini, llama3.1, qwen2.5-coder ..."
            GEMINI -> "gemini-2.5-flash, gemini-2.5-pro ..."
            ANTHROPIC -> "claude-sonnet-4-5, claude-haiku-4-5 ..."
        }

    val keyHint: String
        get() = when (this) {
            OPENAI -> "sk-... (optional for localhost)"
            GEMINI -> "AIza..."
            ANTHROPIC -> "sk-ant-..."
        }

    val defaultBaseUrl: String
        get() = when (this) {
            OPENAI -> "https://api.openai.com/v1"
            GEMINI -> "https://generativelanguage.googleapis.com/v1beta"
            ANTHROPIC -> "https://api.anthropic.com"
        }

    val modelPresets: List<String>
        get() = when (this) {
            OPENAI -> listOf("gpt-4.1", "gpt-4o-mini", "o4-mini", "qwen2.5-coder")
            GEMINI -> listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash")
            ANTHROPIC -> listOf("claude-sonnet-4-5", "claude-haiku-4-5", "claude-opus-4-1")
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
    /** Adds the project's own AGENTS.md to the system prompt. */
    val useProjectInstructions: Boolean = true,
    val agentEnabled: Boolean = true,
    /** Runs the tool servers listed in `.drivecode/mcp.json`; off until asked for. */
    val mcpEnabled: Boolean = false,
    val workspacePath: String = "",
    val recentWorkspaces: List<String> = emptyList(),
    val maxSteps: Int = 12,
    /** Exact command lines that run without asking again. */
    val allowedCommands: List<String> = emptyList(),
    /** 0 uses the 1M default; anything else is the window used for the meter. */
    val contextLimit: Int = 0,
    val phoneControlEnabled: Boolean = false,
    val phoneControlPort: Int = DEFAULT_REMOTE_PORT,
    val phoneControlCode: String = "",
    val remoteHost: String = "",
    val remoteCode: String = "",
    /** Optional read-only token for the private release feed. */
    val githubToken: String = "",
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

You have tools to inspect and edit the user's project on desktop: list_files, glob, search_files, code_search, read_file, read_files, edit_file, write_file, apply_patch, run_command, write_todos, read_url, find_files, spawn_agent, ask_user.
Use glob to locate files by name, code_search for regular expressions, and read_files when several paths are already known.
Read or search before you write. Prefer edit_file for surgical changes to existing files instead of rewriting the whole file with write_file. Keep edits minimal and explain what changed. Every write, edit, or command needs the user's approval, except a command the user chose to always allow; that exact line runs without asking again.
When the user points at documentation or an error page you cannot see, call read_url for it instead of guessing what it says. It only reaches public http and https addresses.
When you do not know where something lives in a large project, call find_files with the behaviour you are after before guessing paths; it returns a short ranked list to read.
When answering a question of your own needs many reads and searches, call spawn_agent with one self-contained question instead of doing them here: the helper reads the project by itself and returns a short answer with the paths it used, so this thread stays small. It cannot edit files, run commands or open links, so keep every write in this thread.
When a change spans several places or several files, send one apply_patch instead of a series of write_file calls. Use *** Update File: with @@ hunks whose context lines are copied exactly from read_file, *** Add File: for new files and *** Delete File: to remove one, all inside *** Begin Patch and *** End Patch.
When the next step truly depends on the user's choice (which of two files to change, which approach to take, a value only they know), call ask_user with one clear question and up to four short options; the turn pauses and the answer comes back as the tool result. Do not use it for questions you can answer yourself or for choices you can undo later.
When a task needs more than two or three steps, call write_todos with the short plan first and send the whole list again after each step finishes, marking one item active at a time and the finished ones done. Keep the plan to the steps that matter, and skip it for small answers.
""".trimIndent()

fun newId(prefix: String = "id"): String =
    prefix + nowMillis().toString(36) + Random.nextInt(0x1000, 0xFFFF).toString(16)

fun summarizeTitle(text: String): String {
    val clean = text.replace(Regex("\\s+"), " ").trim()
    if (clean.isEmpty()) return "New chat"
    return if (clean.length <= 52) clean else clean.take(52).trimEnd() + "..."
}

fun isLocalBaseUrl(url: String): Boolean {
    val lower = url.trim().lowercase()
    return lower.startsWith("http://localhost") ||
        lower.startsWith("http://127.0.0.1") ||
        lower.startsWith("http://0.0.0.0") ||
        lower.startsWith("http://[::1]") ||
        lower.startsWith("https://localhost") ||
        lower.startsWith("https://127.0.0.1")
}
