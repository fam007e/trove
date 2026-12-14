package com.trove.ui.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TextFilesTest {
    @Test
    fun binaryIsRefusedAndSaveReplacesTheFile() {
        assertNull(TextFiles.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 65)))
        assertNull(TextFiles.decode(byteArrayOf(65, 0, 66)))
        assertEquals("héllo", TextFiles.decode("héllo".toByteArray()))
        val file = File.createTempFile("text", ".txt").apply { writeText("old") }
        assertTrue(TextFiles.replace(file, "new".toByteArray()))
        assertEquals("new", file.readText())
    }
}
