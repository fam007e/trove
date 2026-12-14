package com.trove.feature.cleaner.scheduler

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import com.trove.feature.cleaner.CleanerPrefs
import com.trove.feature.cleaner.storage.SpaceHistory
import com.trove.feature.cleaner.storage.SpaceSnapshot
import com.trove.feature.cleaner.systemcleaner.DefaultFilters
import com.trove.feature.cleaner.systemcleaner.SystemCleanerScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The scheduled job. It looks and tells, it never deletes: it records a free-space reading
 * (which feeds the trend in the Space report), compares free space with the user's threshold and,
 * if asked, counts what the safe System Cleaner filters would remove. Notifications are rate
 * limited by [SchedulerPolicy]. Everything it needs is non-root.
 */
class CleanerJobService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            try {
                CleanerPrefs.init(applicationContext)
                ScheduledWork.run(applicationContext)
                jobFinished(params, false)
            } catch (e: Exception) {
                CleanerPrefs.lastScheduledSummary = "Last run failed: ${e.javaClass.simpleName}"
                jobFinished(params, true) // ask for a retry with backoff
            }
        }
        return true // work continues on the coroutine
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true // the system cut the job short (constraints lost): run again later
    }

    override fun onDestroy() {
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }
}

object CleanerScheduler {
    private const val JOB_ID = 0x7C1E

    /** Make the system's schedule match [settings]: cancelled when disabled, replaced otherwise. */
    fun apply(context: Context, settings: SchedulerSettings): Boolean {
        val js = context.getSystemService(JobScheduler::class.java) ?: return false
        js.cancel(JOB_ID)
        val s = SchedulerPolicy.normalize(settings)
        if (!s.enabled) return true
        val info = JobInfo.Builder(JOB_ID, ComponentName(context, CleanerJobService::class.java))
            .setPeriodic(SchedulerPolicy.intervalMs(s.intervalDays))
            .setRequiresCharging(s.onlyCharging)
            .setRequiresBatteryNotLow(true)
            .setPersisted(true) // survives a reboot (RECEIVE_BOOT_COMPLETED)
            .build()
        return js.schedule(info) == JobScheduler.RESULT_SUCCESS
    }

    fun isScheduled(context: Context): Boolean =
        context.getSystemService(JobScheduler::class.java)?.getPendingJob(JOB_ID) != null
}

internal object ScheduledWork {
    private const val CHANNEL = "trove_scheduler"

    suspend fun run(context: Context) {
        val now = System.currentTimeMillis()
        val settings = SchedulerPolicy.normalize(CleanerPrefs.scheduler)
        val lines = mutableListOf<String>()

        // 1. Free-space reading, so the trend keeps filling even when the app is never opened.
        val st = StatFs(Environment.getExternalStorageDirectory().path)
        val snap = SpaceSnapshot(now, st.totalBytes, st.availableBytes)
        CleanerPrefs.spaceHistory = SpaceHistory.add(CleanerPrefs.spaceHistory, snap)
        lines += "Free ${Formatter.formatFileSize(context, snap.freeBytes)} of ${Formatter.formatFileSize(context, snap.totalBytes)}"

        // 2. Low-space notice.
        if (SchedulerPolicy.shouldNotifyLowSpace(snap, settings, CleanerPrefs.lastLowSpaceNotifyMs, now)) {
            notify(context, 1, "Storage is running low",
                "${Formatter.formatFileSize(context, snap.freeBytes)} free (${"%.0f".format(SchedulerPolicy.freePercent(snap))}%). " +
                    "Open the Storage Analyzer to see what is using it.")
            CleanerPrefs.lastLowSpaceNotifyMs = now
            lines += "Low-space notice sent"
        }

        // 3. Junk count (never deleted here).
        if (settings.scanJunk) {
            val result = SystemCleanerScanner(shell = null).scan(context, DefaultFilters.enabledByDefault())
            val items = result.items.size
            val bytes = result.items.filter { !it.isDirectory }.sumOf { it.sizeBytes }
            lines += "$items junk items (${Formatter.formatFileSize(context, bytes)})"
            if (SchedulerPolicy.shouldNotifyJunk(items, bytes, settings, CleanerPrefs.lastJunkNotifyMs, now)) {
                notify(context, 2, "Junk files found",
                    "$items items, about ${Formatter.formatFileSize(context, bytes)}, can be cleaned. " +
                        "Nothing is deleted until you review and confirm it in Trove.")
                CleanerPrefs.lastJunkNotifyMs = now
            }
        }
        CleanerPrefs.lastScheduledRunMs = now
        CleanerPrefs.lastScheduledSummary = lines.joinToString(" · ")
    }

    private fun notify(context: Context, id: Int, title: String, text: String) =
        Notifier.post(context, CHANNEL, "Scheduled checks", id, title, text)
}
