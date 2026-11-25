package com.drivecode.app.tools

import com.drivecode.app.ai.ToolSpec
import com.drivecode.app.model.ToolCall
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

data class ToolResult(val output: String, val isError: Boolean = false)

/** Project-scoped file and shell access. Every path resolves inside [root]. */
interface ToolRunner {
    val root: String

    suspend fun listFiles(path: String): ToolResult
    suspend fun readFile(path: String): ToolResult
    suspend fun writeFile(path: String, content: String): ToolResult
    suspend fun runCommand(command: String): ToolResult
}

/** Returns null when the platform cannot give project access (Android). */
expect fun createToolRunner(workspace: String): ToolRunner?

object Tools {

    const val LIST_FILES = "list_files"
    const val READ_FILE = "read_file"
    const val WRITE_FILE = "write_file"
    const val RUN_COMMAND = "run_command"

    private fun schema(required: List<String>, properties: JsonObject): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", properties)
        put("required", buildJsonArray { required.forEach { add(it) } })
    }

    val specs: List<ToolSpec> = listOf(
        ToolSpec(
            name = LIST_FILES,
            description = "List files in the project. Returns a tree with sizes, skipping build output and .git.",
            parameters = schema(
                required = emptyList(),
                properties = buildJsonObject {
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "Folder relative to the project root. Defaults to the root.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = READ_FILE,
            description = "Read a UTF-8 text file from the project. Read before editing.",
            parameters = schema(
                required = listOf("path"),
                properties = buildJsonObject {
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "File path relative to the project root.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = WRITE_FILE,
            description = "Create or overwrite a file in the project with the full new content. Needs user approval.",
            parameters = schema(
                required = listOf("path", "content"),
                properties = buildJsonObject {
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "File path relative to the project root.")
                    })
                    put("content", buildJsonObject {
                        put("type", "string")
                        put("description", "Complete file content. Never a fragment.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = RUN_COMMAND,
            description = "Run a shell command in the project root and return its output. Needs user approval.",
            parameters = schema(
                required = listOf("command"),
                properties = buildJsonObject {
                    put("command", buildJsonObject {
                        put("type", "string")
                        put("description", "Command line to run, for example a build or test command.")
                    })
                },
            ),
        ),
    )

    fun requiresApproval(name: String): Boolean = name == WRITE_FILE || name == RUN_COMMAND

    /** One-line description for the approval card. */
    fun describe(call: ToolCall): String {
        val args = argsOf(call)
        return when (call.name) {
            LIST_FILES -> "List files in ${args.string("path") ?: "."}"
            READ_FILE -> "Read ${args.string("path") ?: "?"}"
            WRITE_FILE -> {
                val path = args.string("path") ?: "?"
                val size = args.string("content")?.length ?: 0
                "Write $path ($size chars)"
            }

            RUN_COMMAND -> "Run: ${args.string("command") ?: "?"}"
            else -> call.name
        }
    }

    suspend fun execute(runner: ToolRunner, call: ToolCall): ToolResult {
        val args = argsOf(call)
        return try {
            when (call.name) {
                LIST_FILES -> runner.listFiles(args.string("path") ?: ".")
                READ_FILE -> runner.readFile(
                    args.string("path") ?: return ToolResult("Missing path argument.", true)
                )

                WRITE_FILE -> runner.writeFile(
                    path = args.string("path") ?: return ToolResult("Missing path argument.", true),
                    content = args.string("content") ?: "",
                )

                RUN_COMMAND -> runner.runCommand(
                    args.string("command") ?: return ToolResult("Missing command argument.", true)
                )

                else -> ToolResult("Unknown tool: ${call.name}", true)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ToolResult("${call.name} failed: ${error.message ?: error::class.simpleName}", true)
        }
    }

    private fun argsOf(call: ToolCall): JsonObject =
        runCatching { kotlinx.serialization.json.Json.parseToJsonElement(call.argumentsJson).jsonObject }
            .getOrNull() ?: buildJsonObject { }
}

internal fun JsonObject.string(key: String): String? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf {
        it.isString || it.content.isNotEmpty()
    }?.content
