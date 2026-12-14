package com.trove.feature.cleaner.systemcleaner

/**
 * A user-written System Cleaner filter (clean-room design from the feature
 * description: name glob / regex / extensions, folder scope, size, age).
 *
 * Safety rules, enforced in [validate] and by the matcher:
 *  - it must name files (glob, regex or extension); a folder scope or size/age alone never
 *    qualifies, and a pattern that would match every file name is rejected;
 *  - it matches files only, never folders;
 *  - the scan walk already skips protected trees (Android/data, Android/obb, ...), so a filter
 *    cannot reach them whatever its scope says;
 *  - regexes run against file names only, with a time budget, so a hostile or careless pattern
 *    cannot hang a scan.
 * Results go through the same preview-then-confirm flow as the built-in filters.
 */
data class CustomFilter(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    /** Case-insensitive glob over the file name: `*` and `?`. Empty = unused. */
    val glob: String = "",
    /** Java regex that must match the whole file name. Empty = unused. */
    val regex: String = "",
    /** Extensions without the dot, case-insensitive. Empty = unused. */
    val extensions: List<String> = emptyList(),
    /** Folder scope relative to the storage root, e.g. `Download/old`. Empty = everywhere. */
    val scope: String = "",
    val minSizeBytes: Long = 0,
    val minAgeDays: Int = 0
) {
    /** Null when usable, otherwise a message for the user. */
    fun validate(): String? {
        if (name.isBlank()) return "Give the filter a name"
        if (name.length > 60) return "Name is too long"
        if (glob.isEmpty() && regex.isEmpty() && extensions.isEmpty()) {
            return "Add a file name pattern, a regex or an extension"
        }
        if (glob.length > 120 || regex.length > 200) return "Pattern is too long"
        if (glob.isNotEmpty() && glob.all { it == '*' || it == '?' }) return "That pattern matches every file"
        if (extensions.size > 20) return "Too many extensions"
        for (e in extensions) {
            if (e.isEmpty() || e.length > 15 || e.any { !(it.isLetterOrDigit() || it == '_' || it == '-') }) {
                return "Bad extension: $e"
            }
        }
        if (regex.isNotEmpty()) {
            val compiled = try { Regex(regex) } catch (e: Exception) { return "Invalid regex" }
            // Reject patterns that obviously match any file name (".*", ".+", "[^/]*").
            val probes = listOf("a", "a.b", "zz9.txt", "Q", "IMG_0001.jpg")
            if (probes.all { CustomFilterRules.safeFullMatch(compiled, it) }) return "That regex matches every file"
            if (CustomFilterRules.safeFullMatch(compiled, "")) return "That regex matches an empty name"
        }
        if (scope.isNotEmpty()) {
            if (scope.startsWith("/") || scope.endsWith("/") || scope.contains("//") || scope.contains('\\') ||
                scope.split('/').any { it == ".." || it == "." }
            ) return "Scope must be a relative folder like Download/old"
            if (scope.length > 200) return "Scope is too long"
        }
        if (minSizeBytes < 0) return "Size cannot be negative"
        if (minAgeDays < 0 || minAgeDays > 36500) return "Age is out of range"
        return null
    }
}

object CustomFilterRules {

    /** Budget for one pattern against one file name. */
    private const val MATCH_BUDGET_NANOS = 20_000_000L

    private class Timeout : RuntimeException()

    private class Budgeted(private val s: CharSequence, private val deadline: Long) : CharSequence {
        override val length: Int get() = s.length
        override fun get(index: Int): Char {
            if (System.nanoTime() > deadline) throw Timeout()
            return s[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            Budgeted(s.subSequence(startIndex, endIndex), deadline)
        override fun toString(): String = s.toString()
    }

    /** Whole-input regex match that gives up (false) when it runs too long. */
    fun safeFullMatch(regex: Regex, input: String): Boolean = try {
        regex.matches(Budgeted(input, System.nanoTime() + MATCH_BUDGET_NANOS))
    } catch (_: Timeout) {
        false
    }

    fun globToRegex(glob: String): Regex {
        val sb = StringBuilder()
        for (c in glob) {
            when (c) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                else -> sb.append(Regex.escape(c.toString()))
            }
        }
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    /** Parsed once per scan so the walk does not recompile per file. */
    class Compiled(val filter: CustomFilter) {
        private val glob = filter.glob.takeIf { it.isNotEmpty() }?.let(::globToRegex)
        private val regex = filter.regex.takeIf { it.isNotEmpty() }?.let { Regex(it) }
        private val exts = filter.extensions.map { it.lowercase() }.toSet()

        /**
         * @param relParent folder of the file relative to the storage root, '/'-separated, "" at the root
         */
        fun matches(fileName: String, relParent: String, sizeBytes: Long, lastModifiedMs: Long, nowMs: Long): Boolean {
            if (filter.scope.isNotEmpty() &&
                relParent != filter.scope && !relParent.startsWith(filter.scope + "/")
            ) return false
            if (sizeBytes < filter.minSizeBytes) return false
            if (filter.minAgeDays > 0 && nowMs - lastModifiedMs < filter.minAgeDays * 86_400_000L) return false
            if (exts.isNotEmpty()) {
                val dot = fileName.lastIndexOf('.')
                if (dot <= 0 || fileName.substring(dot + 1).lowercase() !in exts) return false
            }
            if (glob != null && !safeFullMatch(glob, fileName)) return false
            if (regex != null && !safeFullMatch(regex, fileName)) return false
            return true
        }
    }
}
