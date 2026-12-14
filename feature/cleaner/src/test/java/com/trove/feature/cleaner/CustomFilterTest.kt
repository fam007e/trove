package com.trove.feature.cleaner

import com.trove.feature.cleaner.systemcleaner.CustomFilter
import com.trove.feature.cleaner.systemcleaner.CustomFilterJson
import com.trove.feature.cleaner.systemcleaner.CustomFilterRules
import com.trove.feature.cleaner.systemcleaner.DefaultFilters
import com.trove.feature.cleaner.systemcleaner.SystemCleanerScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CustomFilterTest {

    private val day = 86_400_000L
    private fun f(
        glob: String = "", regex: String = "", ext: List<String> = emptyList(), scope: String = "",
        size: Long = 0, age: Int = 0
    ) = CustomFilter("id", "t", true, glob, regex, ext, scope, size, age)

    private fun m(filter: CustomFilter, name: String, parent: String = "", size: Long = 10, mod: Long = 0, now: Long = 100 * day) =
        CustomFilterRules.Compiled(filter).matches(name, parent, size, mod, now)

    // ---- validation ----------------------------------------------------------

    @Test
    fun `a filter needs a file name constraint`() {
        assertNotNull(f().validate())
        assertNotNull(f(scope = "Download").validate())
        assertNotNull(f(size = 1000, age = 30).validate())
        assertNull(f(glob = "*.part").validate())
        assertNull(f(ext = listOf("tmp")).validate())
    }

    @Test
    fun `match-everything patterns are rejected`() {
        assertNotNull(f(glob = "*").validate())
        assertNotNull(f(glob = "**?").validate())
        assertNotNull(f(regex = ".*").validate())
        assertNotNull(f(regex = ".+").validate())
        assertNotNull(f(regex = "[^/]*").validate())
        assertNull(f(regex = ".*\\.log").validate())
    }

    @Test
    fun `bad regex, extensions and scopes are rejected`() {
        assertNotNull(f(regex = "(unclosed").validate())
        assertNotNull(f(ext = listOf(".tmp")).validate())
        assertNotNull(f(ext = listOf("a/b")).validate())
        assertNotNull(f(glob = "*.x", scope = "/Download").validate())
        assertNotNull(f(glob = "*.x", scope = "Download/").validate())
        assertNotNull(f(glob = "*.x", scope = "../Download").validate())
        assertNotNull(f(glob = "*.x", scope = "a\\b").validate())
        assertNull(f(glob = "*.x", scope = "Download/old").validate())
    }

    // ---- matching ------------------------------------------------------------

    @Test
    fun `glob is case-insensitive and whole-name`() {
        val g = f(glob = "*.PART")
        assertTrue(m(g, "movie.part"))
        assertFalse(m(g, "movie.part.mp4"))
        val q = f(glob = "IMG_????.jpg")
        assertTrue(m(q, "img_0001.JPG"))
        assertFalse(m(q, "img_00001.jpg"))
        // regex metacharacters in a glob are literal
        assertTrue(m(f(glob = "a(1).txt"), "a(1).txt"))
        assertFalse(m(f(glob = "a(1).txt"), "a1.txt"))
    }

    @Test
    fun `regex must match the whole name`() {
        val r = f(regex = "cache_\\d+\\.bin")
        assertTrue(m(r, "cache_42.bin"))
        assertFalse(m(r, "my_cache_42.bin"))
        assertFalse(m(r, "cache_42.bin.old"))
    }

    @Test
    fun `extensions match the last dot only`() {
        val e = f(ext = listOf("TMP", "bak"))
        assertTrue(m(e, "a.tmp"))
        assertTrue(m(e, "a.b.BAK"))
        assertFalse(m(e, "tmp"))
        assertFalse(m(e, ".tmp")) // a dotfile has no extension
        assertFalse(m(e, "a.tmpx"))
    }

    @Test
    fun `scope limits to the folder and below`() {
        val s = f(glob = "*.zip", scope = "Download/old")
        assertTrue(m(s, "a.zip", "Download/old"))
        assertTrue(m(s, "a.zip", "Download/old/2020"))
        assertFalse(m(s, "a.zip", "Download"))
        assertFalse(m(s, "a.zip", "Download/older")) // prefix of the name is not the folder
        assertFalse(m(s, "a.zip", ""))
    }

    @Test
    fun `size and age are minimums and combine with the name test`() {
        val s = f(glob = "*.mp4", size = 100, age = 30)
        assertTrue(m(s, "a.mp4", size = 100, mod = 50 * day, now = 100 * day))
        assertFalse(m(s, "a.mp4", size = 99, mod = 0))
        assertFalse(m(s, "a.mp4", size = 100, mod = 80 * day, now = 100 * day)) // only 20 days old
        assertFalse(m(s, "a.txt", size = 100, mod = 0))
    }

    @Test
    fun `catastrophic regex gives up instead of hanging`() {
        val evil = Regex("(a+)+$")
        val start = System.nanoTime()
        val r = CustomFilterRules.safeFullMatch(evil, "a".repeat(60) + "!")
        val ms = (System.nanoTime() - start) / 1_000_000
        assertFalse(r)
        assertTrue("took ${ms}ms", ms < 1000)
    }

    // ---- JSON ----------------------------------------------------------------

    @Test
    fun `export then import round-trips and mints new ids`() {
        val src = listOf(
            CustomFilter("a", "Old \"zips\"\nline", true, "*.zip", "", listOf("zip"), "Download/old", 2048, 90),
            CustomFilter("b", "Logs ünï", false, "", ".*\\.log", emptyList(), "", 0, 0)
        )
        var n = 0
        val back = CustomFilterJson.decode(CustomFilterJson.encode(src)) { "new${n++}" }
        assertEquals(emptyList<String>(), back.rejected)
        assertEquals(src.map { it.copy(id = "") }, back.filters.map { it.copy(id = "") })
        assertEquals(listOf("new0", "new1"), back.filters.map { it.id })
    }

    @Test
    fun `import rejects bad entries but keeps good ones`() {
        val text = """{"version":1,"filters":[
            {"name":"ok","glob":"*.tmp"},
            {"name":"everything","glob":"*"},
            {"name":"","glob":"*.x"},
            {"name":"escape","glob":"*.x","scope":"../.."},
            5
        ]}"""
        val r = CustomFilterJson.decode(text) { "i" }
        assertEquals(listOf("ok"), r.filters.map { it.name })
        assertEquals(4, r.rejected.size)
    }

    @Test
    fun `import survives garbage and hostile input`() {
        for (bad in listOf("", "not json", "{", "[1,2", "{\"filters\":5}", "{\"filters\":[{\"name\":\"x\",\"glob\":\"a\"}]} trailing", "[" .repeat(50))) {
            val r = CustomFilterJson.decode(bad) { "i" }
            assertTrue(bad, r.filters.isEmpty())
            assertTrue(bad, r.rejected.isNotEmpty())
        }
        val big = CustomFilterJson.decode(" ".repeat(CustomFilterJson.MAX_INPUT_CHARS + 1)) { "i" }
        assertTrue(big.filters.isEmpty())
    }

    // ---- integration with the scan and delete --------------------------------

    @Test
    fun `scan finds only matching files and skips protected trees, delete removes files only`() {
        val root = Files.createTempDirectory("cf").toFile()
        fun file(path: String, bytes: Int = 10): File = File(root, path).also {
            it.parentFile!!.mkdirs(); it.writeBytes(ByteArray(bytes))
        }
        val hit1 = file("Download/old/a.part")
        val hit2 = file("Other/b.PART")
        file("Download/keep.txt")
        file("Android/data/com.x/c.part") // protected tree
        file("Download/old/dir.part/inner.txt") // a directory named like a match is not a file

        val filter = DefaultFilters.fromCustom(listOf(CustomFilter("1", "parts", true, "*.part"))).single()
        val scanner = SystemCleanerScanner(null)
        val items = scanner.scanUserStorage(filter, root)!!
        assertEquals(setOf(hit1.absolutePath, hit2.absolutePath), items.map { it.path }.toSet())
        assertTrue(items.none { it.isDirectory })

        // A folder replaced the file between scan and delete: it must survive.
        hit2.delete(); hit2.mkdirs(); File(hit2, "precious").writeText("x")
        val removed = kotlinx.coroutines.runBlocking { scanner.delete(items) }
        assertEquals(1, removed)
        assertFalse(hit1.exists())
        assertTrue(File(hit2, "precious").exists())
        assertTrue(File(root, "Android/data/com.x/c.part").exists())
    }

    @Test
    fun `disabled and invalid filters never reach the scanner`() {
        val list = listOf(
            CustomFilter("1", "off", false, "*.a"),
            CustomFilter("2", "bad", true, "*"),
            CustomFilter("3", "good", true, "*.b")
        )
        assertEquals(listOf("custom:3"), DefaultFilters.fromCustom(list).map { it.id })
    }
}
