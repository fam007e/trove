package com.trove.feature.cleaner.watcher

import com.trove.feature.cleaner.core.PackageNameValidator
import java.io.File

/**
 * Uninstall watcher rules (clean-room), pure so they are unit-tested. When an app is removed the
 * watcher only tells you where leftovers may be; deleting them stays a manual, previewed step in
 * the Corpse Finder.
 */
object UninstallWatchRules {

    /**
     * The package named by a package broadcast's data (`package:com.example`), or null when it is
     * malformed, is not a real application id (no dot), or is Trove itself.
     */
    fun removedPackage(data: String?, ownPackage: String): String? {
        val name = data?.takeIf { it.startsWith("package:") }?.removePrefix("package:") ?: return null
        if ('.' !in name || !PackageNameValidator.isValid(name) || name == ownPackage) return null
        return name
    }

    /** Folders an app typically leaves behind, as plain paths (existence is checked by the caller). */
    fun leftoverPaths(pkg: String, storageRoot: File, includeUserMedia: Boolean): List<File> {
        if ('.' !in pkg || !PackageNameValidator.isValid(pkg)) return emptyList()
        val base = File(storageRoot, "Android")
        return buildList {
            add(File(base, "data/$pkg"))
            add(File(base, "obb/$pkg"))
            if (includeUserMedia) add(File(base, "media/$pkg"))
        }
    }

    /**
     * Notification text. [foundVisible] counts leftovers the app could see itself; on Android 11+
     * Android/data and Android/obb are hidden from apps without root, so zero does not mean none.
     */
    fun message(pkg: String, foundVisible: Int): Pair<String, String> =
        if (foundVisible > 0) {
            "$pkg was uninstalled" to "It left $foundVisible folder(s) behind. Open Trove → Corpse Finder to review and clean them."
        } else {
            "$pkg was uninstalled" to "It may have left data behind that Trove cannot see without root. Corpse Finder can check."
        }
}
