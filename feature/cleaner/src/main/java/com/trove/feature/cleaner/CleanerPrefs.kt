package com.trove.feature.cleaner

import android.content.Context
import android.content.SharedPreferences

/**
 * Cleaner preferences, separate from the browse UI prefs so the feature
 * module owns its own storage.
 */
object CleanerPrefs {

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        if (!::prefs.isInitialized) {
            prefs = context.getSharedPreferences("trove_cleaner", Context.MODE_PRIVATE)
        }
    }

    /** AppCleaner: include system apps in scans (they cache too). */
    var includeSystemApps: Boolean
        get() = prefs.getBoolean("include_system_apps", false)
        set(v) = prefs.edit().putBoolean("include_system_apps", v).apply()

    /** Corpse Finder: also scan Android/media, which can hold the user's own files. */
    var includeUserMedia: Boolean
        get() = prefs.getBoolean("include_user_media", false)
        set(v) = prefs.edit().putBoolean("include_user_media", v).apply()

    /** System Cleaner: the user's own filters, stored as JSON (see CustomFilterJson). */
    var customFilters: List<com.trove.feature.cleaner.systemcleaner.CustomFilter>
        get() = com.trove.feature.cleaner.systemcleaner.CustomFilterJson
            .decode(prefs.getString("custom_filters", null) ?: "", keepIds = true) { java.util.UUID.randomUUID().toString() }
            .filters
        set(v) = prefs.edit().putString("custom_filters", com.trove.feature.cleaner.systemcleaner.CustomFilterJson.encode(v)).apply()

    /** Free-space readings over time (see SpaceHistory). */
    var spaceHistory: List<com.trove.feature.cleaner.storage.SpaceSnapshot>
        get() = com.trove.feature.cleaner.storage.SpaceHistory.decode(prefs.getString("space_history", null) ?: "")
        set(v) = prefs.edit().putString("space_history", com.trove.feature.cleaner.storage.SpaceHistory.encode(v)).apply()

    /** Finished clean-ups, for the space report (see CleanLog). */
    var cleanLog: List<com.trove.feature.cleaner.storage.CleanEvent>
        get() = com.trove.feature.cleaner.storage.CleanLog.decode(prefs.getString("clean_log", null) ?: "")
        set(v) = prefs.edit().putString("clean_log", com.trove.feature.cleaner.storage.CleanLog.encode(v)).apply()

    /** Record a finished run; no-op when nothing was removed. [bytesIfAll] counts only for a complete run. */
    fun logClean(module: String, removed: Int, requested: Int, bytesIfAll: Long) {
        com.trove.feature.cleaner.storage.CleanLog.eventFor(System.currentTimeMillis(), module, removed, requested, bytesIfAll)
            ?.let { cleanLog = com.trove.feature.cleaner.storage.CleanLog.add(cleanLog, it) }
    }

    /** Scheduler settings; read through SchedulerPolicy.normalize before use. */
    var scheduler: com.trove.feature.cleaner.scheduler.SchedulerSettings
        get() = com.trove.feature.cleaner.scheduler.SchedulerPolicy.normalize(
            com.trove.feature.cleaner.scheduler.SchedulerSettings(
                enabled = prefs.getBoolean("sch_enabled", false),
                intervalDays = prefs.getInt("sch_days", 1),
                onlyCharging = prefs.getBoolean("sch_charging", true),
                lowSpacePercent = prefs.getInt("sch_low_pct", 10),
                scanJunk = prefs.getBoolean("sch_junk", true)
            )
        )
        set(v) = prefs.edit()
            .putBoolean("sch_enabled", v.enabled).putInt("sch_days", v.intervalDays)
            .putBoolean("sch_charging", v.onlyCharging).putInt("sch_low_pct", v.lowSpacePercent)
            .putBoolean("sch_junk", v.scanJunk).apply()

    /** Uninstall watcher: notify when an app is removed. Off by default. */
    var watchUninstalls: Boolean
        get() = prefs.getBoolean("watch_uninstalls", false)
        set(v) = prefs.edit().putBoolean("watch_uninstalls", v).apply()

    /** Swiper: files the user chose to keep, so later sessions skip them (capped). */
    var swiperKept: Set<String>
        get() = prefs.getStringSet("swiper_kept", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("swiper_kept", if (v.size > 20_000) v.toList().takeLast(20_000).toSet() else v).apply()

    var lastLowSpaceNotifyMs: Long
        get() = prefs.getLong("sch_last_low", 0L)
        set(v) = prefs.edit().putLong("sch_last_low", v).apply()

    var lastJunkNotifyMs: Long
        get() = prefs.getLong("sch_last_junk", 0L)
        set(v) = prefs.edit().putLong("sch_last_junk", v).apply()

    var lastScheduledRunMs: Long
        get() = prefs.getLong("sch_last_run", 0L)
        set(v) = prefs.edit().putLong("sch_last_run", v).apply()

    var lastScheduledSummary: String
        get() = prefs.getString("sch_last_summary", "") ?: ""
        set(v) = prefs.edit().putString("sch_last_summary", v).apply()

    /** AppCleaner: prefer the accessibility automation over root when both exist. */
    var preferAutomation: Boolean
        get() = prefs.getBoolean("prefer_automation", false)
        set(v) = prefs.edit().putBoolean("prefer_automation", v).apply()

    /** Last scan totals, surfaced on the hub cards before the next scan. */
    var lastCorpsesCount: Int
        get() = prefs.getInt("last_corpses", -1)
        set(v) = prefs.edit().putInt("last_corpses", v).apply()

    var lastAppCleanerBytes: Long
        get() = prefs.getLong("last_app_cache", -1)
        set(v) = prefs.edit().putLong("last_app_cache", v).apply()

    var lastSystemCleanerCount: Int
        get() = prefs.getInt("last_system", -1)
        set(v) = prefs.edit().putInt("last_system", v).apply()

    var lastDupeGroups: Int
        get() = prefs.getInt("last_dupe_groups", -1)
        set(v) = prefs.edit().putInt("last_dupe_groups", v).apply()

    /** Deduplicator: only group byte-identical files that also share a name. */
    var dedupeMatchByName: Boolean
        get() = prefs.getBoolean("dedupe_match_by_name", true)
        set(v) = prefs.edit().putBoolean("dedupe_match_by_name", v).apply()
}
