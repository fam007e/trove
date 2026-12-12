package com.trove.ui.browse

/**
 * Entry format: "PROTOCOL|host|port|user|enc:<sealed password>|path".
 * [seal]/[open] are injected so the format is testable without a Keystore.
 */
class SavedConnections(
    private val seal: (String) -> String,
    private val open: (String) -> String?
) {
    data class Entry(
        val protocol: String, val host: String, val port: String,
        val user: String, val password: String, val path: String
    ) {
        val target get() = listOf(protocol, host, port, user, path)
    }

    fun encode(e: Entry): String {
        val secret = if (e.password.isEmpty()) "" else PREFIX + seal(e.password)
        return listOf(e.protocol, e.host, e.port, e.user, secret, e.path).joinToString("|")
    }

    fun decode(line: String): Entry? {
        val parts = line.split("|")
        if (parts.size < 5) return null
        // Plaintext entries from earlier versions may contain '|' in the password.
        val legacy = !parts[4].startsWith(PREFIX)
        val password = if (legacy) parts.subList(4, maxOf(5, parts.size - 1)).joinToString("|")
        else open(parts[4].removePrefix(PREFIX)).orEmpty()
        val path = if (parts.size > 5) parts.last() else ""
        return Entry(parts[0], parts[1], parts[2], parts[3], password, path)
    }

    /** Re-saving a connection replaces it; legacy entries are re-encoded sealed. */
    fun upsert(lines: Set<String>, entry: Entry?): Set<String> {
        val all = lines.mapNotNull(::decode).filter { it.target != entry?.target } + listOfNotNull(entry)
        return all.map(::encode).toSet()
    }

    private companion object {
        const val PREFIX = "enc:"
    }
}
