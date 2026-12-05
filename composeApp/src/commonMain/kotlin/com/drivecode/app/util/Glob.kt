package com.drivecode.app.util

/**
 * Turns a shell-style path glob into a regular expression body that matches a
 * project-relative path with `/` separators. Callers add their own anchors and
 * decide whether a bare name should match at any depth.
 *
 * `**` spans folders, `*` stays inside one name, `?` is one character.
 */
fun globToPathRegex(pattern: String): String {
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

/** A glob compiled for project-relative paths; a bare name matches at any depth. */
fun pathGlob(pattern: String): Regex {
    val clean = pattern.trim().removePrefix("./")
    val prefix = if (clean.contains('/')) "" else "(?:.*/)?"
    return Regex("^$prefix${globToPathRegex(clean)}$")
}
