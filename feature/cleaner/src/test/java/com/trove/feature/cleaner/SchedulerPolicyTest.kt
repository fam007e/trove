package com.trove.feature.cleaner

import com.trove.feature.cleaner.scheduler.SchedulerPolicy
import com.trove.feature.cleaner.scheduler.SchedulerSettings
import com.trove.feature.cleaner.storage.SpaceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SchedulerPolicyTest {
    private val hour = 3_600_000L
    private val day = 24 * hour
    private fun snap(freePct: Int) = SpaceSnapshot(1, 100L, freePct.toLong())
    private val s = SchedulerSettings(enabled = true, lowSpacePercent = 10)

    @Test
    fun `normalize clamps unsupported values`() {
        val n = SchedulerPolicy.normalize(SchedulerSettings(intervalDays = 2, lowSpacePercent = 99))
        assertEquals(1, n.intervalDays)
        assertEquals(50, n.lowSpacePercent)
        assertEquals(0, SchedulerPolicy.normalize(SchedulerSettings(lowSpacePercent = -4)).lowSpacePercent)
        assertEquals(7, SchedulerPolicy.normalize(SchedulerSettings(intervalDays = 7)).intervalDays)
    }

    @Test
    fun `interval maps to milliseconds and never below a day`() {
        assertEquals(3 * day, SchedulerPolicy.intervalMs(3))
        assertEquals(day, SchedulerPolicy.intervalMs(0))
    }

    @Test
    fun `low space notice needs the threshold crossed`() {
        assertTrue(SchedulerPolicy.shouldNotifyLowSpace(snap(9), s, 0, 10 * day))
        assertFalse(SchedulerPolicy.shouldNotifyLowSpace(snap(10), s, 0, 10 * day)) // exactly at, not below
        assertFalse(SchedulerPolicy.shouldNotifyLowSpace(snap(50), s, 0, 10 * day))
        assertFalse(SchedulerPolicy.shouldNotifyLowSpace(snap(1), s.copy(lowSpacePercent = 0), 0, 10 * day))
    }

    @Test
    fun `low space notice is rate limited and tolerates a clock that went backwards`() {
        val now = 10 * day
        assertFalse(SchedulerPolicy.shouldNotifyLowSpace(snap(5), s, now - 2 * hour, now))
        assertTrue(SchedulerPolicy.shouldNotifyLowSpace(snap(5), s, now - 25 * hour, now))
        assertTrue(SchedulerPolicy.shouldNotifyLowSpace(snap(5), s, now + day, now))
    }

    @Test
    fun `junk notice needs a meaningful amount and a cooldown`() {
        val now = 10 * day
        assertFalse(SchedulerPolicy.shouldNotifyJunk(5, 1024, s, 0, now))
        assertTrue(SchedulerPolicy.shouldNotifyJunk(25, 0, s, 0, now))
        assertTrue(SchedulerPolicy.shouldNotifyJunk(1, 100L * 1024 * 1024, s, 0, now))
        assertFalse(SchedulerPolicy.shouldNotifyJunk(500, 0, s, now - day, now))
        assertTrue(SchedulerPolicy.shouldNotifyJunk(500, 0, s, now - 4 * day, now))
        assertFalse(SchedulerPolicy.shouldNotifyJunk(500, 0, s.copy(scanJunk = false), 0, now))
    }

    @Test
    fun `an empty volume does not divide by zero`() {
        assertTrue(SchedulerPolicy.freePercent(SpaceSnapshot(1, 0, 0)) == 100.0)
    }
}
