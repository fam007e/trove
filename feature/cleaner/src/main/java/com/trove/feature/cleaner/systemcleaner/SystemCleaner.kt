package com.trove.feature.cleaner.systemcleaner

import android.content.Context
import android.os.Environment
import com.trove.feature.cleaner.core.PackageNameValidator
import com.trove.feature.cleaner.core.RootShell
import com.trove.feature.cleaner.core.ShellProtocol
import java.io.File

/**
 * System Cleaner (clean-room behavior): filter-based search for expendable
 * junk across well-known locations. Filters are explicit and toggleable —
 * nothing is deleted that the user hasn't previewed first.
 */
enum class FilterKind {
    EMPTY_DIRECTORIES,
    THUMBNAILS,
    LOG_FILES,
    TEMP_FILES,
    BACKUP_FILES,
    /** /data/system/dropbox — crash/ANR reports. Root only. */
    DROPBOX,
    /** /data/tombstones — native crash dumps. Root only. */
    TOMBSTONES,
    /** /data/anr — traces. Root only. */
    ANR,
    /** A user-written filter; see [CustomFilter]. Files only, user storage only. */
    CUSTOM
}

data class SystemFilter(
    val id: String,
    val label: String,
    val description: String,
    val kind: FilterKind,
    val requiresRoot: Boolean,
    /** Root filters sweep this exact directory. */
    val rootPath: String? = null,
    /** Set when [kind] is [FilterKind.CUSTOM]. */
    val custom: CustomFilter? = null
)

object DefaultFilters {
    /** Wrap the user's enabled, valid custom filters so they ride the normal scan/preview/delete flow. */
    fun fromCustom(filters: List<CustomFilter>): List<SystemFilter> =
        filters.filter { it.enabled && it.validate() == null }.map {
            SystemFilter("custom:${it.id}", it.name, describe(it), FilterKind.CUSTOM, requiresRoot = false, custom = it)
        }

    private fun describe(f: CustomFilter): String = buildList {
        if (f.glob.isNotEmpty()) add("name ${f.glob}")
        if (f.regex.isNotEmpty()) add("regex ${f.regex}")
        if (f.extensions.isNotEmpty()) add("." + f.extensions.joinToString(" ."))
        if (f.scope.isNotEmpty()) add("in ${f.scope}")
        if (f.minSizeBytes > 0) add("≥ ${f.minSizeBytes / 1024} KB")
        if (f.minAgeDays > 0) add("older than ${f.minAgeDays} d")
    }.joinToString(", ")

    // Logs and backups can be files the user wrote or wants; root dirs hold
    // crash evidence. They stay available, but off until switched on.
    private val SAFE_BY_DEFAULT = setOf(FilterKind.THUMBNAILS, FilterKind.TEMP_FILES, FilterKind.EMPTY_DIRECTORIES)

    fun enabledByDefault(): List<SystemFilter> = all().filter { it.kind in SAFE_BY_DEFAULT }


    /** The filter set; toggleable in the UI, previewed before any deletion. */
    fun all(): List<SystemFilter> = listOf(
        SystemFilter(
            "thumbnails", "Thumbnail caches",
            "Image preview caches (.thumbnails dirs, thumbdata files) that media apps rebuild on demand",
            FilterKind.THUMBNAILS, false
        ),
        SystemFilter(
            "log_files", "Log files",
            "Leftover *.log files from apps that forgot to clean up",
            FilterKind.LOG_FILES, false
        ),
        SystemFilter(
            "temp_files", "Temporary files",
            "Interrupted downloads and temp files (*.tmp, *.temp)",
            FilterKind.TEMP_FILES, false
        ),
        SystemFilter(
            "backup_files", "Backup leftovers",
            "Editor backups (*.bak) from incomplete saves",
            FilterKind.BACKUP_FILES, false
        ),
        SystemFilter(
            "empty_dirs", "Empty directories",
            "Directories left behind after files moved on (deepest-first, protected trees excluded)",
            FilterKind.EMPTY_DIRECTORIES, false
        ),
        SystemFilter(
            "dropbox", "Crash reports (root)",
            "/data/system/dropbox — historical app crash/ANR reports",
            FilterKind.DROPBOX, true, rootPath = "/data/system/dropbox"
        ),
        SystemFilter(
            "tombstones", "Tombstones (root)",
            "/data/tombstones — native crash dumps",
            FilterKind.TOMBSTONES, true, rootPath = "/data/tombstones"
        ),
        SystemFilter(
            "anr", "ANR traces (root)",
            "/data/anr — application-not-responding trace dumps",
            FilterKind.ANR, true, rootPath = "/data/anr"
        ),
    )
}

/** Pure matching rules — unit-tested, no filesystem dependency. */
object FilterRules {

    /** Trees never touched by the user-storage filters. */
    val PROTECTED_DIR_NAMES = setOf(
        "Android",       // app-owned data/obb/media — app cleaner's territory
        ".TroveTrash",   // Trove's own recycle bin
        "LOST.DIR",      // fsck recovery area — never gamble with it
    )

    fun isProtectedDirName(name: String): Boolean = name in PROTECTED_DIR_NAMES

    /**
     * Folders Android and apps expect to exist at the top of shared storage. An empty one is
     * not junk: deleting it makes the camera, downloads or music apps misbehave or recreate it.
     */
    private val STANDARD_USER_DIRS = setOf(
        "Alarms", "Audiobooks", "DCIM", "Documents", "Download", "Movies", "Music",
        "Notifications", "Pictures", "Podcasts", "Recordings", "Ringtones", "Screenshots",
        ".stfolder", // Syncthing marker; its absence makes Syncthing stop syncing
    )

    fun isStandardUserDir(name: String, parentName: String?, parentIsStorageRoot: Boolean): Boolean =
        (parentIsStorageRoot && name in STANDARD_USER_DIRS) ||
            (name == "Camera" && parentName == "DCIM") ||
            (name == "Screenshots" && (parentName == "Pictures" || parentName == "DCIM"))

    /** Does [fileName] in [parentDirName] match [kind]? */
    fun matches(kind: FilterKind, fileName: String, parentDirName: String?): Boolean = when (kind) {
        FilterKind.THUMBNAILS ->
            parentDirName == ".thumbnails" ||
                fileName.startsWith("thumbdata") ||
                fileName == ".thumbnails"
        FilterKind.LOG_FILES -> fileName.endsWith(".log", ignoreCase = true)
        FilterKind.TEMP_FILES ->
            fileName.endsWith(".tmp", ignoreCase = true) ||
                fileName.endsWith(".temp", ignoreCase = true)
        FilterKind.BACKUP_FILES -> fileName.endsWith(".bak", ignoreCase = true)
        else -> false
    }
}

data class JunkItem(val filter: SystemFilter, val path: String, val sizeBytes: Long, val isDirectory: Boolean)

class SystemCleanerScanner(private val shell: RootShell?) {

    data class ScanResult(val items: List<JunkItem>, val notes: List<String>)

    suspend fun scan(context: Context, enabledFilters: List<SystemFilter>): ScanResult {
        val notes = mutableListOf<String>()
        val items = mutableListOf<JunkItem>()

        val storageRoot = File(Environment.getExternalStorageDirectory().absolutePath)

        for (filter in enabledFilters) {
            if (filter.requiresRoot) {
                if (shell == null) {
                    notes.add("${filter.label}: needs root")
                    continue
                }
                scanRootFilter(filter)?.let { items.addAll(it) } ?: run {
                    notes.add("${filter.label}: unreadable via su")
                }
            } else {
                scanUserStorage(filter, storageRoot)?.let { items.addAll(it) } ?: run {
                    notes.add("${filter.label}: scan budget exceeded — rerun for the rest")
                }
            }
        }
        return ScanResult(items, notes)
    }

    suspend fun delete(items: List<JunkItem>): Int {
        var removed = 0
        // Deepest folders first, so a chain of empty folders collapses in one pass.
        val ordered = items.sortedByDescending { if (it.filter.kind == FilterKind.EMPTY_DIRECTORIES) it.path.length else 0 }
        for (item in ordered) {
            val ok = if (item.filter.requiresRoot) {
                val f = item.filter
                val base = f.rootPath?.let { it + "/" } ?: ""
                // Root filter entries are ls-derived names under a fixed dir —
                // validate the name so nothing weird can ride into rm.
                val name = item.path.removePrefix(base)
                if (f.rootPath == null || name.isEmpty() || name.contains('/')) continue
                val r = shell?.exec("rm -rf " + PackageNameValidator.shellQuote(item.path))
                r?.exitCode == 0
            } else {
                val file = File(item.path)
                if (item.filter.kind == FilterKind.EMPTY_DIRECTORIES) {
                    // Scanned as empty, but that was minutes ago. A plain rmdir only succeeds
                    // while the folder is still empty; deleteRecursively would delete whatever
                    // arrived since (and follows symlinks into other folders).
                    !java.nio.file.Files.isSymbolicLink(file.toPath()) && file.isDirectory && file.delete()
                } else if (item.filter.kind == FilterKind.CUSTOM) {
                    // Scanned as a plain file. If a folder has taken its place since, leave it alone.
                    !file.isDirectory && file.delete()
                } else {
                    com.trove.core.fs.SafeDelete.deleteTree(file)
                }
            }
            if (ok) removed++
        }
        return removed
    }

    // ---- internals -----------------------------------------------------------

    /**
     * Walk the primary storage volume applying one filter. Protected trees
     * are skipped entirely; .thumbnails dirs are visited (their contents are
     * the target). Returns null when the scan budget tripped.
     * Internal (not private) so the walk rules stay unit-testable on a
     * scratch directory tree.
     */
    internal fun scanUserStorage(filter: SystemFilter, storageRoot: File): List<JunkItem>? {
        val items = mutableListOf<JunkItem>()
        val deadline = System.currentTimeMillis() + 45_000
        var truncated = false

        val custom = filter.custom?.takeIf { filter.kind == FilterKind.CUSTOM }?.let { CustomFilterRules.Compiled(it) }
        val now = System.currentTimeMillis()
        val rootPath = storageRoot.absolutePath

        fun onMatch(file: File, parentDirName: String?) {
            if (filter.kind == FilterKind.EMPTY_DIRECTORIES) return
            if (filter.kind == FilterKind.CUSTOM) {
                if (custom == null) return
                val parent = file.parentFile?.absolutePath.orEmpty()
                val relParent = parent.removePrefix(rootPath).trim('/')
                val size = file.length()
                if (custom.matches(file.name, relParent, size, file.lastModified(), now)) {
                    items += JunkItem(filter, file.absolutePath, size, false)
                }
                return
            }
            if (!FilterRules.matches(filter.kind, file.name, parentDirName)) return
            items += JunkItem(filter, file.absolutePath, if (file.isDirectory) 0L else file.length(), file.isDirectory)
        }

        /**
         * Returns true when [dir] holds nothing at all below it (only empty folders). Files,
         * symlinks, protected trees, standard folders and anything unreadable all count as
         * content, so they keep every folder above them from being reported.
         */
        fun walk(dir: File, parentDirName: String?): Boolean {
            if (truncated) return false
            if (System.currentTimeMillis() > deadline) { truncated = true; return false }
            val children = try {
                dir.listFiles() ?: return false
            } catch (_: SecurityException) { return false }

            var empty = true
            for (child in children) {
                if (java.nio.file.Files.isSymbolicLink(child.toPath())) { empty = false; continue }

                if (child.isDirectory) {
                    if (FilterRules.isProtectedDirName(child.name)) { empty = false; continue }
                    if (FilterRules.matches(filter.kind, child.name, dir.name)) {
                        // A .thumbnails directory itself: report it, don't descend.
                        items += JunkItem(filter, child.absolutePath, 0L, true)
                        empty = false
                        continue
                    }
                    val childEmpty = walk(child, dir.name)
                    if (truncated) return false
                    if (!childEmpty) empty = false
                } else {
                    empty = false
                    onMatch(child, dir.name)
                }
            }
            if (!empty) return false
            if (dir == storageRoot) return true
            val standard = FilterRules.isStandardUserDir(dir.name, parentDirName, dir.parentFile == storageRoot)
            if (filter.kind == FilterKind.EMPTY_DIRECTORIES && !standard) {
                items += JunkItem(filter, dir.absolutePath, 0L, true)
            }
            return !standard
        }

        walk(storageRoot, null)
        return if (truncated) null else items
    }

    private suspend fun scanRootFilter(filter: SystemFilter): List<JunkItem>? {
        val path = filter.rootPath ?: return null
        // One round trip: for every direct child, "size name" via stat.
        val result = shell?.exec(
            "for f in " + PackageNameValidator.shellQuote(path) + "/*; do " +
                "[ -f \"\$f\" ] && stat -c \"%s %n\" \"\$f\" 2>/dev/null; done"
        ) ?: return null
        if (result.exitCode != 0) return null

        val items = mutableListOf<JunkItem>()
        for (line in result.stdout.lineSequence().filter { it.isNotBlank() }) {
            val parsed = ShellProtocol.parseDuLine(line) ?: continue
            val (size, filePath) = parsed
            val name = filePath.substringAfterLast('/')
            // Only conservative report-file names are accepted; anything else
            // in a system dir is left strictly alone.
            if (!Regex("^[A-Za-z0-9@._,+-]+$").matches(name)) continue
            if (filePath != "$path/$name") continue // e.g. spaces smuggled through
            items += JunkItem(filter, filePath, size, false)
        }
        return items
    }
}
