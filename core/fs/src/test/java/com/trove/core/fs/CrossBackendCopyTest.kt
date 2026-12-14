package com.trove.core.fs

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files

class CrossBackendCopyTest {
    private fun dir() = Files.createTempDirectory("trove").toFile()

    /** Destination folder whose new files accept [okBytes] bytes and then fail. */
    private class FlakyDir(private val inner: FileItem, private val okBytes: Int) : FileItem by inner {
        override suspend fun createFile(name: String): Result<FileItem> =
            inner.createFile(name).map { f -> FlakyFile(f, okBytes) }
    }

    private class FlakyFile(private val inner: FileItem, private val okBytes: Int) : FileItem by inner {
        override suspend fun openOutputStream(append: Boolean): Result<OutputStream> {
            if (okBytes < 0) return Result.Failure(IOException("upload not supported"))
            val real = inner.openOutputStream(append).getOrThrow()
            return Result.Success(object : OutputStream() {
                var n = 0
                override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }
                override fun write(b: ByteArray, off: Int, len: Int) {
                    n += len
                    if (n > okBytes) { real.close(); throw IOException("connection reset") }
                    real.write(b, off, len)
                }
                override fun close() = real.close()
            })
        }
    }

    private class UndeletableFile(private val inner: FileItem) : FileItem by inner {
        override suspend fun delete(): Result<Unit> = Result.Failure(IOException("403 forbidden"))
    }

    private fun source(bytes: ByteArray): Pair<File, File> {
        val d = dir()
        return File(d, "src.bin").apply { writeBytes(bytes) } to dir()
    }

    @Test
    fun copiesAllBytes() = runBlocking {
        val (src, dst) = source(ByteArray(5000) { 7 })
        val r = LocalFileItem(src).copyThroughStreams(LocalFileItem(dst))
        assertTrue(r is Result.Success)
        assertTrue(File(dst, "src.bin").readBytes().contentEquals(ByteArray(5000) { 7 }))
    }

    @Test
    fun noDebrisWhenTheDestinationCannotBeWritten() = runBlocking {
        val (src, dst) = source(ByteArray(100))
        val r = LocalFileItem(src).copyThroughStreams(FlakyDir(LocalFileItem(dst), -1))
        assertTrue(r is Result.Failure)
        assertFalse("empty placeholder must be removed", File(dst, "src.bin").exists())
        assertTrue(src.exists())
    }

    @Test
    fun noPartialFileWhenTheTransferDiesMidway() = runBlocking {
        val (src, dst) = source(ByteArray(200_000) { 1 })
        val r = LocalFileItem(src).copyThroughStreams(FlakyDir(LocalFileItem(dst), 70_000))
        assertTrue(r is Result.Failure)
        assertFalse("half-written file must be removed", File(dst, "src.bin").exists())
    }

    @Test
    fun moveKeepsTheSourceWhenTheCopyFails() = runBlocking {
        val (src, dst) = source(ByteArray(200_000) { 1 })
        val r = LocalFileItem(src).moveThroughStreams(FlakyDir(LocalFileItem(dst), 10), "x.bin")
        assertTrue(r is Result.Failure)
        assertTrue("source must survive a failed move", src.exists())
    }

    @Test
    fun moveRemovesTheSourceAfterAFullCopy() = runBlocking {
        val (src, dst) = source(ByteArray(3000) { 3 })
        val r = LocalFileItem(src).moveThroughStreams(LocalFileItem(dst), "renamed.bin")
        assertTrue(r is Result.Success)
        assertFalse(src.exists())
        assertEquals(3000L, File(dst, "renamed.bin").length())
    }

    @Test
    fun moveReportsWhenTheOriginalCannotBeDeleted() = runBlocking {
        val (src, dst) = source(ByteArray(3000) { 3 })
        val r = UndeletableFile(LocalFileItem(src)).moveThroughStreams(LocalFileItem(dst), "c.bin")
        assertTrue(r is Result.Failure)
        assertTrue((r as Result.Failure).exception.message!!.contains("could not be deleted"))
        assertTrue(File(dst, "c.bin").exists())
        assertTrue(src.exists())
    }
}
