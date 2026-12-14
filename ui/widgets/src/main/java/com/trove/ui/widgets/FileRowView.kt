package com.trove.ui.widgets

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import com.trove.core.fs.FileItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * FileRowView with Nordic styling and subtle selection/press animations.
 *
 * Visual hierarchy:
 * - Nord Frost Ice Cyan (#88C0D0) folder icons and selection accents
 * - Nord Polar Night & Slate backgrounds with smooth animated selection highlight
 * - Micro-interaction: subtle 0.985x spring press compression and release bounce
 */
class FileRowView(ctx: Context) : View(ctx) {

    // Nordic Theme Palette
    private val colorNord0 = Color.parseColor("#2E3440")
    private val colorNord1 = Color.parseColor("#3B4252")
    private val colorNord3 = Color.parseColor("#4C566A")
    private val colorNord4 = Color.parseColor("#D8DEE9")
    private val colorNord6 = Color.parseColor("#ECEFF4")
    private val colorNord8 = Color.parseColor("#88C0D0") // Frost ice cyan
    private val colorNord10 = Color.parseColor("#5E81AC") // Deep arctic blue

    private val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.sp(15f)
        color = colorNord6
    }
    private val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.sp(12f)
        color = Color.parseColor("#81A1C1") // Nord9 glacier blue
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorNord8
    }
    private val selectionBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(45, 136, 192, 208) // Nord8 with 18% alpha
    }
    private val selectionAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorNord8
    }

    private val iconBounds = RectF()
    private val iconClip = android.graphics.Path()
    private val selectionBounds = RectF()
    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    // Selection animation state
    private var selectionFraction = 0f
    private var selectionAnimator: ValueAnimator? = null

    var isItemSelected: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                animateSelection(value)
            }
        }

    /** "size • date" line, built once per bind instead of on every frame. */
    private var metaText: String = ""

    /** Runs when the bound data changes (not while drawing), so draw never builds strings. */
    private fun refreshMeta(fi: FileItem?) {
        metaText = if (fi == null) "" else
            "${formatSize(displaySize ?: fi.size)}  •  ${dateFormatter.format(Date(fi.lastModified))}"
    }

    var item: FileItem? = null
        set(v) {
            field = v
            contentDescription = v?.name
            refreshMeta(v)
            // Dynamic icon tint based on item type
            iconPaint.color = when {
                v == null -> colorNord3
                v.isDirectory -> colorNord8 // Frost cyan for folders
                v.name.endsWith(".trve", ignoreCase = true) -> colorNord10 // Deep arctic for vault
                else -> colorNord1 // Slate for normal files
            }
            invalidate()
        }

    /** Decoded thumbnail for the row; drawn inside the icon tile when present. */
    var thumbnail: android.graphics.Bitmap? = null
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    /**
     * Computed directory size (async, cached by the adapter). When null the
     * row falls back to [FileItem.size], which is 0 for directories.
     */
    var displaySize: Long? = null
        set(v) {
            if (field != v) {
                field = v
                refreshMeta(item)
                invalidate()
            }
        }

    /** Child item count for folders (async); drawn right-aligned like MiX's "(N)". */
    var itemCount: Int? = null
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    /** Dominant content category of a folder: "audio"/"video"/"image"/"doc"/"apk"/"archive". */
    var contentBadge: String? = null
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    /** Grid rendering mode (icon above, name below) for the view-mode toggle. */
    var gridMode: Boolean = false
        set(v) {
            if (field != v) {
                field = v
                requestLayout()
                invalidate()
            }
        }

    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D08770") // Nord10 aurora orange
        textSize = context.sp(12f)
    }

    /** Extension label paint for files without thumbnails (XML/HTML/PY/BAK…). */
    private val extPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#ECEFF4")
        textSize = context.sp(11f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private fun animateSelection(selected: Boolean) {
        selectionAnimator?.cancel()
        val target = if (selected) 1f else 0f
        selectionAnimator = ValueAnimator.ofFloat(selectionFraction, target).apply {
            duration = 160
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                selectionFraction = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = if (gridMode) context.dpInt(120f) else context.dpInt(58f)
        setMeasuredDimension(width, height)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Subtle touch-down scale compression
                animate()
                    .scaleX(0.985f)
                    .scaleY(0.985f)
                    .setDuration(90)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Spring release back to identity
                animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(140)
                    .setInterpolator(OvershootInterpolator(1.2f))
                    .start()
            }
        }
        return super.onTouchEvent(event)
    }

    // View.onTouchEvent already turns a tap into performClick(); declaring it keeps the
    // accessibility entry point (TalkBack "double tap to activate") explicit.
    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(c: Canvas) {
        val fi = item ?: return
        if (gridMode) {
            drawGrid(c, fi)
            return
        }

        // Animated Selection highlight
        if (selectionFraction > 0.01f) {
            selectionBgPaint.alpha = (45 * selectionFraction).toInt()
            selectionBounds.set(0f, 0f, width.toFloat(), height.toFloat())
            c.drawRect(selectionBounds, selectionBgPaint)

            // Subtle left accent bar in Nord8 Frost Cyan
            val barWidth = context.dp(4f) * selectionFraction
            c.drawRect(0f, 0f, barWidth, height.toFloat(), selectionAccentPaint)
        }

        val padding = context.dp(16f)
        val iconSize = context.dp(38f)

        // Item Icon (rounded rectangle; real thumbnail when one is loaded)
        iconBounds.set(
            padding,
            (height - iconSize) / 2f,
            padding + iconSize,
            (height + iconSize) / 2f
        )
        val thumb = thumbnail
        if (thumb != null && !thumb.isRecycled) {
            val radius = context.dp(6f)
            iconClip.rewind()
            iconClip.addRoundRect(iconBounds, radius, radius, android.graphics.Path.Direction.CW)
            c.save()
            c.clipPath(iconClip)
            drawBitmapCover(c, thumb, iconBounds)
            c.restore()
        } else {
            c.drawRoundRect(iconBounds, context.dp(6f), context.dp(6f), iconPaint)
            drawExtensionLabel(c, fi, iconBounds)
        }

        val textLeft = iconBounds.right + context.dp(16f)
        val availableWidth = width - textLeft - padding

        // Item Name
        val ellipsizedName = TextUtils.ellipsize(
            fi.name,
            namePaint,
            availableWidth,
            TextUtils.TruncateAt.END
        )
        c.drawText(ellipsizedName.toString(), textLeft, height / 2f - context.dp(2f), namePaint)

        // Meta (Size and Date)
        c.drawText(metaText, textLeft, height / 2f + context.dp(17f), metaPaint)
    }

    /** Grid cell: icon tile centered top, name below, count/badge overlaid. */
    private fun drawGrid(c: Canvas, fi: FileItem) {
        // Selection highlight
        if (selectionFraction > 0.01f) {
            selectionBgPaint.alpha = (45 * selectionFraction).toInt()
            selectionBounds.set(0f, 0f, width.toFloat(), height.toFloat())
            c.drawRect(selectionBounds, selectionBgPaint)
        }

        val iconSize = context.dp(56f)
        val top = context.dp(10f)
        iconBounds.set((width - iconSize) / 2f, top, (width + iconSize) / 2f, top + iconSize)
        val thumb = thumbnail
        if (thumb != null && !thumb.isRecycled) {
            val radius = context.dp(8f)
            iconClip.rewind()
            iconClip.addRoundRect(iconBounds, radius, radius, android.graphics.Path.Direction.CW)
            c.save()
            c.clipPath(iconClip)
            drawBitmapCover(c, thumb, iconBounds)
            c.restore()
        } else {
            c.drawRoundRect(iconBounds, context.dp(8f), context.dp(8f), iconPaint)
            drawExtensionLabel(c, fi, iconBounds)
        }
        if (contentBadge != null) {
            c.drawText(badgeGlyph(), iconBounds.right - context.dp(16f), iconBounds.bottom, badgePaint)
        }

        val nameY = iconBounds.bottom + context.dp(22f)
        val ellipsizedName = TextUtils.ellipsize(fi.name, namePaint, width - context.dp(16f), TextUtils.TruncateAt.END)
        c.drawText(
            ellipsizedName.toString(),
            width / 2f - namePaint.measureText(ellipsizedName.toString()) / 2f,
            nameY,
            namePaint
        )
        val meta = if (fi.isDirectory) "${itemCount ?: 0} items" else formatSize(fi.size)
        val metaWidth = metaPaint.measureText(meta)
        c.drawText(meta, width / 2f - metaWidth / 2f, nameY + context.dp(16f), metaPaint)
    }

    /** Uppercase extension label (max 5 chars) centered in the icon tile,
     *  both axes: horizontal via Align.CENTER, vertical via font metrics. */
    private fun drawExtensionLabel(c: Canvas, fi: FileItem, bounds: RectF) {
        val ext = fi.name.substringAfterLast('.', "").uppercase()
        if (ext.isEmpty() || ext.length > 5) return
        val baseline = bounds.centerY() - (extPaint.ascent() + extPaint.descent()) / 2f
        c.drawText(ext, bounds.centerX(), baseline, extPaint)
    }

    private fun badgeGlyph(): String = when (contentBadge) {
        "audio" -> "\u266B"      // ♫
        "video" -> "\u25B6"      // ▶
        "image" -> "\u25A3"      // ▣
        "doc" -> "\u2261"        // ≡
        "apk" -> "\u25C7"        // ◇
        "archive" -> "\u25A4"    // ▤
        else -> ""
    }

    /** Center-crop (cover) draw of [bmp] into [bounds], preserving aspect. */
    private fun drawBitmapCover(c: Canvas, bmp: android.graphics.Bitmap, bounds: RectF) {
        val srcW = bmp.width.toFloat()
        val srcH = bmp.height.toFloat()
        if (srcW <= 0 || srcH <= 0) return
        val dstW = bounds.width()
        val dstH = bounds.height()
        val scale = maxOf(dstW / srcW, dstH / srcH)
        val drawW = srcW * scale
        val drawH = srcH * scale
        val left = bounds.left - (drawW - dstW) / 2f
        val top = bounds.top - (drawH - dstH) / 2f
        c.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), null)
    }

    private fun formatSize(size: Long): String = formatByteSize(size)
}
