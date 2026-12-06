package com.drivecode.app.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiffTest {

    @Test
    fun identicalFilesHaveNoChanges() {
        val lines = lineDiff("a\nb\nc\n", "a\nb\nc\n")
        assertTrue(lines.all { it.kind == DIFF_SAME })
        assertEquals(0 to 0, changedLineCounts(lines))
    }

    @Test
    fun appendedLineShowsAsAddition() {
        val lines = lineDiff("a\nb\n", "a\nb\nc\n")
        assertEquals(1 to 0, changedLineCounts(lines))
        assertEquals(DiffLine(DIFF_SAME, "a"), lines[0])
        assertEquals(DiffLine(DIFF_ADD, "c"), lines.last())
    }

    @Test
    fun replacedLineShowsRemovalBeforeAddition() {
        val lines = lineDiff("one\ntwo\nthree\n", "one\nTWO\nthree\n")
        assertEquals(1 to 1, changedLineCounts(lines))
        val changed = lines.filter { it.kind != DIFF_SAME }
        assertEquals(DIFF_REMOVE, changed[0].kind)
        assertEquals("two", changed[0].text)
        assertEquals(DIFF_ADD, changed[1].kind)
        assertEquals("TWO", changed[1].text)
    }

    @Test
    fun middleInsertKeepsLaterLinesMatched() {
        val before = "setup\nrun\nreport\n"
        val after = "setup\nbuild\nrun\nreport\n"
        val lines = lineDiff(before, after)
        assertEquals(1 to 0, changedLineCounts(lines))
        assertEquals(
            listOf("setup", "build", "run", "report"),
            lines.map { it.text },
        )
    }
}
