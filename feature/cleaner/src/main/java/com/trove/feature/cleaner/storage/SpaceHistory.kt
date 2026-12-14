package com.trove.feature.cleaner.storage

/**
 * Free-space history and trend (clean-room). Snapshots are tiny (time, total, free) and the list
 * is capped, so it is stored as one preference string.
 */
data class SpaceSnapshot(val timeMs: Long, val totalBytes: Long, val freeBytes: Long) {
    val usedBytes: Long get() = totalBytes - freeBytes
}

object SpaceHistory {
    const val MAX_SNAPSHOTS = 400
    const val MIN_GAP_MS = 6L * 3_600_000L
    private const val DAY_MS = 86_400_000.0

    fun encode(list: List<SpaceSnapshot>): String =
        list.joinToString(";") { "${it.timeMs}:${it.totalBytes}:${it.freeBytes}" }

    /** Lenient: malformed or impossible entries are dropped, the rest kept in time order. */
    fun decode(text: String): List<SpaceSnapshot> =
        text.split(';').mapNotNull { part ->
            val p = part.split(':')
            if (p.size != 3) return@mapNotNull null
            val t = p[0].toLongOrNull() ?: return@mapNotNull null
            val total = p[1].toLongOrNull() ?: return@mapNotNull null
            val free = p[2].toLongOrNull() ?: return@mapNotNull null
            if (t <= 0 || total <= 0 || free < 0 || free > total) null else SpaceSnapshot(t, total, free)
        }.sortedBy { it.timeMs }

    /** Append [s] unless the last snapshot is newer than [MIN_GAP_MS] before it; cap the length. */
    fun add(list: List<SpaceSnapshot>, s: SpaceSnapshot): List<SpaceSnapshot> {
        val last = list.lastOrNull()
        val next = if (last != null && s.timeMs >= last.timeMs && s.timeMs - last.timeMs < MIN_GAP_MS) {
            list.dropLast(1) + s // same window: keep the newest reading instead of piling up
        } else {
            list + s
        }
        return next.takeLast(MAX_SNAPSHOTS)
    }

    /**
     * Least-squares growth of used space in bytes per day over the last [windowDays], or null when
     * there are fewer than two readings or they span under a day (too noisy to mean anything).
     */
    fun usedBytesPerDay(list: List<SpaceSnapshot>, nowMs: Long, windowDays: Int = 30): Double? {
        val pts = list.filter { nowMs - it.timeMs <= windowDays * 86_400_000L }
        if (pts.size < 2 || pts.last().timeMs - pts.first().timeMs < 86_400_000L) return null
        val t0 = pts.first().timeMs
        val xs = pts.map { (it.timeMs - t0) / DAY_MS }
        val ys = pts.map { it.usedBytes.toDouble() }
        val mx = xs.average()
        val my = ys.average()
        val sxx = xs.sumOf { (it - mx) * (it - mx) }
        if (sxx == 0.0) return null
        return xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / sxx
    }

    /** Days until free space runs out at the current growth, or null when it is not shrinking. */
    fun daysUntilFull(list: List<SpaceSnapshot>, nowMs: Long, windowDays: Int = 30): Double? {
        val rate = usedBytesPerDay(list, nowMs, windowDays) ?: return null
        val free = list.lastOrNull()?.freeBytes ?: return null
        return if (rate <= 0.0) null else free / rate
    }
}
