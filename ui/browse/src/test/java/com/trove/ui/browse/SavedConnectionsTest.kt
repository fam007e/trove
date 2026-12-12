package com.trove.ui.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedConnectionsTest {
    private val store = SavedConnections(
        seal = { java.util.Base64.getEncoder().encodeToString(it.toByteArray()) },
        open = { String(java.util.Base64.getDecoder().decode(it)) }
    )

    @Test
    fun passwordsAreSealedAndLegacyEntriesMigrate() {
        val migrated = store.upsert(setOf("FTP|nas|21|bob|hun|ter2|/data"), null)
        assertTrue(migrated.none { "hun|ter2" in it })
        val entry = store.decode(migrated.single())!!
        assertEquals("hun|ter2", entry.password)
        assertEquals("/data", entry.path)
        val updated = store.upsert(migrated, entry.copy(password = "new"))
        assertEquals("new", store.decode(updated.single())!!.password)
    }
}
