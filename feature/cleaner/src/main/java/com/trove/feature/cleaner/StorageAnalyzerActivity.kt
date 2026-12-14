package com.trove.feature.cleaner

import android.graphics.Color
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckedTextView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.trove.feature.cleaner.storage.SpaceHistory
import com.trove.feature.cleaner.storage.SpaceSnapshot
import com.trove.feature.cleaner.storage.StorageAnalyzer
import com.trove.feature.cleaner.storage.StorageEntry
import com.trove.feature.cleaner.storage.StorageLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Storage Analyzer: where the space went. Tap a row to select it, long-press a folder to open it,
 * and delete the selection after a confirmation. Also records free space over time so the header
 * can say how fast storage is filling.
 */
class StorageAnalyzerActivity : AppCompatActivity() {

    private val storageRoot: File = Environment.getExternalStorageDirectory()
    private var current: File = storageRoot
    private var showLargest = false
    private var level: StorageLevel? = null
    private var rows: List<StorageEntry> = emptyList()

    private lateinit var header: TextView
    private lateinit var pathView: TextView
    private lateinit var info: TextView
    private lateinit var list: ListView
    private lateinit var upButton: Button
    private lateinit var modeButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CleanerPrefs.init(this)
        title = "Storage Analyzer"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#2E3440"))
            setPadding(32, 32, 32, 32)
        }
        header = TextView(this).apply { setTextColor(Color.parseColor("#ECEFF4")); textSize = 14f }
        root.addView(header)
        pathView = TextView(this).apply {
            setTextColor(Color.parseColor("#88C0D0")); textSize = 12f; setPadding(0, 16, 0, 0)
        }
        root.addView(pathView)
        info = TextView(this).apply {
            setTextColor(Color.parseColor("#81A1C1")); textSize = 11f; setPadding(0, 4, 0, 8)
            text = "Tap to select · long-press a folder to open it"
        }
        root.addView(info)

        list = ListView(this).apply {
            choiceMode = ListView.CHOICE_MODE_MULTIPLE
            setOnItemLongClickListener { _, _, pos, _ ->
                rows.getOrNull(pos)?.takeIf { it.isDirectory }?.let { open(File(it.path)) }
                true
            }
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(label: String, color: String, action: () -> Unit) = Button(this).apply {
            text = label
            setBackgroundColor(Color.parseColor("#3B4252"))
            setTextColor(Color.parseColor(color))
            textSize = 12f
            setOnClickListener { action() }
        }.also { bar.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
        upButton = button("Up", "#81A1C1") {
            if (current != storageRoot) current.parentFile?.let { open(it) }
        }
        modeButton = button("Largest files", "#81A1C1") { showLargest = !showLargest; render() }
        button("Delete selected", "#BF616A") { confirmDelete() }
        root.addView(bar)
        setContentView(root)

        recordSnapshot()
        open(storageRoot)
    }

    private fun recordSnapshot() {
        try {
            val st = StatFs(storageRoot.path)
            val snap = SpaceSnapshot(System.currentTimeMillis(), st.totalBytes, st.availableBytes)
            CleanerPrefs.spaceHistory = SpaceHistory.add(CleanerPrefs.spaceHistory, snap)
            val history = CleanerPrefs.spaceHistory
            val free = Formatter.formatFileSize(this, snap.freeBytes)
            val total = Formatter.formatFileSize(this, snap.totalBytes)
            val rate = SpaceHistory.usedBytesPerDay(history, snap.timeMs)
            val full = SpaceHistory.daysUntilFull(history, snap.timeMs)
            header.text = buildString {
                append("$free free of $total")
                if (rate != null) {
                    val per = Formatter.formatFileSize(this@StorageAnalyzerActivity, Math.abs(rate).toLong())
                    append(if (rate > 0) "\nGrowing ~$per/day" else "\nShrinking ~$per/day")
                    if (full != null) append(" — full in about ${full.toInt()} days at this rate")
                } else {
                    append("\nTrend appears after readings span a day or more")
                }
            }
        } catch (e: Exception) {
            header.text = "Storage volume unavailable"
        }
    }

    private fun open(dir: File) {
        current = dir
        showLargest = false
        level = null
        rows = emptyList()
        list.adapter = Rows(emptyList())
        pathView.text = dir.path
        info.text = "Scanning…"
        upButton.isEnabled = dir != storageRoot
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { StorageAnalyzer.analyze(dir) }
            if (current != dir) return@launch // user moved on while this was running
            level = result
            render()
        }
    }

    private fun render() {
        val lvl = level ?: return
        rows = if (showLargest) lvl.largestFiles else lvl.entries
        list.adapter = Rows(rows)
        modeButton.text = if (showLargest) "Folders" else "Largest files"
        val total = Formatter.formatFileSize(this, lvl.totalBytes)
        info.text = buildString {
            append("$total here · tap to select · long-press a folder to open it")
            if (lvl.truncated) append("\nScan stopped at its time/file limit: sizes are lower bounds")
            if (lvl.unreadable > 0) append("\n${lvl.unreadable} folders could not be read")
        }
    }

    private fun confirmDelete() {
        val checked = list.checkedItemPositions
        val picked = (0 until checked.size()).filter { checked.valueAt(it) }
            .mapNotNull { rows.getOrNull(checked.keyAt(it)) }
        if (picked.isEmpty()) { Toast.makeText(this, "Nothing selected", Toast.LENGTH_SHORT).show(); return }
        val bytes = picked.sumOf { it.sizeBytes }
        val folders = picked.count { it.isDirectory }
        val names = picked.take(5).joinToString("\n") { it.name } + if (picked.size > 5) "\n…and ${picked.size - 5} more" else ""
        AlertDialog.Builder(this)
            .setTitle("Delete ${picked.size} item(s)?")
            .setMessage("$names\n\n${Formatter.formatFileSize(this, bytes)}" +
                (if (folders > 0) " including $folders folder(s) with everything inside" else "") +
                ".\nThis cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch {
                    val removed = withContext(Dispatchers.IO) {
                        StorageAnalyzer.delete(picked.map { File(it.path) }, storageRoot)
                    }
                    CleanerPrefs.logClean("storage", removed, picked.size, bytes)
                    Toast.makeText(this@StorageAnalyzerActivity, "Deleted $removed of ${picked.size}", Toast.LENGTH_LONG).show()
                    recordSnapshot()
                    open(current)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private inner class Rows(private val data: List<StorageEntry>) : android.widget.BaseAdapter() {
        override fun getCount() = data.size
        override fun getItem(position: Int) = data[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val e = data[position]
            return (convertView as? CheckedTextView ?: CheckedTextView(this@StorageAnalyzerActivity)).apply {
                val size = Formatter.formatFileSize(this@StorageAnalyzerActivity, e.sizeBytes)
                text = if (showLargest) "$size  ${e.path.removePrefix(storageRoot.path)}"
                else "$size  ${e.name}${if (e.isDirectory) "/  (${e.fileCount} files)" else ""}"
                setTextColor(Color.parseColor("#ECEFF4"))
                textSize = 13f
                setPadding(24, 20, 24, 20)
                checkMarkTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#88C0D0"))
            }
        }
    }
}
