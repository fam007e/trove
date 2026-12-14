package com.trove.core.net.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class BufferedUploadStreamTest {
    private val dir: File = Files.createTempDirectory("trove-up").toFile()

    private fun stream(max: Long, sink: MutableList<ByteArray>) =
        BufferedUploadStream(max, "Test", dir) { f -> sink.add(f.readBytes()) }

    @Test
    fun uploadsTheWrittenBytesOnClose() {
        val sent = mutableListOf<ByteArray>()
        stream(1000, sent).use { it.write(ByteArray(300) { 5 }); it.write(ByteArray(200) { 6 }) }
        assertEquals(1, sent.size)
        assertEquals(500, sent[0].size)
        assertEquals(5.toByte(), sent[0][0])
        assertEquals(6.toByte(), sent[0][499])
        assertEquals("temp file must be removed", 0, dir.listFiles()!!.size)
    }

    @Test
    fun emptyStreamSendsNothing() {
        val sent = mutableListOf<ByteArray>()
        stream(1000, sent).close()
        assertTrue(sent.isEmpty())
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test
    fun overTheLimitFailsAndSendsNothing() {
        val sent = mutableListOf<ByteArray>()
        val s = stream(100, sent)
        s.write(ByteArray(80))
        var thrown = false
        try { s.write(ByteArray(80)) } catch (e: IOException) { thrown = true; assertTrue(e.message!!.contains("at most")) }
        s.close()
        assertTrue(thrown)
        assertTrue("a truncated body must never be uploaded", sent.isEmpty())
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test
    fun closeTwiceUploadsOnce() {
        val sent = mutableListOf<ByteArray>()
        val s = stream(1000, sent)
        s.write(ByteArray(10))
        s.close(); s.close()
        assertEquals(1, sent.size)
    }

    @Test
    fun uploadFailureSurfacesAndCleansUp() {
        val s = BufferedUploadStream(1000, "Test", dir) { throw IOException("403") }
        s.write(ByteArray(10))
        var thrown = false
        try { s.close() } catch (e: IOException) { thrown = true }
        assertTrue(thrown)
        assertFalse(dir.listFiles()!!.isNotEmpty())
    }
}
