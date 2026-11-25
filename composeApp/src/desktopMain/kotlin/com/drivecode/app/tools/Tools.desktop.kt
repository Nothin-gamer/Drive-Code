package com.drivecode.app.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

actual fun createToolRunner(workspace: String): ToolRunner? {
    if (workspace.isBlank()) return null
    val dir = File(workspace)
    if (!dir.isDirectory) return null
    return DesktopToolRunner(dir.canonicalPath)
}

private class DesktopToolRunner(override val root: String) : ToolRunner {

    private val rootDir = File(root)

    private val skippedFolders = setOf(
        ".git", ".gradle", ".idea", ".venv", "venv", "node_modules",
        "build", "dist", "out", "target", "__pycache__", ".next", ".kotlin",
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
        file.relativeToOrSelf(rootDir).path.ifEmpty { "." }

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
        ToolResult(builder.toString().ifBlank { "(empty folder)" })
    }

    override suspend fun readFile(path: String): ToolResult = withContext(Dispatchers.IO) {
        val file = resolve(path)
        when {
            !file.exists() -> ToolResult("File not found: $path", true)
            file.isDirectory -> ToolResult("$path is a folder, use list_files", true)
            file.length() > 2_000_000 -> ToolResult("File is too large (${file.length()} bytes)", true)
            else -> {
                val text = file.readText()
                when {
                    text.contains('\u0000') -> ToolResult("Binary file, not shown: $path", true)
                    text.length > 300_000 -> ToolResult(
                        text.take(300_000) + "\n...(truncated at 300000 chars)",
                    )

                    text.isEmpty() -> ToolResult("(empty file)")
                    else -> ToolResult(text)
                }
            }
        }
    }

    override suspend fun writeFile(path: String, content: String): ToolResult = withContext(Dispatchers.IO) {
        val file = resolve(path)
        if (file.isDirectory) return@withContext ToolResult("$path is a folder", true)
        file.parentFile?.mkdirs()
        file.writeText(content)
        ToolResult("Wrote ${content.length} chars to ${relative(file)}")
    }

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
