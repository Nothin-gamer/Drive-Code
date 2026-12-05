package com.drivecode.app.util

/** Line counts for one file edit, used by the change row after a turn. */
data class LineDelta(val added: Int, val removed: Int)

/**
 * Counts added and removed lines after trimming the shared head and tail, so a
 * block edit inside a long file reports the edit and not the whole file.
 */
fun lineDelta(before: String, after: String): LineDelta {
    if (before == after) return LineDelta(0, 0)
    val old = if (before.isEmpty()) emptyList() else before.lines()
    val new = if (after.isEmpty()) emptyList() else after.lines()

    var head = 0
    val shortest = minOf(old.size, new.size)
    while (head < shortest && old[head] == new[head]) head++

    var tail = 0
    while (tail < shortest - head && old[old.size - 1 - tail] == new[new.size - 1 - tail]) tail++

    return LineDelta(
        added = new.size - head - tail,
        removed = old.size - head - tail,
    )
}
