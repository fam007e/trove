package com.trove.feature.cleaner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.text.format.Formatter
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.trove.feature.cleaner.storage.CleanLog
import com.trove.feature.cleaner.storage.SpaceHistory
import com.trove.feature.cleaner.storage.SpaceReport

/**
 * Space report: how much the cleaner has freed (per module and month), the free-space curve of the
 * last 90 days, and the growth trend. Everything comes from the local logs; nothing leaves the device.
 */
class SpaceReportActivity : AppCompatActivity() {

    private val moduleNames = mapOf(
        "apps" to "App Cleaner", "corpses" to "Corpse Finder", "system" to "System Cleaner",
        "dupes" to "Deduplicator", "storage" to "Storage Analyzer", "swiper" to "Swiper", "squeezer" to "Squeezer"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CleanerPrefs.init(this)
        title = "Space report"
        render()
    }

    private fun render() {
        val now = System.currentTimeMillis()
        val log = CleanerPrefs.cleanLog
        val history = CleanerPrefs.spaceHistory
        fun size(b: Long) = Formatter.formatFileSize(this, b)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#2E3440"))
            setPadding(32, 32, 32, 32)
        }
        fun heading(t: String) = root.addView(TextView(this).apply {
            text = t; setTextColor(Color.parseColor("#81A1C1")); textSize = 11f; setPadding(0, 24, 0, 6)
        })
        fun body(t: String) = root.addView(TextView(this).apply {
            text = t; setTextColor(Color.parseColor("#ECEFF4")); textSize = 13f
        })

        heading("FREED BY THE CLEANER")
        if (log.isEmpty()) {
            body("Nothing recorded yet. Totals appear after your first clean-up.")
        } else {
            val month = CleanLog.totalBytes(log, now - 30L * 86_400_000L)
            body("All time: ${size(CleanLog.totalBytes(log))}   ·   last 30 days: ${size(month)}   ·   ${log.size} runs")
            val perModule = CleanLog.bytesByModule(log)
            if (perModule.isNotEmpty()) {
                body(perModule.entries.sortedByDescending { it.value }
                    .joinToString("\n") { "${moduleNames[it.key] ?: it.key}: ${size(it.value)}" })
            }
            if (log.any { it.bytes < 0 }) {
                body("Runs where only some items could be deleted are listed but their size is not counted.")
            }
            val months = CleanLog.bytesByMonth(log).takeLast(12)
            if (months.isNotEmpty()) {
                heading("BY MONTH")
                body(months.reversed().joinToString("\n") { "${it.first}   ${size(it.second)}" })
            }
        }

        heading("FREE SPACE, LAST 90 DAYS")
        val series = SpaceReport.freeSeries(history, now)
        if (series.size < 2) {
            body("The curve appears after the Storage Analyzer has recorded readings on two different days.")
        } else {
            root.addView(SparkView(this).apply {
                points = series.map { it.daysAgo to it.freeBytes.toDouble() }
                contentDescription = "Free space over the last 90 days"
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 360))
            body("Low ${size(series.minOf { it.freeBytes })}   ·   high ${size(series.maxOf { it.freeBytes })}   ·   now ${size(series.last().freeBytes)}")
        }
        val rate = SpaceHistory.usedBytesPerDay(history, now)
        val full = SpaceHistory.daysUntilFull(history, now)
        if (rate != null) {
            val per = size(Math.abs(rate).toLong())
            body((if (rate > 0) "Used space grows ~$per/day" else "Used space shrinks ~$per/day") +
                (if (full != null) " — full in about ${full.toInt()} days at this rate" else ""))
        }

        if (log.isNotEmpty()) {
            heading("RECENT RUNS")
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
            body(log.takeLast(15).reversed().joinToString("\n") {
                val amount = if (it.bytes >= 0) size(it.bytes) else "size unknown"
                "${fmt.format(java.util.Date(it.timeMs))}  ${moduleNames[it.module] ?: it.module}: ${it.items} items, $amount"
            })
            root.addView(Button(this).apply {
                text = "Clear history"
                setBackgroundColor(Color.parseColor("#3B4252"))
                setTextColor(Color.parseColor("#BF616A"))
                setOnClickListener {
                    AlertDialog.Builder(this@SpaceReportActivity)
                        .setMessage("Delete the clean-up log and the free-space readings? Files are not touched.")
                        .setPositiveButton("Clear") { _, _ ->
                            CleanerPrefs.cleanLog = emptyList()
                            CleanerPrefs.spaceHistory = emptyList()
                            render()
                        }
                        .setNegativeButton("Cancel", null).show()
                }
            })
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }
}

/** Minimal line chart. Paints and the path are allocated once; onDraw only rewinds and fills them. */
class SparkView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    /** (daysAgo, value); larger daysAgo is further left. */
    var points: List<Pair<Double, Double>> = emptyList()
        set(v) { field = v; invalidate() }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#88C0D0"); style = Paint.Style.STROKE; strokeWidth = 4f
    }
    private val axis = Paint().apply { color = Color.parseColor("#4C566A"); strokeWidth = 2f }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pts = points
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawLine(0f, h - 1f, w, h - 1f, axis)
        if (pts.size < 2) return
        val maxAge = pts.maxOf { it.first }.coerceAtLeast(1e-9)
        val lo = pts.minOf { it.second }
        val span = (pts.maxOf { it.second } - lo).coerceAtLeast(1.0)
        val pad = 8f
        path.rewind()
        pts.forEachIndexed { i, p ->
            val x = pad + (1f - (p.first / maxAge).toFloat()) * (w - 2 * pad)
            val y = h - pad - ((p.second - lo) / span).toFloat() * (h - 2 * pad)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, line)
    }
}
