package com.trove.feature.cleaner.configbackup

import android.content.Context

/** Reads and writes the allow-listed preferences. Only keys named in [ConfigBackup.SPECS] are ever touched. */
object ConfigBackupIO {

    fun snapshot(context: Context): Map<String, Map<String, Any?>> =
        ConfigBackup.FILES.associateWith { file ->
            val all = context.getSharedPreferences(file, Context.MODE_PRIVATE).all
            ConfigBackup.SPECS.filter { it.file == file }.associate { it.key to all[it.key] }
        }

    fun export(context: Context): String = ConfigBackup.export(snapshot(context), System.currentTimeMillis())

    /** Applies the validated values; returns how many settings were written. */
    fun restore(context: Context, restore: ConfigBackup.Restore): Int {
        var n = 0
        for ((file, values) in restore.values) {
            val editor = context.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
            for ((key, v) in values) {
                when (v) {
                    is Boolean -> editor.putBoolean(key, v)
                    is String -> editor.putString(key, v)
                    is Set<*> -> editor.putStringSet(key, v.filterIsInstance<String>().toSet())
                    else -> continue
                }
                n++
            }
            editor.apply()
        }
        return n
    }
}
