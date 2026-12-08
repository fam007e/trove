package com.trove.core.crypto

import com.trove.core.crypto.auth.PasswordGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordGeneratorTest {
    @Test
    fun passwordsAreLongUnambiguousAndUnique() {
        val passwords = List(50) { PasswordGenerator.generate() }
        assertEquals(50, passwords.toSet().size)
        assertTrue(passwords.all { p -> p.length == 12 && p.all { it in PasswordGenerator.ALPHABET } })
    }
}
