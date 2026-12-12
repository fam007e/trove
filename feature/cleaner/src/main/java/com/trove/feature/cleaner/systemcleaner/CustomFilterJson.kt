package com.trove.feature.cleaner.systemcleaner

/**
 * Import/export for custom filters. Hand-written, dependency-free JSON so it behaves the same
 * in unit tests and on the device, and so untrusted import text gets hard limits:
 * size, nesting depth and filter count are capped, and every filter is re-validated.
 */
object CustomFilterJson {
    const val MAX_INPUT_CHARS = 256 * 1024
    const val MAX_FILTERS = 200
        private val ID_OK = Regex("[A-Za-z0-9_-]{1,64}")

    data class Imported(val filters: List<CustomFilter>, val rejected: List<String>)

    fun encode(filters: List<CustomFilter>): String {
        val sb = StringBuilder("{\"version\":1,\"filters\":[")
        filters.forEachIndexed { i, f ->
            if (i > 0) sb.append(',')
            sb.append("{\"id\":").append(MiniJson.quote(f.id))
                .append(",\"name\":").append(MiniJson.quote(f.name))
                .append(",\"enabled\":").append(f.enabled)
                .append(",\"glob\":").append(MiniJson.quote(f.glob))
                .append(",\"regex\":").append(MiniJson.quote(f.regex))
                .append(",\"extensions\":[").append(f.extensions.joinToString(",") { MiniJson.quote(it) }).append(']')
                .append(",\"scope\":").append(MiniJson.quote(f.scope))
                .append(",\"minSizeBytes\":").append(f.minSizeBytes)
                .append(",\"minAgeDays\":").append(f.minAgeDays)
                .append('}')
        }
        return sb.append("]}").toString()
    }

    /** Never throws; bad input yields an empty list and a reason in [Imported.rejected]. */
    fun decode(text: String, keepIds: Boolean = false, newId: () -> String): Imported {
        if (text.length > MAX_INPUT_CHARS) return Imported(emptyList(), listOf("File is too large"))
        val root = try { MiniJson.parse(text) } catch (e: IllegalArgumentException) {
            return Imported(emptyList(), listOf("Not valid filter JSON"))
        }
        val list = ((root as? Map<*, *>)?.get("filters") as? List<*>)
            ?: return Imported(emptyList(), listOf("No \"filters\" list found"))
        val ok = mutableListOf<CustomFilter>()
        val rejected = mutableListOf<String>()
        for ((i, raw) in list.withIndex()) {
            if (ok.size >= MAX_FILTERS) { rejected += "Stopped at $MAX_FILTERS filters"; break }
            val m = raw as? Map<*, *>
            if (m == null) { rejected += "#${i + 1}: not an object"; continue }
            val exts = (m["extensions"] as? List<*>)?.map { it as? String ?: "" } ?: emptyList()
            val f = CustomFilter(
                // Imported text never chooses ids (an id could overwrite a local filter); only
                // our own stored copy keeps them.
                id = (m["id"] as? String)?.takeIf { keepIds && ID_OK.matches(it) } ?: newId(),
                name = (m["name"] as? String).orEmpty().trim(),
                enabled = m["enabled"] as? Boolean ?: true,
                glob = (m["glob"] as? String).orEmpty(),
                regex = (m["regex"] as? String).orEmpty(),
                extensions = exts,
                scope = (m["scope"] as? String).orEmpty(),
                minSizeBytes = (m["minSizeBytes"] as? Long) ?: 0L,
                minAgeDays = ((m["minAgeDays"] as? Long) ?: 0L).coerceIn(0L, 1_000_000L).toInt()
            )
            val err = f.validate()
            if (err != null) rejected += "#${i + 1} ${f.name.ifEmpty { "(unnamed)" }}: $err" else ok += f
        }
        return Imported(ok, rejected)
    }
}
