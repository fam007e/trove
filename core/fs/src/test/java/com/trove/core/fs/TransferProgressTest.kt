package com.trove.core.fs

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicLong

class TransferProgressTest {
    private fun tempDir(): File = Files.createTempDirectory("trove").toFile()

    private fun bytes(n: Int) = ByteArray(n) { (it % 251).toByte() }

    private class Counting : TransferListener {
        val total = AtomicLong()
        val items = mutableListOf<String>()
        override fun onItem(name: String) { synchronized(items) { items += name } }
        override fun onBytes(count: Long) { total.addAndGet(count) }
    }

    @Test
    fun copyReportsEveryByteAndEveryItem() = runBlocking {
        val src = tempDir()
        File(src, "a.bin").writeBytes(bytes(200_000))
        File(src, "b.bin").writeBytes(bytes(1_000))
        val dest = tempDir()
        val listener = Counting()

        val res = copyInto(LocalFileItem(src), LocalFileItem(dest), "copy", listener)

        assertTrue(res is Result.Success)
        assertEquals(201_000L, listener.total.get())
        assertEquals(3, listener.items.size) // the folder and its two files
        assertTrue(File(dest, "copy/a.bin").readBytes().contentEquals(bytes(200_000)))
    }

    @Test
    fun cancelStopsACopyAndRemovesTheHalfWrittenFile() = runBlocking {
        val src = tempDir()
        val big = File(src, "big.bin").apply { writeBytes(bytes(8_000_000)) }
        val dest = tempDir()
        lateinit var job: kotlinx.coroutines.Job
        val listener = object : TransferListener {
            override fun onBytes(count: Long) { job.cancel() }
        }

        job = launch(Dispatchers.IO, start = CoroutineStart.LAZY) { copyInto(LocalFileItem(big), LocalFileItem(dest), "big.bin", listener) }
        // LAZY + start(): the listener may cancel on the very first chunk, so `job` must be assigned before it runs.
        job.start()
        job.join()

        assertTrue(job.isCancelled)
        assertFalse("partial copy must be removed", File(dest, "big.bin").exists())
        assertEquals("source untouched", 8_000_000L, big.length())
    }

    @Test
    fun cancelInsideAFolderRemovesTheWholeNewFolder() = runBlocking {
        val src = tempDir()
        for (i in 1..3) File(src, "f$i.bin").writeBytes(bytes(500_000))
        val dest = tempDir()
        lateinit var job: kotlinx.coroutines.Job
        val listener = object : TransferListener {
            override fun onBytes(count: Long) { job.cancel() }
        }

        job = launch(Dispatchers.IO, start = CoroutineStart.LAZY) { copyInto(LocalFileItem(src), LocalFileItem(dest), "tree", listener) }
        // LAZY + start(): the listener may cancel on the very first chunk, so `job` must be assigned before it runs.
        job.start()
        job.join()

        assertTrue(job.isCancelled)
        assertFalse(File(dest, "tree").exists())
        assertEquals(3, src.listFiles()!!.size)
    }

    @Test
    fun aCancelledMoveAcrossFoldersKeepsTheSource() = runBlocking {
        // Different classes force copy-then-delete; cancel must happen before the delete.
        val src = tempDir()
        val file = File(src, "keep.bin").apply { writeBytes(bytes(3_000_000)) }
        val dest = tempDir()
        lateinit var job: kotlinx.coroutines.Job
        val listener = object : TransferListener {
            override fun onBytes(count: Long) { job.cancel() }
        }
        job = launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            copyInto(LocalFileItem(file), LocalFileItem(dest), "keep.bin", listener)
                .flatMap { copied -> LocalFileItem(file).delete().map { copied } }
        }
        // LAZY + start(): the listener may cancel on the very first chunk, so `job` must be assigned before it runs.
        job.start()
        job.join()
        assertTrue(file.exists())
        assertFalse(File(dest, "keep.bin").exists())
    }
}
