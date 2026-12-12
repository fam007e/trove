package com.trove.core.crypto

import com.trove.core.fs.LocalFileItem
import com.trove.core.fs.Result
import com.trove.core.fs.copyInto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

class VaultKeyUnlockTest {
    private fun newVault() = LocalFileItem(Files.createTempDirectory("vault").toFile())

    @Test
    fun theDerivedKeyUnlocksWithoutThePassphrase() = runBlocking {
        val dir = newVault()
        VaultManager.createVault(dir, "correct horse").getOrThrow()
        // What the biometric flow stores and later restores: the raw key bytes.
        val salt = TrveHeader.read(File(dir.path, VaultManager.VAULT_META_FILE).inputStream()).salt
        val raw = KeyDerivation.deriveKey("correct horse", salt).encoded
        val restored = javax.crypto.spec.SecretKeySpec(raw, "AES")
        assertTrue(VaultManager.unlockWithKey(dir, restored) is Result.Success)
    }

    @Test
    fun aWrongKeyIsRefused() = runBlocking {
        val dir = newVault()
        VaultManager.createVault(dir, "correct horse").getOrThrow()
        val wrong = javax.crypto.spec.SecretKeySpec(ByteArray(32) { 7 }, "AES")
        assertTrue(VaultManager.unlockWithKey(dir, wrong) is Result.Failure)
    }

    @Test
    fun vaultIdIsStableAndDiffersBetweenVaults() = runBlocking {
        val a = newVault()
        val b = newVault()
        VaultManager.createVault(a, "pw").getOrThrow()
        VaultManager.createVault(b, "pw").getOrThrow()
        val idA = VaultManager.vaultId(a).getOrThrow()
        assertEquals(16, idA.length)
        assertEquals(idA, VaultManager.vaultId(a).getOrThrow())
        assertTrue(idA != VaultManager.vaultId(b).getOrThrow())
        assertTrue(VaultManager.vaultId(newVault()) is Result.Failure)
    }
}
