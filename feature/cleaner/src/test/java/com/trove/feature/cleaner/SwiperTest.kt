package com.trove.feature.cleaner

import com.trove.feature.cleaner.swiper.ImageSampling
import com.trove.feature.cleaner.swiper.SwipeDecision
import com.trove.feature.cleaner.swiper.SwipeItem
import com.trove.feature.cleaner.swiper.SwipeOrder
import com.trove.feature.cleaner.swiper.SwiperQueue
import com.trove.feature.cleaner.swiper.SwiperSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SwiperTest {
    private fun item(p: String, size: Long = 1, mod: Long = 0) = SwipeItem(p, size, mod)

    @Test
    fun `scan lists regular files, skips symlinks, protected trees and respects the cap`() {
        val r = Files.createTempDirectory("sw").toFile()
        fun f(p: String, n: Int = 3) = File(r, p).also { it.parentFile!!.mkdirs(); it.writeBytes(ByteArray(n)) }
        f("a.jpg"); f("Pics/b.jpg"); f("Pics/deep/c.png")
        f("Android/data/x/d.bin"); f(".TroveTrash/e.bin")
        val outside = Files.createTempDirectory("out").toFile().also { File(it, "z.bin").writeBytes(ByteArray(9)) }
        Files.createSymbolicLink(File(r, "link").toPath(), outside.toPath())
        Files.createSymbolicLink(File(r, "filelink").toPath(), File(outside, "z.bin").toPath())

        val names = SwiperQueue.scan(r).map { File(it.path).name }.toSet()
        assertEquals(setOf("a.jpg", "b.jpg", "c.png"), names)
        assertEquals(2, SwiperQueue.scan(r, maxFiles = 2).size)
    }

    @Test
    fun `build drops kept files and orders as asked`() {
        val items = listOf(item("/b", 5, 20), item("/a", 9, 10), item("/c", 1, 30), item("/k", 100, 5))
        val kept = setOf("/k")
        assertEquals(listOf("/a", "/b", "/c"), SwiperQueue.build(items, kept, SwipeOrder.OLDEST).map { it.path })
        assertEquals(listOf("/c", "/b", "/a"), SwiperQueue.build(items, kept, SwipeOrder.NEWEST).map { it.path })
        assertEquals(listOf("/a", "/b", "/c"), SwiperQueue.build(items, kept, SwipeOrder.LARGEST).map { it.path })
        val r1 = SwiperQueue.build(items, kept, SwipeOrder.RANDOM, 7).map { it.path }
        assertEquals(r1, SwiperQueue.build(items, kept, SwipeOrder.RANDOM, 7).map { it.path })
        assertEquals(setOf("/a", "/b", "/c"), r1.toSet())
    }

    @Test
    fun `decisions advance, undo steps back and the queue is unchanged`() {
        val s = SwiperSession(listOf(item("/1", 10), item("/2", 20), item("/3", 30)))
        assertEquals("/1", s.current!!.path)
        assertTrue(s.decide(SwipeDecision.DELETE))
        assertTrue(s.decide(SwipeDecision.KEEP))
        assertEquals(2, s.position)
        assertEquals(listOf("/1"), s.toDelete().map { it.path })
        assertEquals(listOf("/2"), s.kept().map { it.path })
        assertEquals(10L, s.deleteBytes())

        assertEquals("/2", s.undo()!!.path)
        assertEquals("/2", s.current!!.path)
        assertTrue(s.kept().isEmpty())
        assertTrue(s.decide(SwipeDecision.DELETE))
        assertEquals(30L, s.deleteBytes())
        assertTrue(s.decide(SwipeDecision.KEEP))
        assertTrue(s.finished)
        assertFalse(s.decide(SwipeDecision.DELETE))
        assertNull(s.current)
        assertEquals(3, s.total)
    }

    @Test
    fun `undo with nothing decided is a no-op`() {
        val s = SwiperSession(listOf(item("/1")))
        assertFalse(s.canUndo)
        assertNull(s.undo())
        assertEquals(0, s.position)
    }

    @Test
    fun `an empty queue is finished immediately`() {
        val s = SwiperSession(emptyList())
        assertTrue(s.finished)
        assertFalse(s.decide(SwipeDecision.KEEP))
        assertTrue(s.toDelete().isEmpty())
    }

    @Test
    fun `image subsampling keeps the picture at least as large as the target`() {
        assertEquals(1, ImageSampling.sampleSize(800, 600, 1024))
        assertEquals(4, ImageSampling.sampleSize(8000, 6000, 1000))
        assertEquals(2, ImageSampling.sampleSize(4000, 3000, 1000)) // height 3000/4 = 750 would fall below 1000
        assertEquals(2, ImageSampling.sampleSize(4000, 3000, 1500))
        assertEquals(1, ImageSampling.sampleSize(0, 0, 100))
        assertEquals(1, ImageSampling.sampleSize(4000, 100, 1000)) // a thin image is limited by its short side
    }
}
