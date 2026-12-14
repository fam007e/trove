package com.trove.feature.cleaner

import com.trove.feature.cleaner.storage.SpaceHistory
import com.trove.feature.cleaner.storage.SpaceSnapshot
import com.trove.feature.cleaner.storage.StorageAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class StorageAnalyzerTest {
    private val day = 86_400_000L
    private val gb = 1024L * 1024 * 1024

    private fun tree(): File {
        val r = Files.createTempDirectory("sa").toFile()
        fun f(p: String, n: Int) = File(r, p).also { it.parentFile!!.mkdirs(); it.writeBytes(ByteArray(n)) }
        f("Movies/a.mp4", 1000); f("Movies/sub/b.mp4", 500)
        f("Docs/c.pdf", 300); f("top.bin", 50)
        File(r, "Empty").mkdirs()
        return r
    }

    @Test
    fun `sizes roll up per child and sort biggest first`() {
        val r = tree()
        val lvl = StorageAnalyzer.analyze(r)
        assertEquals(1850L, lvl.totalBytes)
        assertEquals(listOf("Movies", "Docs", "top.bin", "Empty"), lvl.entries.map { it.name })
        assertEquals(1500L, lvl.entries[0].sizeBytes)
        assertEquals(2, lvl.entries[0].fileCount)
        assertTrue(lvl.entries[0].isDirectory)
        assertFalse(lvl.truncated)
        assertEquals(listOf("a.mp4", "b.mp4", "c.pdf", "top.bin"), lvl.largestFiles.map { it.name })
    }

    @Test
    fun `largest files list is capped`() {
        val lvl = StorageAnalyzer.analyze(tree(), topFiles = 2)
        assertEquals(listOf("a.mp4", "b.mp4"), lvl.largestFiles.map { it.name })
    }

    @Test
    fun `symlinks are never followed or counted`() {
        val r = tree()
        val outside = Files.createTempDirectory("out").toFile()
        File(outside, "huge.bin").writeBytes(ByteArray(100_000))
        Files.createSymbolicLink(File(r, "Movies/link").toPath(), outside.toPath())
        Files.createSymbolicLink(File(r, "filelink").toPath(), File(outside, "huge.bin").toPath())
        val lvl = StorageAnalyzer.analyze(r)
        assertEquals(1850L, lvl.totalBytes)
        assertTrue(lvl.entries.none { it.name == "link" || it.name == "filelink" })
    }

    @Test
    fun `a file budget marks the result truncated`() {
        val lvl = StorageAnalyzer.analyze(tree(), maxFiles = 2)
        assertTrue(lvl.truncated)
        assertTrue(lvl.totalBytes < 1850L)
    }

    @Test
    fun `a time budget marks the result truncated`() {
        var t = 0L
        val lvl = StorageAnalyzer.analyze(tree(), deadlineMs = 5, clock = { t += 10; t })
        assertTrue(lvl.truncated)
    }

    @Test
    fun `deletion refuses the root, Android, outsiders and parent escapes`() {
        val r = tree()
        File(r, "Android/data").mkdirs()
        assertFalse(StorageAnalyzer.isDeletable(r, r))
        assertFalse(StorageAnalyzer.isDeletable(File(r, "Android"), r))
        assertFalse(StorageAnalyzer.isDeletable(File(r, "Movies/../.."), r))
        assertFalse(StorageAnalyzer.isDeletable(Files.createTempDirectory("other").toFile(), r))
        assertTrue(StorageAnalyzer.isDeletable(File(r, "Movies"), r))
        assertTrue(StorageAnalyzer.isDeletable(File(r, "Android/data"), r)) // below the Android folder is the user's call
    }

    @Test
    fun `a path reached through a symlinked parent is refused`() {
        val r = tree()
        val outside = Files.createTempDirectory("out").toFile()
        File(outside, "x.bin").writeText("x")
        Files.createSymbolicLink(File(r, "gate").toPath(), outside.toPath())
        assertFalse(StorageAnalyzer.isDeletable(File(r, "gate/x.bin"), r))
        assertEquals(0, StorageAnalyzer.delete(listOf(File(r, "gate/x.bin")), r))
        assertTrue(File(outside, "x.bin").exists())
        // the link itself is inside the root and is removed as a link only
        assertEquals(1, StorageAnalyzer.delete(listOf(File(r, "gate")), r))
        assertTrue(File(outside, "x.bin").exists())
    }

    @Test
    fun `delete removes allowed entries and reports the count`() {
        val r = tree()
        assertEquals(2, StorageAnalyzer.delete(listOf(File(r, "Movies"), File(r, "top.bin"), r), r))
        assertFalse(File(r, "Movies").exists())
        assertTrue(File(r, "Docs/c.pdf").exists())
    }

    // ---- history -------------------------------------------------------------

    @Test
    fun `history round-trips and drops junk`() {
        val l = listOf(SpaceSnapshot(1000, 100, 40), SpaceSnapshot(2000, 100, 30))
        assertEquals(l, SpaceHistory.decode(SpaceHistory.encode(l)))
        assertEquals(l, SpaceHistory.decode("junk;2000:100:30;1000:100:40;5:5;-1:100:1;3:100:101;4:0:0;x:y:z"))
        assertTrue(SpaceHistory.decode("").isEmpty())
    }

    @Test
    fun `readings in the same window replace the last one and the list is capped`() {
        val h = SpaceHistory.add(listOf(SpaceSnapshot(1000, 100, 40)), SpaceSnapshot(2000, 100, 38))
        assertEquals(listOf(SpaceSnapshot(2000, 100, 38)), h)
        val spaced = SpaceHistory.add(h, SpaceSnapshot(2000 + SpaceHistory.MIN_GAP_MS, 100, 37))
        assertEquals(2, spaced.size)
        var many = emptyList<SpaceSnapshot>()
        for (i in 0 until SpaceHistory.MAX_SNAPSHOTS + 50) many = SpaceHistory.add(many, SpaceSnapshot(1 + i * day, 100, 50))
        assertEquals(SpaceHistory.MAX_SNAPSHOTS, many.size)
        assertEquals(1 + 50 * day, many.first().timeMs)
    }

    @Test
    fun `growth rate and days until full`() {
        val now = 100 * day
        // used grows 1 GB/day, 20 GB free at the end
        val l = (0..10).map { SpaceSnapshot(now - (10 - it) * day, 100 * gb, (30 - it) * gb) }
        val rate = SpaceHistory.usedBytesPerDay(l, now)!!
        assertTrue(Math.abs(rate / gb - 1.0) < 1e-6)
        assertTrue(Math.abs(SpaceHistory.daysUntilFull(l, now)!! - 20.0) < 1e-6)
    }

    @Test
    fun `no trend from too little data, and no warning when space is freeing up`() {
        val now = 100 * day
        assertNull(SpaceHistory.usedBytesPerDay(emptyList(), now))
        assertNull(SpaceHistory.usedBytesPerDay(listOf(SpaceSnapshot(now, 100, 50)), now))
        assertNull(SpaceHistory.usedBytesPerDay(listOf(SpaceSnapshot(now - day / 2, 100, 50), SpaceSnapshot(now, 100, 49)), now))
        val shrinking = listOf(SpaceSnapshot(now - 5 * day, 100 * gb, 10 * gb), SpaceSnapshot(now, 100 * gb, 40 * gb))
        assertNull(SpaceHistory.daysUntilFull(shrinking, now))
        // readings older than the window are ignored
        assertNull(SpaceHistory.usedBytesPerDay(listOf(SpaceSnapshot(now - 90 * day, 100, 50), SpaceSnapshot(now - 80 * day, 100, 40)), now))
    }
}
