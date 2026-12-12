package com.trove.feature.cleaner

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.widget.Button
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.trove.feature.cleaner.scheduler.CleanerScheduler
import com.trove.feature.cleaner.scheduler.SchedulerPolicy
import com.trove.feature.cleaner.scheduler.SchedulerSettings

/**
 * Scheduler settings. The scheduled job checks free space and counts junk, then notifies; it never
 * deletes anything. Notifications need the notification permission on Android 13+.
 */
class SchedulerActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private lateinit var intervalButton: Button
    private lateinit var lowButton: Button
    private var settings = SchedulerSettings()

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            Toast.makeText(this, "Without notification permission the checks still run but cannot tell you", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CleanerPrefs.init(this)
        title = "Scheduler"
        settings = SchedulerPolicy.normalize(CleanerPrefs.scheduler)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#2E3440"))
            setPadding(32, 32, 32, 32)
        }
        fun text(t: String, color: String = "#ECEFF4", size: Float = 13f) = page.addView(TextView(this).apply {
            text = t; setTextColor(Color.parseColor(color)); textSize = size; setPadding(0, 8, 0, 8)
        })
        fun toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = page.addView(Switch(this).apply {
            text = label; isChecked = checked
            setTextColor(Color.parseColor("#ECEFF4")); textSize = 13f
            setOnCheckedChangeListener { _: CompoundButton, c: Boolean -> onChange(c) }
        })

        text("Checks storage on a schedule and notifies you. It never deletes anything: " +
            "cleaning stays a manual step you review and confirm.", "#81A1C1", 12f)

        toggle("Run scheduled checks", settings.enabled) { on ->
            update(settings.copy(enabled = on))
            if (on && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        intervalButton = Button(this).apply {
            setBackgroundColor(Color.parseColor("#3B4252")); setTextColor(Color.parseColor("#88C0D0"))
            setOnClickListener {
                val choices = SchedulerPolicy.INTERVAL_CHOICES
                AlertDialog.Builder(this@SchedulerActivity).setTitle("Run every")
                    .setItems(choices.map { if (it == 1) "day" else "$it days" }.toTypedArray()) { _, w ->
                        update(settings.copy(intervalDays = choices[w]))
                    }.show()
            }
        }
        page.addView(intervalButton)
        toggle("Only while charging", settings.onlyCharging) { update(settings.copy(onlyCharging = it)) }
        lowButton = Button(this).apply {
            setBackgroundColor(Color.parseColor("#3B4252")); setTextColor(Color.parseColor("#88C0D0"))
            setOnClickListener {
                val steps = listOf(0, 5, 10, 15, 20)
                AlertDialog.Builder(this@SchedulerActivity).setTitle("Warn when free space is below")
                    .setItems(steps.map { if (it == 0) "Never" else "$it %" }.toTypedArray()) { _, w ->
                        update(settings.copy(lowSpacePercent = steps[w]))
                    }.show()
            }
        }
        page.addView(lowButton)
        toggle("Also count junk the safe cleaner filters would remove", settings.scanJunk) { update(settings.copy(scanJunk = it)) }

        toggle("Tell me when an app is uninstalled (leftover data may remain)", CleanerPrefs.watchUninstalls) { on ->
            CleanerPrefs.watchUninstalls = on
            if (on && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        status = TextView(this).apply { setTextColor(Color.parseColor("#81A1C1")); textSize = 12f; setPadding(0, 24, 0, 0) }
        page.addView(status)
        setContentView(ScrollView(this).apply { addView(page) })
        render()
    }

    private fun update(next: SchedulerSettings) {
        settings = SchedulerPolicy.normalize(next)
        CleanerPrefs.scheduler = settings
        if (!CleanerScheduler.apply(this, settings)) {
            Toast.makeText(this, "Could not schedule the job", Toast.LENGTH_LONG).show()
        }
        render()
    }

    private fun render() {
        intervalButton.text = "Run every: " + if (settings.intervalDays == 1) "day" else "${settings.intervalDays} days"
        lowButton.text = "Low-space warning: " + if (settings.lowSpacePercent == 0) "never" else "below ${settings.lowSpacePercent} %"
        val last = CleanerPrefs.lastScheduledRunMs
        status.text = buildString {
            append(if (settings.enabled && CleanerScheduler.isScheduled(this@SchedulerActivity)) "Scheduled." else "Not scheduled.")
            if (last > 0) append("\nLast run: ${DateFormat.format("yyyy-MM-dd HH:mm", last)}\n${CleanerPrefs.lastScheduledSummary}")
            append("\nAndroid decides the exact time: it runs when the device is idle and the conditions above hold.")
        }
    }
}
