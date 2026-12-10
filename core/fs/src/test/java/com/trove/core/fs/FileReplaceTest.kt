package com.trove.core.fs

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files

class FileReplaceTest {
    private fun tmp() = Files.createTempDirectory("trove").toFile()

    /** A real file whose first output stream dies after [failAfter] bytes. */
    private class Flaky(private val inner: FileItem, private val failAfter: Int, private val failures: Int = 1) :
        FileItem by inner {
        private var opened = 0
        override suspend fun openOutputStream(append: Boolean): Result<OutputStream> {
            val real = inner.openOutputStream(append).getOrThrow()
            if (opened++ >= failures) return Result.Success(real)
            return Result.Success(object : OutputStream() {
                var n = 0
                override fun write(b: Int) { check(1); real.write(b) }
                override fun write(b: ByteArray, off: Int, len: Int) { check(len); real.write(b, off, len) }
                private fun check(add: Int) {
                    n += add
                    if (n > failAfter) { real.close(); throw IOException("disk full") }
                }
                override fun close() = real.close()
            })
        }
    }

    private fun setup(old: ByteArray, new: ByteArray): Triple<File, File, File> {
        val dir = tmp()
        val target = File(dir, "photo.jpg").apply { writeBytes(old) }
        val original = File(dir, "orig.bin").apply { writeBytes(old) }
        val replacement = File(dir, "new.bin").apply { writeBytes(new) }
        return Triple(target, original, replacement)
    }

    @Test
    fun replacesTheContents() = runBlocking {
        val (target, original, replacement) = setup(ByteArray(1000) { 1 }, ByteArray(2000) { 2 })
        val r = replaceContents(LocalFileItem(target), replacement, original)
        assertTrue(r is Result.Success)
        assertTrue(target.readBytes().contentEquals(ByteArray(2000) { 2 }))
    }

    @Test
    fun aFailureHalfwayRestoresTheOriginal() = runBlocking {
        val old = ByteArray(5000) { 1 }
        val (target, original, replacement) = setup(old, ByteArray(200_000) { 2 })
        val r = replaceContents(Flaky(LocalFileItem(target), failAfter = 1000), replacement, original)
        assertTrue(r is Result.Failure)
        assertTrue("original must be back, not a stub of the new data", target.readBytes().contentEquals(old))
    }

    @Test
    fun anEmptyReplacementIsRefusedAndNothingIsTouched() = runBlocking {
        val old = ByteArray(300) { 7 }
        val (target, original, replacement) = setup(old, ByteArray(0))
        assertTrue(replaceContents(LocalFileItem(target), replacement, original) is Result.Failure)
        assertTrue(target.readBytes().contentEquals(old))
    }

    @Test
    fun ifRestoringFailsTooTheErrorSaysWhereTheCopyIs() = runBlocking {
        val (target, original, replacement) = setup(ByteArray(5000) { 1 }, ByteArray(200_000) { 2 })
        val r = replaceContents(Flaky(LocalFileItem(target), failAfter = 100, failures = 2), replacement, original)
        assertTrue(r is Result.Failure)
        assertTrue((r as Result.Failure).exception.message!!.contains(original.absolutePath))
    }
}
