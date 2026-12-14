package com.trove.feature.tagger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaggerSafetyTest {
    @Test
    fun commasInArtistNamesSurviveAReadWriteCycle() {
        assertEquals(listOf("Earth, Wind & Fire"), ArtistTags.split("Earth, Wind & Fire"))
        assertEquals(listOf("Tyler, The Creator", "Kali Uchis"), ArtistTags.split("Tyler, The Creator; Kali Uchis"))
        assertEquals(emptyList<String>(), ArtistTags.split(null))
        assertEquals(emptyList<String>(), ArtistTags.split(" ; "))
    }

    private fun opf(body: String) = """<?xml version="1.0"?>
        <package xmlns="http://www.idpf.org/2007/opf" xmlns:dc="http://purl.org/dc/elements/1.1/" version="3.0">
        <metadata>$body</metadata></package>""".trimIndent()

    @Test
    fun opfEntitiesAreDecodedAndCoAuthorsKept() {
        val m = OpfMetadata.parse(opf(
            "<dc:title>Pride &amp; Prejudice</dc:title><dc:creator>A</dc:creator><dc:creator opf:role=\"aut\" xmlns:opf=\"http://www.idpf.org/2007/opf\">B</dc:creator>" +
                "<dc:language>en</dc:language>"
        ))!!
        assertEquals("Pride & Prejudice", m.first("title"))
        assertEquals(listOf("A", "B"), m.all("creator"))
        assertEquals("en", m.first("language"))
        assertNull(m.first("publisher"))
    }

    @Test
    fun aDoctypeIsRefused() {
        val bomb = """<?xml version="1.0"?><!DOCTYPE p [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;">]>""" +
            """<package xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>&b;</dc:title></package>"""
        assertNull(OpfMetadata.parse(bomb))
    }

    @Test
    fun malformedXmlGivesNullNotACrash() {
        assertNull(OpfMetadata.parse("<package><dc:title>unclosed"))
        assertNotNull(OpfMetadata.parse(opf("")))
    }

    @Test
    fun aCraftedFileOfUnclosedTagsIsLinear() {
        // The old regex rescanned to the end of the file for every unclosed <dc:title>.
        val hostile = opf("<dc:title>".repeat(20000))
        val start = System.nanoTime()
        assertNull(OpfMetadata.parse(hostile))
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took ${ms}ms", ms < 5000)
    }

    @Test
    fun readUpToStopsAtTheLimit() {
        val data = ByteArray(100_000) { 5 }
        assertEquals(64 * 1024, readUpTo(data.inputStream(), 64 * 1024).size)
        assertEquals(10, readUpTo(ByteArray(10).inputStream(), 64 * 1024).size)
        assertEquals(0, readUpTo(ByteArray(0).inputStream(), 5).size)
    }
}
