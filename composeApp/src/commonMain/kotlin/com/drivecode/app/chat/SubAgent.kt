package com.drivecode.app.chat

import com.drivecode.app.model.ChatMessage
import com.drivecode.app.model.Role
import com.drivecode.app.model.ToolCall
import com.drivecode.app.model.newId
import com.drivecode.app.platform.nowMillis
import com.drivecode.app.provider.LlmEvent
import com.drivecode.app.provider.LlmProvider
import com.drivecode.app.provider.LlmRequest
import com.drivecode.app.tools.ToolResult
import com.drivecode.app.tools.ToolRunner
import com.drivecode.app.tools.Tools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * A short read-only run in the background of a turn. The assistant hands it one
 * self-contained question; it may list, search and read the project for a few
 * steps, then answers in a single message that names the paths it used. Nothing
 * it can do changes a file or needs approval, so a wide search costs no extra
 * prompts and leaves no tool output in the main thread.
 */
class SubAgent(
    private val provider: LlmProvider,
    private val runner: ToolRunner,
    /** One line about the project, so the helper knows the stack it is reading. */
    private val brief: String = "",
) {

    suspend fun run(task: String, onStep: (String) -> Unit = {}): ToolResult {
        val messages = mutableListOf(userMessage(task))
        val trail = mutableListOf<String>()
        var steps = 0
        var lastAnswer = ""

        while (steps < MAX_STEPS) {
            steps++
            onStep("Helper is reading the project ...")

            val text = StringBuilder()
            val calls = mutableListOf<ToolCall>()
            val failure = try {
                withTimeout(STEP_TIMEOUT_MS) {
                    provider.stream(
                        LlmRequest(
                            messages = messages,
                            systemPrompt = prompt(),
                            tools = Tools.readOnlySpecs,
                        )
                    ).collect { event ->
                        when (event) {
                            is LlmEvent.Text -> text.append(event.delta)
                            is LlmEvent.ToolCalls -> calls += event.calls
                            else -> Unit
                        }
                    }
                }
                null
            } catch (timeout: TimeoutCancellationException) {
                "the helper timed out"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                error.message?.take(160) ?: "the helper failed"
            }
            if (failure != null) {
                return ToolResult("$failure before it answered. Search the project yourself.", true)
            }

            if (text.isBlank() && calls.isEmpty()) break

            lastAnswer = text.toString().trim()
            messages += ChatMessage(
                id = newId("m"),
                role = Role.ASSISTANT,
                content = lastAnswer,
                toolCalls = calls,
                createdAt = nowMillis(),
            )
            if (calls.isEmpty()) return answer(lastAnswer, trail, steps)

            var budget = MAX_STEP_OUTPUT
            for (call in calls) {
                val overBudget = budget <= 0
                val result = when {
                    call.name !in Tools.readOnlyNames -> ToolResult(
                        "${call.name} is not available to a helper; it can only read the project.",
                        true,
                    )

                    overBudget -> ToolResult(
                        "Skipped: this step already read enough. Answer from what you have."
                    )

                    else -> {
                        onStep(Tools.describe(call) + " ...")
                        Tools.execute(runner, call)
                    }
                }
                val kept = if (overBudget) result.output else result.output.take(minOf(MAX_TOOL_OUTPUT, budget))
                budget -= kept.length
                trail += Tools.describe(call)
                messages += ChatMessage(
                    id = newId("m"),
                    role = Role.TOOL,
                    content = kept,
                    toolCallId = call.id,
                    toolName = call.name,
                    toolSummary = Tools.describe(call),
                    isError = result.isError,
                    createdAt = nowMillis(),
                )
            }
        }

        // This request carries no tools, so the helper has to settle on an answer.
        onStep("Helper is writing the answer ...")
        val closing = try {
            val text = StringBuilder()
            withTimeout(STEP_TIMEOUT_MS) {
                provider.stream(
                    LlmRequest(
                        messages = messages + userMessage(WRAP_UP),
                        systemPrompt = prompt(),
                    )
                ).collect { event -> if (event is LlmEvent.Text) text.append(event.delta) }
            }
            text.toString().trim()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ""
        }

        val summary = closing.ifBlank { lastAnswer }
        if (summary.isBlank()) {
            return ToolResult(
                "The helper used $steps step" + (if (steps == 1) "" else "s") +
                    " without reaching an answer. Search the project yourself.",
                true,
            )
        }
        return answer(summary, trail, steps)
    }

    private fun answer(text: String, trail: List<String>, steps: Int): ToolResult {
        val seen = trail.distinct().take(MAX_TRAIL)
        return ToolResult(
            buildString {
                append("Helper answer (")
                append(steps)
                append(if (steps == 1) " step):" else " steps):")
                append('\n')
                append(text.take(MAX_ANSWER))
                if (seen.isNotEmpty()) {
                    append("\n\nIt looked at:\n")
                    append(seen.joinToString("\n") { "- $it" })
                }
            }
        )
    }

    private fun prompt(): String = buildString {
        append(SUBAGENT_PROMPT)
        if (brief.isNotBlank()) {
            append("\n\n")
            append(brief.trim())
            if (!brief.trim().endsWith('.')) append('.')
        }
    }

    private fun userMessage(text: String) = ChatMessage(
        id = newId("m"),
        role = Role.USER,
        content = text,
        createdAt = nowMillis(),
    )

    private companion object {
        /** Enough reads for one question, short enough to stay cheap. */
        const val MAX_STEPS = 6
        const val MAX_TRAIL = 10
        const val MAX_ANSWER = 6_000
        const val MAX_TOOL_OUTPUT = 20_000
        const val MAX_STEP_OUTPUT = 40_000
        const val STEP_TIMEOUT_MS = 90_000L
    }
}

private const val WRAP_UP = "Stop reading and answer now from what you have found. Keep it short."

private val SUBAGENT_PROMPT = """
You are a read-only helper inside a coding agent. You answer one self-contained question about the user's project.

You can call only these tools: list_files, glob, search_files, code_search, read_file, read_files.
Read and search to find facts. Never claim to have changed, written, created or run anything, because you cannot.
Do not ask the user anything, and do not offer to do more work: the agent will use your answer.

Answer in one short message: the answer first, then the paths and line numbers that support it.
When the evidence is already in front of you, answer instead of reading further.
If you cannot find something, say what you searched and where the answer probably lives.
""".trimIndent()
