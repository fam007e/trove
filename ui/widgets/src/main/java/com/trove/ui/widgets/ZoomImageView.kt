package com.trove.ui.widgets

import android.content.Context
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView

/**
 * Pinch, double-tap and pan on a fitted image. While zoomed it keeps touch
 * events from the surrounding pager; at 1x a swipe still turns the page.
 */
class ZoomImageView(context: Context) : ImageView(context) {
    private var zoom = ZoomMath.MIN
    private var offsetX = 0f
    private var offsetY = 0f

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomTo(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoomTo(if (zoom > ZoomMath.MIN) ZoomMath.MIN else 2.5f, e.x, e.y)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (zoom <= ZoomMath.MIN) return false
            offsetX -= distanceX
            offsetY -= distanceY
            apply()
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        reset()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        reset()
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        gestures.onTouchEvent(event)
        parent?.requestDisallowInterceptTouchEvent(event.pointerCount > 1 || zoom > ZoomMath.MIN)
        return true
    }

    private fun reset() {
        zoom = ZoomMath.MIN
        offsetX = 0f
        offsetY = 0f
        apply()
    }

    /** Scales while keeping the point under ([focusX], [focusY]) in place. */
    private fun zoomTo(target: Float, focusX: Float, focusY: Float) {
        val next = ZoomMath.clampScale(target)
        val factor = next / zoom
        offsetX = focusX - (focusX - offsetX) * factor
        offsetY = focusY - (focusY - offsetY) * factor
        zoom = next
        apply()
    }

    private fun apply() {
        val picture = drawable ?: return
        val w = picture.intrinsicWidth.toFloat()
        val h = picture.intrinsicHeight.toFloat()
        if (w <= 0 || h <= 0 || width == 0 || height == 0) return
        val total = minOf(width / w, height / h) * zoom
        offsetX = ZoomMath.clampOffset(offsetX, w * total, width.toFloat())
        offsetY = ZoomMath.clampOffset(offsetY, h * total, height.toFloat())
        imageMatrix = Matrix().apply {
            setScale(total, total)
            postTranslate(offsetX, offsetY)
        }
    }
}
