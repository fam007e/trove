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
                source.openInputStream().getOrThrow().use { input ->
                    target.openOutputStream(false).getOrThrow().use { output -> input.copyTo(output) }
                }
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
