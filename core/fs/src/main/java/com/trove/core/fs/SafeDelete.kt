package com.trove.core.fs

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/**
 * Recursive delete that never follows symbolic links.
 *
 * Kotlin's `File.deleteRecursively()` treats a symlink to a folder as a folder: it walks into
 * the target and deletes its contents, so removing a folder that merely *contains* a link can
 * wipe an unrelated tree. Here a link, to a file or to a folder, is removed as a link and its
 * target is left alone.
 */
object SafeDelete {

    /** True when [root] no longer exists afterwards (including when it never did). */
    fun deleteTree(root: File): Boolean {
        val path = root.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return true
        return delete(path)
    }

    /** Delete only what is inside [dir], keeping [dir] itself. Same no-follow rule. */
    fun deleteContents(dir: File): Boolean {
        val path = dir.toPath()
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return false
        var ok = true
        for (child in children(path) ?: return false) ok = delete(child) && ok
        return ok
    }

    private fun children(dir: Path): List<Path>? = try {
        Files.newDirectoryStream(dir).use { it.toList() }
    } catch (_: IOException) {
        null
    }

    private fun delete(path: Path): Boolean {
        var ok = true
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            val kids = children(path)
            if (kids == null) ok = false else for (k in kids) ok = delete(k) && ok
        }
        return try {
            Files.deleteIfExists(path)
            ok
        } catch (_: IOException) {
            false
        }
    }
}
