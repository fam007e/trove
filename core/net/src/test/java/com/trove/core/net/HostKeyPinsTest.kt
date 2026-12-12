package com.trove.core.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HostKeyPinsTest {
    @Test
    fun firstKeyIsPinnedAndAChangeIsRefused() {
        val pins = HostKeyPins(File.createTempFile("pins", null))
        assertTrue(pins.accept("nas", 22, "aa:bb"))
        assertTrue(pins.accept("nas", 22, "aa:bb"))
        assertFalse(pins.accept("nas", 22, "cc:dd"))
        pins.forget("nas", 22)
        assertTrue(pins.accept("nas", 22, "cc:dd"))
    }
}
