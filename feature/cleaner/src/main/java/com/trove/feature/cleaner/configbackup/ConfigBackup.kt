package com.trove.feature.cleaner.configbackup

import com.trove.feature.cleaner.systemcleaner.CustomFilterJson
import com.trove.feature.cleaner.systemcleaner.MiniJson

/**
 * Settings backup and restore (clean-room). Pure logic over plain maps: the Android layer
 * ([ConfigBackupIO]) reads and writes SharedPreferences.
 *
 * What goes in is an explicit allow-list of preference keys. Everything else is out by
 * construction, notably vault keys and salts, cloud tokens and saved server passwords, so a
 * backup file is safe to put in cloud storage. On restore the file is untrusted: only
 * allow-listed keys of the right type are applied, values are range- and shape-checked, and
 * custom filters are re-validated one by one.
 */
object ConfigBackup {
    const val FORMAT = 1
    const val MAX_INPUT_CHARS = 256 * 1024
    private const val MAX_STRING = 200
    private const val MAX_SET = 500
    private const val MAX_SET_ITEM = 500

    enum class Type { STRING, BOOL, STRING_SET }

    data class Spec(val file: String, val key: String, val type: Type, val allowed: Set<String>? = null)

    const val UI_PREFS = "trove_ui"
    const val CLEANER_PREFS = "trove_cleaner"
    const val CUSTOM_FILTERS_KEY = "custom_filters"

    val SPECS: List<Spec> = listOf(
        Spec(UI_PREFS, "sort_by", Type.STRING),
        Spec(UI_PREFS, "show_hidden", Type.BOOL),
        Spec(UI_PREFS, "sort_asc", Type.BOOL),
        Spec(UI_PREFS, "view_type", Type.STRING, allowed = setOf("list", "grid")),
        Spec(UI_PREFS, "dual_pane", Type.BOOL),
        Spec(UI_PREFS, "bookmarks", Type.STRING_SET),
        Spec(CLEANER_PREFS, "include_system_apps", Type.BOOL),
        Spec(CLEANER_PREFS, "include_user_media", Type.BOOL),
        Spec(CLEANER_PREFS, "prefer_automation", Type.BOOL),
        Spec(CLEANER_PREFS, "dedupe_match_by_name", Type.BOOL),
        // The value is a CustomFilterJson document; checked separately on restore.
        Spec(CLEANER_PREFS, CUSTOM_FILTERS_KEY, Type.STRING)
    )

    val FILES: Set<String> = SPECS.map { it.file }.toSet()

    private val byFileKey = SPECS.associateBy { it.file to it.key }

    /** [snapshot]: prefs file name -> all of its entries. Only allow-listed, correctly typed ones are written. */
    fun export(snapshot: Map<String, Map<String, Any?>>, createdAtMs: Long): String {
        val sb = StringBuilder("{\"format\":$FORMAT,\"createdAt\":$createdAtMs,\"app\":\"trove\",\"settings\":{")
        var firstFile = true
        for (file in FILES) {
            val entries = snapshot[file].orEmpty()
            val parts = mutableListOf<String>()
            for (spec in SPECS.filter { it.file == file }) {
                val v = entries[spec.key] ?: continue
                val json = encodeValue(spec, v) ?: continue
                parts += MiniJson.quote(spec.key) + ":" + json
            }
            if (!firstFile) sb.append(',')
            firstFile = false
            sb.append(MiniJson.quote(file)).append(":{").append(parts.joinToString(",")).append('}')
        }
        return sb.append("}}").toString()
    }

    private fun encodeValue(spec: Spec, v: Any): String? = when (spec.type) {
        Type.BOOL -> (v as? Boolean)?.toString()
        Type.STRING -> (v as? String)?.let { MiniJson.quote(it) }
        Type.STRING_SET -> (v as? Set<*>)?.filterIsInstance<String>()?.sorted()
            ?.joinToString(",", "[", "]") { MiniJson.quote(it) }
    }

    data class Restore(
        /** file -> key -> value (Boolean, String or Set<String>), already validated. */
        val values: Map<String, Map<String, Any>>,
        val ignored: List<String>
    ) {
        val appliedCount: Int get() = values.values.sumOf { it.size }
    }

    /** Never throws. Anything that is not a valid backup yields an empty [Restore] with a reason. */
    fun parse(text: String): Restore {
        if (text.length > MAX_INPUT_CHARS) return Restore(emptyMap(), listOf("File is too large"))
        val parsed = try { MiniJson.parse(text) } catch (_: IllegalArgumentException) {
            return Restore(emptyMap(), listOf("Not a valid backup file"))
        }
        val root = parsed as? Map<*, *> ?: return Restore(emptyMap(), listOf("Not a valid backup file"))
        if (root["app"] != "trove") return Restore(emptyMap(), listOf("Not a Trove backup"))
        val format = root["format"] as? Long
        if (format == null || format < 1 || format > FORMAT) {
            return Restore(emptyMap(), listOf("Unsupported backup format: ${format ?: "missing"}"))
        }
        val settings = root["settings"] as? Map<*, *> ?: return Restore(emptyMap(), listOf("No settings in file"))

        val out = LinkedHashMap<String, MutableMap<String, Any>>()
        val ignored = mutableListOf<String>()
        for ((fileAny, entriesAny) in settings) {
            val file = fileAny as? String ?: continue
            val entries = entriesAny as? Map<*, *>
            if (file !in FILES || entries == null) { ignored += "Unknown section: $file"; continue }
            for ((keyAny, raw) in entries) {
                val key = keyAny as? String ?: continue
                val spec = byFileKey[file to key]
                if (spec == null) { ignored += "Unknown setting: $file/$key"; continue }
                val value = validate(spec, raw)
                if (value == null) ignored += "Invalid value for $file/$key" else out.getOrPut(file) { LinkedHashMap() }[key] = value
            }
        }
        return Restore(out, ignored)
    }

    private fun validate(spec: Spec, raw: Any?): Any? = when (spec.type) {
        Type.BOOL -> raw as? Boolean
        Type.STRING -> (raw as? String)?.let { s ->
            when {
                spec.key == CUSTOM_FILTERS_KEY -> cleanFilters(s)
                s.length > MAX_STRING -> null
                spec.allowed != null && s !in spec.allowed -> null
                else -> s
            }
        }
        Type.STRING_SET -> (raw as? List<*>)?.let { l ->
            val items = l.map { it as? String }
            if (items.size > MAX_SET || items.any { it == null || it.length > MAX_SET_ITEM || it.isBlank() }) null
            else items.filterNotNull().toSet()
        }
    }

    /** Re-validate every filter and keep only the good ones; fresh ids so a file cannot overwrite local filters. */
    private fun cleanFilters(json: String): String? {
        val r = CustomFilterJson.decode(json) { java.util.UUID.randomUUID().toString() }
        // A document that parsed but held nothing usable is invalid; an honestly empty list is fine.
        if (r.filters.isEmpty() && r.rejected.isNotEmpty()) return null
        return CustomFilterJson.encode(r.filters)
    }
}
