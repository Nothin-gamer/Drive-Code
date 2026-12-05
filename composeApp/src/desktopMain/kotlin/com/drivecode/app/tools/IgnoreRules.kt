package com.drivecode.app.tools

import java.io.File

/**
 * The rules in a project's `.gitignore`, applied when listing and searching so
 * build output and vendored code never reach the model.
 */
internal class IgnoreRules(root: File) {

    private data class Rule(val regex: Regex, val negated: Boolean, val directoryOnly: Boolean)

    private val rules: List<Rule> = runCatching {
        val file = File(root, ".gitignore")
        if (!file.isFile) emptyList() else file.readLines().mapNotNull(::parse)
    }.getOrDefault(emptyList())

    fun ignored(relativePath: String, isDirectory: Boolean): Boolean {
        if (rules.isEmpty()) return false
        val path = relativePath.replace('\\', '/').trim('/')
        if (path.isEmpty() || path == ".") return false
        var matched = false
        for (rule in rules) {
            if (rule.directoryOnly && !isDirectory) continue
            if (rule.regex.matches(path)) matched = !rule.negated
        }
        return matched
    }

    private fun parse(line: String): Rule? {
        val raw = line.trim()
        if (raw.isEmpty() || raw.startsWith("#")) return null
        val negated = raw.startsWith("!")
        val body = (if (negated) raw.drop(1) else raw).trim()
        if (body.isEmpty() || body.startsWith("#")) return null
        val directoryOnly = body.endsWith("/")
        val pattern = body.removeSuffix("/").removePrefix("/")
        if (pattern.isEmpty()) return null
        // A pattern without a slash matches a name at any depth.
        val prefix = if (pattern.contains('/')) "" else "(?:.*/)?"
        val regex = runCatching { Regex("^$prefix${globToRegex(pattern)}$") }.getOrNull() ?: return null
        return Rule(regex, negated, directoryOnly)
    }

    private fun globToRegex(pattern: String): String {
        val special = charArrayOf('.', '^', '$', '+', '{', '}', '(', ')', '|', '[', ']', '\\')
        val out = StringBuilder()
        var index = 0
        while (index < pattern.length) {
            when {
                pattern.startsWith("**/", index) -> {
                    out.append("(?:.*/)?")
                    index += 3
                }

                pattern.startsWith("**", index) -> {
                    out.append(".*")
                    index += 2
                }

                pattern[index] == '*' -> {
                    out.append("[^/]*")
                    index++
                }

                pattern[index] == '?' -> {
                    out.append("[^/]")
                    index++
                }

                pattern[index] in special -> {
                    out.append('\\').append(pattern[index])
                    index++
                }

                else -> {
                    out.append(pattern[index])
                    index++
                }
            }
        }
        return out.toString()
    }
}
