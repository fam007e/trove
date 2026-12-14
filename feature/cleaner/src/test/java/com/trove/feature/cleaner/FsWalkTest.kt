package com.trove.feature.cleaner

import com.trove.feature.cleaner.core.FsWalk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FsWalkTest {
    @Test
    fun `clearing a cache folder never reaches through a symlink`() {
        val r = Files.createTempDirectory("fw").toFile()
        val victim = File(r, "victim").apply { mkdirs() }
        File(victim, "precious.txt").writeText("x")
        val cache = File(r, "cache").apply { mkdirs() }
        File(cache, "a.bin").writeBytes(ByteArray(100))
        Files.createSymbolicLink(File(cache, "link").toPath(), victim.toPath())

        FsWalk.clearDirContents(cache)

        assertTrue(cache.isDirectory)
        assertEquals(0, cache.list()!!.size)
        assertTrue(File(victim, "precious.txt").exists())
    }
}
