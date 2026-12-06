package com.drivecode.app.chat

import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.Role
import com.drivecode.app.tools.Tools

/**
 * How much of the model's window the thread takes, and what had to be left out
 * to keep the next request inside it.
 */
data class ContextInfo(
    val limit: Int = 0,
    val used: Int = 0,
    val reserve: Int = 0,
    val messages: Int = 0,
    /** Messages kept in the chat but not sent with requests. */
    val archived: Int = 0,
    val stubbed: Int = 0,
    val dropped: Int = 0,
    val lastInput: Int = 0,
    val lastOutput: Int = 0,
    val totalInput: Long = 0L,
    val totalOutput: Long = 0L,
    val totalCached: Long = 0L,
    val totalReasoning: Long = 0L,
    val compactions: Int = 0,
    val lastCompaction: String = "",
    val measured: Boolean = false,
) {
    val free: Int get() = (limit - used).coerceAtLeast(0)

    val fraction: Float
        get() = if (limit <= 0) 0f else (used.toFloat() / limit).coerceIn(0f, 1f)

    val percent: Int get() = (fraction * 100).toInt()

    /** Where the next request starts leaving thread content out. */
    val compactAt: Int get() = (limit - reserve).coerceAtLeast(0)

    val threadTotal: Long get() = totalInput + totalOutput
}

data class ContextPlan(val messages: List<ChatMessage>, val info: ContextInfo)

/**
 * Keeps a thread inside the model window without losing the current turn.
 *
 * The order of attack is: shorten the oldest tool output first (the model can
 * re-run a tool if it needs the text again), then leave out whole old turns.
 * A turn always starts at a user message, so the trimmed history still begins
 * with one and assistant tool calls stay paired with their results.
 */
object ContextWindow {

    /** Tokens left for the reply so the request itself does not hit the ceiling. */
    const val RESERVE_TOKENS = 8_000

    /** Window used when Settings leaves the field empty: one million tokens. */
    const val AUTO_LIMIT = 1_000_000

    private const val MIN_BUDGET = 2_000
    private const val RECENT_TOOL_KEEP = 4
    private const val STUB_AFTER_CHARS = 400
    private const val DIGEST_LINES = 12
    private const val DIGEST_CHARS = 1_400
    private const val DIGEST_ID = "context-digest"

    /** Rough size of a string: about four characters per token. */
    fun estimateTokens(text: String): Int =
        if (text.isEmpty()) 0 else (text.length + 3) / 4

    fun estimateMessage(message: ChatMessage): Int {
        var total = estimateTokens(message.content)
        // Vision input is priced per image, not by the base64 length.
        total += message.images.size * 1_000
        message.toolCalls.forEach { call ->
            total += estimateTokens(call.name) + estimateTokens(call.argumentsJson)
        }
        return total + 4
    }

    fun build(
        messages: List<ChatMessage>,
        systemPrompt: String,
        limit: Int,
        reserve: Int = RESERVE_TOKENS,
    ): ContextPlan {
        val systemTokens = estimateTokens(systemPrompt)
        val budget = (limit - reserve - systemTokens).coerceAtLeast(MIN_BUDGET)
        val full = messages.sumOf { estimateMessage(it) }
        if (full <= budget) {
            return ContextPlan(
                messages = messages,
                info = ContextInfo(
                    limit = limit,
                    used = systemTokens + full,
                    reserve = reserve,
                    messages = messages.size,
                ),
            )
        }

        val trimmed = messages.toMutableList()
        var stubbed = 0
        val toolIndexes = messages.indices.filter { messages[it].role == Role.TOOL }

        fun sizeOf(list: List<ChatMessage>): Int = list.sumOf { estimateMessage(it) }
        fun stub(index: Int): Boolean {
            val message = trimmed[index]
            if (message.content.length <= STUB_AFTER_CHARS) return false
            trimmed[index] = message.copy(content = stubFor(message))
            stubbed++
            return true
        }

        // Stage one: shorten old tool output, newest few untouched.
        for (index in toolIndexes.dropLast(RECENT_TOOL_KEEP)) {
            if (systemTokens + sizeOf(trimmed) <= budget) break
            stub(index)
        }

        // A single large turn can still overflow; shorten all but the last result.
        if (systemTokens + sizeOf(trimmed) > budget) {
            for (index in toolIndexes.takeLast(RECENT_TOOL_KEEP).dropLast(1).asReversed()) {
                if (systemTokens + sizeOf(trimmed) <= budget) break
                stub(index)
            }
        }

        var dropped = 0
        var kept: List<ChatMessage> = trimmed
        val removed = mutableListOf<ChatMessage>()
        if (systemTokens + sizeOf(trimmed) > budget) {
            // Stage two: leave out the oldest turns, never the newest one.
            val turns = splitTurns(trimmed).toMutableList()
            while (turns.size > 1 && systemTokens + turns.sumOf { turn -> sizeOf(turn) } > budget) {
                removed += turns.removeAt(0)
                dropped++
            }
            kept = turns.flatten()
        }

        // A short list of what the left-out turns did keeps the thread coherent
        // without carrying their full text.
        val digest = if (removed.isEmpty()) null else compactionDigest(removed)
        val outgoing = if (digest == null) kept else listOf(digest) + kept

        return ContextPlan(
            messages = outgoing,
            info = ContextInfo(
                limit = limit,
                used = systemTokens + sizeOf(outgoing),
                reserve = reserve,
                messages = outgoing.size,
                stubbed = stubbed,
                dropped = dropped,
            ),
        )
    }

    /** One user turn naming the prompts and tools the window no longer holds. */
    private fun compactionDigest(messages: List<ChatMessage>): ChatMessage? {
        val lines = LinkedHashSet<String>()
        messages.forEach { message ->
            when (message.role) {
                Role.USER -> message.content.lineSequence()
                    .firstOrNull { it.isNotBlank() }
                    ?.let { lines += "- asked: " + it.trim().take(90) }

                Role.ASSISTANT -> message.toolCalls.forEach { call ->
                    lines += "- " + call.name + ": " + Tools.describe(call).removePrefix(call.name).trim().take(110)
                }

                else -> Unit
            }
        }
        if (lines.isEmpty()) return null
        val body = lines.toList().takeLast(DIGEST_LINES).joinToString("\n")
        return ChatMessage(
            id = DIGEST_ID,
            role = Role.USER,
            content = ("Earlier turns left out to fit the window; they were already handled, " +
                "so do not repeat them and do not ask about them again:\n" + body).take(DIGEST_CHARS),
        )
    }

    private fun stubFor(message: ChatMessage): String {
        val name = message.toolName ?: "tool"
        val summary = message.toolSummary.ifBlank { "result" }
        return "[Earlier $name output removed to save space: $summary, ${message.content.length} characters]"
    }

    private fun splitTurns(messages: List<ChatMessage>): List<List<ChatMessage>> {
        val turns = mutableListOf<MutableList<ChatMessage>>()
        messages.forEach { message ->
            if (message.role == Role.USER || turns.isEmpty()) {
                turns += mutableListOf(message)
            } else {
                turns.last() += message
            }
        }
        return turns
    }
}

/** Short form for meters: 980, 12.3k, 1M. */
fun formatTokens(tokens: Long): String = when {
    tokens >= 1_000_000 -> shortNumber(tokens / 1_000_000.0, false) + "M"
    tokens >= 1_000 -> shortNumber(tokens / 1_000.0, false) + "k"
    else -> tokens.toString()
}

fun formatTokens(tokens: Int): String = formatTokens(tokens.toLong())

/** Window header: 980, 128k, 1.0m. */
fun formatWindow(tokens: Long): String = when {
    tokens >= 1_000_000 -> shortNumber(tokens / 1_000_000.0, true) + "m"
    tokens >= 1_000 -> shortNumber(tokens / 1_000.0, false) + "k"
    else -> tokens.toString()
}

fun formatWindow(tokens: Int): String = formatWindow(tokens.toLong())

/** Usage rows: 980, 16k, 4.7m. */
fun formatUsage(tokens: Long): String = when {
    tokens >= 1_000_000 -> shortNumber(tokens / 1_000_000.0, false) + "m"
    tokens >= 1_000 -> shortNumber(tokens / 1_000.0, false) + "k"
    else -> tokens.toString()
}

fun formatUsage(tokens: Int): String = formatUsage(tokens.toLong())

private fun shortNumber(value: Double, alwaysDecimal: Boolean): String {
    val scaled = (value * 10).toLong()
    val whole = scaled / 10
    val decimal = scaled % 10
    return if (!alwaysDecimal && decimal == 0L) whole.toString() else "$whole.$decimal"
}
