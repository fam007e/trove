package com.trove.feature.cleaner.storage

import com.trove.core.fs.SafeDelete
import java.io.File
import java.nio.file.Files
import java.util.PriorityQueue

/**
 * Storage Analyzer (clean-room): where did the space go? One walk of a folder yields the size
 * of each direct child (so the UI can drill down level by level) plus the largest files below it.
 * Symlinks are never followed, so nothing is counted twice or counted from another tree.
 */
data class StorageEntry(val path: String, val name: String, val isDirectory: Boolean, val sizeBytes: Long, val fileCount: Int)

data class StorageLevel(
    val dir: String,
    /** Direct children, biggest first. */
    val entries: List<StorageEntry>,
    /** Largest files anywhere below [dir], biggest first. */
    val largestFiles: List<StorageEntry>,
    val totalBytes: Long,
    /** True when the walk hit its time or file budget: sizes are lower bounds. */
    val truncated: Boolean,
    /** Folders that could not be listed (permissions), so their size is missing. */
    val unreadable: Int
)

object StorageAnalyzer {

    fun analyze(
        dir: File,
        topFiles: Int = 50,
        maxFiles: Int = 2_000_000,
        deadlineMs: Long = 60_000,
        clock: () -> Long = System::currentTimeMillis
    ): StorageLevel {
        val deadline = clock() + deadlineMs
        var seen = 0
        var truncated = false
        var unreadable = 0

        val bySize = compareBy<StorageEntry> { it.sizeBytes }
        val heap = PriorityQueue(topFiles.coerceAtLeast(1) + 1, bySize) // min-heap of the biggest files

        fun noteFile(f: File, size: Long) {
            if (topFiles <= 0) return
            if (heap.size < topFiles || size > (heap.peek()?.sizeBytes ?: Long.MIN_VALUE)) {
                heap += StorageEntry(f.absolutePath, f.name, false, size, 1)
                if (heap.size > topFiles) heap.poll()
            }
        }

        /** Returns (bytes, files) below [d], counting every file once. */
        fun walk(d: File): Pair<Long, Int> {
            var bytes = 0L
            var files = 0
            val kids = try { d.listFiles() } catch (_: SecurityException) { null }
            if (kids == null) { unreadable++; return 0L to 0 }
            for (k in kids) {
                if (truncated) break
                if (clock() > deadline || ++seen > maxFiles) { truncated = true; break }
                if (Files.isSymbolicLink(k.toPath())) continue
                if (k.isDirectory) {
                    val (b, c) = walk(k)
                    bytes += b; files += c
                } else if (k.isFile) {
                    val s = k.length()
                    bytes += s; files++
                    noteFile(k, s)
                }
            }
            return bytes to files
        }

        val entries = mutableListOf<StorageEntry>()
        var total = 0L
        val top = try { dir.listFiles() } catch (_: SecurityException) { null }
        if (top == null) unreadable++
        for (k in top.orEmpty()) {
            if (truncated) break
            if (Files.isSymbolicLink(k.toPath())) continue
            if (k.isDirectory) {
                val (b, c) = walk(k)
                entries += StorageEntry(k.absolutePath, k.name, true, b, c)
                total += b
            } else if (k.isFile) {
                val s = k.length()
                entries += StorageEntry(k.absolutePath, k.name, false, s, 1)
                total += s
                noteFile(k, s)
            }
        }
        return StorageLevel(
            dir.absolutePath,
            entries.sortedByDescending { it.sizeBytes },
            heap.sortedByDescending { it.sizeBytes },
            total, truncated, unreadable
        )
    }

    /**
     * May the analyzer delete [path]? Only things strictly inside [storageRoot] — never the root
     * itself, never the top-level Android folder (every app's data lives there), and never
     * through a symlinked parent.
     */
    fun isDeletable(path: File, storageRoot: File): Boolean {
        val root = try { storageRoot.canonicalFile } catch (_: Exception) { return false }
        // "." and ".." as the last segment would slip past the prefix test below.
        if (path.name.isEmpty() || path.name == "." || path.name == "..") return false
        val parent = path.absoluteFile.parentFile ?: return false
        val canonParent = try { parent.canonicalFile } catch (_: Exception) { return false }
        // Resolve only the parent: the entry itself may legitimately be a symlink (deleted as a link).
        val resolved = File(canonParent, path.name)
        if (resolved == root) return false
        if (!resolved.path.startsWith(root.path + File.separator)) return false
        if (canonParent == root && resolved.name == "Android") return false
        return true
    }

    /** Delete [paths] that pass [isDeletable]; returns how many were removed. */
    fun delete(paths: List<File>, storageRoot: File): Int =
        paths.count { isDeletable(it, storageRoot) && SafeDelete.deleteTree(it) }
}
