package com.trove.feature.cleaner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Environment
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.trove.feature.cleaner.storage.StorageAnalyzer
import com.trove.feature.cleaner.swiper.ImageSampling
import com.trove.feature.cleaner.swiper.SwipeDecision
import com.trove.feature.cleaner.swiper.SwipeItem
import com.trove.feature.cleaner.swiper.SwipeOrder
import com.trove.feature.cleaner.swiper.SwiperQueue
import com.trove.feature.cleaner.swiper.SwiperSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/**
 * Swiper: go through files one by one. Swipe right (or Keep) to keep, swipe left (or Delete) to mark
 * for deletion, Undo to step back. Nothing is deleted while you swipe: marked files are only removed
 * after the final review and a confirmation. Kept files are remembered so the next session skips them.
 */
class SwiperActivity : AppCompatActivity() {

    private val storageRoot: File = Environment.getExternalStorageDirectory()
    private var session: SwiperSession? = null
    private val newlyKept = HashSet<String>()

    private lateinit var info: TextView
    private lateinit var image: ImageView
    private lateinit var fallback: TextView
    private lateinit var review: Button
    private var shownPath: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CleanerPrefs.init(this)
        title = "Swiper"

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#2E3440"))
            setPadding(32, 32, 32, 32)
        }
        info = TextView(this).apply { setTextColor(Color.parseColor("#ECEFF4")); textSize = 13f }
        page.addView(info)

        val stage = FrameLayout(this)
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        fallback = TextView(this).apply {
            setTextColor(Color.parseColor("#81A1C1")); textSize = 14f; gravity = Gravity.CENTER
        }
        stage.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stage.addView(fallback, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val fling = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vx) < 800 || abs(vx) < abs(vy)) return false
                decide(if (vx > 0) SwipeDecision.KEEP else SwipeDecision.DELETE)
                return true
            }
        })
        @Suppress("ClickableViewAccessibility") // the Keep/Delete buttons below are the accessible path
        stage.setOnTouchListener { _, ev -> fling.onTouchEvent(ev) }
        page.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun button(label: String, color: String, action: () -> Unit) = Button(this).apply {
            text = label
            setBackgroundColor(Color.parseColor("#3B4252")); setTextColor(Color.parseColor(color)); textSize = 13f
            setOnClickListener { action() }
        }
        page.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val lp = { LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            addView(button("Delete", "#BF616A") { decide(SwipeDecision.DELETE) }, lp())
            addView(button("Undo", "#81A1C1") { undo() }, lp())
            addView(button("Keep", "#A3BE8C") { decide(SwipeDecision.KEEP) }, lp())
        })
        review = button("Review marked files", "#EBCB8B") { reviewAndDelete() }
        page.addView(review)
        setContentView(page)
        chooseSource()
    }

    override fun onStop() {
        super.onStop()
        saveKept()
    }

    private fun saveKept() {
        if (newlyKept.isEmpty()) return
        CleanerPrefs.swiperKept = CleanerPrefs.swiperKept + newlyKept
        newlyKept.clear()
    }

    // ---- choosing what to go through ------------------------------------------

    private fun chooseSource() {
        val names = listOf("Camera photos and videos", "Pictures", "Download", "All of shared storage")
        val folders = listOf("DCIM/Camera", "Pictures", "Download", "")
        AlertDialog.Builder(this)
            .setTitle("What do you want to go through?")
            .setItems(names.toTypedArray()) { _, w -> chooseOrder(File(storageRoot, folders[w])) }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun chooseOrder(folder: File) {
        val orders = listOf(SwipeOrder.OLDEST, SwipeOrder.NEWEST, SwipeOrder.LARGEST, SwipeOrder.RANDOM)
        AlertDialog.Builder(this)
            .setTitle("Order")
            .setItems(arrayOf("Oldest first", "Newest first", "Largest first", "Random")) { _, w -> start(folder, orders[w]) }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun start(folder: File, order: SwipeOrder) {
        info.text = "Loading…"
        lifecycleScope.launch {
            val queue = withContext(Dispatchers.IO) {
                SwiperQueue.build(SwiperQueue.scan(folder), CleanerPrefs.swiperKept, order, System.currentTimeMillis())
            }
            session = SwiperSession(queue)
            show()
        }
    }

    // ---- swiping ----------------------------------------------------------------

    private fun decide(d: SwipeDecision) {
        val s = session ?: return
        val item = s.current ?: return
        if (s.decide(d) && d == SwipeDecision.KEEP) newlyKept += item.path
        show()
    }

    private fun undo() {
        val s = session ?: return
        s.undo()?.let { newlyKept -= it.path }
        show()
    }

    private fun show() {
        val s = session ?: return
        val marked = s.toDelete().size
        review.text = "Review marked files ($marked)"
        review.isEnabled = marked > 0
        val item = s.current
        if (item == null) {
            shownPath = null
            image.setImageDrawable(null)
            fallback.text = if (s.total == 0) "Nothing to go through here." else "All done. Review the ${marked} marked file(s) below."
            info.text = "${s.position} of ${s.total}"
            return
        }
        info.text = "${s.position + 1} of ${s.total}  ·  ${item.path.removePrefix(storageRoot.path)}\n" +
            "${Formatter.formatFileSize(this, item.sizeBytes)}  ·  ${DateFormat.format("yyyy-MM-dd HH:mm", item.modifiedMs)}"
        shownPath = item.path
        image.setImageDrawable(null)
        fallback.text = File(item.path).name + "\n(no preview)"
        loadPreview(item)
    }

    private fun loadPreview(item: SwipeItem) {
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) { decode(item.path) }
            if (bmp != null && shownPath == item.path) { // the user may have swiped on already
                image.setImageBitmap(bmp)
                fallback.text = ""
            }
        }
    }

    private fun decode(path: String): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) null else {
            val px = resources.displayMetrics.widthPixels
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
                inSampleSize = ImageSampling.sampleSize(bounds.outWidth, bounds.outHeight, px)
            })
        }
    } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }

    // ---- committing ---------------------------------------------------------------

    private fun reviewAndDelete() {
        val s = session ?: return
        val doomed = s.toDelete()
        if (doomed.isEmpty()) return
        val shown = doomed.take(8).joinToString("\n") { File(it.path).name } +
            if (doomed.size > 8) "\n…and ${doomed.size - 8} more" else ""
        AlertDialog.Builder(this)
            .setTitle("Delete ${doomed.size} file(s)?")
            .setMessage("$shown\n\n${Formatter.formatFileSize(this, s.deleteBytes())}. This cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch {
                    val removed = withContext(Dispatchers.IO) {
                        StorageAnalyzer.delete(doomed.map { File(it.path) }, storageRoot)
                    }
                    CleanerPrefs.logClean("swiper", removed, doomed.size, s.deleteBytes())
                    Toast.makeText(this@SwiperActivity, "Deleted $removed of ${doomed.size}", Toast.LENGTH_LONG).show()
                    saveKept()
                    finish()
                }
            }
            .setNegativeButton("Keep swiping", null)
            .show()
    }
}
