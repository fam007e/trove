package com.trove.core.fs

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Copies this file into [destDir] by streaming its bytes, for backends that cannot copy
 * server-side (anything to or from a different provider).
 *
 * What this guarantees that the per-backend copies it replaces did not:
 *  - the source stream is closed on every path (it used to leak when the destination failed);
 *  - if creating or writing the destination fails part way, the empty or half-written
 *    destination is deleted, so a failed copy leaves no debris that looks like a real file;
 *  - the returned item exists only when every byte was written.
 */
suspend fun FileItem.copyThroughStreams(destDir: FileItem, targetName: String = name): Result<FileItem> {
    if (isDirectory) return Result.Failure(IOException("$name is a folder; copy its files instead"))
    val input = when (val r = openInputStream()) {
        is Result.Failure -> return Result.Failure(r.exception)
        is Result.Success -> r.value
    }
    var created: FileItem? = null
    try {
        created = destDir.createFile(targetName).getOrThrow()
        val out = created.openOutputStream(append = false).getOrThrow()
        input.use { i -> out.use { o -> i.copyTo(o) } }
        return Result.Success(created)
    } catch (e: Exception) {
        withContext(NonCancellable) { runCatching { created?.delete() } }
        if (e is CancellationException) throw e
        return Result.Failure(e)
    } finally {
        runCatching { input.close() }
    }
}

/**
 * Move = copy, then delete the original, and only after the copy is complete. If the copy
 * fails nothing is deleted. If the delete fails the caller is told the file now exists in
 * both places, instead of being told the move worked.
 */
suspend fun FileItem.moveThroughStreams(destDir: FileItem, newName: String): Result<FileItem> {
    val copy = when (val r = copyThroughStreams(destDir, newName)) {
        is Result.Failure -> return r
        is Result.Success -> r.value
    }
    return when (val d = delete()) {
        is Result.Success -> Result.Success(copy)
        is Result.Failure -> Result.Failure(
            IOException("Copied to ${destDir.name} as $newName, but the original could not be deleted: ${d.exception.message}", d.exception)
        )
    }
}
