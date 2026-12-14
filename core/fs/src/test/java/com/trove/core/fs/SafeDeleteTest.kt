package com.trove.core.fs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SafeDeleteTest {
    private fun tmp() = Files.createTempDirectory("sd").toFile()
    private fun link(at: File, to: File) { Files.createSymbolicLink(at.toPath(), to.toPath()) }

    @Test
    fun `a symlink to a folder inside the tree is removed as a link and the target survives`() {
        val r = tmp()
        val victim = File(r, "victim").apply { mkdirs() }
        File(victim, "precious.txt").writeText("x")
        File(victim, "sub").mkdirs(); File(victim, "sub/deep.txt").writeText("y")
        val del = File(r, "del").apply { mkdirs() }
        File(del, "plain.txt").writeText("z")
        link(File(del, "link"), victim)

        assertTrue(SafeDelete.deleteTree(del))
        assertFalse(del.exists())
        assertTrue(File(victim, "precious.txt").exists())
        assertTrue(File(victim, "sub/deep.txt").exists())
    }

    @Test
    fun `a symlink root removes only the link`() {
        val r = tmp()
        val victim = File(r, "victim").apply { mkdirs() }
        File(victim, "precious.txt").writeText("x")
        val l = File(r, "l"); link(l, victim)

        assertTrue(SafeDelete.deleteTree(l))
        assertFalse(Files.exists(l.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
        assertTrue(File(victim, "precious.txt").exists())
    }

    @Test
    fun `dangling links and file links are removed`() {
        val r = tmp()
        val d = File(r, "d").apply { mkdirs() }
        val f = File(r, "f.txt").apply { writeText("keep") }
        link(File(d, "dangling"), File(r, "nowhere"))
        link(File(d, "tofile"), f)
        assertTrue(SafeDelete.deleteTree(d))
        assertFalse(d.exists())
        assertTrue(f.exists())
    }

    @Test
    fun `ordinary nested trees and missing paths`() {
        val r = tmp()
        val t = File(r, "a/b/c").apply { mkdirs() }
        File(t, "x").writeText("1"); File(r, "a/y").writeText("2")
        assertTrue(SafeDelete.deleteTree(File(r, "a")))
        assertFalse(File(r, "a").exists())
        assertTrue(SafeDelete.deleteTree(File(r, "never-existed")))
    }

    @Test
    fun `deleteContents keeps the folder and does not follow links`() {
        val r = tmp()
        val victim = File(r, "victim").apply { mkdirs() }
        File(victim, "precious.txt").writeText("x")
        val cache = File(r, "cache").apply { mkdirs() }
        File(cache, "a.bin").writeText("1")
        File(cache, "d/e").mkdirs()
        link(File(cache, "l"), victim)
        assertTrue(SafeDelete.deleteContents(cache))
        assertTrue(cache.isDirectory)
        assertTrue(cache.list()!!.isEmpty())
        assertTrue(File(victim, "precious.txt").exists())
        assertFalse(SafeDelete.deleteContents(File(r, "missing")))
    }
}
