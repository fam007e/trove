package com.trove.ui.browse

import com.trove.core.crypto.VaultManager
import com.trove.core.fs.LocalFileItem
import com.trove.core.fs.Result
import com.trove.core.fs.copyInto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VaultTempFilesTest {
    private fun tmp() = Files.createTempDirectory("trove").toFile()

    private fun vaultWith(name: String, content: String): Pair<com.trove.core.crypto.VaultFileItem, File> {
        val base = tmp()
        val dir = File(base, "v").apply { mkdir() }
        val plain = File(base, name).apply { writeText(content) }
        val vault = runBlocking { VaultManager.createVault(LocalFileItem(dir), "pw").getOrThrow() }
        runBlocking { copyInto(LocalFileItem(plain), vault).getOrThrow() }
        return vault to dir
    }

    @Test
    fun decryptGivesPlaintextWithTheSameNameAndPurgeRemovesIt() = runBlocking {
        val (vault, dir) = vaultWith("photo.jpg", "pixels")
        val cache = tmp()
        val item = (vault.findChild("photo.jpg") as Result.Success).value

        val copy = (VaultTempFiles.decrypt(cache, item) as Result.Success).value

        assertEquals("photo.jpg", copy.name)
        assertEquals("pixels", copy.readText())
        assertTrue(copy.path.startsWith(cache.path))
        assertFalse("ciphertext stays untouched", File(dir, "photo.jpg").readText() == "pixels")

        VaultTempFiles.purge(cache)
        assertFalse(copy.exists())
    }

    @Test
    fun aTamperedFileFailsAndLeavesNothingBehind() = runBlocking {
        val (vault, dir) = vaultWith("doc.pdf", "x".repeat(1000))
        val stored = File(dir, "doc.pdf")
        val bytes = stored.readBytes()
        bytes[bytes.size - 3] = (bytes[bytes.size - 3].toInt() xor 0x55).toByte()
        stored.writeBytes(bytes)
        val cache = tmp()
        val item = (vault.findChild("doc.pdf") as Result.Success).value

        assertTrue(VaultTempFiles.decrypt(cache, item) is Result.Failure)
        assertTrue(File(cache, "vault_open").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun pathCharactersInNamesCannotEscapeTheTempFolder() {
        assertEquals(".._.._x.png", VaultTempFiles.safeName("../../x.png"))
        assertEquals("a_b.png", VaultTempFiles.safeName("a/b.png"))
        assertEquals("a_b.png", VaultTempFiles.safeName("a\\b.png"))
        assertEquals("file", VaultTempFiles.safeName(""))
    }
}
