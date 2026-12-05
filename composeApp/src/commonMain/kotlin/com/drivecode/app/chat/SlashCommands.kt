package com.drivecode.app.chat

/**
 * Commands typed at the start of a composer line. They run on this device, so
 * they cost no provider request and never reach the conversation as a prompt.
 */
object SlashCommands {
    const val HELP = "/help"
    const val NEW = "/new"
    const val COMPACT = "/compact"
    const val RESTORE = "/restore"
    const val UNDO = "/undo"
    const val REGENERATE = "/regenerate"
    const val STOP = "/stop"
    const val PLAN = "/plan"
    const val RENAME = "/rename"

    /** Order shown in the command card. */
    val all: List<String> = listOf(
        HELP,
        NEW,
        COMPACT,
        RESTORE,
        UNDO,
        REGENERATE,
        STOP,
        PLAN,
        RENAME,
    )

    val names: Set<String> = all.toSet()

    /** The command name and its argument, or null when the line is not one of [all]. */
    fun parse(raw: String): Pair<String, String>? {
        val text = raw.trim()
        if (!text.startsWith("/")) return null
        val name = text.substringBefore(' ').lowercase()
        if (name !in names) return null
        return name to text.substringAfter(' ', "").trim()
    }
}
