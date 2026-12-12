package com.trove.ui.browse

import com.trove.core.fs.FileItem
import com.trove.core.fs.Result
import java.io.File
import java.util.UUID

/**
 * The built-in image and PDF viewers read plain files by path. A vault file is
 * ciphertext on disk, so to view it we decrypt a short-lived copy into the app's
 * private cache, hand that path to the viewer, and purge the folder as soon as
 * the user is back in the browser (and on the next start if the app was killed).
 *
 * This puts plaintext on disk for the time a file is open. It is private to the
 * app and removed afterwards, but it is not zero: a rooted device or a crash can
 * leave it behind until the next purge.
 */
object VaultTempFiles {
    private const val DIR = "vault_open"

    private fun root(cacheDir: File) = File(cacheDir, DIR)

    /** Decrypts [item] into a fresh private folder and returns the plaintext file. */
    suspend fun decrypt(cacheDir: File, item: FileItem): Result<File> {
        val folder = File(root(cacheDir), UUID.randomUUID().toString())
        val target = File(folder, safeName(item.name))
        return try {
            if (!folder.mkdirs()) return Result.Failure(java.io.IOException("Cannot create temp folder"))
            val input = when (val r = item.openInputStream()) {
                is Result.Success -> r.value
                is Result.Failure -> {
                    folder.deleteRecursively()
                    return Result.Failure(r.exception)
                }
            }
            input.use { i -> target.outputStream().use { o -> i.copyTo(o) } }
            Result.Success(target)
        } catch (e: Exception) {
            // Wrong key, tampered or truncated data: never leave half a file behind.
            folder.deleteRecursively()
            Result.Failure(e)
        }
    }

    /** Removes every decrypted copy. Safe to call at any time no viewer is open. */
    fun purge(cacheDir: File) {
        root(cacheDir).deleteRecursively()
    }

    /** The viewers pick their type from the extension, so keep the name but drop path characters. */
    internal fun safeName(name: String): String =
        name.replace(Regex("[/\\\\\u0000]"), "_").ifBlank { "file" }
}
