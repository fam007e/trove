package com.trove.feature.cleaner

import com.trove.feature.cleaner.dedupe.DupeFile
import com.trove.feature.cleaner.dedupe.DuplicateGroup
import com.trove.feature.cleaner.dedupe.DuplicateScanner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DedupeDeleteTest {
    @Test
    fun aCopyEditedAfterTheScanIsNotDeleted() = runBlocking {
        val dir = Files.createTempDirectory("dupe").toFile()
        val files = listOf("a", "b", "c").map { File(dir, it).apply { writeText("same") } }
        val group = DuplicateGroup(files.map { DupeFile(it.path, 4, 0) }, 4)
        files[2].writeText("edit")
        val removed = DuplicateScanner().delete(listOf(group), group.files.drop(1))
        assertEquals(1, removed)
        assertTrue(files[0].exists() && files[2].exists())
    }
}
