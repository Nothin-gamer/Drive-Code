package com.drivecode.app.chat

/** Kind of one line in a review diff. */
const val DIFF_SAME = ' '
const val DIFF_ADD = '+'
const val DIFF_REMOVE = '-'

data class DiffLine(val kind: Char, val text: String)

/** Above this many cells the middle is shown as a plain replacement. */
private const val MAX_DIFF_CELLS = 2_000_000

/**
 * Line diff between a file before and after a turn.
 *
 * Lines shared at the top and bottom are matched first, then the middle uses a
 * longest-common-subsequence table, so a small edit reads as a few changed lines
 * instead of the whole file. Removals come before additions for a replaced line.
 */
fun lineDiff(before: String, after: String): List<DiffLine> {
    val a = diffLines(before)
    val b = diffLines(after)
    if (a.size.toLong() * b.size.toLong() > MAX_DIFF_CELLS) {
        return a.map { DiffLine(DIFF_REMOVE, it) } + b.map { DiffLine(DIFF_ADD, it) }
    }

    var start = 0
    while (start < a.size && start < b.size && a[start] == b[start]) start++
    var endA = a.size
    var endB = b.size
    while (endA > start && endB > start && a[endA - 1] == b[endB - 1]) {
        endA--
        endB--
    }

    val midA = a.subList(start, endA)
    val midB = b.subList(start, endB)
    val result = ArrayList<DiffLine>(a.size + b.size)
    for (index in 0 until start) result += DiffLine(DIFF_SAME, a[index])

    val n = midA.size
    val m = midB.size
    if (n == 0) {
        midB.forEach { result += DiffLine(DIFF_ADD, it) }
    } else if (m == 0) {
        midA.forEach { result += DiffLine(DIFF_REMOVE, it) }
    } else {
        val table = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                table[i][j] = if (midA[i] == midB[j]) {
                    table[i + 1][j + 1] + 1
                } else {
                    maxOf(table[i + 1][j], table[i][j + 1])
                }
            }
        }
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                midA[i] == midB[j] -> {
                    result += DiffLine(DIFF_SAME, midA[i])
                    i++
                    j++
                }

                table[i + 1][j] >= table[i][j + 1] -> {
                    result += DiffLine(DIFF_REMOVE, midA[i])
                    i++
                }

                else -> {
                    result += DiffLine(DIFF_ADD, midB[j])
                    j++
                }
            }
        }
        while (i < n) {
            result += DiffLine(DIFF_REMOVE, midA[i])
            i++
        }
        while (j < m) {
            result += DiffLine(DIFF_ADD, midB[j])
            j++
        }
    }

    for (index in endA until a.size) result += DiffLine(DIFF_SAME, a[index])
    return result
}

/** A file's lines, without the empty entry a trailing newline would leave. */
private fun diffLines(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    return text.replace("\r\n", "\n").removeSuffix("\n").split('\n')
}

/** Counts the changed lines of a diff. */
fun changedLineCounts(lines: List<DiffLine>): Pair<Int, Int> {
    var added = 0
    var removed = 0
    lines.forEach { line ->
        when (line.kind) {
            DIFF_ADD -> added++
            DIFF_REMOVE -> removed++
        }
    }
    return added to removed
}
