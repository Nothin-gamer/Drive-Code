package com.drivecode.app.chat

/** Rules a project keeps in its own file, picked up again on every turn. */
data class ProjectInstructions(
    val fileName: String,
    val text: String,
) {
    val lines: Int get() = text.lines().size

    val block: String get() = "Project instructions from $fileName:\n$text"
}

/** File read from the project root before the agent is asked to change code. */
const val PROJECT_INSTRUCTIONS_FILE = "AGENTS.md"

/** One file cannot be allowed to swallow the whole window. */
const val PROJECT_INSTRUCTIONS_LIMIT = 12_000

/** The base prompt plus whatever the folder told us about itself. */
fun composeSystemPrompt(
    base: String,
    instructions: ProjectInstructions?,
    profile: ProjectProfile? = null,
    skills: ProjectSkills? = null,
): String {
    val extras = buildList {
        profile?.let { add(it.block) }
        instructions?.let { add(it.block) }
        skills?.let { add(it.block) }
    }
    if (extras.isEmpty()) return base
    return base.trimEnd() + "\n\n" + extras.joinToString("\n\n") + "\n"
}

internal fun projectInstructions(fileName: String, raw: String): ProjectInstructions? {
    val text = raw.trim().removePrefix("\uFEFF")
    if (text.isEmpty()) return null
    val capped = if (text.length > PROJECT_INSTRUCTIONS_LIMIT) {
        text.take(PROJECT_INSTRUCTIONS_LIMIT) +
            "\n...(cut at $PROJECT_INSTRUCTIONS_LIMIT characters)"
    } else {
        text
    }
    return ProjectInstructions(fileName = fileName, text = capped)
}

/** Null on platforms without project access, or when the project has no such file. */
expect suspend fun readProjectInstructions(workspace: String): ProjectInstructions?
