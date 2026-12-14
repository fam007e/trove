package com.trove.ui.widgets

object ZoomMath {
    const val MIN = 1f
    const val MAX = 6f

    fun clampScale(scale: Float): Float = scale.coerceIn(MIN, MAX)

    /**
     * Where an axis of the picture should start. Smaller than the view: centred.
     * Larger: free to pan, but never leaving a gap at either edge.
     */
    fun clampOffset(offset: Float, content: Float, view: Float): Float =
        if (content <= view) (view - content) / 2f else offset.coerceIn(view - content, 0f)
}
