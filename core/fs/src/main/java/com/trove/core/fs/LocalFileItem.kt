package com.trove.core.fs

import android.system.Os
import android.system.OsConstants
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class LocalFileItem(private val file: File) : FileItem {
    override val name: String get() = file.name
    override val path: String get() = file.absolutePath
    override val size: Long get() = if (file.isDirectory) 0 else file.length()
    override val lastModified: Long get() = file.lastModified()
    override val isDirectory: Boolean get() = file.isDirectory
    override val permissions: PosixPermissions
        get() = try {
            val stat = Os.stat(file.absolutePath)
            val mode = stat.st_mode
            PosixPermissions(
                ownerRead = (mode and OsConstants.S_IRUSR) != 0,
                ownerWrite = (mode and OsConstants.S_IWUSR) != 0,
                ownerExecute = (mode and OsConstants.S_IXUSR) != 0,
                groupRead = (mode and OsConstants.S_IRGRP) != 0,
                groupWrite = (mode and OsConstants.S_IWGRP) != 0,
                groupExecute = (mode and OsConstants.S_IXGRP) != 0,
                otherRead = (mode and OsConstants.S_IROTH) != 0,
                otherWrite = (mode and OsConstants.S_IWOTH) != 0,
                otherExecute = (mode and OsConstants.S_IXOTH) != 0
            )
        } catch (e: Exception) {
            // Fallback to java.io.File basic checks
            PosixPermissions(
                ownerRead = file.canRead(),
                ownerWrite = file.canWrite(),
                ownerExecute = file.canExecute(),
                groupRead = file.canRead(),
                groupWrite = false,
                groupExecute = false,
                otherRead = file.canRead(),
                otherWrite = false,
                otherExecute = false
            )
        }
    override val mimeType: String
        get() {
            if (file.isDirectory) return "inode/directory"
            val extension = MimeTypeMap.getFileExtensionFromUrl(file.absolutePath)
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        }

    override suspend fun listFiles(): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        try {
            val files = file.listFiles()
            if (files != null) {
                Result.Success(files.map { LocalFileItem(it) })
            } else {
                Result.Failure(IOException("Failed to list files or not a directory"))
            }
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun openInputStream(): Result<InputStream> = withContext(Dispatchers.IO) {
        try {
            Result.Success(FileInputStream(file))
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun openOutputStream(append: Boolean): Result<OutputStream> = withContext(Dispatchers.IO) {
        try {
            Result.Success(FileOutputStream(file, append))
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun createFile(name: String): Result<FileItem> = withContext(Dispatchers.IO) {
        if (!isValidChildName(name)) return@withContext Result.Failure(IOException("Invalid name"))
        try {
            val newFile = File(file, name)
            if (newFile.createNewFile()) {
                Result.Success(LocalFileItem(newFile))
            } else {
                Result.Failure(IOException("File already exists or could not be created"))
            }
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun createDirectory(name: String): Result<FileItem> = withContext(Dispatchers.IO) {
        if (!isValidChildName(name)) return@withContext Result.Failure(IOException("Invalid name"))
        try {
            val newDir = File(file, name)
            if (newDir.mkdir()) {
                Result.Success(LocalFileItem(newDir))
            } else {
                Result.Failure(IOException("Directory already exists or could not be created"))
            }
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun delete(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (SafeDelete.deleteTree(file)) {
                Result.Success(Unit)
            } else {
                Result.Failure(IOException("Failed to delete file/directory"))
            }
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun rename(newName: String): Result<FileItem> = withContext(Dispatchers.IO) {
        if (!isValidChildName(newName)) return@withContext Result.Failure(IOException("Invalid name"))
        try {
            val dest = File(file.parentFile, newName)
            if (isOccupied(dest)) {
                Result.Failure(IOException("$newName already exists"))
            } else if (file.renameTo(dest)) {
                Result.Success(LocalFileItem(dest))
            } else {
                Result.Failure(IOException("Failed to rename file"))
            }
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun copyTo(dest: FileItem): Result<FileItem> = copyInto(this, dest)

    override suspend fun moveTo(destDir: FileItem, newName: String): Result<FileItem> = withContext(Dispatchers.IO) {
        if (!isValidChildName(newName)) return@withContext Result.Failure(IOException("Invalid name"))
        if (destDir is LocalFileItem) {
            if (isDirectory && isSameOrDescendant(this@LocalFileItem, destDir)) {
                return@withContext Result.Failure(IOException("Cannot move a folder into itself"))
            }
            val destFile = File(destDir.path, newName)
            // Moving onto its own location is a no-op, never a delete.
            if (destFile.canonicalPath == file.canonicalPath) {
                return@withContext Result.Success(this@LocalFileItem)
            }
            // renameTo() replaces an existing file without a word, so look first.
            if (isOccupied(destFile)) {
                return@withContext Result.Failure(IOException("$newName already exists"))
            }
            if (file.renameTo(destFile)) {
                return@withContext Result.Success(LocalFileItem(destFile))
            }
        }
        // Different volume or backend: copy first, delete the source only on success.
        copyInto(this@LocalFileItem, destDir, newName).flatMap { copied -> delete().map { copied } }
    }

    /** A different entry already sits at [target]. A case-only rename is not one. */
    private fun isOccupied(target: File): Boolean =
        target.exists() && !(
            target.parentFile?.canonicalPath == file.parentFile?.canonicalPath &&
                target.name.equals(file.name, ignoreCase = true) &&
                java.nio.file.Files.isSameFile(target.toPath(), file.toPath())
            )

    override suspend fun findChild(name: String): Result<FileItem> = withContext(Dispatchers.IO) {
        if (!isValidChildName(name)) return@withContext Result.Failure(IOException("Invalid name"))
        try {
            val child = File(file, name)
            if (child.exists()) {
                Result.Success(LocalFileItem(child))
            } else {
                Result.Failure(IOException("Child not found: $name"))
            }
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun getParent(): Result<FileItem?> = withContext(Dispatchers.IO) {
        try {
            val parent = file.parentFile
            Result.Success(parent?.let { LocalFileItem(it) })
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun exists(): Boolean = withContext(Dispatchers.IO) {
        file.exists()
    }
}
