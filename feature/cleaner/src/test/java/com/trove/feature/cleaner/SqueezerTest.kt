package com.trove.feature.cleaner

import com.trove.feature.cleaner.squeezer.SqueezeMode
import com.trove.feature.cleaner.squeezer.SqueezeOutcome
import com.trove.feature.cleaner.squeezer.SqueezeSettings
import com.trove.feature.cleaner.squeezer.Squeezer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SqueezerTest {

    private fun dir(): File = Files.createTempDirectory("sq").toFile()
    private fun File.fill(n: Int, b: Byte = 1) = apply { writeBytes(ByteArray(n) { b }) }

    @Test fun targetSizeNeverEnlargesAndKeepsAspect() {
        assertEquals(1000 to 500, Squeezer.targetSize(1000, 500, 2560))
        assertEquals(2560 to 1440, Squeezer.targetSize(5120, 2880, 2560))
        assertEquals(1440 to 2560, Squeezer.targetSize(2880, 5120, 2560))
        assertEquals(1 to 2560, Squeezer.targetSize(1, 100000, 2560))
    }

    @Test fun settingsValidation() {
        assertNull(SqueezeSettings().validate())
        assertNotNull(SqueezeSettings(quality = 10).validate())
        assertNotNull(SqueezeSettings(maxEdgePx = 100).validate())
        assertNotNull(SqueezeSettings(minBytes = -1).validate())
    }

    @Test fun copyNamesAvoidCollisions() {
        val d = dir()
        val src = File(d, "a.jpg").fill(10)
        assertEquals("a-squeezed.jpg", Squeezer.copyTarget(src).name)
        File(d, "a-squeezed.jpg").fill(1)
        assertEquals("a-squeezed-2.jpg", Squeezer.copyTarget(src).name)
    }

    @Test fun scanFindsLargeImagesOnly() {
        val d = dir()
        File(d, "big.jpg").fill(500_000)
        File(d, "small.jpg").fill(1000)
        File(d, "doc.txt").fill(900_000)
        File(d, "big-squeezed.jpg").fill(500_000)
        File(d, "Android").mkdirs(); File(d, "Android/x.png").fill(900_000)
        val found = Squeezer.scan(d, 300_000).map { File(it.path).name }
        assertEquals(listOf("big.jpg"), found)
    }

    @Test fun replaceKeepsMtimeAndUsesSmallerData() {
        val d = dir()
        val src = File(d, "p.jpg").fill(1000); src.setLastModified(1_000_000_000_000L)
        val r = Squeezer.squeeze(src, SqueezeSettings(mode = SqueezeMode.REPLACE)) { it.fill(400); true }
        assertEquals(SqueezeOutcome.SQUEEZED, r.outcome)
        assertEquals(600L, r.savedBytes)
        assertEquals(400L, src.length())
        assertEquals(1_000_000_000_000L, src.lastModified())
        assertEquals(listOf("p.jpg"), d.list()!!.sorted())
    }

    @Test fun copyKeepsTheOriginal() {
        val d = dir()
        val src = File(d, "p.png").fill(1000)
        val r = Squeezer.squeeze(src, SqueezeSettings(mode = SqueezeMode.COPY)) { it.fill(300); true }
        assertEquals(SqueezeOutcome.SQUEEZED, r.outcome)
        assertEquals(1000L, src.length())
        assertEquals(300L, r.output!!.length())
        assertEquals(listOf("p-squeezed.png", "p.png"), d.list()!!.sorted())
    }

    @Test fun notSmallEnoughLeavesEverythingAlone() {
        val d = dir()
        val src = File(d, "p.jpg").fill(1000)
        val r = Squeezer.squeeze(src, SqueezeSettings(mode = SqueezeMode.REPLACE)) { it.fill(980); true }
        assertEquals(SqueezeOutcome.SKIPPED_NOT_SMALLER, r.outcome)
        assertEquals(1000L, src.length())
        assertEquals(listOf("p.jpg"), d.list()!!.sorted())
    }

    @Test fun failureOrExceptionLeavesOriginalAndNoTemp() {
        val d = dir()
        val src = File(d, "p.jpg").fill(1000, 7)
        assertEquals(SqueezeOutcome.SKIPPED_FAILED, Squeezer.squeeze(src, SqueezeSettings(mode = SqueezeMode.REPLACE)) { it.fill(5); false }.outcome)
        assertEquals(SqueezeOutcome.SKIPPED_FAILED, Squeezer.squeeze(src, SqueezeSettings(mode = SqueezeMode.REPLACE)) { it.fill(5); throw IllegalStateException("boom") }.outcome)
        assertEquals(1000L, src.length())
        assertTrue(src.readBytes().all { it == 7.toByte() })
        assertEquals(listOf("p.jpg"), d.list()!!.sorted())
    }

    @Test fun symlinkSourceIsRefused() {
        val d = dir()
        val real = File(d, "real.jpg").fill(1000)
        val link = File(d, "link.jpg")
        Files.createSymbolicLink(link.toPath(), real.toPath())
        val r = Squeezer.squeeze(link, SqueezeSettings(mode = SqueezeMode.REPLACE)) { it.fill(100); true }
        assertEquals(SqueezeOutcome.SKIPPED_GONE, r.outcome)
        assertEquals(1000L, real.length())
        assertFalse(File(d, ".link.jpg.squeeze.tmp").exists())
    }
}
