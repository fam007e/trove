package com.trove.feature.cleaner

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.trove.feature.cleaner.appcontrol.AppAction
import com.trove.feature.cleaner.appcontrol.AppControl
import com.trove.feature.cleaner.appcontrol.AppControlRules
import com.trove.feature.cleaner.appcontrol.AppRow
import com.trove.feature.cleaner.appcontrol.AppSort
import com.trove.feature.cleaner.core.RootShell
import kotlinx.coroutines.launch

/**
 * AppControl: every installed app with search, filters and sorting, and per-app actions.
 * Open settings, launch and uninstall work without root (through the system's own screens);
 * disable, force-stop and per-user removal need root. Critical system apps, the launcher, the
 * keyboard and Trove itself are protected: no root action is ever offered or run for them.
 */
class AppControlActivity : AppCompatActivity() {

    private val shell = RootShell()
    private lateinit var control: AppControl
    private var all: List<AppRow> = emptyList()
    private var shown: List<AppRow> = emptyList()
    private var protectedSet: Set<String> = emptySet()
    private var root = false
    private var sort = AppSort.NAME

    private lateinit var search: EditText
    private lateinit var user: CheckBox
    private lateinit var system: CheckBox
    private lateinit var disabled: CheckBox
    private lateinit var count: TextView
    private lateinit var list: ListView
    private lateinit var sortButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CleanerPrefs.init(this)
        title = "AppControl"
        control = AppControl(this, shell)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#2E3440"))
            setPadding(32, 32, 32, 32)
        }
        search = EditText(this).apply {
            hint = "Search name or package"
            setSingleLine()
            setTextColor(Color.parseColor("#ECEFF4"))
            setHintTextColor(Color.parseColor("#81A1C1"))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = refilter()
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) = Unit
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
            })
        }
        page.addView(search)

        fun box(label: String, checked: Boolean) = CheckBox(this).apply {
            text = label; isChecked = checked
            setTextColor(Color.parseColor("#ECEFF4")); textSize = 12f
            setOnCheckedChangeListener { _, _ -> refilter() }
        }
        user = box("User", true)
        system = box("System", false)
        disabled = box("Disabled only", false)
        sortButton = Button(this).apply {
            text = "Sort: name"
            textSize = 11f
            setBackgroundColor(Color.parseColor("#3B4252"))
            setTextColor(Color.parseColor("#81A1C1"))
            setOnClickListener {
                sort = AppSort.values()[(sort.ordinal + 1) % AppSort.values().size]
                text = "Sort: " + sort.name.lowercase()
                refilter()
            }
        }
        page.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(user); addView(system); addView(disabled); addView(sortButton)
        })
        count = TextView(this).apply { setTextColor(Color.parseColor("#81A1C1")); textSize = 11f; setPadding(0, 8, 0, 8) }
        page.addView(count)
        list = ListView(this).apply {
            setOnItemClickListener { _, _, pos, _ -> shown.getOrNull(pos)?.let { showActions(it) } }
        }
        page.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(page)
        reload()
    }

    override fun onResume() {
        super.onResume()
        if (all.isNotEmpty()) reload() // an uninstall or settings change may have happened outside
    }

    override fun onDestroy() {
        super.onDestroy()
        shell.close()
    }

    private fun reload() {
        lifecycleScope.launch {
            count.text = "Loading…"
            protectedSet = control.deviceProtected()
            root = control.rootAvailable()
            all = control.list()
            refilter()
        }
    }

    private fun refilter() {
        shown = AppControlRules.sort(
            AppControlRules.filter(all, search.text.toString(), user.isChecked, system.isChecked, disabled.isChecked),
            sort
        )
        count.text = "${shown.size} of ${all.size} apps" + if (root) " · root available" else " · no root: uninstall and settings only"
        list.adapter = object : ArrayAdapter<AppRow>(this, android.R.layout.simple_list_item_2, android.R.id.text1, shown) {
            override fun getView(position: Int, convertView: android.view.View?, parent: ViewGroup): android.view.View {
                val v = super.getView(position, convertView, parent)
                val r = shown[position]
                v.findViewById<TextView>(android.R.id.text1).apply {
                    text = r.label + if (!r.enabled) "  (disabled)" else ""
                    setTextColor(Color.parseColor("#ECEFF4"))
                }
                v.findViewById<TextView>(android.R.id.text2).apply {
                    text = "${r.packageName} · ${r.versionName} · ${Formatter.formatFileSize(this@AppControlActivity, r.apkBytes)}" +
                        if (r.isSystem) " · system" else ""
                    setTextColor(Color.parseColor("#81A1C1"))
                }
                return v
            }
        }
    }

    private fun showActions(app: AppRow) {
        val protectedApp = AppControlRules.isProtected(app.packageName, protectedSet)
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        fun add(label: String, run: () -> Unit) { labels += label; actions += run }

        add("Open app settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")))
        }
        packageManager.getLaunchIntentForPackage(app.packageName)?.let { launch ->
            add("Launch") { startActivity(launch) }
        }
        if (!protectedApp) {
            if (!app.isSystem) {
                add("Uninstall") {
                    startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")))
                }
            }
            if (root) {
                add("Force stop") { confirmRoot(app, AppAction.FORCE_STOP, "Force stop ${app.label}?") }
                if (app.enabled) add("Disable") { confirmRoot(app, AppAction.DISABLE, "Disable ${app.label}?") }
                else add("Enable") { confirmRoot(app, AppAction.ENABLE, "Enable ${app.label}?") }
                add("Remove for a user…") { confirmRoot(app, AppAction.UNINSTALL_FOR_USER, "Remove ${app.label} for a user?") }
                add("Restore for a user…") { confirmRoot(app, AppAction.RESTORE_FOR_USER, "Restore ${app.label} for a user?") }
            }
        }
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setMessage(
                buildString {
                    append(app.packageName)
                    append("\nInstalled ${DateFormat.format("yyyy-MM-dd", app.installTimeMs)}, updated ${DateFormat.format("yyyy-MM-dd", app.updateTimeMs)}")
                    if (protectedApp) append("\n\nProtected: this app is needed for the phone to work, so removing or disabling it is blocked.")
                }
            )
            .setItems(labels.toTypedArray()) { _, which -> actions[which]() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun confirmRoot(app: AppRow, action: AppAction, title: String) {
        val danger = app.isSystem && action != AppAction.FORCE_STOP && action != AppAction.RESTORE_FOR_USER && action != AppAction.ENABLE
        lifecycleScope.launch {
            val users = control.users()
            val ids = users.map { it.id }.ifEmpty { listOf(android.os.Process.myUid() / 100_000) }
            val names = if (users.isEmpty()) listOf("Current user") else users.map { "${it.name} (${it.id})" }
            var chosen = ids.first()
            val builder = AlertDialog.Builder(this@AppControlActivity).setTitle(title)
            val msg = if (danger) {
                "This is a system app. Removing or disabling it can break features or stop the phone booting. " +
                    "\"Remove for a user\" can be undone with \"Restore for a user\"; make sure you can reach that screen again."
            } else "Runs as root."
            if (ids.size > 1) {
                builder.setSingleChoiceItems(names.toTypedArray(), 0) { _, w -> chosen = ids[w] }
            } else builder.setMessage(msg)
            builder.setPositiveButton("Run") { _, _ -> execute(app, action, chosen) }
                .setNegativeButton("Cancel", null).show()
        }
    }

    private fun execute(app: AppRow, action: AppAction, userId: Int) {
        lifecycleScope.launch {
            val text = when (val o = control.run(action, app.packageName, userId)) {
                AppControl.Outcome.Done -> "Done"
                is AppControl.Outcome.Refused -> "Refused: ${o.reason}"
                is AppControl.Outcome.Failed -> "Failed: ${o.output}"
            }
            Toast.makeText(this@AppControlActivity, text, Toast.LENGTH_LONG).show()
            reload()
        }
    }
}
