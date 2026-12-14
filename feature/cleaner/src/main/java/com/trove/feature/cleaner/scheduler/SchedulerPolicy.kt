package com.trove.feature.cleaner.scheduler

import com.trove.feature.cleaner.storage.SpaceSnapshot

/**
 * Scheduler rules (clean-room), pure so they are unit-tested. The scheduled job only ever
 * *looks and tells*: it records free space, checks it against a threshold and counts reclaimable
 * junk. It never deletes. Deleting stays a manual, previewed step in the app.
 */
data class SchedulerSettings(
    val enabled: Boolean = false,
    val intervalDays: Int = 1,
    val onlyCharging: Boolean = true,
    /** Notify when free space falls below this percentage of the volume; 0 turns it off. */
    val lowSpacePercent: Int = 10,
    /** Also count what the safe System Cleaner filters would remove, and say so when it is a lot. */
    val scanJunk: Boolean = true
)

object SchedulerPolicy {
    val INTERVAL_CHOICES = listOf(1, 3, 7)
    const val LOW_SPACE_COOLDOWN_MS = 24L * 3_600_000L
    const val JUNK_COOLDOWN_MS = 3L * 24L * 3_600_000L
    const val JUNK_MIN_ITEMS = 25
    const val JUNK_MIN_BYTES = 100L * 1024 * 1024

    /** Clamp anything read from preferences into the supported ranges. */
    fun normalize(s: SchedulerSettings): SchedulerSettings = s.copy(
        intervalDays = if (s.intervalDays in INTERVAL_CHOICES) s.intervalDays else INTERVAL_CHOICES.first(),
        lowSpacePercent = s.lowSpacePercent.coerceIn(0, 50)
    )

    fun intervalMs(days: Int): Long = days.coerceAtLeast(1) * 86_400_000L

    fun freePercent(s: SpaceSnapshot): Double = if (s.totalBytes <= 0) 100.0 else s.freeBytes * 100.0 / s.totalBytes

    /** Low-space notice: below the threshold, and not already told within the cooldown. */
    fun shouldNotifyLowSpace(snap: SpaceSnapshot, s: SchedulerSettings, lastNotifiedMs: Long, nowMs: Long): Boolean =
        s.lowSpacePercent > 0 &&
            freePercent(snap) < s.lowSpacePercent &&
            (lastNotifiedMs <= 0 || nowMs - lastNotifiedMs >= LOW_SPACE_COOLDOWN_MS || nowMs < lastNotifiedMs)

    /** Junk notice: only when there is a meaningful amount, and not nagging more than every few days. */
    fun shouldNotifyJunk(items: Int, bytes: Long, s: SchedulerSettings, lastNotifiedMs: Long, nowMs: Long): Boolean =
        s.scanJunk &&
            (items >= JUNK_MIN_ITEMS || bytes >= JUNK_MIN_BYTES) &&
            (lastNotifiedMs <= 0 || nowMs - lastNotifiedMs >= JUNK_COOLDOWN_MS || nowMs < lastNotifiedMs)
}
