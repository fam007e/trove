package com.trove.feature.cleaner.squeezer

import com.trove.feature.cleaner.systemcleaner.FilterRules
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

/**
 * Squeezer (clean-room): re-encode large images at lower quality / size. It is destructive when it
 * replaces the original, so the rules are strict: write to a temp file first, require a real saving,
 * and only then swap it in. This file is the logic; the actual pixel encoding is injected.
 */
enum class SqueezeMode { COPY, REPLACE }

data class SqueezeSettings(
    val quality: Int = 80,
    val maxEdgePx: Int = 2560,
    val minBytes: Long = 300_000L,
    val mode: SqueezeMode = SqueezeMode.COPY,
) {
    /** Null when valid, otherwise a user-facing reason. */
    fun validate(): String? = when {
        quality !in 30..95 -> "Quality must be between 30 and 95."
        maxEdgePx !in 480..8192 -> "Longest edge must be between 480 and 8192 px."
        minBytes < 0 -> "Minimum size cannot be negative."
        else -> null
    }
}

data class SqueezeCandidate(val path: String, val sizeBytes: Long, val modifiedMs: Long)

enum class SqueezeOutcome { SQUEEZED, SKIPPED_NOT_SMALLER, SKIPPED_FAILED, SKIPPED_GONE }

data class SqueezeResult(val outcome: SqueezeOutcome, val savedBytes: Long, val output: File?)

object Squeezer {

    private val EXTS = setOf("jpg", "jpeg", "png", "webp")
    /** The new file must be at least this much smaller (fraction) or the original is left alone. */
    const val MIN_SAVING = 0.05

    fun isImageName(name: String): Boolean = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in EXTS

    /** Images >= [minBytes] under [root]; no symlinks, no protected trees (Android/, trash, ...). */
    fun scan(root: File, minBytes: Long, maxFiles: Int = 20_000): List<SqueezeCandidate> {
        val out = ArrayList<SqueezeCandidate>()
        fun walk(dir: File) {
            if (out.size >= maxFiles) return
            val kids = try { dir.listFiles() } catch (_: SecurityException) { null } ?: return
            for (k in kids) {
                if (out.size >= maxFiles) return
                if (Files.isSymbolicLink(k.toPath())) continue
                if (k.isDirectory) {
                    if (!FilterRules.isProtectedDirName(k.name)) walk(k)
                } else if (k.isFile && isImageName(k.name) && !isSqueezedName(k.name) && k.length() >= minBytes) {
                    out += SqueezeCandidate(k.absolutePath, k.length(), k.lastModified())
                }
            }
        }
        walk(root)
        return out.sortedByDescending { it.sizeBytes }
    }

    fun isSqueezedName(name: String): Boolean = name.substringBeforeLast('.').endsWith("-squeezed")

    /** Scale so the longest edge is <= [maxEdge]; never enlarges; keeps aspect ratio; min 1 px. */
    fun targetSize(w: Int, h: Int, maxEdge: Int): Pair<Int, Int> {
        require(w > 0 && h > 0 && maxEdge > 0)
        val longest = maxOf(w, h)
        if (longest <= maxEdge) return w to h
        val f = maxEdge.toDouble() / longest
        return maxOf(1, Math.round(w * f).toInt()) to maxOf(1, Math.round(h * f).toInt())
    }

    /** Name for a COPY: "photo.jpg" -> "photo-squeezed.jpg", then "-squeezed-2" ... if taken. */
    fun copyTarget(src: File): File {
        val base = src.name.substringBeforeLast('.')
        val ext = src.name.substringAfterLast('.', "")
        val dot = if (ext.isEmpty()) "" else ".$ext"
        var n = 1
        while (true) {
            val suffix = if (n == 1) "-squeezed" else "-squeezed-$n"
            val f = File(src.parentFile, base + suffix + dot)
            if (!f.exists()) return f
            n++
        }
    }

    fun worthKeeping(originalBytes: Long, newBytes: Long): Boolean =
        newBytes > 0 && newBytes <= originalBytes * (1.0 - MIN_SAVING)

    /**
     * [encode] must write the re-encoded image to the file it is given and return true on success.
     * REPLACE swaps the temp file over the original atomically and keeps its modified time; COPY adds
     * a "-squeezed" sibling and keeps the original. Any failure leaves the original untouched.
     */
    fun squeeze(src: File, settings: SqueezeSettings, encode: (File) -> Boolean): SqueezeResult {
        if (!src.isFile || Files.isSymbolicLink(src.toPath())) return SqueezeResult(SqueezeOutcome.SKIPPED_GONE, 0, null)
        val original = src.length()
        val mtime = src.lastModified()
        val tmp = File(src.parentFile, ".${src.name}.squeeze.tmp")
        try {
            tmp.delete()
            val ok = try { encode(tmp) } catch (_: Exception) { false }
            if (!ok || !tmp.isFile) return SqueezeResult(SqueezeOutcome.SKIPPED_FAILED, 0, null)
            if (!worthKeeping(original, tmp.length())) return SqueezeResult(SqueezeOutcome.SKIPPED_NOT_SMALLER, 0, null)
            val newBytes = tmp.length()
            return when (settings.mode) {
                SqueezeMode.COPY -> {
                    val target = copyTarget(src)
                    Files.move(tmp.toPath(), target.toPath())
                    target.setLastModified(mtime)
                    SqueezeResult(SqueezeOutcome.SQUEEZED, original - newBytes, target)
                }
                SqueezeMode.REPLACE -> {
                    try {
                        Files.move(tmp.toPath(), src.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(tmp.toPath(), src.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                    src.setLastModified(mtime)
                    SqueezeResult(SqueezeOutcome.SQUEEZED, original - newBytes, src)
                }
            }
        } catch (_: Exception) {
            return SqueezeResult(SqueezeOutcome.SKIPPED_FAILED, 0, null)
        } finally {
            tmp.delete()
        }
    }
}
