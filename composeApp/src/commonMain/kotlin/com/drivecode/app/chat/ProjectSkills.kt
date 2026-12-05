package com.drivecode.app.chat

/** A reusable procedure the project keeps as its own Markdown file. */
data class ProjectSkill(
    val name: String,
    val path: String,
    val description: String,
)

/**
 * Short procedures found under [PROJECT_SKILLS_FOLDER]. Only their names and one
 * line each enter the prompt; the agent opens the file when a task matches.
 */
data class ProjectSkills(
    val folder: String,
    val items: List<ProjectSkill>,
) {
    val count: Int get() = items.size

    val block: String
        get() = buildString {
            append("Project skills in ")
            append(folder)
            append(" (open one with read_file when a task matches it):")
            items.forEach { skill ->
                append("\n- ")
                append(skill.name)
                if (skill.description.isNotBlank()) {
                    append(": ")
                    append(skill.description)
                }
                append(" [")
                append(skill.path)
                append(']')
            }
        }
}

/** Folder inside the project, relative to its root. */
const val PROJECT_SKILLS_FOLDER = ".drivecode/skills"

/** Enough procedures to cover a project without filling the prompt. */
const val PROJECT_SKILLS_LIMIT = 20

private const val SKILL_DESCRIPTION_LIMIT = 140

/** Turns file names and their first content into skills; null when nothing is usable. */
internal fun projectSkills(folder: String, files: List<Pair<String, String>>): ProjectSkills? {
    val items = files
        .mapNotNull { (fileName, raw) -> skillOf(folder, fileName, raw) }
        .distinctBy { it.name }
        .sortedBy { it.name }
        .take(PROJECT_SKILLS_LIMIT)
    return if (items.isEmpty()) null else ProjectSkills(folder, items)
}

private fun skillOf(folder: String, fileName: String, raw: String): ProjectSkill? {
    val name = (if (fileName.endsWith(".md", ignoreCase = true)) fileName.dropLast(3) else fileName).trim()
    if (name.isEmpty()) return null
    val text = raw.removePrefix("\uFEFF").trim()
    val description = text.lines()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
        ?.replace(Regex("\\s+"), " ")
        ?.take(SKILL_DESCRIPTION_LIMIT)
        .orEmpty()
    return ProjectSkill(
        name = name,
        path = "$folder/$fileName",
        description = description,
    )
}

/** Null on platforms without project access, or when the folder holds no skills. */
expect suspend fun readProjectSkills(workspace: String): ProjectSkills?
