package com.trove.feature.cleaner

import com.trove.feature.cleaner.storage.CleanEvent
import com.trove.feature.cleaner.storage.CleanLog
import com.trove.feature.cleaner.storage.SpaceReport
import com.trove.feature.cleaner.storage.SpaceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class CleanLogTest {
    private val day = 86_400_000L

    @Test
    fun `round trip and lenient decode`() {
        val l = listOf(CleanEvent(1000, "apps", 3, 500), CleanEvent(2000, "system", 2, -1))
        assertEquals(l, CleanLog.decode(CleanLog.encode(l)))
        val junk = "junk;2000:system:2:-1;1000:apps:3:500;1:nope:1:1;1:apps:-1:1;1:apps:1:-5;0:apps:1:1;x:y"
        assertEquals(l, CleanLog.decode(junk))
        assertTrue(CleanLog.decode("").isEmpty())
    }

    @Test
    fun `unknown amounts never add to byte totals`() {
        val l = listOf(
            CleanEvent(10 * day, "apps", 3, 1000),
            CleanEvent(20 * day, "system", 5, -1),
            CleanEvent(30 * day, "system", 1, 200),
            CleanEvent(40 * day, "dupes", 2, 0)
        )
        assertEquals(1200L, CleanLog.totalBytes(l))
        assertEquals(200L, CleanLog.totalBytes(l, sinceMs = 25 * day))
        assertEquals(mapOf("apps" to 1000L, "system" to 200L), CleanLog.bytesByModule(l))
    }

    @Test
    fun `months group by calendar month in the given zone`() {
        val jan = 1_769_903_999_999L   // 2026-01-31T23:59:59.999Z
        val feb = 1_769_904_000_000L   // 2026-02-01T00:00:00Z
        val mar = 1_773_532_800_000L   // 2026-03-15T00:00:00Z
        val events = listOf(CleanEvent(mar, "apps", 1, 7), CleanEvent(jan, "apps", 1, 10), CleanEvent(feb, "apps", 1, 5))
        assertEquals(
            listOf("2026-01" to 10L, "2026-02" to 5L, "2026-03" to 7L),
            CleanLog.bytesByMonth(events, ZoneId.of("UTC"))
        )
        // the same instant is already February in a zone ahead of UTC
        assertEquals(
            listOf("2026-02" to 15L, "2026-03" to 7L),
            CleanLog.bytesByMonth(events, ZoneId.of("Asia/Tokyo"))
        )
    }

    @Test
    fun `list is capped at the newest events`() {
        var l = emptyList<CleanEvent>()
        for (i in 1..CleanLog.MAX_EVENTS + 20) l = CleanLog.add(l, CleanEvent(i.toLong(), "apps", 1, 1))
        assertEquals(CleanLog.MAX_EVENTS, l.size)
        assertEquals(21L, l.first().timeMs)
    }

    @Test
    fun `free series is windowed and oldest first`() {
        val now = 100 * day
        val h = listOf(
            SpaceSnapshot(now - 120 * day, 100, 90), SpaceSnapshot(now - 10 * day, 100, 60),
            SpaceSnapshot(now - 2 * day, 100, 50), SpaceSnapshot(now + day, 100, 1)
        )
        val s = SpaceReport.freeSeries(h, now)
        assertEquals(listOf(60L, 50L), s.map { it.freeBytes })
        assertTrue(Math.abs(s[0].daysAgo - 10.0) < 1e-9)
    }

    @Test
    fun `an event claims bytes only for a complete run with known sizes`() {
        assertEquals(CleanEvent(5, "apps", 3, 900), CleanLog.eventFor(5, "apps", 3, 3, 900))
        assertEquals(CleanEvent(5, "apps", 2, -1), CleanLog.eventFor(5, "apps", 2, 3, 900))
        assertEquals(CleanEvent(5, "apps", 3, -1), CleanLog.eventFor(5, "apps", 3, 3, -1))
        assertEquals(null, CleanLog.eventFor(5, "apps", 0, 3, 900))
        assertEquals(null, CleanLog.eventFor(5, "bogus", 1, 1, 1))
        assertTrue("swiper" in CleanLog.MODULES)
        assertTrue("squeezer" in CleanLog.MODULES)
    }
}
