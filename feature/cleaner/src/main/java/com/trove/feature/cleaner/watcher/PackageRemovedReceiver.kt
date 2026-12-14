package com.trove.feature.cleaner.watcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Environment
import com.trove.feature.cleaner.CleanerPrefs
import com.trove.feature.cleaner.scheduler.Notifier

/**
 * Uninstall watcher: when an app is fully removed, tell the user where leftovers may be. It never
 * deletes. Delivery of package broadcasts is up to the system and not guaranteed (for example while
 * Trove is force-stopped), so this is a convenience, not a guarantee.
 */
class PackageRemovedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_PACKAGE_FULLY_REMOVED) return
        CleanerPrefs.init(context.applicationContext)
        if (!CleanerPrefs.watchUninstalls) return
        val pkg = UninstallWatchRules.removedPackage(intent.dataString, context.packageName) ?: return
        val found = UninstallWatchRules
            .leftoverPaths(pkg, Environment.getExternalStorageDirectory(), CleanerPrefs.includeUserMedia)
            .count { it.exists() }
        val (title, text) = UninstallWatchRules.message(pkg, found)
        Notifier.post(context.applicationContext, "trove_watcher", "Uninstalled apps", pkg.hashCode(), title, text)
    }
}
