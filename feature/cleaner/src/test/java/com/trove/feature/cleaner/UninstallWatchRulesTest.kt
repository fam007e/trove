package com.trove.feature.cleaner

import com.trove.feature.cleaner.watcher.UninstallWatchRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UninstallWatchRulesTest {
    private val own = "com.fam.trove"

    @Test
    fun `a package broadcast yields the package name`() {
        assertEquals("com.example.app", UninstallWatchRules.removedPackage("package:com.example.app", own))
    }

    @Test
    fun `malformed, dot-less, hostile and own packages are ignored`() {
        for (bad in listOf(null, "", "com.example", "package:", "package:android", "package:Backup",
            "package:com.x;rm -rf /", "package:../../etc", "package:com.x y", "package:$own")) {
            assertNull(bad.toString(), UninstallWatchRules.removedPackage(bad, own))
        }
    }

    @Test
    fun `leftover paths cover data and obb, and media only when asked`() {
        val root = File("/storage/emulated/0")
        val without = UninstallWatchRules.leftoverPaths("com.a.b", root, false).map { it.path }
        assertEquals(listOf("/storage/emulated/0/Android/data/com.a.b", "/storage/emulated/0/Android/obb/com.a.b"), without)
        val with = UninstallWatchRules.leftoverPaths("com.a.b", root, true).map { it.path }
        assertEquals(3, with.size)
        assertTrue(with.last().endsWith("Android/media/com.a.b"))
    }

    @Test
    fun `no leftover paths for invalid names`() {
        val root = File("/s")
        assertTrue(UninstallWatchRules.leftoverPaths("Backup", root, true).isEmpty())
        assertTrue(UninstallWatchRules.leftoverPaths("com.x/../y", root, true).isEmpty())
    }

    @Test
    fun `message is honest about what could be seen`() {
        assertTrue(UninstallWatchRules.message("com.a.b", 2).second.contains("2 folder"))
        assertTrue(UninstallWatchRules.message("com.a.b", 0).second.contains("without root"))
    }
}
