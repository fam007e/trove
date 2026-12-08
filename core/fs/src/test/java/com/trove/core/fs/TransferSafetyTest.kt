package com.trove.core.fs

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TransferSafetyTest {
    private fun tempDir(): File = Files.createTempDirectory("trove").toFile()

    @Test
    fun copyIntoOwnFolderKeepsTheOriginal() = runBlocking {
        val dir = tempDir()
        val file = File(dir, "a.txt").apply { writeText("data") }
        val result = LocalFileItem(file).copyTo(LocalFileItem(dir))
        assertTrue(result is Result.Failure)
        assertEquals("data", file.readText())
    }

    @Test
    fun folderCannotBeCopiedOrMovedIntoItself() = runBlocking {
        val dir = tempDir()
        val folder = File(dir, "f").apply { mkdir() }
        val inner = File(folder, "inner").apply { mkdir() }
        assertTrue(LocalFileItem(folder).copyTo(LocalFileItem(inner)) is Result.Failure)
        assertTrue(LocalFileItem(folder).moveTo(LocalFileItem(inner), "f") is Result.Failure)
        assertTrue(inner.isDirectory)
    }

    @Test
    fun moveOntoItselfIsANoOp() = runBlocking {
        val dir = tempDir()
        val file = File(dir, "a.txt").apply { writeText("data") }
        assertTrue(LocalFileItem(file).moveTo(LocalFileItem(dir), "a.txt") is Result.Success)
        assertEquals("data", file.readText())
    }

    @Test
    fun treeCopyRoundTrips() = runBlocking {
        val dir = tempDir()
        val src = File(dir, "src").apply { mkdir() }
        File(src, "sub").mkdir()
        File(src, "sub/a.txt").writeText("data")
        val dest = File(dir, "dest").apply { mkdir() }
        assertTrue(LocalFileItem(src).copyTo(LocalFileItem(dest)) is Result.Success)
        assertEquals("data", File(dest, "src/sub/a.txt").readText())
    }
}
