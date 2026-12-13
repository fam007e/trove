package com.trove.feature.cleaner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.os.Bundle
import android.os.Environment
import android.text.format.Formatter
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.trove.feature.cleaner.squeezer.SqueezeCandidate
import com.trove.feature.cleaner.squeezer.SqueezeMode
import com.trove.feature.cleaner.squeezer.SqueezeOutcome
import com.trove.feature.cleaner.squeezer.SqueezeSettings
import com.trove.feature.cleaner.squeezer.Squeezer
import com.trove.feature.cleaner.swiper.ImageSampling
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Squeezer: shrink large photos. Default is "save copies" (originals untouched). "Replace originals"
 * is a separate, explicitly confirmed choice. Re-encoding drops metadata (EXIF, location); the
 * orientation is applied to the pixels first so photos do not turn sideways.
 */
class SqueezerActivity : AppCompatActivity() {

    private val storageRoot: File = Environment.getExternalStorageDirectory()
    private var settings = SqueezeSettings()
    private var folder: File = File(storageRoot, "DCIM")
    private var candidates: List<SqueezeCandidate> = emptyList()
    private var job: Job? = null

    private lateinit var status: TextView
    private lateinit var run: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CleanerPrefs.init(this)
        title = "Squeezer"
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#2E3440"))
            setPadding(32, 32, 32, 32)
        }
        status = TextView(this).apply { setTextColor(Color.parseColor("#ECEFF4")); textSize = 14f }
        page.addView(ScrollView(this).apply { addView(status) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun btn(label: String, action: () -> Unit) = Button(this).apply {
            text = label; setBackgroundColor(Color.parseColor("#3B4252")); setTextColor(Color.parseColor("#88C0D0"))
            setOnClickListener { action() }
        }
        page.addView(btn("Folder") { pickFolder() })
        page.addView(btn("Quality and size") { pickQuality() })
        page.addView(btn("Mode: save copies / replace originals") { pickMode() })
        run = btn("Scan") { scan() }
        page.addView(run)
        setContentView(page)
        render()
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    private fun render(extra: String = "") {
        val total = candidates.sumOf { it.sizeBytes }
        status.text = "Folder: ${folder.path.removePrefix(storageRoot.path).ifEmpty { "/" }}\n" +
            "Quality ${settings.quality}, longest edge ${settings.maxEdgePx}px, images over ${Formatter.formatFileSize(this, settings.minBytes)}\n" +
            "Mode: " + (if (settings.mode == SqueezeMode.COPY) "save copies (originals kept)" else "REPLACE originals") + "\n\n" +
            (if (candidates.isEmpty()) "" else "${candidates.size} image(s), ${Formatter.formatFileSize(this, total)} in total\n\n") + extra
    }

    private fun pickFolder() {
        val names = arrayOf("DCIM", "Pictures", "Download", "All of shared storage")
        val dirs = arrayOf("DCIM", "Pictures", "Download", "")
        AlertDialog.Builder(this).setTitle("Folder").setItems(names) { _, w ->
            folder = File(storageRoot, dirs[w]); candidates = emptyList(); run.text = "Scan"; render()
        }.show()
    }

    private fun pickQuality() {
        val presets = listOf(
            "Light: quality 90, up to 4096px" to SqueezeSettings(quality = 90, maxEdgePx = 4096),
            "Balanced: quality 80, up to 2560px" to SqueezeSettings(quality = 80, maxEdgePx = 2560),
            "Strong: quality 65, up to 1920px" to SqueezeSettings(quality = 65, maxEdgePx = 1920),
        )
        AlertDialog.Builder(this).setTitle("Quality and size").setItems(presets.map { it.first }.toTypedArray()) { _, w ->
            settings = presets[w].second.copy(mode = settings.mode); candidates = emptyList(); run.text = "Scan"; render()
        }.show()
    }

    private fun pickMode() {
        AlertDialog.Builder(this).setTitle("What happens to the originals?")
            .setItems(arrayOf("Keep them and save smaller copies (safe)", "Replace them (frees space, cannot be undone)")) { _, w ->
                settings = settings.copy(mode = if (w == 0) SqueezeMode.COPY else SqueezeMode.REPLACE); render()
            }.show()
    }

    private fun scan() {
        if (candidates.isNotEmpty()) { confirmRun(); return }
        val err = settings.validate()
        if (err != null) { render(err); return }
        render("Scanning…")
        lifecycleScope.launch {
            candidates = withContext(Dispatchers.IO) { Squeezer.scan(folder, settings.minBytes) }
            run.text = if (candidates.isEmpty()) "Scan" else "Squeeze ${candidates.size} image(s)"
            render(if (candidates.isEmpty()) "No images over the size limit." else "")
        }
    }

    private fun confirmRun() {
        val replace = settings.mode == SqueezeMode.REPLACE
        AlertDialog.Builder(this)
            .setTitle(if (replace) "Replace ${candidates.size} original(s)?" else "Squeeze ${candidates.size} image(s)?")
            .setMessage(
                if (replace) "Each original is overwritten by a smaller version, only if it ends up at least 5% smaller. " +
                    "Metadata such as location and camera details is removed. This cannot be undone."
                else "Smaller copies are saved next to the originals with “-squeezed” in the name. Originals stay.",
            )
            .setPositiveButton(if (replace) "Replace" else "Squeeze") { _, _ -> execute() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun execute() {
        val list = candidates
        run.isEnabled = false
        job = lifecycleScope.launch {
            var done = 0; var saved = 0L; var skipped = 0
            withContext(Dispatchers.IO) {
                for ((i, c) in list.withIndex()) {
                    if (!isActive) break
                    val r = Squeezer.squeeze(File(c.path), settings) { out -> encode(File(c.path), out) }
                    if (r.outcome == SqueezeOutcome.SQUEEZED) { done++; saved += r.savedBytes } else skipped++
                    withContext(Dispatchers.Main) { render("${i + 1} / ${list.size}  ·  saved ${Formatter.formatFileSize(this@SqueezerActivity, saved)}") }
                }
            }
            if (settings.mode == SqueezeMode.REPLACE && done > 0) CleanerPrefs.logClean("squeezer", done, done, saved)
            candidates = emptyList()
            run.isEnabled = true; run.text = "Scan"
            render("Done: $done squeezed, $skipped skipped (already small, unreadable, or not enough saving).\n" +
                (if (settings.mode == SqueezeMode.COPY) "Originals were kept, so no space is freed yet; delete them yourself once you are happy with the copies." else "Freed ${Formatter.formatFileSize(this@SqueezerActivity, saved)}."))
        }
    }

    /** Decode (down-sampled), apply EXIF rotation, scale to the limit, write in the source format. */
    private fun encode(src: File, out: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var bmp: Bitmap? = null
        try {
            bmp = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply {
                inSampleSize = ImageSampling.sampleSize(bounds.outWidth, bounds.outHeight, settings.maxEdgePx)
            }) ?: return false
            val (w, h) = Squeezer.targetSize(bmp.width, bmp.height, settings.maxEdgePx)
            val m = Matrix()
            if (w != bmp.width) m.postScale(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
            if (src.extension.lowercase() in setOf("jpg", "jpeg")) {
                when (ExifInterface(src.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                    ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                }
            }
            val outBmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            val fmt = when (src.extension.lowercase()) {
                "png" -> Bitmap.CompressFormat.PNG
                "webp" -> Bitmap.CompressFormat.WEBP_LOSSY
                else -> Bitmap.CompressFormat.JPEG
            }
            val ok = FileOutputStream(out).use { outBmp.compress(fmt, settings.quality, it) }
            if (outBmp !== bmp) outBmp.recycle()
            return ok
        } catch (e: OutOfMemoryError) {
            return false
        } finally {
            bmp?.recycle()
        }
    }
}
