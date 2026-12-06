package com.drivecode.app.tools

import com.drivecode.app.provider.ToolSpec
import com.drivecode.app.model.TODO_ACTIVE
import com.drivecode.app.model.TODO_DONE
import com.drivecode.app.model.TODO_PENDING
import com.drivecode.app.model.TodoItem
import com.drivecode.app.model.ToolCall
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

data class ToolResult(val output: String, val isError: Boolean = false)

/** A file the agent wrote or edited during the current turn. */
data class FileChange(
    val path: String,
    val added: Int,
    val removed: Int,
    val created: Boolean,
)

/** What undoing a turn restored, and how many earlier turns are still undoable. */
data class UndoOutcome(
    val restored: List<FileChange>,
    val remaining: Int = 0,
)

/** A file as it was before the turn and as it is now, used for review. */
data class ChangePreview(
    val path: String,
    val before: String?,
    val after: String?,
)

/** A command kept alive after the step that started it, for its later output. */
data class RunningCommand(
    val id: String,
    val command: String,
)

/** Project-scoped file and shell access. Every path resolves inside [root]. */
interface ToolRunner {
    val root: String

    suspend fun listFiles(path: String): ToolResult
    suspend fun searchFiles(
        query: String,
        path: String = ".",
        caseSensitive: Boolean = false,
        fileExtension: String? = null,
    ): ToolResult

    suspend fun codeSearch(
        pattern: String,
        path: String = ".",
        caseSensitive: Boolean = true,
        fileExtension: String? = null,
    ): ToolResult

    suspend fun globFiles(pattern: String, path: String = "."): ToolResult

    /** Project-relative file paths, used to narrow a search before reading anything. */
    suspend fun projectFiles(limit: Int): List<String> = emptyList()

    suspend fun readFile(path: String, startLine: Int? = null, endLine: Int? = null): ToolResult
    suspend fun editFile(
        path: String,
        oldText: String,
        newText: String,
        replaceAll: Boolean = false,
    ): ToolResult

    suspend fun writeFile(path: String, content: String): ToolResult

    /** Runs a command to completion with a time limit. */
    suspend fun runCommand(command: String): ToolResult

    /** Starts a command that keeps running after this call returns, e.g. a dev server. */
    suspend fun startCommand(command: String): ToolResult =
        ToolResult("Background commands are not available in this build.", true)

    /** Newest output of a command started with [startCommand]. */
    suspend fun commandOutput(id: String, lines: Int = 80): ToolResult =
        ToolResult("Background commands are not available in this build.", true)

    /** Ends a command started with [startCommand]. */
    suspend fun stopCommand(id: String): ToolResult =
        ToolResult("Background commands are not available in this build.", true)

    /** Commands started from this workspace that have not been ended yet. */
    fun runningCommands(): List<RunningCommand> = emptyList()

    /** Applies a multi-file patch in one go; refused by default where files cannot be written. */
    suspend fun applyPatch(patch: String): ToolResult =
        ToolResult("apply_patch is not available in this build.", true)

    /** Begins a turn; every later write is remembered until the next call. */
    fun beginTurn() {}

    /** Files changed since [beginTurn], newest state first. */
    fun turnChanges(): List<FileChange> = emptyList()

    /** Puts every file changed since [beginTurn] back as it was. */
    suspend fun undoChanges(): UndoOutcome = UndoOutcome(emptyList())

    /** Turns that can still be undone, including the one that just finished. */
    fun undoRemaining(): Int = 0

    /** The two sides of a file this turn changed, or null when it cannot be shown. */
    fun previewChange(path: String): ChangePreview? = null
}

/** Returns null when the platform cannot give project access (Android). */
expect fun createToolRunner(workspace: String): ToolRunner?

object Tools {

    const val LIST_FILES = "list_files"
    const val SEARCH_FILES = "search_files"
    const val CODE_SEARCH = "code_search"
    const val GLOB = "glob"
    const val READ_FILE = "read_file"
    const val READ_FILES = "read_files"
    const val EDIT_FILE = "edit_file"
    const val WRITE_FILE = "write_file"
    const val RUN_COMMAND = "run_command"
    const val START_COMMAND = "start_command"
    const val COMMAND_OUTPUT = "command_output"
    const val STOP_COMMAND = "stop_command"
    const val WRITE_TODOS = "write_todos"
    const val APPLY_PATCH = "apply_patch"
    const val READ_URL = "read_url"
    const val WEB_SEARCH = "web_search"
    const val FIND_FILES = "find_files"
    const val SPAWN_AGENT = "spawn_agent"
    const val ASK_USER = "ask_user"

    /** One call can name a handful of files; more would flood the window. */
    private const val MAX_READ_FILES = 8
    private const val MAX_READ_FILES_CHARS = 60_000

    /** A plan longer than this is noise; it is clipped, not refused. */
    const val MAX_TODOS = 12
    private const val MAX_TODO_CHARS = 160

    /** A question card holds a few short choices, not a menu. */
    private const val MAX_OPTIONS = 4
    private const val MAX_OPTION_CHARS = 60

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
            name = SEARCH_FILES,
            description = "Search for literal text across text files in the project. Returns matching file paths and line numbers.",
            parameters = schema(
                required = listOf("query"),
                properties = buildJsonObject {
                    put("query", buildJsonObject {
                        put("type", "string")
                        put("description", "Literal text to search for.")
                    })
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional subfolder relative to project root. Defaults to root.")
                    })
                    put("case_sensitive", buildJsonObject {
                        put("type", "boolean")
                        put("description", "Whether the match is case-sensitive. Defaults to false.")
                    })
                    put("file_extension", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional extension filter without dot, e.g. kt, ts, py.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = CODE_SEARCH,
            description = "Search file contents with a regular expression. Returns matching file paths, line numbers and lines.",
            parameters = schema(
                required = listOf("pattern"),
                properties = buildJsonObject {
                    put("pattern", buildJsonObject {
                        put("type", "string")
                        put("description", "Regular expression, for example fun\\s+\\w+ or TODO|FIXME.")
                    })
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional subfolder relative to the project root. Defaults to root.")
                    })
                    put("case_sensitive", buildJsonObject {
                        put("type", "boolean")
                        put("description", "Defaults to true. Set false for a case-insensitive search.")
                    })
                    put("file_extension", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional extension filter without the dot, e.g. kt, ts, py.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = GLOB,
            description = "Find files by name with a glob such as **/*.kt or src/**/test*. Returns project-relative paths.",
            parameters = schema(
                required = listOf("pattern"),
                properties = buildJsonObject {
                    put("pattern", buildJsonObject {
                        put("type", "string")
                        put("description", "Glob for a project-relative path. ** spans folders, * stays inside one name.")
                    })
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "Optional subfolder to search from. Defaults to root.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = READ_FILES,
            description = "Read several files in one call, up to 8. Use this instead of repeated read_file calls when the paths are known.",
            parameters = schema(
                required = listOf("paths"),
                properties = buildJsonObject {
                    put("paths", buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                        put("description", "File paths relative to the project root.")
                    })
                    put("start_line", buildJsonObject {
                        put("type", "integer")
                        put("description", "Optional 1-based starting line, applied to each file.")
                    })
                    put("end_line", buildJsonObject {
                        put("type", "integer")
                        put("description", "Optional 1-based ending line, applied to each file.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = READ_FILE,
            description = "Read a UTF-8 text file from the project with line numbers. Optional start_line/end_line (1-based) to read a slice.",
            parameters = schema(
                required = listOf("path"),
                properties = buildJsonObject {
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "File path relative to the project root.")
                    })
                    put("start_line", buildJsonObject {
                        put("type", "integer")
                        put("description", "Optional 1-based starting line number.")
                    })
                    put("end_line", buildJsonObject {
                        put("type", "integer")
                        put("description", "Optional 1-based ending line number (inclusive).")
                    })
                },
            ),
        ),
        ToolSpec(
            name = EDIT_FILE,
            description = "Replace exact text inside an existing file. Prefer this over write_file for targeted edits. Needs user approval.",
            parameters = schema(
                required = listOf("path", "old_text", "new_text"),
                properties = buildJsonObject {
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "File path relative to the project root.")
                    })
                    put("old_text", buildJsonObject {
                        put("type", "string")
                        put("description", "Exact existing text to replace. Must match uniquely unless replace_all is true.")
                    })
                    put("new_text", buildJsonObject {
                        put("type", "string")
                        put("description", "Replacement text.")
                    })
                    put("replace_all", buildJsonObject {
                        put("type", "boolean")
                        put("description", "Replace every occurrence instead of requiring a single match. Defaults to false.")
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
            name = WRITE_TODOS,
            description = "Show the plan for this chat. Send the complete list every time, one item active at a time. Mark finished items done and drop steps that no longer apply.",
            parameters = schema(
                required = listOf("todos"),
                properties = buildJsonObject {
                    put("todos", buildJsonObject {
                        put("type", "array")
                        put(
                            "items",
                            buildJsonObject {
                                put("type", "object")
                                put("properties", buildJsonObject {
                                    put("content", buildJsonObject {
                                        put("type", "string")
                                        put("description", "One short step, for example: add the parser test.")
                                    })
                                    put("status", buildJsonObject {
                                        put("type", "string")
                                        put("enum", buildJsonArray {
                                            add(TODO_PENDING)
                                            add(TODO_ACTIVE)
                                            add(TODO_DONE)
                                        })
                                    })
                                })
                                put("required", buildJsonArray {
                                    add("content")
                                    add("status")
                                })
                            },
                        )
                    })
                },
            ),
        ),
        ToolSpec(
            name = RUN_COMMAND,
            description = "Run a shell command in the project root and return its output. Needs user approval. " +
                "It is killed after 180 seconds, so start a server, watch build or anything that keeps " +
                "running with start_command instead.",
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
        ToolSpec(
            name = START_COMMAND,
            description = "Start a long-running command in the project root and return its id: a dev server, a " +
                "watch build, or a test suite that takes minutes. It keeps running after this step ends. Read " +
                "what it printed with command_output and end it with stop_command. Needs user approval. Use " +
                "run_command for anything that finishes on its own.",
            parameters = schema(
                required = listOf("command"),
                properties = buildJsonObject {
                    put("command", buildJsonObject {
                        put("type", "string")
                        put("description", "Command line to start, for example a dev server or watch build.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = COMMAND_OUTPUT,
            description = "Read what a background command printed: the newest lines, whether it is still running, " +
                "and its exit code once it has finished. The id comes from start_command.",
            parameters = schema(
                required = listOf("id"),
                properties = buildJsonObject {
                    put("id", buildJsonObject {
                        put("type", "string")
                        put("description", "Session id returned by start_command, for example c1.")
                    })
                    put("lines", buildJsonObject {
                        put("type", "integer")
                        put("description", "How many trailing lines to return, 20 to 300. Defaults to 80.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = STOP_COMMAND,
            description = "Stop a command started with start_command, such as a dev server or watch build. " +
                "Returns the last lines it printed so the reason it was stopped is not lost.",
            parameters = schema(
                required = listOf("id"),
                properties = buildJsonObject {
                    put("id", buildJsonObject {
                        put("type", "string")
                        put("description", "Session id returned by start_command.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = FIND_FILES,
            description = "Ask a helper model which files are worth reading for a task, when the file names are not obvious. " +
                "Returns project paths, most relevant first, so a follow-up read_file or read_files call stays small. " +
                "Costs one extra provider request.",
            parameters = schema(
                required = listOf("query"),
                properties = buildJsonObject {
                    put("query", buildJsonObject {
                        put("type", "string")
                        put("description", "What you are looking for, for example: where the chat screen reads its state")
                    })
                },
            ),
        ),
        ToolSpec(
            name = READ_URL,
            description = "Open a public http(s) page and return it as plain text, for documentation or error pages the user points at. " +
                "Local and private addresses are refused. Needs user approval.",
            parameters = schema(
                required = listOf("url"),
                properties = buildJsonObject {
                    put("url", buildJsonObject {
                        put("type", "string")
                        put("description", "Full link, for example https://example.com/docs/api")
                    })
                },
            ),
        ),
        ToolSpec(
            name = WEB_SEARCH,
            description = "Search the public web and get result titles, links and short snippets. Use it when the " +
                "answer depends on current versions, changelogs or pages you cannot guess, then open a promising " +
                "link with read_url. Local and private addresses never appear. Needs user approval.",
            parameters = schema(
                required = listOf("query"),
                properties = buildJsonObject {
                    put("query", buildJsonObject {
                        put("type", "string")
                        put("description", "Search words, for example: gradle kotlin dsl test task")
                    })
                    put("results", buildJsonObject {
                        put("type", "integer")
                        put("description", "How many results to return, 1 to 8. Defaults to 6.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = SPAWN_AGENT,
            description = "Hand one self-contained question to a helper that reads the project by itself and answers in " +
                "a single message. Use it for a wide read-only search you do not want to fill this thread with, for " +
                "example \"where is the retry timeout set and what value does it use\". A helper can only list, search " +
                "and read; it cannot edit, run commands or open links. The answer names the paths it used.",
            parameters = schema(
                required = listOf("task"),
                properties = buildJsonObject {
                    put("task", buildJsonObject {
                        put("type", "string")
                        put(
                            "description",
                            "The question, written so it can be answered without this conversation.",
                        )
                    })
                },
            ),
        ),
        ToolSpec(
            name = ASK_USER,
            description = "Ask the user one question and wait for the answer. Use it only when the next step " +
                "needs a choice you cannot infer: which of two files to change, which approach to take, or a value " +
                "only the user knows. Offer two to four short options when the answer is likely one of them; the " +
                "turn pauses until the user answers, skips, or stops. For a question that does not block your work, " +
                "just write it in your reply instead.",
            parameters = schema(
                required = listOf("question"),
                properties = buildJsonObject {
                    put("question", buildJsonObject {
                        put("type", "string")
                        put("description", "One clear question, ending with a question mark.")
                    })
                    put("options", buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                        put("description", "Optional short answers the user can tap, at most four.")
                    })
                },
            ),
        ),
        ToolSpec(
            name = APPLY_PATCH,
            description = "Change several files or several places in one file with a single patch. Needs user approval once. " +
                "Format: lines of *** Begin Patch, then *** Update File: path with @@ hunks, *** Add File: path, or " +
                "*** Delete File: path, then *** End Patch. Inside a hunk, a leading space is unchanged context, " +
                "- removes that line and + adds it. Copy context lines exactly from read_file.",
            parameters = schema(
                required = listOf("patch"),
                properties = buildJsonObject {
                    put("patch", buildJsonObject {
                        put("type", "string")
                        put("description", "The whole patch, for example:\n" +
                            "*** Begin Patch\n*** Update File: src/app.kt\n@@ fun main\n-old line\n+new line\n*** End Patch")
                    })
                },
            ),
        ),
    )

    val names: Set<String> = specs.mapTo(LinkedHashSet()) { it.name }

    /** Tools a helper may call: every one of them only reads, so none needs approval. */
    val readOnlyNames: Set<String> = linkedSetOf(
        LIST_FILES,
        GLOB,
        SEARCH_FILES,
        CODE_SEARCH,
        READ_FILE,
        READ_FILES,
    )

    val readOnlySpecs: List<ToolSpec> = specs.filter { it.name in readOnlyNames }

    /** Tools that change the folder or run something; plan mode leaves them out. */
    val changeNames: Set<String> =
        linkedSetOf(EDIT_FILE, WRITE_FILE, APPLY_PATCH, RUN_COMMAND, START_COMMAND)

    fun requiresApproval(name: String): Boolean =
        name == WRITE_FILE || name == EDIT_FILE || name == RUN_COMMAND ||
            name == APPLY_PATCH || name == READ_URL || name == WEB_SEARCH || name == START_COMMAND

    fun approvalTitle(name: String): String = when (name) {
        RUN_COMMAND -> "Run a command?"
        START_COMMAND -> "Start a background command?"
        EDIT_FILE -> "Edit a file?"
        WRITE_FILE -> "Write a file?"
        APPLY_PATCH -> "Apply this patch?"
        READ_URL -> "Open this link?"
        WEB_SEARCH -> "Search the web?"
        else -> "Allow action?"
    }

    /** One-line description for status bar, tool cards, and approval headers. */
    fun describe(call: ToolCall): String {
        val args = argsOf(call)
        return when (call.name) {
            LIST_FILES -> "List ${args.string("path") ?: "."}"
            SEARCH_FILES -> {
                val q = args.string("query")?.take(40) ?: "?"
                val path = args.string("path")?.takeIf { it.isNotBlank() && it != "." }
                if (path != null) "Search \"$q\" in $path" else "Search \"$q\""
            }

            READ_FILE -> {
                val path = args.string("path") ?: "?"
                val start = args.int("start_line")
                val end = args.int("end_line")
                when {
                    start != null && end != null -> "Read $path ($start-$end)"
                    start != null -> "Read $path (from line $start)"
                    else -> "Read $path"
                }
            }

            READ_FILES -> {
                val count = args.stringList("paths").size
                "Read $count file" + (if (count == 1) "" else "s")
            }

            CODE_SEARCH -> "Search /${args.string("pattern")?.take(40) ?: "?"}/"

            GLOB -> "Find ${args.string("pattern")?.take(60) ?: "?"}"

            EDIT_FILE -> {
                val path = args.string("path") ?: "?"
                "Edit $path"
            }

            WRITE_FILE -> {
                val path = args.string("path") ?: "?"
                val size = args.string("content")?.length ?: 0
                "Write $path ($size chars)"
            }

            RUN_COMMAND -> "Run: ${args.string("command") ?: "?"}"

            START_COMMAND -> "Start: ${args.string("command") ?: "?"}"

            COMMAND_OUTPUT -> "Read output of ${args.string("id") ?: "?"}"

            STOP_COMMAND -> "Stop ${args.string("id") ?: "?"}"
            WRITE_TODOS -> {
                val items = todoItems(call)
                val done = items.count { it.isDone }
                "Plan $done/${items.size}"
            }

            FIND_FILES -> "Find files for \"${args.string("query")?.take(40) ?: "?"}\""

            READ_URL -> {
                val url = args.string("url").orEmpty()
                val label = normalizeUrl(url)?.let { urlLabel(it) }
                if (label.isNullOrBlank()) "Open a link" else "Open $label"
            }

            WEB_SEARCH -> "Search the web for \"${args.string("query")?.take(48) ?: "?"}\""

            SPAWN_AGENT -> "Ask a helper: \"${args.string("task")?.take(48) ?: "?"}\""

            ASK_USER -> "Ask: \"${args.string("question")?.take(48) ?: "?"}\""

            APPLY_PATCH -> {
                val parsed = parsePatch(args.string("patch").orEmpty())
                val files = parsed.ops.map { it.path }
                when {
                    files.isEmpty() -> "Apply a patch"
                    files.size == 1 -> "Patch ${files.first()}"
                    else -> "Patch ${files.size} files"
                }
            }

            else -> call.name
        }
    }

    /** Multi-line preview shown in the approval card so the user sees what will happen. */
    fun preview(call: ToolCall): String {
        val args = argsOf(call)
        return when (call.name) {
            RUN_COMMAND, START_COMMAND -> args.string("command").orEmpty()
            EDIT_FILE -> {
                val oldText = args.string("old_text").orEmpty()
                val newText = args.string("new_text").orEmpty()
                buildString {
                    oldText.lines().take(6).forEach { append("- ").append(it).append('\n') }
                    if (oldText.lines().size > 6) append("- ... (${oldText.lines().size - 6} more lines)\n")
                    newText.lines().take(6).forEach { append("+ ").append(it).append('\n') }
                    if (newText.lines().size > 6) append("+ ... (${newText.lines().size - 6} more lines)\n")
                }.trimEnd()
            }

            WRITE_FILE -> {
                val content = args.string("content").orEmpty()
                val lines = content.lines()
                val head = lines.take(10).joinToString("\n")
                val extra = if (lines.size > 10) "\n... (${lines.size - 10} more lines)" else ""
                (head + extra).take(800)
            }

            APPLY_PATCH -> args.string("patch").orEmpty().take(1200)

            READ_URL -> args.string("url").orEmpty()

            WEB_SEARCH -> args.string("query").orEmpty()

            else -> ""
        }
    }

    suspend fun execute(runner: ToolRunner, call: ToolCall): ToolResult {
        val args = argsOf(call)
        return try {
            when (call.name) {
                LIST_FILES -> runner.listFiles(args.string("path") ?: ".")
                SEARCH_FILES -> runner.searchFiles(
                    query = args.string("query") ?: return ToolResult("Missing query argument.", true),
                    path = args.string("path") ?: ".",
                    caseSensitive = args.bool("case_sensitive") ?: false,
                    fileExtension = args.string("file_extension")?.takeIf { it.isNotBlank() },
                )

                READ_FILE -> runner.readFile(
                    path = args.string("path") ?: return ToolResult("Missing path argument.", true),
                    startLine = args.int("start_line"),
                    endLine = args.int("end_line"),
                )

                READ_FILES -> {
                    val paths = args.stringList("paths")
                    if (paths.isEmpty()) return ToolResult("Missing paths argument.", true)
                    val startLine = args.int("start_line")
                    val endLine = args.int("end_line")
                    val parts = mutableListOf<String>()
                    var total = 0
                    for (path in paths.take(MAX_READ_FILES)) {
                        val result = runner.readFile(path, startLine, endLine)
                        if (total + result.output.length > MAX_READ_FILES_CHARS) {
                            parts += "...(stopped early; read the remaining files in another call)"
                            break
                        }
                        total += result.output.length
                        parts += result.output
                    }
                    if (paths.size > MAX_READ_FILES) {
                        parts += "...(${paths.size - MAX_READ_FILES} more paths were not read)"
                    }
                    ToolResult(parts.joinToString("\n\n"))
                }

                CODE_SEARCH -> runner.codeSearch(
                    pattern = args.string("pattern") ?: return ToolResult("Missing pattern argument.", true),
                    path = args.string("path") ?: ".",
                    caseSensitive = args.bool("case_sensitive") ?: true,
                    fileExtension = args.string("file_extension")?.takeIf { it.isNotBlank() },
                )

                GLOB -> runner.globFiles(
                    pattern = args.string("pattern") ?: return ToolResult("Missing pattern argument.", true),
                    path = args.string("path") ?: ".",
                )

                EDIT_FILE -> runner.editFile(
                    path = args.string("path") ?: return ToolResult("Missing path argument.", true),
                    oldText = args.string("old_text") ?: return ToolResult("Missing old_text argument.", true),
                    newText = args.string("new_text") ?: "",
                    replaceAll = args.bool("replace_all") ?: false,
                )

                WRITE_FILE -> runner.writeFile(
                    path = args.string("path") ?: return ToolResult("Missing path argument.", true),
                    content = args.string("content") ?: "",
                )

                START_COMMAND -> runner.startCommand(
                    args.string("command") ?: return ToolResult("Missing command argument.", true),
                )

                COMMAND_OUTPUT -> runner.commandOutput(
                    args.string("id") ?: return ToolResult("Missing id argument.", true),
                    lines = args.int("lines") ?: 80,
                )

                STOP_COMMAND -> runner.stopCommand(
                    args.string("id") ?: return ToolResult("Missing id argument.", true),
                )

                RUN_COMMAND -> runner.runCommand(
                    args.string("command") ?: return ToolResult("Missing command argument.", true)
                )

                APPLY_PATCH -> runner.applyPatch(
                    args.string("patch") ?: return ToolResult("Missing patch argument.", true)
                )

                READ_URL -> readUrlPage(
                    args.string("url") ?: return ToolResult("Missing url argument.", true)
                )

                WEB_SEARCH -> webSearch(
                    query = args.string("query") ?: return ToolResult("Missing query argument.", true),
                    limit = args.int("results") ?: 6,
                )

                SPAWN_AGENT -> ToolResult(
                    "spawn_agent runs in the chat loop, not here. Ask the user to send the question again.",
                    true,
                )

                ASK_USER -> ToolResult("ask_user runs in the chat loop, not here.", true)

                else -> ToolResult("Unknown tool: ${call.name}", true)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ToolResult("${call.name} failed: ${error.message ?: error::class.simpleName}", true)
        }
    }

    /** One string argument, for tools the chat loop runs itself. */
    fun argument(call: ToolCall, key: String): String? = argsOf(call).string(key)

    /** Short answers attached to an ask_user call, clipped so the card stays small. */
    fun askUserOptions(call: ToolCall): List<String> =
        argsOf(call).stringList("options")
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .map {
                if (it.length <= MAX_OPTION_CHARS) it
                else it.take(MAX_OPTION_CHARS).trimEnd() + "..."
            }
            .distinct()
            .take(MAX_OPTIONS)

    /**
     * The plan carried by a write_todos call. Tolerates a bare list of strings and
     * several spellings of each status, because models vary in both.
     */
    fun todoItems(call: ToolCall): List<TodoItem> {
        val raw = argsOf(call)["todos"] as? JsonArray ?: return emptyList()
        return raw.mapNotNull { element ->
            when (element) {
                is JsonPrimitive -> element.contentOrNull?.todoItem(TODO_PENDING)
                is JsonObject -> {
                    val content = element.string("content") ?: element.string("text")
                    content?.todoItem(normalizeTodoStatus(element.string("status")))
                }

                else -> null
            }
        }.distinctBy { it.content }.take(MAX_TODOS)
    }

    /** Summary the transcript records for a plan update. */
    fun todoSummary(items: List<TodoItem>): String {
        if (items.isEmpty()) return "Plan cleared."
        val done = items.count { it.isDone }
        val active = items.firstOrNull { it.isActive }
        val head = "Plan updated: $done of ${items.size} done."
        return if (active != null) "$head Now: ${active.content}" else head
    }

    private fun normalizeTodoStatus(raw: String?): String = when (raw?.trim()?.lowercase()?.replace('-', '_')) {
        TODO_DONE, "complete", "completed", "finished" -> TODO_DONE
        TODO_ACTIVE, "in_progress", "inprogress", "doing", "started", "current" -> TODO_ACTIVE
        else -> TODO_PENDING
    }

    private fun String.todoItem(status: String): TodoItem? {
        val clean = replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return null
        return TodoItem(
            content = if (clean.length <= MAX_TODO_CHARS) clean else clean.take(MAX_TODO_CHARS).trimEnd() + "...",
            status = status,
        )
    }

    private fun argsOf(call: ToolCall): JsonObject =
        runCatching { kotlinx.serialization.json.Json.parseToJsonElement(call.argumentsJson).jsonObject }
            .getOrNull() ?: buildJsonObject { }
}

internal fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf {
        it.isString || it.content.isNotEmpty()
    }?.content

internal fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull

internal fun JsonObject.bool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull
        ?: (this[key] as? JsonPrimitive)?.contentOrNull?.lowercase()?.toBooleanStrictOrNull()

internal fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? JsonArray)
        ?.mapNotNull { entry -> (entry as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } }
        ?: emptyList()
