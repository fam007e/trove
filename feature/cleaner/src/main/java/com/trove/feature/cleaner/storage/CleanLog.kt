package com.trove.feature.cleaner.storage

import java.time.Instant
import java.time.ZoneId

/**
 * Record of completed clean-ups, for the space report (clean-room). Tiny entries, capped list,
 * stored as one preference string.
 *
 * [CleanEvent.bytes] is -1 when the amount is unknown, e.g. a run where only some of the selected
 * items could be deleted. Those runs count as runs and items, but never add to byte totals, so the
 * report never claims space that was not freed.
 */
data class CleanEvent(val timeMs: Long, val module: String, val items: Int, val bytes: Long)

object CleanLog {
    const val MAX_EVENTS = 500
    val MODULES = setOf("apps", "corpses", "system", "dupes", "storage", "swiper", "squeezer")

    fun encode(list: List<CleanEvent>): String =
        list.joinToString(";") { "${it.timeMs}:${it.module}:${it.items}:${it.bytes}" }

    /** Lenient: malformed or impossible entries are dropped, the rest kept in time order. */
    fun decode(text: String): List<CleanEvent> =
        text.split(';').mapNotNull { part ->
            val p = part.split(':')
            if (p.size != 4) return@mapNotNull null
            val t = p[0].toLongOrNull() ?: return@mapNotNull null
            val items = p[2].toIntOrNull() ?: return@mapNotNull null
            val bytes = p[3].toLongOrNull() ?: return@mapNotNull null
            if (t <= 0 || p[1] !in MODULES || items < 0 || bytes < -1) null else CleanEvent(t, p[1], items, bytes)
        }.sortedBy { it.timeMs }

    /**
     * The event for a finished run, or null when nothing was removed. Bytes are claimed only when
     * every requested item went and the sizes are known; a partial run records -1 (unknown).
     */
    fun eventFor(timeMs: Long, module: String, removed: Int, requested: Int, bytesIfAll: Long): CleanEvent? {
        if (removed <= 0 || module !in MODULES) return null
        val bytes = if (removed == requested && bytesIfAll >= 0) bytesIfAll else -1L
        return CleanEvent(timeMs, module, removed, bytes)
    }

    fun add(list: List<CleanEvent>, e: CleanEvent): List<CleanEvent> = (list + e).takeLast(MAX_EVENTS)

    fun totalBytes(list: List<CleanEvent>, sinceMs: Long = 0): Long =
        list.filter { it.timeMs >= sinceMs && it.bytes > 0 }.sumOf { it.bytes }

    fun bytesByModule(list: List<CleanEvent>, sinceMs: Long = 0): Map<String, Long> =
        list.filter { it.timeMs >= sinceMs && it.bytes > 0 }
            .groupBy { it.module }.mapValues { (_, v) -> v.sumOf { it.bytes } }

    /** Freed bytes per calendar month, oldest first, keyed "2026-12". */
    fun bytesByMonth(list: List<CleanEvent>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, Long>> {
        val out = java.util.TreeMap<String, Long>()
        for (e in list) {
            if (e.bytes <= 0) continue
            val d = Instant.ofEpochMilli(e.timeMs).atZone(zone)
            val key = "%04d-%02d".format(d.year, d.monthValue)
            out[key] = (out[key] ?: 0L) + e.bytes
        }
        return out.toList()
    }
}

/** Data for the free-space chart. */
object SpaceReport {
    data class Point(val daysAgo: Double, val freeBytes: Long)

    /** Readings inside the window, oldest first, as days before [nowMs]. */
    fun freeSeries(history: List<SpaceSnapshot>, nowMs: Long, windowDays: Int = 90): List<Point> =
        history.filter { it.timeMs <= nowMs && nowMs - it.timeMs <= windowDays * 86_400_000L }
            .sortedBy { it.timeMs }
            .map { Point((nowMs - it.timeMs) / 86_400_000.0, it.freeBytes) }
}
