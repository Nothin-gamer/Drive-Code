package com.drivecode.app.tools

import com.drivecode.app.util.lineDelta
import com.drivecode.app.util.pathGlob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

actual fun createToolRunner(workspace: String): ToolRunner? {
    val dir = File(workspace).takeIf { workspace.isNotBlank() && it.isDirectory }
    if (dir == null) {
        BackgroundCommands.stopAll()
        return null
    }
    val root = dir.canonicalPath
    BackgroundCommands.stopOutside(root)
    return DesktopToolRunner(root)
}

private class DesktopToolRunner(override val root: String) : ToolRunner {

    private val rootDir = File(root)

    private val ignore = IgnoreRules(rootDir)

    /** Content each file had when this turn first touched it; null means it did not exist. */
    private val turnSnapshots = LinkedHashMap<String, String?>()
    private val MAX_PREVIEW_BYTES = 400_000L

    /** Turns kept in memory for undo, newest first; older ones are dropped. */
    private val MAX_UNDO_TURNS = 8
    private val turnEdits = mutableListOf<FileChange>()

    private val skippedFolders = setOf(
        ".git", ".gradle", ".idea", ".venv", "venv", "node_modules",
        "build", "dist", "out", "target", "__pycache__", ".next", ".kotlin",
    )

    private val binaryExtensions = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "ico", "bmp", "pdf", "zip",
        "jar", "war", "apk", "aab", "exe", "dll", "so", "dylib", "class",
        "mp3", "mp4", "wav", "mov", "ttf", "otf", "woff", "woff2",
    )

    private fun resolve(path: String): File {
        val cleaned = path.trim()
        val candidate = when {
            cleaned.isEmpty() || cleaned == "." || cleaned == "/" -> rootDir
            else -> File(rootDir, cleaned)
        }
        val canonical = candidate.canonicalFile
        val rootPath = rootDir.canonicalPath
        val inside = canonical.path == rootPath ||
            canonical.path.startsWith(rootPath + File.separator)
        require(inside) { "Path is outside the project folder: $path" }
        return canonical
    }

    private fun relative(file: File): String =
        file.relativeToOrSelf(rootDir).path.replace('\\', '/').ifEmpty { "." }

    override suspend fun listFiles(path: String): ToolResult = withContext(Dispatchers.IO) {
        val start = resolve(path)
        if (!start.isDirectory) return@withContext ToolResult("Not a folder: ${relative(start)}", true)

        val builder = StringBuilder()
        var count = 0

        fun walk(dir: File, prefix: String, depth: Int) {
            val children = dir.listFiles()
                ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                ?: return
            for (child in children) {
                if (count >= 500) return
                if (child.isDirectory && child.name in skippedFolders) continue
                if (ignore.ignored(relative(child), child.isDirectory)) continue
                val name = child.name
                val entry = prefix + name
                builder.append(entry)
                if (child.isDirectory) builder.append('/')
                else builder.append("  (").append(child.length()).append(" B)")
                builder.append('\n')
                count++
                if (child.isDirectory && depth < 3) walk(child, "$entry/", depth + 1)
            }
        }

        walk(start, "", 0)
        if (count >= 500) builder.append("...(capped at 500 entries)\n")
        ToolResult(builder.toString().ifBlank { "(empty folder)" })
    }

    override suspend fun searchFiles(
        query: String,
        path: String,
        caseSensitive: Boolean,
        fileExtension: String?,
    ): ToolResult = withContext(Dispatchers.IO) {
        if (query.isEmpty()) return@withContext ToolResult("Query cannot be empty.", true)
        val start = resolve(path)
        if (!start.exists()) return@withContext ToolResult("Path not found: $path", true)

        val extFilter = fileExtension?.trim()?.trimStart('.')?.lowercase()
        val matches = StringBuilder()
        var matchCount = 0
        var filesSearched = 0
        val maxMatches = 120

        fun searchFile(file: File) {
            if (matchCount >= maxMatches) return
            if (!file.isFile || file.length() > 1_500_000) return
            val ext = file.extension.lowercase()
            if (ext in binaryExtensions) return
            if (extFilter != null && ext != extFilter) return

            val text = runCatching { file.readText() }.getOrNull() ?: return
            if (text.contains('\u0000')) return
            filesSearched++

            val rel = relative(file)
            var lineNo = 0
            text.lineSequence().forEach { line ->
                lineNo++
                if (matchCount >= maxMatches) return@forEach
                if (line.contains(query, ignoreCase = !caseSensitive)) {
                    val snippet = line.trim().take(180)
                    matches.append(rel).append(':').append(lineNo).append(": ").append(snippet).append('\n')
                    matchCount++
                }
            }
        }

        fun walk(dir: File, depth: Int) {
            if (matchCount >= maxMatches || depth > 12) return
            val children = dir.listFiles()
                ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                ?: return
            for (child in children) {
                if (matchCount >= maxMatches) return
                if (ignore.ignored(relative(child), child.isDirectory)) continue
                if (child.isDirectory) {
                    if (child.name !in skippedFolders) walk(child, depth + 1)
                } else {
                    searchFile(child)
                }
            }
        }

        if (start.isFile) searchFile(start) else walk(start, 0)

        if (matchCount == 0) {
            ToolResult("No matches for \"$query\" across $filesSearched files.")
        } else {
            val footer = if (matchCount >= maxMatches) "\n...(capped at $maxMatches matches)" else ""
            ToolResult("Found $matchCount matches across $filesSearched files:\n" + matches.toString().trimEnd() + footer)
        }
    }

    override suspend fun codeSearch(
        pattern: String,
        path: String,
        caseSensitive: Boolean,
        fileExtension: String?,
    ): ToolResult = withContext(Dispatchers.IO) {
        if (pattern.isEmpty()) return@withContext ToolResult("Pattern cannot be empty.", true)
        val regex = runCatching {
            if (caseSensitive) Regex(pattern) else Regex(pattern, RegexOption.IGNORE_CASE)
        }.getOrNull() ?: return@withContext ToolResult("Invalid regular expression: $pattern", true)

        val start = resolve(path)
        if (!start.exists()) return@withContext ToolResult("Path not found: $path", true)

        val extFilter = fileExtension?.trim()?.trimStart('.')?.lowercase()
        val matches = StringBuilder()
        var matchCount = 0
        var filesSearched = 0
        val maxFiles = 4_000
        val maxMatches = 120

        fun searchFile(file: File) {
            if (matchCount >= maxMatches || filesSearched >= maxFiles) return
            if (!file.isFile || file.length() > 1_500_000) return
            val ext = file.extension.lowercase()
            if (ext in binaryExtensions) return
            if (extFilter != null && ext != extFilter) return
            val text = runCatching { file.readText() }.getOrNull() ?: return
            if (text.contains('\u0000')) return
            filesSearched++
            val rel = relative(file)
            text.lineSequence().forEachIndexed { index, line ->
                if (matchCount >= maxMatches) return@forEachIndexed
                if (!regex.containsMatchIn(line)) return@forEachIndexed
                matches.append(rel).append(':').append(index + 1).append(": ")
                    .append(line.trim().take(180)).append('\n')
                matchCount++
            }
        }

        fun walk(directory: File, depth: Int) {
            if (matchCount >= maxMatches || filesSearched >= maxFiles || depth > 12) return
            val children = directory.listFiles() ?: return
            for (child in children.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))) {
                if (matchCount >= maxMatches || filesSearched >= maxFiles) return
                if (ignore.ignored(relative(child), child.isDirectory)) continue
                if (child.isDirectory) {
                    if (child.name !in skippedFolders) walk(child, depth + 1)
                } else {
                    searchFile(child)
                }
            }
        }

        if (start.isFile) searchFile(start) else walk(start, 0)

        if (matchCount == 0) {
            ToolResult("No matches for /$pattern/ across $filesSearched files.")
        } else {
            val footer = if (matchCount >= maxMatches) "\n...(capped at $maxMatches matches)" else ""
            ToolResult(
                "Found $matchCount matches across $filesSearched files:\n" +
                    matches.toString().trimEnd() + footer
            )
        }
    }

    override suspend fun globFiles(pattern: String, path: String): ToolResult = withContext(Dispatchers.IO) {
        if (pattern.isBlank()) return@withContext ToolResult("Pattern cannot be empty.", true)
        val regex = runCatching { pathGlob(pattern) }.getOrNull()
            ?: return@withContext ToolResult("Invalid pattern: $pattern", true)

        val start = resolve(path)
        if (!start.exists()) return@withContext ToolResult("Path not found: $path", true)

        val found = mutableListOf<String>()
        val max = 400

        fun visit(directory: File, depth: Int) {
            if (found.size >= max || depth > 12) return
            val children = directory.listFiles() ?: return
            for (child in children.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))) {
                if (found.size >= max) return
                if (ignore.ignored(relative(child), child.isDirectory)) continue
                if (child.isDirectory) {
                    if (child.name !in skippedFolders) visit(child, depth + 1)
                } else if (regex.matches(relative(child))) {
                    found += relative(child)
                }
            }
        }

        if (start.isFile) {
            if (regex.matches(relative(start))) found += relative(start)
        } else {
            visit(start, 0)
        }

        if (found.isEmpty()) {
            ToolResult("No files match \"$pattern\".")
        } else {
            val header = "${found.size} file" + (if (found.size == 1) "" else "s") +
                " matching \"$pattern\":"
            val footer = if (found.size >= max) "\n...(capped at $max files)" else ""
            ToolResult(header + "\n" + found.joinToString("\n") + footer)
        }
    }

    override suspend fun projectFiles(limit: Int): List<String> = withContext(Dispatchers.IO) {
        val found = mutableListOf<String>()
        val queue = ArrayDeque<File>()
        queue.addLast(rootDir)

        while (queue.isNotEmpty() && found.size < limit) {
            val directory = queue.removeFirst()
            val children = directory.listFiles() ?: continue
            for (child in children.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))) {
                if (found.size >= limit) break
                if (ignore.ignored(relative(child), child.isDirectory)) continue
                if (child.isDirectory) {
                    if (child.name !in skippedFolders) queue.addLast(child)
                } else if (child.extension.lowercase() !in binaryExtensions) {
                    found += relative(child)
                }
            }
        }
        found
    }

    override suspend fun readFile(
        path: String,
        startLine: Int?,
        endLine: Int?,
    ): ToolResult = withContext(Dispatchers.IO) {
        val file = resolve(path)
        when {
            !file.exists() -> ToolResult("File not found: $path", true)
            file.isDirectory -> ToolResult("$path is a folder, use list_files", true)
            file.length() > 2_000_000 -> ToolResult("File is too large (${file.length()} bytes)", true)
            else -> {
                val text = file.readText()
                when {
                    text.contains('\u0000') -> ToolResult("Binary file, not shown: $path", true)
                    text.isEmpty() -> ToolResult("(empty file)")
                    else -> {
                        val lines = text.lines()
                        val total = lines.size
                        val from = (startLine ?: 1).coerceIn(1, total)
                        val to = (endLine ?: (from + 399)).coerceIn(from, total)
                        val pad = to.toString().length.coerceAtLeast(3)
                        val body = buildString {
                            append("${relative(file)} (lines $from-$to of $total)\n")
                            for (idx in from..to) {
                                append(idx.toString().padStart(pad)).append(" | ").append(lines[idx - 1]).append('\n')
                            }
                            if (to < total) {
                                append("...(${total - to} more lines; pass start_line=${to + 1} to read further)")
                            }
                        }
                        if (body.length > 200_000) {
                            ToolResult(body.take(200_000) + "\n...(truncated at 200000 chars)")
                        } else {
                            ToolResult(body.trimEnd())
                        }
                    }
                }
            }
        }
    }

    override suspend fun editFile(
        path: String,
        oldText: String,
        newText: String,
        replaceAll: Boolean,
    ): ToolResult = withContext(Dispatchers.IO) {
        val file = resolve(path)
        if (!file.exists()) return@withContext ToolResult("File not found: $path", true)
        if (file.isDirectory) return@withContext ToolResult("$path is a folder", true)
        if (oldText.isEmpty()) return@withContext ToolResult("old_text cannot be empty.", true)

        val original = file.readText()
        if (original.contains('\u0000')) {
            return@withContext ToolResult("Binary file cannot be edited: $path", true)
        }

        // Normalize CRLF if file uses CRLF and oldText uses LF
        val usesCrlf = original.contains("\r\n")
        val normalizedOriginal = if (usesCrlf) original.replace("\r\n", "\n") else original
        val normalizedOld = oldText.replace("\r\n", "\n")
        val normalizedNew = newText.replace("\r\n", "\n")

        var count = 0
        var searchFrom = 0
        while (true) {
            val found = normalizedOriginal.indexOf(normalizedOld, searchFrom)
            if (found < 0) break
            count++
            searchFrom = found + normalizedOld.length
        }

        if (count == 0) {
            return@withContext ToolResult(
                "old_text was not found in ${relative(file)}. Read the file again to match exact text.",
                true,
            )
        }
        if (count > 1 && !replaceAll) {
            return@withContext ToolResult(
                "old_text matched $count times in ${relative(file)}. Provide more surrounding context or set replace_all=true.",
                true,
            )
        }

        val updatedNormalized = if (replaceAll) {
            normalizedOriginal.replace(normalizedOld, normalizedNew)
        } else {
            val idx = normalizedOriginal.indexOf(normalizedOld)
            normalizedOriginal.substring(0, idx) + normalizedNew + normalizedOriginal.substring(idx + normalizedOld.length)
        }
        val finalContent = if (usesCrlf) updatedNormalized.replace("\n", "\r\n") else updatedNormalized
        val tracked = track(file)
        file.writeText(finalContent)
        if (tracked != null) noteEdit(tracked, finalContent)
        val replaced = if (replaceAll) count else 1
        ToolResult("Edited ${relative(file)} ($replaced replacement${if (replaced == 1) "" else "s"})")
    }

    override suspend fun writeFile(path: String, content: String): ToolResult = withContext(Dispatchers.IO) {
        val file = resolve(path)
        if (file.isDirectory) return@withContext ToolResult("$path is a folder", true)
        val tracked = track(file)
        file.parentFile?.mkdirs()
        file.writeText(content)
        if (tracked != null) noteEdit(tracked, content)
        ToolResult("Wrote ${content.length} chars to ${relative(file)}")
    }

    override suspend fun applyPatch(patch: String): ToolResult = withContext(Dispatchers.IO) {
        val parsed = parsePatch(patch)
        parsed.error?.let { return@withContext ToolResult(it, true) }

        val done = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for (op in parsed.ops) {
            try {
                done += applyOperation(op)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed += "${op.path}: ${error.message ?: "could not apply"}"
            }
        }

        val output = buildString {
            if (done.isNotEmpty()) append(done.joinToString("\n"))
            if (failed.isNotEmpty()) {
                if (done.isNotEmpty()) append("\n\n")
                append("Not applied:\n")
                append(failed.joinToString("\n") { "- $it" })
            }
        }
        ToolResult(output, isError = failed.isNotEmpty())
    }

    /** One parsed patch operation; a refusal throws so the caller reports it without writing. */
    private fun applyOperation(op: PatchOp): String = when (op) {
        is PatchOp.Add -> {
            val file = resolve(op.path)
            if (file.exists()) throw IllegalArgumentException("already exists, patch it as an update instead")
            val tracked = track(file)
            file.parentFile?.mkdirs()
            val content = if (op.content.endsWith("\n")) op.content else op.content + "\n"
            file.writeText(content)
            tracked?.let { noteEdit(it, content) }
            "Added ${relative(file)} (${content.count { it == '\n' }} lines)"
        }

        is PatchOp.Delete -> {
            val file = resolve(op.path)
            if (!file.isFile) throw IllegalArgumentException("not found")
            val tracked = track(file)
            val before = runCatching { file.readText() }.getOrDefault("")
            if (!file.delete()) throw IllegalArgumentException("could not be deleted")
            tracked?.let { noteEdit(it, "") }
            "Deleted ${relative(file)} (${before.count { it == '\n' }} lines)"
        }

        is PatchOp.Update -> {
            val file = resolve(op.path)
            if (!file.isFile) throw IllegalArgumentException("not found")
            val original = file.readText()
            if (original.contains('\u0000')) throw IllegalArgumentException("binary file cannot be patched")
            val usesCrlf = original.contains("\r\n")
            var content = if (usesCrlf) original.replace("\r\n", "\n") else original
            var cursor = 0

            op.hunks.forEachIndexed { index, hunk ->
                if (hunk.oldBlock.isEmpty()) {
                    // A hunk with only added lines appends at the end of the file.
                    content = content.trimEnd('\n') + "\n" + hunk.newBlock + "\n"
                    cursor = content.length
                } else {
                    val at = locateBlock(content, hunk.oldBlock, cursor)
                    if (at < 0) {
                        throw IllegalArgumentException(
                            "hunk ${index + 1} did not match; read the file again and copy the context exactly"
                        )
                    }
                    content = content.replaceRange(at, at + hunk.oldBlock.length, hunk.newBlock)
                    cursor = at + hunk.newBlock.length
                }
            }

            val finalContent = if (usesCrlf) content.replace("\n", "\r\n") else content
            if (finalContent == original) {
                "${relative(file)} already matched the patch"
            } else {
                val tracked = track(file)
                file.writeText(finalContent)
                tracked?.let { noteEdit(it, finalContent) }
                val added = op.hunks.sumOf { it.added }
                val removed = op.hunks.sumOf { it.removed }
                "Patched ${relative(file)} (+$added -$removed)"
            }
        }
    }

    /** Finds a hunk near the last edit first, then anywhere, so out-of-order hunks still land. */
    private fun locateBlock(content: String, block: String, from: Int): Int {
        val start = from.coerceIn(0, content.length)
        val near = content.indexOf(block, start)
        return if (near >= 0) near else content.indexOf(block)
    }

    /** Remembers what a file held before this turn touched it; null when it cannot be read back. */
    private fun track(file: File): Tracked? {
        val path = relative(file)
        if (turnSnapshots.containsKey(path)) return Tracked(path, turnSnapshots[path])
        if (!file.exists()) {
            turnSnapshots[path] = null
            return Tracked(path, null)
        }
        val before = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull() ?: return null
        turnSnapshots[path] = before
        return Tracked(path, before)
    }

    private fun noteEdit(tracked: Tracked, after: String) {
        val delta = lineDelta(tracked.before.orEmpty(), after)
        turnEdits.removeAll { it.path == tracked.path }
        turnEdits += FileChange(
            path = tracked.path,
            added = delta.added,
            removed = delta.removed,
            created = tracked.before == null,
        )
    }

    private data class Tracked(val path: String, val before: String?)

    /** A finished turn, kept so undo can walk back through the session. */
    private class TurnRecord(val edits: List<FileChange>, val snapshots: Map<String, String?>)

    private val finishedTurns = ArrayDeque<TurnRecord>()

    override fun beginTurn() {
        if (turnSnapshots.isNotEmpty()) {
            finishedTurns.addLast(TurnRecord(turnEdits.toList(), turnSnapshots.toMap()))
            while (finishedTurns.size > MAX_UNDO_TURNS) finishedTurns.removeFirst()
        }
        turnSnapshots.clear()
        turnEdits.clear()
    }

    override fun undoRemaining(): Int =
        finishedTurns.size + if (turnSnapshots.isNotEmpty()) 1 else 0

    override fun turnChanges(): List<FileChange> = turnEdits.sortedBy { it.path }

    override fun previewChange(path: String): ChangePreview? {
        if (!turnSnapshots.containsKey(path)) return null
        val file = runCatching { resolve(path) }.getOrNull()
        val after = file
            ?.takeIf { it.isFile && it.length() <= MAX_PREVIEW_BYTES }
            ?.let { runCatching { it.readText() }.getOrNull() }
        val before = turnSnapshots[path]
        if (before == null && after == null) return null
        return ChangePreview(path = path, before = before, after = after)
    }

    override suspend fun undoChanges(): UndoOutcome = withContext(Dispatchers.IO) {
        val current = if (turnSnapshots.isNotEmpty()) {
            TurnRecord(turnEdits.toList(), turnSnapshots.toMap())
        } else {
            null
        }
        val target = current ?: finishedTurns.removeLastOrNull() ?: return@withContext UndoOutcome(emptyList())
        target.snapshots.entries.reversed().forEach { (path, before) ->
            val file = runCatching { resolve(path) }.getOrNull() ?: return@forEach
            runCatching {
                if (before == null) {
                    file.delete()
                } else {
                    file.parentFile?.mkdirs()
                    file.writeText(before)
                }
            }
        }
        if (current != null) {
            turnSnapshots.clear()
            turnEdits.clear()
        }
        UndoOutcome(
            restored = target.edits.sortedBy { it.path },
            remaining = finishedTurns.size,
        )
    }

    override suspend fun startCommand(command: String): ToolResult = withContext(Dispatchers.IO) {
        BackgroundCommands.start(rootDir, root, command)
    }

    override suspend fun commandOutput(id: String, lines: Int): ToolResult = withContext(Dispatchers.IO) {
        BackgroundCommands.read(root, id, lines)
    }

    override suspend fun stopCommand(id: String): ToolResult = withContext(Dispatchers.IO) {
        BackgroundCommands.stop(root, id)
    }

    override fun runningCommands(): List<RunningCommand> = BackgroundCommands.running(root)

    override suspend fun runCommand(command: String): ToolResult = withContext(Dispatchers.IO) {
        val windows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        val shell = if (windows) {
            listOf(System.getenv("COMSPEC") ?: "cmd.exe", "/c", command)
        } else {
            listOf("/bin/sh", "-c", command)
        }

        val process = try {
            ProcessBuilder(shell).directory(rootDir).redirectErrorStream(true).start()
        } catch (error: Exception) {
            return@withContext ToolResult("Could not start command: ${error.message}", true)
        }

        val output = StringBuilder()
        val reader = Thread {
            try {
                process.inputStream.bufferedReader().forEachLine { line ->
                    if (output.length < 80_000) output.append(line).append('\n')
                }
            } catch (_: Exception) {
                // Process died while reading; exit code below explains it.
            }
        }.apply {
            isDaemon = true
            start()
        }

        val finished = process.waitFor(180, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            reader.join(1000)
            return@withContext ToolResult(
                "Command timed out after 180s and was killed.\n" + output.toString().take(4000),
                true,
            )
        }

        reader.join(2000)
        val exit = process.exitValue()
        val text = output.toString()
        val shown = if (text.length > 20_000) text.take(20_000) + "\n...(truncated)" else text
        ToolResult(
            "exit $exit\n" + shown.ifBlank { "(no output)" },
            isError = exit != 0,
        )
    }
}
