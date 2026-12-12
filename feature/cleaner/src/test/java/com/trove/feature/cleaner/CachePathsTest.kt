package com.trove.feature.cleaner

import com.trove.feature.cleaner.appcleaner.CachePaths
import org.junit.Assert.assertEquals
import org.junit.Test

class CachePathsTest {
    @Test
    fun baseIsTheAppDirectoryNotTheCacheItself() {
        assertEquals("/data/data/com.a/cache", CachePaths.privateBase("com.a") + "/cache")
        assertEquals("/data/data/com.a/code_cache", CachePaths.privateBase("com.a") + "/code_cache")
    }
}
