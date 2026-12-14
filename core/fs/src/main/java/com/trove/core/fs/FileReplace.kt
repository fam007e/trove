package com.trove.core.fs

import java.io.File
import java.io.IOException

/**
 * Replaces the bytes of [item] with those of [newContent], and puts the old bytes back
 * if anything goes wrong.
 *
 * FileItem has no atomic "replace", and opening an output stream truncates the target
 * at once. Copying straight into it means one failed read, one dropped connection or a
 * full disk leaves the user's photo or song cut off. So:
 *
 *  1. refuse an empty replacement (a bug upstream must not blank a file);
 *  2. write [newContent] and check that every byte arrived;
 *  3. on failure write [original] back, and report both problems if that fails too.
 *
 * [original] must be an untouched copy of what [item] held before the edit.
 */
suspend fun replaceContents(item: FileItem, newContent: File, original: File): Result<Unit> {
    if (newContent.length() == 0L) {
        return Result.Failure(IOException("Refusing to replace ${item.name} with an empty file"))
    }
    return try {
        writeAll(item, newContent)
        Result.Success(Unit)
    } catch (e: Exception) {
        try {
            writeAll(item, original)
            Result.Failure(IOException("Could not save ${item.name}; the original was restored: ${e.message}", e))
        } catch (restoreError: Exception) {
            e.addSuppressed(restoreError)
            Result.Failure(
                IOException(
                    "Could not save ${item.name} and could not restore it: ${restoreError.message}. " +
                        "A copy of the original is kept at ${original.absolutePath}",
                    e
                )
            )
        }
    }
}

private suspend fun writeAll(item: FileItem, source: File) {
    val out = item.openOutputStream(append = false).getOrThrow()
    var written = 0L
    out.use { o ->
        source.inputStream().use { i ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = i.read(buffer)
                if (n < 0) break
                o.write(buffer, 0, n)
                written += n
            }
        }
    }
    if (written != source.length()) {
        throw IOException("Wrote $written of ${source.length()} bytes")
    }
}
