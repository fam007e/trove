package com.trove.feature.cleaner.appcontrol

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import com.trove.feature.cleaner.core.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Android side of AppControl: reads the app list and runs the root actions that [AppControlRules] allows. */
class AppControl(private val context: Context, private val shell: RootShell?) {

    sealed class Outcome {
        object Done : Outcome()
        data class Refused(val reason: String) : Outcome()
        data class Failed(val output: String) : Outcome()
    }

    @Suppress("DEPRECATION") // the flag-object overload exists only from API 33; minSdk is 30
    private fun installedPackages(): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
        } else {
            context.packageManager.getInstalledPackages(0)
        }

    suspend fun list(): List<AppRow> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        installedPackages().mapNotNull { pi ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            val system = ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val apkBytes = (listOf(ai.sourceDir) + ai.splitSourceDirs.orEmpty().toList())
                .sumOf { path -> path?.let { File(it).length() } ?: 0L }
            AppRow(
                packageName = pi.packageName,
                label = try { ai.loadLabel(pm).toString() } catch (e: Exception) { pi.packageName },
                versionName = pi.versionName.orEmpty(),
                versionCode = pi.longVersionCode,
                isSystem = system,
                enabled = ai.enabled,
                installTimeMs = pi.firstInstallTime,
                updateTimeMs = pi.lastUpdateTime,
                apkBytes = apkBytes
            )
        }
    }

    /** What only this device knows to protect: Trove, the launcher, the keyboard, dialer and SMS app. */
    fun deviceProtected(): Set<String> {
        val out = mutableSetOf(context.packageName)
        try {
            val home = context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            home?.activityInfo?.packageName?.let { out += it }
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')?.takeIf { it.isNotEmpty() }?.let { out += it }
            // RoleManager.getRoleHolders is a hidden API, so use the public per-role lookups.
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { out += it }
            Telephony.Sms.getDefaultSmsPackage(context)?.let { out += it }
        } catch (_: Exception) {
            // Best effort: the static protected list still applies.
        }
        return out
    }

    suspend fun rootAvailable(): Boolean = shell?.isAvailable() == true

    suspend fun users(): List<DeviceUser> {
        val sh = shell ?: return emptyList()
        return try {
            AppControlRules.parseUsers(sh.exec("pm list users").stdout)
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun run(action: AppAction, pkg: String, userId: Int): Outcome {
        val sh = shell ?: return Outcome.Refused("Root is needed for this action")
        val cmd = AppControlRules.rootCommand(action, pkg, userId, deviceProtected())
            ?: return Outcome.Refused("Protected or invalid target")
        return try {
            val r = sh.exec(cmd, timeoutMs = 30_000)
            val text = (r.stdout + "\n" + r.stderr).trim()
            if (AppControlRules.succeeded(r.exitCode, text)) Outcome.Done else Outcome.Failed(text.take(300))
        } catch (e: Exception) {
            Outcome.Failed(e.message.orEmpty())
        }
    }
}
