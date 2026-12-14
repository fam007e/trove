package com.trove.feature.cleaner.appcleaner

/** The directory holding an app's "cache" and "code_cache" folders. */
object CachePaths {
    fun privateBase(pkg: String) = "/data/data/$pkg"

    /** Real backing store of Android/data/<pkg> (root access path, user 0). */
    fun mediaBase(pkg: String) = "/data/media/0/Android/data/$pkg"
}
