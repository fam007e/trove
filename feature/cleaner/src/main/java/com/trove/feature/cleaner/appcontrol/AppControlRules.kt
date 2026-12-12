package com.trove.feature.cleaner.appcontrol

import com.trove.feature.cleaner.core.PackageNameValidator

/**
 * AppControl logic (clean-room): filtering and sorting of the app list, the protection rules and the
 * root command builders. Pure Kotlin, so it is unit-tested without a device.
 *
 * The one rule that matters: an action that could break the phone is refused HERE, where the command
 * is built, not only hidden in the UI. [rootCommand] returns null for protected or malformed targets.
 */
data class AppRow(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val isSystem: Boolean,
    val enabled: Boolean,
    val installTimeMs: Long,
    val updateTimeMs: Long,
    val apkBytes: Long
)

enum class AppSort { NAME, SIZE, INSTALLED, UPDATED }

enum class AppAction { DISABLE, ENABLE, FORCE_STOP, UNINSTALL_FOR_USER, RESTORE_FOR_USER }

data class DeviceUser(val id: Int, val name: String)

object AppControlRules {

    private val PROTECTED_EXACT = setOf(
        "android", "com.android.shell", "com.android.settings", "com.android.phone",
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.bluetooth", "com.android.nfc", "com.android.server.telecom",
        "com.android.location.fused", "com.android.externalstorage", "com.android.documentsui",
        "com.android.keychain", "com.android.certinstaller", "com.android.se", "com.android.mtp",
        "com.android.emergency", "com.android.captiveportallogin", "com.android.vending",
        "com.google.android.gms", "com.google.android.gsf", "com.google.android.webview",
        "com.android.webview", "com.android.inputdevices", "com.android.wallpaperbackup"
    )

    private val PROTECTED_PREFIX = listOf(
        "com.android.providers.", "com.android.networkstack", "com.android.systemui",
        "com.android.cellbroadcast", "com.android.internal.", "com.android.inputmethod.",
        "com.google.android.networkstack", "com.google.android.ext."
    )

    /**
     * Never disable, force-stop or uninstall these. [dynamic] holds what only the device knows:
     * Trove itself, the current launcher, the current keyboard, the default dialer and SMS app.
     */
    fun isProtected(pkg: String, dynamic: Set<String> = emptySet()): Boolean =
        pkg in dynamic || pkg in PROTECTED_EXACT || PROTECTED_PREFIX.any { pkg.startsWith(it) }

    /** The root command for [action] on [pkg] for [userId], or null when refused. */
    fun rootCommand(action: AppAction, pkg: String, userId: Int, dynamic: Set<String> = emptySet()): String? {
        if (!PackageNameValidator.isValid(pkg) || userId !in 0..999) return null
        if (isProtected(pkg, dynamic)) return null
        val p = PackageNameValidator.shellQuote(pkg)
        return when (action) {
            AppAction.DISABLE -> "pm disable-user --user $userId $p"
            AppAction.ENABLE -> "pm enable --user $userId $p"
            AppAction.FORCE_STOP -> "am force-stop --user $userId $p"
            // Per-user removal keeps the APK in /system, so RESTORE_FOR_USER brings the app back.
            AppAction.UNINSTALL_FOR_USER -> "pm uninstall --user $userId $p"
            AppAction.RESTORE_FOR_USER -> "cmd package install-existing --user $userId $p"
        }
    }

    /** Did a `pm`/`am` command succeed? Those tools print Failure/Error text and may still exit 0. */
    fun succeeded(exitCode: Int, output: String): Boolean {
        if (exitCode != 0) return false
        val o = output.lowercase()
        return !(o.contains("failure") || o.contains("error") || o.contains("exception") || o.contains("unknown"))
    }

    /** `pm list users` lines look like `UserInfo{0:Owner:c13} running`. */
    fun parseUsers(output: String): List<DeviceUser> =
        Regex("UserInfo\\{(\\d{1,3}):([^:}]*):[0-9a-fA-F]+\\}").findAll(output)
            .map { DeviceUser(it.groupValues[1].toInt(), it.groupValues[2].ifBlank { "User ${it.groupValues[1]}" }) }
            .distinctBy { it.id }.toList()

    private val PACKAGE_LINE = Regex("^package:([A-Za-z0-9_.]+)(\\s+\\S+=\\S*)*$")

    /**
     * `pm list packages` lines look like `package:com.example`, optionally followed by key=value
     * columns (`installer=...`). Anything else on a line, and invalid names, is dropped.
     */
    fun parsePackages(output: String): Set<String> =
        output.lineSequence().map { it.trim() }
            .mapNotNull { PACKAGE_LINE.matchEntire(it)?.groupValues?.get(1) }
            .filter { PackageNameValidator.isValid(it) }
            .toSet()

    fun filter(
        rows: List<AppRow>,
        query: String,
        showUser: Boolean,
        showSystem: Boolean,
        onlyDisabled: Boolean
    ): List<AppRow> {
        val q = query.trim()
        return rows.filter { r ->
            (if (r.isSystem) showSystem else showUser) &&
                (!onlyDisabled || !r.enabled) &&
                (q.isEmpty() || r.label.contains(q, ignoreCase = true) || r.packageName.contains(q, ignoreCase = true))
        }
    }

    fun sort(rows: List<AppRow>, by: AppSort): List<AppRow> = when (by) {
        AppSort.NAME -> rows.sortedWith(compareBy<AppRow, String>(String.CASE_INSENSITIVE_ORDER) { it.label }.thenBy { it.packageName })
        AppSort.SIZE -> rows.sortedWith(compareByDescending<AppRow> { it.apkBytes }.thenBy { it.label.lowercase() })
        AppSort.INSTALLED -> rows.sortedWith(compareByDescending<AppRow> { it.installTimeMs }.thenBy { it.label.lowercase() })
        AppSort.UPDATED -> rows.sortedWith(compareByDescending<AppRow> { it.updateTimeMs }.thenBy { it.label.lowercase() })
    }
}
