package com.drivecode.app.tools

import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class UndoTurnsTest {

    @Test
    fun undoWalksBackThroughTurns() = runBlocking {
        val root = Files.createTempDirectory("undo-turns").toFile()
        try {
            val file = root.resolve("notes.txt")
            file.writeText("one\n")
            val runner = createToolRunner(root.absolutePath)!!
            runner.beginTurn()
            runner.editFile("notes.txt", "one", "two")
            runner.beginTurn()
            runner.editFile("notes.txt", "two", "three")

            assertEquals(2, runner.undoRemaining())

            val first = runner.undoChanges()
            assertEquals(listOf("notes.txt"), first.restored.map { it.path })
            assertEquals("two\n", file.readText())
            assertEquals(1, first.remaining)

            val second = runner.undoChanges()
            assertEquals("one\n", file.readText())
            assertEquals(0, second.remaining)

            val nothing = runner.undoChanges()
            assertEquals(0, nothing.restored.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun createdFileIsDeletedByUndo() = runBlocking {
        val root = Files.createTempDirectory("undo-created").toFile()
        try {
            val runner = createToolRunner(root.absolutePath)!!
            runner.beginTurn()
            runner.writeFile("new.txt", "hello\n")
            val file = root.resolve("new.txt")
            assertEquals(true, file.isFile)

            runner.undoChanges()
            assertEquals(false, file.exists())
            assertEquals(0, runner.undoRemaining())
        } finally {
            root.deleteRecursively()
        }
    }
}
