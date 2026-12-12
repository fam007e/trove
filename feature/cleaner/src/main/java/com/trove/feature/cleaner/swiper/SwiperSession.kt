package com.trove.feature.cleaner.swiper

import com.trove.feature.cleaner.systemcleaner.FilterRules
import java.io.File
import java.nio.file.Files
import java.util.Random

/**
 * Swiper (clean-room): go through files one at a time, keep or mark for deletion, and delete the
 * marked ones only after a final confirmation. This file is the logic; nothing here deletes.
 */
data class SwipeItem(val path: String, val sizeBytes: Long, val modifiedMs: Long)

enum class SwipeOrder { OLDEST, NEWEST, LARGEST, RANDOM }

enum class SwipeDecision { KEEP, DELETE }

object SwiperQueue {

    /**
     * Regular files below [root], without following symlinks and without entering protected trees
     * (Android/, the trash, ...). Stops at [maxFiles] so a huge tree cannot exhaust memory.
     */
    fun scan(root: File, maxFiles: Int = 20_000): List<SwipeItem> {
        val out = ArrayList<SwipeItem>()
        fun walk(dir: File) {
            if (out.size >= maxFiles) return
            val kids = try { dir.listFiles() } catch (_: SecurityException) { null } ?: return
            for (k in kids) {
                if (out.size >= maxFiles) return
                if (Files.isSymbolicLink(k.toPath())) continue
                if (k.isDirectory) {
                    if (!FilterRules.isProtectedDirName(k.name)) walk(k)
                } else if (k.isFile) {
                    out += SwipeItem(k.absolutePath, k.length(), k.lastModified())
                }
            }
        }
        walk(root)
        return out
    }

    /** Items not yet kept in an earlier session, in the chosen order (RANDOM is seeded: repeatable). */
    fun build(items: List<SwipeItem>, alreadyKept: Set<String>, order: SwipeOrder, seed: Long = 1L): List<SwipeItem> {
        val fresh = items.filter { it.path !in alreadyKept }
        return when (order) {
            SwipeOrder.OLDEST -> fresh.sortedWith(compareBy<SwipeItem> { it.modifiedMs }.thenBy { it.path })
            SwipeOrder.NEWEST -> fresh.sortedWith(compareByDescending<SwipeItem> { it.modifiedMs }.thenBy { it.path })
            SwipeOrder.LARGEST -> fresh.sortedWith(compareByDescending<SwipeItem> { it.sizeBytes }.thenBy { it.path })
            SwipeOrder.RANDOM -> fresh.sortedBy { it.path }.shuffled(Random(seed))
        }
    }
}

/** One pass through a queue. Decisions can be undone one at a time; the queue itself never changes. */
class SwiperSession(val queue: List<SwipeItem>) {
    private val decisions = HashMap<String, SwipeDecision>()
    private val history = ArrayList<String>()

    val position: Int get() = history.size
    val total: Int get() = queue.size
    val current: SwipeItem? get() = queue.getOrNull(history.size)
    val finished: Boolean get() = history.size >= queue.size
    val canUndo: Boolean get() = history.isNotEmpty()

    fun decide(d: SwipeDecision): Boolean {
        val item = current ?: return false
        decisions[item.path] = d
        history += item.path
        return true
    }

    /** Takes back the last decision and returns that item so the UI can show it again. */
    fun undo(): SwipeItem? {
        val last = history.removeLastOrNull() ?: return null
        decisions.remove(last)
        return queue.firstOrNull { it.path == last }
    }

    fun toDelete(): List<SwipeItem> = queue.filter { decisions[it.path] == SwipeDecision.DELETE }
    fun kept(): List<SwipeItem> = queue.filter { decisions[it.path] == SwipeDecision.KEEP }
    fun deleteBytes(): Long = toDelete().sumOf { it.sizeBytes }
}

object ImageSampling {
    /** Largest power-of-two subsample that keeps both sides at least [maxPx] (or 1 when already small). */
    fun sampleSize(width: Int, height: Int, maxPx: Int): Int {
        if (width <= 0 || height <= 0 || maxPx <= 0) return 1
        var s = 1
        while (width / (s * 2) >= maxPx && height / (s * 2) >= maxPx) s *= 2
        return s
    }
}
