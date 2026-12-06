package com.drivecode.app.tools

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Commands that outlive the call that started them: a dev server, a watch build, a
 * test suite that runs for minutes. Output is kept in a bounded buffer, so a chatty
 * server can neither grow the app's memory nor flood the next request.
 *
 * Sessions belong to the workspace that started them and end when that folder is
 * left, when the app closes, or when the agent or the user stops them.
 */
internal object BackgroundCommands {

    /** More than this running at once is noise; the agent must stop one first. */
    const val MAX_SESSIONS = 3

    private const val MAX_LINES = 600
    private const val MAX_LINE_CHARS = 400
    private const val MAX_CHARS = 60_000
    private const val STOP_GRACE_MS = 2_000L

    private val lock = Any()
    private val counter = AtomicInteger(0)
    private val sessions = mutableListOf<Session>()

    private class Session(
        val id: String,
        val command: String,
        val root: String,
        val process: Process,
    ) {
        val lines = ArrayDeque<String>()

        @Volatile
        var chars: Int = 0

        @Volatile
        var running: Boolean = true

        @Volatile
        var exitCode: Int? = null
    }

    init {
        runCatching {
            Runtime.getRuntime().addShutdownHook(
                Thread {
                    val open = synchronized(lock) { sessions.toList() }
                    open.forEach { session -> runCatching { session.process.destroyForcibly() } }
                },
            )
        }
    }

    fun start(rootDir: File, root: String, command: String): ToolResult {
        val line = command.trim()
        if (line.isEmpty()) return ToolResult("Missing command argument.", true)

        synchronized(lock) {
            val open = sessions.filter { it.root == root && it.running }
            if (open.size >= MAX_SESSIONS) {
                val ids = open.joinToString(", ") { it.id }
                return ToolResult(
                    "Already running $ids. Read their output with command_output and stop one with " +
                        "stop_command before starting another.",
                    true,
                )
            }
        }

        val process = try {
            ProcessBuilder(shell(line))
                .directory(rootDir)
                .redirectErrorStream(true)
                .start()
        } catch (error: Exception) {
            return ToolResult("Could not start command: ${error.message}", true)
        }

        val session = Session(
            id = "c" + counter.incrementAndGet(),
            command = line,
            root = root,
            process = process,
        )
        synchronized(lock) {
            // Finished sessions are kept for their exit code, but not forever.
            while (sessions.size >= MAX_SESSIONS + 3) {
                val oldest = sessions.firstOrNull { !it.running } ?: break
                sessions.remove(oldest)
            }
            sessions += session
        }

        val reader = Thread {
            try {
                process.inputStream.bufferedReader().forEachLine { printed -> append(session, printed) }
            } catch (_: Exception) {
                // The exit status below explains a pipe that closed early.
            }
            val code = runCatching { process.waitFor() }.getOrDefault(-1)
            session.exitCode = code
            session.running = false
        }
        reader.isDaemon = true
        reader.start()

        return ToolResult(
            "Started ${session.id}: $line\n" +
                "It keeps running in the background after this step. Read what it prints with " +
                "command_output id \"${session.id}\", and end it with stop_command when you are done.",
        )
    }

    fun read(root: String, id: String, lines: Int): ToolResult {
        val session = find(root, id)
            ?: return ToolResult("No background command called \"$id\". Running: ${openIds(root)}.", true)
        val count = lines.coerceIn(20, 300)
        val body = tail(session, count)
        val status = if (session.running) {
            "still running"
        } else {
            "finished with exit ${session.exitCode ?: "?"}"
        }

        val header = "${session.id} · $status · ${session.command}"
        val shown = if (body.isEmpty()) {
            "(no output yet)"
        } else {
            val note = if (session.lines.size > body.size) {
                "(last ${body.size} of ${session.lines.size} lines)\n"
            } else {
                ""
            }
            note + body.joinToString("\n")
        }
        val note = if (session.running) {
            "\nIt is still running. Call command_output again for newer lines, or stop_command to end it."
        } else {
            ""
        }
        return ToolResult("$header\n$shown$note")
    }

    fun stop(root: String, id: String): ToolResult {
        val session = find(root, id)
            ?: return ToolResult("No background command called \"$id\". Running: ${openIds(root)}.", true)
        val last = tail(session, 40).joinToString("\n").ifBlank { "(no output)" }

        if (!session.running) {
            val code = session.exitCode ?: -1
            synchronized(lock) { sessions.remove(session) }
            return ToolResult("${session.id} had already finished with exit $code.\n$last")
        }

        runCatching { session.process.descendants().forEach { child -> runCatching { child.destroy() } } }
        runCatching { session.process.destroy() }
        val ended = runCatching { session.process.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS) }
            .getOrDefault(false)
        if (!ended) runCatching { session.process.destroyForcibly() }
        session.exitCode = null
        session.running = false
        synchronized(lock) { sessions.remove(session) }

        return ToolResult("Stopped ${session.id}: ${session.command}\nLast output:\n$last")
    }

    /** Only live sessions: a finished command is the agent's to read, not a row to show. */
    fun running(root: String): List<RunningCommand> = synchronized(lock) {
        sessions.filter { it.root == root && it.running }.map { session ->
            RunningCommand(id = session.id, command = session.command)
        }
    }

    /** Used when no workspace is open any more, so every server is ended. */
    fun stopAll() = stopOutside("")

    /** Leaving a folder takes its servers with it, so nothing is left running unseen. */
    fun stopOutside(root: String) {
        val leaving = synchronized(lock) { sessions.filter { it.root != root } }
        leaving.forEach { session ->
            if (session.running) {
                runCatching { session.process.descendants().forEach { child -> runCatching { child.destroy() } } }
                runCatching { session.process.destroy() }
                session.running = false
            }
        }
        synchronized(lock) { sessions.removeAll { it.root != root } }
    }

    private fun find(root: String, id: String): Session? {
        val key = id.trim().trim('"', '\'').lowercase()
        return synchronized(lock) { sessions.firstOrNull { it.root == root && it.id == key } }
    }

    private fun openIds(root: String): String =
        running(root).joinToString(", ") { it.id }.ifBlank { "none" }

    private fun append(session: Session, printed: String) {
        val line = if (printed.length > MAX_LINE_CHARS) printed.take(MAX_LINE_CHARS) + " …" else printed
        synchronized(session) {
            session.lines.addLast(line)
            session.chars += line.length + 1
            while (session.lines.size > MAX_LINES || session.chars > MAX_CHARS) {
                val removed = session.lines.removeFirstOrNull() ?: break
                session.chars -= removed.length + 1
            }
        }
    }

    private fun tail(session: Session, count: Int): List<String> = synchronized(session) {
        val from = (session.lines.size - count).coerceAtLeast(0)
        session.lines.drop(from)
    }

    private fun shell(command: String): List<String> {
        val windows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        return if (windows) {
            listOf(System.getenv("COMSPEC") ?: "cmd.exe", "/c", command)
        } else {
            listOf("/bin/sh", "-c", command)
        }
    }
}
