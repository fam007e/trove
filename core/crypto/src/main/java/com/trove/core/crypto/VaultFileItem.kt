package com.trove.core.crypto

import com.trove.core.fs.FileItem
import com.trove.core.fs.Result
import com.trove.core.fs.copyInto
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.SecretKey

/**
 * A decrypting view of a directory tree: reads decrypt, writes encrypt, using
 * the `TRVE` chunked AEAD format. File and folder names are NOT encrypted.
 *
 * Every member that returns an item or moves bytes is overridden. Anything left
 * to `by delegate` would hand back the unwrapped item, and the next write
 * through it would be plaintext.
 */
class VaultFileItem(
    private val delegate: FileItem,
    private val secretKey: SecretKey,
    private val defaultSalt: ByteArray = ByteArray(TrveHeader.SALT_LENGTH),
    private val vaultRoot: String = delegate.path
) : FileItem by delegate {

    private fun wrap(item: FileItem) = VaultFileItem(item, secretKey, defaultSalt, vaultRoot)

    override suspend fun openInputStream(): Result<InputStream> =
        delegate.openInputStream().map { TrveChunkedInputStream(it, secretKey) }

    // Appending would require rewriting the authenticated final chunk, so
    // every write produces a fresh stream.
    override suspend fun openOutputStream(append: Boolean): Result<OutputStream> =
        delegate.openOutputStream(append = false).map { output ->
            val noncePrefix = ByteArray(TrveHeader.NONCE_PREFIX_LENGTH)
            SecureRandom().nextBytes(noncePrefix)
            TrveChunkedOutputStream(output, secretKey, defaultSalt, noncePrefix)
        }

    override suspend fun createFile(name: String): Result<FileItem> =
        delegate.createFile(name).map(::wrap)

    override suspend fun createDirectory(name: String): Result<FileItem> =
        delegate.createDirectory(name).map(::wrap)

    override suspend fun listFiles(): Result<List<FileItem>> =
        delegate.listFiles().map { list ->
            list.filter { it.name != VaultManager.VAULT_META_FILE }.map(::wrap)
        }

    override suspend fun rename(newName: String): Result<FileItem> =
        delegate.rename(newName).map(::wrap)

    /** Reading through this item decrypts, so a copy out of the vault is plaintext. */
    override suspend fun copyTo(dest: FileItem): Result<FileItem> = copyInto(this, dest)

    override suspend fun moveTo(destDir: FileItem, newName: String): Result<FileItem> {
        // Inside the same vault the ciphertext can simply be renamed.
        if (destDir is VaultFileItem && destDir.secretKey == secretKey) {
            return delegate.moveTo(destDir.delegate, newName).map(::wrap)
        }
        // Leaving the vault: decrypt into the destination, then remove the original.
        return copyInto(this, destDir, newName).flatMap { copied -> delegate.delete().map { copied } }
    }

    override suspend fun findChild(name: String): Result<FileItem> =
        delegate.findChild(name).map(::wrap)

    override suspend fun getParent(): Result<FileItem?> =
        // Never wrap anything above the vault: writes there would be encrypted.
        if (delegate.path == vaultRoot) Result.Success(null)
        else delegate.getParent().map { it?.let(::wrap) }
}
