package com.trove.core.fs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * True when [destDir] is [source] itself or lives inside it. Copying a folder
 * there would recurse into its own output.
 */
fun isSameOrDescendant(source: FileItem, destDir: FileItem): Boolean {
    if (source::class != destDir::class) return false
    val (from, to) = if (source is LocalFileItem) {
        // Canonical form resolves symlinks such as /sdcard -> /storage/emulated/0.
        File(source.path).canonicalPath to File(destDir.path).canonicalPath
    } else {
        source.path to destDir.path
    }
    return to == from || to.startsWith(from.trimEnd('/') + "/")
}

/**
 * Marks backends whose connection carries one transfer at a time (FTP), so a
 * copy within the same backend cannot read and write simultaneously.
 */
interface SingleTransferBackend

private suspend fun copyBytes(source: FileItem, target: FileItem) {
    if (source is SingleTransferBackend && target is SingleTransferBackend) {
        val staging = File.createTempFile("trove-copy", null)
        try {
            source.openInputStream().getOrThrow().use { i -> staging.outputStream().use { i.copyTo(it) } }
            target.openOutputStream(false).getOrThrow().use { o -> staging.inputStream().use { it.copyTo(o) } }
        } finally {
            staging.delete()
        }
    } else {
        source.openInputStream().getOrThrow().use { input ->
            target.openOutputStream(false).getOrThrow().use { output -> input.copyTo(output) }
        }
    }
}

/**
 * Copies [source] (file or tree) to a NEW entry called [name] inside [destDir].
 * Works across any two backends and removes its own partial output on failure.
 * Local storage refuses an existing name; some remote backends replace it on
 * create, so user-facing callers pick a free name first (transferKeepingBoth).
 */
suspend fun copyInto(source: FileItem, destDir: FileItem, name: String = source.name): Result<FileItem> =
    withContext(Dispatchers.IO) {
        if (source.isDirectory && isSameOrDescendant(source, destDir)) {
            return@withContext Result.Failure(IOException("Cannot copy a folder into itself"))
        }
        val created = if (source.isDirectory) destDir.createDirectory(name) else destDir.createFile(name)
        val target = when (created) {
            is Result.Failure -> return@withContext created
            is Result.Success -> created.value
        }
        val failure: Throwable? = try {
            if (source.isDirectory) {
                copyChildren(source, target)
            } else {
                copyBytes(source, target)
            }
            null
        } catch (e: Exception) {
            e
        }
        if (failure == null) {
            Result.Success(target)
        } else {
            target.delete()
            Result.Failure(failure)
        }
    }

private suspend fun copyChildren(source: FileItem, target: FileItem) {
    for (child in source.listFiles().getOrThrow()) {
        copyInto(child, target).getOrThrow()
    }
}

/** "photo.jpg" -> "photo (1).jpg" until nothing in [dir] has that name. */
suspend fun freeName(dir: FileItem, wanted: String): String {
    if (dir.findChild(wanted) !is Result.Success) return wanted
    val dot = wanted.lastIndexOf('.').takeIf { it > 0 } ?: wanted.length
    var n = 1
    while (true) {
        val candidate = "${wanted.substring(0, dot)} ($n)${wanted.substring(dot)}"
        if (dir.findChild(candidate) !is Result.Success) return candidate
        n++
    }
}

/** User-facing copy/move: on a name clash both entries are kept. */
suspend fun transferKeepingBoth(
    source: FileItem,
    destDir: FileItem,
    move: Boolean,
    wanted: String = source.name
): Result<FileItem> {
    // Moving an entry to where it already is must not create "name (1)".
    if (move && source::class == destDir::class && source.getParent().getOrNull()?.path == destDir.path &&
        source.name == wanted
    ) {
        return Result.Success(source)
    }
    val name = freeName(destDir, wanted)
    return when {
        !move -> copyInto(source, destDir, name)
        source::class == destDir::class -> source.moveTo(destDir, name)
        else -> copyInto(source, destDir, name).flatMap { copied -> source.delete().map { copied } }
    }
}
