package com.drivecode.app.chat

import com.drivecode.app.model.ToolCall
import com.drivecode.app.tools.ToolResult
import com.drivecode.app.tools.Tools
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Stops one turn from circling on the same tool call. A call is remembered by its
 * name and arguments: it may run twice, and a third time only after a write or a
 * command changed something in between. That keeps a model that misreads a result
 * from spending the whole step budget on the same repeat.
 *
 * A call that keeps failing is handled separately: once it has failed twice with the
 * same error, the agent is told to change approach instead of sending it again.
 */
class TurnGuard {
    private data class Entry(
        val count: Int,
        val epoch: Int,
        val error: String? = null,
        val sameFailures: Int = 0,
    )

    private val entries = mutableMapOf<String, Entry>()
    private var epoch = 0

    /** A refusal message when this exact call has already run twice unchanged. */
    fun check(call: ToolCall): String? {
        val entry = entries[call.fingerprint()] ?: return null
        if (entry.epoch != epoch || entry.count < 2) return null
        val error = entry.error
        if (error != null && entry.sameFailures >= FAILURES_BEFORE_SWITCH) {
            return "This exact ${call.name} call already failed ${entry.sameFailures} times with the same error: " +
                clipError(error) + ". Change approach instead of repeating it: fix the cause, " +
                "use a different tool or a different path, or say what blocks you."
        }
        return "This exact ${call.name} call already ran ${entry.count} times and nothing changed since. " +
            "Use the earlier result or take a different step."
    }

    /** Remembers a call that ran; a successful change lets later reads run again. */
    fun record(call: ToolCall, result: ToolResult) {
        val key = call.fingerprint()
        val previous = entries[key]?.takeIf { it.epoch == epoch }
        val count = (previous?.count ?: 0) + 1
        val error = if (result.isError) errorSignature(result.output) else null
        val sameFailures = when {
            error == null -> 0
            previous != null && previous.error == error -> previous.sameFailures + 1
            else -> 1
        }
        entries[key] = Entry(count, epoch, error, sameFailures)
        if (!result.isError && call.name in Tools.changeNames) epoch++
    }

    /**
     * A line to put after the failing output once this exact call has failed the same
     * way twice, so the model is told to change approach before it repeats it.
     */
    fun recoveryHint(call: ToolCall, result: ToolResult): String? {
        if (!result.isError) return null
        val entry = entries[call.fingerprint()] ?: return null
        if (entry.epoch != epoch || entry.sameFailures != FAILURES_BEFORE_SWITCH) return null
        return "This ${call.name} call has now failed twice with the same error. " +
            "Do not send it again: change approach instead, by fixing the cause, " +
            "trying a different tool or path, or saying what blocks you."
    }
}

private fun ToolCall.fingerprint(): String = "$name|" + canonicalArguments(argumentsJson)

/** The same failure reads the same even when its output wraps differently. */
private fun errorSignature(output: String): String =
    output.trim().replace(Regex("\\s+"), " ")

private fun clipError(error: String): String =
    if (error.length <= ERROR_CHARS) error else error.take(ERROR_CHARS).trimEnd() + "..."

private fun canonicalArguments(json: String): String =
    runCatching { render(Json.parseToJsonElement(json)) }.getOrElse { json.trim() }

private fun render(element: JsonElement): String = when (element) {
    is JsonObject -> element.keys.sorted().joinToString(",", "{", "}") { key ->
        "$key:${render(element.getValue(key))}"
    }

    is JsonArray -> element.joinToString(",", "[", "]") { render(it) }
    else -> element.toString()
}

/** Failures that must repeat before the agent is told to change approach. */
private const val FAILURES_BEFORE_SWITCH = 2

/** An error is quoted in the refusal as a line, not a stack trace. */
private const val ERROR_CHARS = 240
