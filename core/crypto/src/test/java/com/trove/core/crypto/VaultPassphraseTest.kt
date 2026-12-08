package com.trove.core.crypto

import com.trove.core.fs.LocalFileItem
import com.trove.core.fs.Result
import com.trove.core.fs.copyInto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VaultPassphraseTest {
    @Test
    fun onlyTheRightPassphraseUnlocks() = runBlocking {
        val dir = LocalFileItem(Files.createTempDirectory("vault").toFile())
        assertTrue(VaultManager.createVault(dir, "correct horse") is Result.Success)
        assertTrue(VaultManager.unlockVault(dir, "wrong") is Result.Failure)
        assertTrue(VaultManager.unlockVault(dir, "correct horse") is Result.Success)
    }

    @Test
    fun filesStayEncryptedInSubfoldersAndDecryptOnTheWayOut() = runBlocking {
        val base = Files.createTempDirectory("vault").toFile()
        val vaultDir = File(base, "v").apply { mkdir() }
        val outside = File(base, "out").apply { mkdir() }
        val plain = File(base, "note.txt").apply { writeText("top secret") }
        val vault = VaultManager.createVault(LocalFileItem(vaultDir), "pw").getOrThrow()
        val sub = vault.createDirectory("sub").getOrThrow()

        val stored = copyInto(LocalFileItem(plain), sub).getOrThrow()
        assertTrue("top secret" !in File(vaultDir, "sub/note.txt").readText(Charsets.ISO_8859_1))

        stored.moveTo(LocalFileItem(outside), "note.txt").getOrThrow()
        assertTrue(File(outside, "note.txt").readText() == "top secret")
        assertTrue(!File(vaultDir, "sub/note.txt").exists())
    }
}
