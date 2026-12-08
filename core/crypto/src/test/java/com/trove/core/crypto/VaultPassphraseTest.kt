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
}
