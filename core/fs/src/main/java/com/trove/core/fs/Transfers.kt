package com.trove.core.fs

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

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
 * Receives progress from [copyInto] and [transferKeepingBoth]. Called on the
 * transfer's own thread, so implementations must be cheap and thread-safe.
 */
interface TransferListener {
    /** A new file or folder is about to be copied. */
    fun onItem(name: String) {}

    /** [count] more bytes have been written. */
    fun onBytes(count: Long) {}
}

/** Size of the buffer between reads; also how often a cancel is noticed. */
private const val CHUNK = 64 * 1024

/**
 * Copies bytes, checking for cancellation before every chunk. The stock
 * InputStream.copyTo never looks, so a cancelled copy of a big file would run
 * to the end.
 */
private suspend fun pump(input: InputStream, output: OutputStream, listener: TransferListener?) {
    val buffer = ByteArray(CHUNK)
    while (true) {
        coroutineContext.ensureActive()
        val n = input.read(buffer)
        if (n < 0) break
        output.write(buffer, 0, n)
        listener?.onBytes(n.toLong())
    }
}

/**
 * Marks backends whose connection carries one transfer at a time (FTP), so a
 * copy within the same backend cannot read and write simultaneously.
 */
interface SingleTransferBackend

private suspend fun copyBytes(source: FileItem, target: FileItem, listener: TransferListener?) {
    if (source is SingleTransferBackend && target is SingleTransferBackend) {
        val staging = File.createTempFile("trove-copy", null)
        try {
            source.openInputStream().getOrThrow().use { i -> staging.outputStream().use { pump(i, it, null) } }
            target.openOutputStream(false).getOrThrow().use { o -> staging.inputStream().use { pump(it, o, listener) } }
        } finally {
            staging.delete()
        }
    } else {
        source.openInputStream().getOrThrow().use { input ->
            target.openOutputStream(false).getOrThrow().use { output -> pump(input, output, listener) }
        }
    }
}

/**
 * Copies [source] (file or tree) to a NEW entry called [name] inside [destDir].
 * Works across any two backends and removes its own partial output on failure.
 * Every backend refuses an existing name on create (the file is never touched),
 * so user-facing callers pick a free name first (transferKeepingBoth).
 */
suspend fun copyInto(
    source: FileItem,
    destDir: FileItem,
    name: String = source.name,
    listener: TransferListener? = null
): Result<FileItem> =
    withContext(Dispatchers.IO) {
        if (source.isDirectory && isSameOrDescendant(source, destDir)) {
            return@withContext Result.Failure(IOException("Cannot copy a folder into itself"))
        }
        val created = if (source.isDirectory) destDir.createDirectory(name) else destDir.createFile(name)
        val target = when (created) {
            is Result.Failure -> return@withContext created
            is Result.Success -> created.value
        }
        listener?.onItem(name)
        val failure: Throwable? = try {
            if (source.isDirectory) {
                copyChildren(source, target, listener)
            } else {
                copyBytes(source, target, listener)
            }
            null
        } catch (e: CancellationException) {
            // Cancelled: remove what we wrote (even though we are cancelled), then let the cancel continue.
            withContext(NonCancellable) { target.delete() }
            throw e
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

private suspend fun copyChildren(source: FileItem, target: FileItem, listener: TransferListener?) {
    for (child in source.listFiles().getOrThrow()) {
        copyInto(child, target, listener = listener).getOrThrow()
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
    wanted: String = source.name,
    listener: TransferListener? = null
): Result<FileItem> {
    // Moving an entry to where it already is must not create "name (1)".
    if (move && source::class == destDir::class && source.getParent().getOrNull()?.path == destDir.path &&
        source.name == wanted
    ) {
        return Result.Success(source)
    }
    val name = freeName(destDir, wanted)
    return when {
        !move -> copyInto(source, destDir, name, listener)
        source::class == destDir::class -> source.moveTo(destDir, name)
        else -> copyInto(source, destDir, name, listener).flatMap { copied -> source.delete().map { copied } }
    }
}
