package com.drivecode.app.tools

/**
 * Parses the patch format the agent writes: a set of `*** Update File:`, `*** Add File:`
 * and `*** Delete File:` sections, each holding lines prefixed with a space, `+` or `-`.
 *
 * Nothing here touches the disk; the runner applies the parsed operations so a bad
 * hunk can be refused before any file changes.
 */
sealed interface PatchOp {
    val path: String

    data class Add(override val path: String, val content: String) : PatchOp

    data class Delete(override val path: String) : PatchOp

    data class Update(override val path: String, val hunks: List<PatchHunk>) : PatchOp
}

/** One contiguous change: the lines that must match and the lines that replace them. */
data class PatchHunk(
    val header: String,
    val oldBlock: String,
    val newBlock: String,
    val added: Int,
    val removed: Int,
)

data class ParsedPatch(val ops: List<PatchOp>, val error: String? = null)

private const val MAX_PATCH_CHARS = 200_000
private const val MAX_PATCH_FILES = 20

private class HunkBuilder(val header: String) {
    private val old = mutableListOf<String>()
    private val new = mutableListOf<String>()
    private var added = 0
    private var removed = 0

    fun context(line: String) {
        old += line
        new += line
    }

    fun remove(line: String) {
        old += line
        removed++
    }

    fun insert(line: String) {
        new += line
        added++
    }

    fun build(): PatchHunk =
        PatchHunk(header, old.joinToString("\n"), new.joinToString("\n"), added, removed)
}

fun parsePatch(raw: String): ParsedPatch {
    if (raw.length > MAX_PATCH_CHARS) {
        return ParsedPatch(emptyList(), "Patch is larger than $MAX_PATCH_CHARS characters.")
    }
    val ops = mutableListOf<PatchOp>()
    var updatePath: String? = null
    var updateHunks = mutableListOf<HunkBuilder>()
    var addPath: String? = null
    var addLines = mutableListOf<String>()
    var current: HunkBuilder? = null

    fun flushUpdate() {
        val path = updatePath
        current?.let { updateHunks += it }
        current = null
        if (path != null) {
            val hunks = updateHunks
                .map { it.build() }
                .filter { it.oldBlock.isNotEmpty() || it.newBlock.isNotEmpty() }
            if (hunks.isNotEmpty()) ops += PatchOp.Update(path, hunks)
        }
        updatePath = null
        updateHunks = mutableListOf()
    }

    fun flushAdd() {
        val path = addPath ?: return
        // Blank lines the model used to separate sections are not file content.
        ops += PatchOp.Add(path, addLines.dropLastWhile { it.isEmpty() }.joinToString("\n"))
        addPath = null
        addLines = mutableListOf()
    }

    for (line in raw.replace("\r\n", "\n").split("\n")) {
        val header = line.trimEnd()
        when {
            header.startsWith("*** Update File:") -> {
                flushUpdate()
                flushAdd()
                updatePath = header.removePrefix("*** Update File:").trim()
            }

            header.startsWith("*** Add File:") -> {
                flushUpdate()
                flushAdd()
                addPath = header.removePrefix("*** Add File:").trim()
            }

            header.startsWith("*** Delete File:") -> {
                flushUpdate()
                flushAdd()
                val path = header.removePrefix("*** Delete File:").trim()
                if (path.isNotEmpty()) ops += PatchOp.Delete(path)
            }

            header.startsWith("*** End Patch") -> {
                flushUpdate()
                flushAdd()
            }

            // Begin Patch, Move to and any other marker carry nothing to apply.
            header.startsWith("*** ") -> Unit

            addPath != null -> {
                when {
                    line.startsWith("+") -> addLines += line.substring(1)
                    line.isEmpty() -> addLines += ""
                    else -> return ParsedPatch(
                        emptyList(),
                        "Added file ${addPath} has a line without a + prefix: $line",
                    )
                }
            }

            updatePath != null -> {
                val marker = line.firstOrNull()
                when {
                    line.startsWith("@@") -> {
                        current?.let { updateHunks += it }
                        current = HunkBuilder(line.trim())
                    }

                    // Every other body line must carry a marker, so a stray line is
                    // refused instead of being matched as accidental context.
                    marker == '+' || marker == '-' || marker == ' ' -> {
                        val target = current ?: HunkBuilder("").also { current = it }
                        when (marker) {
                            '+' -> target.insert(line.substring(1))
                            '-' -> target.remove(line.substring(1))
                            else -> target.context(line.substring(1))
                        }
                    }

                    line.isEmpty() -> current?.context("")

                    else -> return ParsedPatch(
                        emptyList(),
                        "Line in ${updatePath} needs a leading space, + or -: $line",
                    )
                }
            }
        }
    }
    flushUpdate()
    flushAdd()

    if (ops.isEmpty()) {
        return ParsedPatch(
            emptyList(),
            "No file operations found. Start a section with *** Update File:, *** Add File: or *** Delete File:.",
        )
    }
    if (ops.size > MAX_PATCH_FILES) {
        return ParsedPatch(emptyList(), "Patch touches ${ops.size} files; the limit is $MAX_PATCH_FILES.")
    }
    return ParsedPatch(ops)
}
