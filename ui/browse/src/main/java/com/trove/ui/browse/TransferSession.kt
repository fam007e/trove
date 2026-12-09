package com.trove.ui.browse

import com.trove.core.fs.TransferListener
import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicLong

/**
 * Live state of one copy/move for the progress dialog. Written from the transfer
 * thread, read from the UI thread, so every field is volatile or atomic.
 */
class TransferSession(private val verb: String, private val totalItems: Int) : TransferListener {
    @Volatile var job: Job? = null
    @Volatile var itemsDone = 0
    @Volatile private var current = ""
    private val bytes = AtomicLong()

    fun itemFinished() { itemsDone++ }
    fun cancel() { job?.cancel() }

    override fun onItem(name: String) { current = name }
    override fun onBytes(count: Long) { bytes.addAndGet(count) }

    /** Text for the dialog body. */
    fun describe(): String = buildString {
        append(verb).append(' ').append(minOf(itemsDone + 1, totalItems)).append(" of ").append(totalItems)
        if (current.isNotEmpty()) append("\n").append(current)
        val b = bytes.get()
        if (b > 0) append("\n").append(formatBytes(b))
    }

    companion object {
        fun formatBytes(n: Long): String = when {
            n >= 1L shl 30 -> "%.1f GB".format(n / (1L shl 30).toDouble())
            n >= 1L shl 20 -> "%.1f MB".format(n / (1L shl 20).toDouble())
            n >= 1L shl 10 -> "%.0f KB".format(n / (1L shl 10).toDouble())
            else -> "$n B"
        }
    }
}
