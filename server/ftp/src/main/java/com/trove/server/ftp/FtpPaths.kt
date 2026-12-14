package com.trove.server.ftp

import com.trove.core.fs.FileItem
import com.trove.core.fs.Result
import com.trove.core.fs.isValidChildName
import com.trove.core.fs.resolve
import java.io.IOException

/*
 * Every FTP command turns a client-supplied string into a FileItem here, and
 * only here. The client sees a virtual tree whose "/" is the shared root.
 */

private fun FtpSession.base(path: String): FileItem =
    if (path.startsWith("/")) rootDirectory else currentDirectory

suspend fun FtpSession.resolvePath(path: String): Result<FileItem> =
    base(path).resolve(path.trimStart('/'), jailRoot = rootDirectory)

/** Splits "dir/new" into the jailed parent directory and a single valid name. */
suspend fun FtpSession.resolveParent(path: String): Result<Pair<FileItem, String>> {
    val name = path.substringAfterLast('/')
    if (!isValidChildName(name)) return Result.Failure(IOException("Invalid name"))
    val dir = if ('/' in path) path.substringBeforeLast('/').ifEmpty { "/" } else ""
    return base(path).resolve(dir.trimStart('/'), jailRoot = rootDirectory).map { it to name }
}

fun FtpSession.isRoot(item: FileItem): Boolean = item.path == rootDirectory.path

/** Never reveal the absolute device path to a client. */
fun FtpSession.virtualPath(item: FileItem): String =
    "/" + item.path.removePrefix(rootDirectory.path).trimStart('/')
