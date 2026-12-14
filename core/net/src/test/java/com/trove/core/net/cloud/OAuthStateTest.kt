package com.trove.core.net.cloud

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OAuthStateTest {
    @Test
    fun `states are unique and url safe`() {
        val a = OAuthState.generate()
        val b = OAuthState.generate()
        assertFalse(a == b)
        assertTrue(a.length >= 20)
        assertTrue(a.all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }

    @Test
    fun `matching requires both sides present and equal`() {
        val s = OAuthState.generate()
        assertTrue(OAuthState.matches(s, s))
        assertFalse(OAuthState.matches(s, "other"))
        assertFalse(OAuthState.matches(s, null))
        assertFalse(OAuthState.matches(null, s))
        assertFalse(OAuthState.matches(null, null))
    }
}
