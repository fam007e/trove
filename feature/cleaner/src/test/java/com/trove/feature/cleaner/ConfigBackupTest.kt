package com.trove.feature.cleaner

import com.trove.feature.cleaner.configbackup.ConfigBackup
import com.trove.feature.cleaner.systemcleaner.CustomFilter
import com.trove.feature.cleaner.systemcleaner.CustomFilterJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupTest {

    private val filters = CustomFilterJson.encode(listOf(CustomFilter("a1", "parts", true, "*.part")))

    private val snapshot: Map<String, Map<String, Any?>> = mapOf(
        "trove_ui" to mapOf(
            "sort_by" to "size", "show_hidden" to true, "sort_asc" to false, "view_type" to "grid",
            "dual_pane" to true, "bookmarks" to hashSetOf("Pics|/sdcard/Pictures", "Docs|/sdcard/Documents"),
            // must never be exported:
            "saved_connections" to hashSetOf("SFTP|host|22|me|enc:SECRET|/"),
            "vault_salt" to "SECRET"
        ),
        "trove_cleaner" to mapOf(
            "include_system_apps" to true, "include_user_media" to false, "prefer_automation" to true,
            "dedupe_match_by_name" to false, "custom_filters" to filters,
            "space_history" to "1:2:3", "last_corpses" to 5
        ),
        "trove_vault" to mapOf("master_key" to "SECRET")
    )

    @Test
    fun `export contains only allow-listed settings and no secrets`() {
        val json = ConfigBackup.export(snapshot, 1234L)
        assertFalse(json, json.contains("SECRET"))
        assertFalse(json.contains("saved_connections"))
        assertFalse(json.contains("trove_vault"))
        assertFalse(json.contains("space_history"))
        assertFalse(json.contains("last_corpses"))
        assertTrue(json.contains("\"sort_by\":\"size\""))
        assertTrue(json.contains("custom_filters"))
    }

    @Test
    fun `export then parse restores every exported value`() {
        val r = ConfigBackup.parse(ConfigBackup.export(snapshot, 1L))
        assertEquals(emptyList<String>(), r.ignored)
        assertEquals(11, r.appliedCount)
        val ui = r.values["trove_ui"]!!
        assertEquals("size", ui["sort_by"])
        assertEquals(true, ui["show_hidden"])
        assertEquals(false, ui["sort_asc"])
        assertEquals("grid", ui["view_type"])
        assertEquals(setOf("Pics|/sdcard/Pictures", "Docs|/sdcard/Documents"), ui["bookmarks"])
        val cl = r.values["trove_cleaner"]!!
        assertEquals(true, cl["include_system_apps"])
        assertEquals(false, cl["dedupe_match_by_name"])
        val back = CustomFilterJson.decode(cl["custom_filters"] as String) { "x" }
        assertEquals(listOf("parts"), back.filters.map { it.name })
    }

    @Test
    fun `restore ignores unknown files, unknown keys and secrets smuggled into a file`() {
        val text = """{"format":1,"app":"trove","settings":{
            "trove_ui":{"sort_by":"date","saved_connections":["SFTP|evil|22|u|p|/"],"vault_salt":"x"},
            "trove_vault":{"master_key":"x"},
            "other":{"a":true}
        }}"""
        val r = ConfigBackup.parse(text)
        assertEquals(mapOf("trove_ui" to mapOf<String, Any>("sort_by" to "date")), r.values)
        assertEquals(4, r.ignored.size)
    }

    @Test
    fun `wrong types and out-of-range values are rejected per setting`() {
        val text = """{"format":1,"app":"trove","settings":{"trove_ui":{
            "show_hidden":"yes","sort_asc":1,"view_type":"cube","sort_by":"name","dual_pane":true,
            "bookmarks":["ok|/a", 5]
        }}}"""
        val r = ConfigBackup.parse(text)
        assertEquals(mapOf<String, Any>("sort_by" to "name", "dual_pane" to true), r.values["trove_ui"])
        assertEquals(4, r.ignored.size)
    }

    @Test
    fun `size limits on strings and sets`() {
        val longName = "x".repeat(201)
        val manyMarks = (1..501).joinToString(",") { "\"m$it|/p\"" }
        val text = """{"format":1,"app":"trove","settings":{"trove_ui":{"sort_by":"$longName","bookmarks":[$manyMarks]}}}"""
        val r = ConfigBackup.parse(text)
        assertTrue(r.values.isEmpty())
        assertEquals(2, r.ignored.size)
    }

    @Test
    fun `custom filters in a backup are re-validated and get fresh ids`() {
        val evil = CustomFilterJson.encode(listOf(
            CustomFilter("same-id", "ok", true, "*.tmp"),
            CustomFilter("x", "everything", true, "*")
        ))
        val doc = "{\"format\":1,\"app\":\"trove\",\"settings\":{\"trove_cleaner\":{\"custom_filters\":" +
            com.trove.feature.cleaner.systemcleaner.MiniJson.quote(evil) + "}}}"
        val r = ConfigBackup.parse(doc)
        val stored = r.values["trove_cleaner"]!!["custom_filters"] as String
        val back = CustomFilterJson.decode(stored, keepIds = true) { "fallback" }
        assertEquals(listOf("ok"), back.filters.map { it.name })
        assertTrue(back.filters.single().id != "same-id")
    }

    @Test
    fun `a filter list that is only garbage is rejected, an empty list is fine`() {
        fun doc(v: String) = "{\"format\":1,\"app\":\"trove\",\"settings\":{\"trove_cleaner\":{\"custom_filters\":" +
            com.trove.feature.cleaner.systemcleaner.MiniJson.quote(v) + "}}}"
        assertTrue(ConfigBackup.parse(doc("not json")).values.isEmpty())
        assertEquals(1, ConfigBackup.parse(doc(CustomFilterJson.encode(emptyList()))).appliedCount)
    }

    @Test
    fun `garbage and wrong-app files never throw and change nothing`() {
        val bad = listOf(
            "", "nope", "[]", "{}", "{\"app\":\"trove\"}", "{\"app\":\"other\",\"format\":1,\"settings\":{}}",
            "{\"app\":\"trove\",\"format\":99,\"settings\":{}}", "{\"app\":\"trove\",\"format\":1}",
            "{\"app\":\"trove\",\"format\":1,\"settings\":5}", "[".repeat(60)
        )
        for (t in bad) {
            val r = ConfigBackup.parse(t)
            assertTrue(t, r.values.isEmpty())
            assertTrue(t, r.ignored.isNotEmpty())
        }
        assertTrue(ConfigBackup.parse(" ".repeat(ConfigBackup.MAX_INPUT_CHARS + 1)).values.isEmpty())
    }

    @Test
    fun `settings in the allow-list never mention secret stores`() {
        for (s in ConfigBackup.SPECS) {
            assertTrue(s.file, s.file == "trove_ui" || s.file == "trove_cleaner")
            assertFalse(s.key, s.key.contains("conn") || s.key.contains("token") || s.key.contains("key_") || s.key.contains("salt"))
        }
    }
}
