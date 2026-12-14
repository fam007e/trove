package com.trove.ui.widgets

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomMathTest {
    @Test
    fun offsetsCentreSmallContentAndBoundPanning() {
        assertEquals(25f, ZoomMath.clampOffset(0f, 50f, 100f))
        assertEquals(0f, ZoomMath.clampOffset(40f, 300f, 100f))
        assertEquals(-200f, ZoomMath.clampOffset(-900f, 300f, 100f))
        assertEquals(6f, ZoomMath.clampScale(50f))
    }
}
