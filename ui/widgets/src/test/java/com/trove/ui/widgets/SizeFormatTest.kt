package com.trove.ui.widgets

import org.junit.Assert.assertEquals
import org.junit.Test

class SizeFormatTest {
    @Test
    fun `small and boundary values`() {
        assertEquals("0 B", formatByteSize(0))
        assertEquals("0 B", formatByteSize(-5))
        assertEquals("1.0 B", formatByteSize(1))
        assertEquals("1023.0 B", formatByteSize(1023))
        assertEquals("1.0 KB", formatByteSize(1024))
        assertEquals("1.0 MB", formatByteSize(1024L * 1024))
        assertEquals("1.5 GB", formatByteSize(1536L * 1024 * 1024))
    }

    @Test
    fun `huge values do not crash`() {
        assertEquals("8.0 EB", formatByteSize(Long.MAX_VALUE))
        assertEquals("1.0 PB", formatByteSize(1L shl 50))
    }
}
