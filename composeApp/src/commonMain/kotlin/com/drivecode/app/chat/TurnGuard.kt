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
 */
class TurnGuard {
    private data class Entry(val count: Int, val epoch: Int)

    private val entries = mutableMapOf<String, Entry>()
    private var epoch = 0

    /** A refusal message when this exact call has already run twice unchanged. */
    fun check(call: ToolCall): String? {
        val entry = entries[call.fingerprint()] ?: return null
        if (entry.epoch != epoch || entry.count < 2) return null
        return "This exact ${call.name} call already ran ${entry.count} times and nothing changed since. " +
            "Use the earlier result or take a different step."
    }

    /** Remembers a call that ran; a successful change lets later reads run again. */
    fun record(call: ToolCall, result: ToolResult) {
        val key = call.fingerprint()
        val entry = entries[key]
        val count = if (entry == null || entry.epoch != epoch) 1 else entry.count + 1
        entries[key] = Entry(count, epoch)
        if (!result.isError && call.name in Tools.changeNames) epoch++
    }
}

private fun ToolCall.fingerprint(): String = "$name|" + canonicalArguments(argumentsJson)

private fun canonicalArguments(json: String): String =
    runCatching { render(Json.parseToJsonElement(json)) }.getOrElse { json.trim() }

private fun render(element: JsonElement): String = when (element) {
    is JsonObject -> element.keys.sorted().joinToString(",", "{", "}") { key ->
        "$key:${render(element.getValue(key))}"
    }

    is JsonArray -> element.joinToString(",", "[", "]") { render(it) }
    else -> element.toString()
}
