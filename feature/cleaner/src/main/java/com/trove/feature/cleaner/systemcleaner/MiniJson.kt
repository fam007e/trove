package com.trove.feature.cleaner.systemcleaner

/**
 * Minimal JSON for the cleaner's import/export files. Hand-written and dependency-free so it behaves
 * the same in unit tests and on the device, and with hard limits for untrusted input
 * (nesting depth; callers cap the input size). Numbers are integers only (Long). Objects become
 * Map<String, Any?>, arrays List<Any?>.
 */
object MiniJson {
    private const val MAX_DEPTH = 6

    /** @throws IllegalArgumentException on anything that is not well-formed JSON. */
    fun parse(text: String): Any? = Parser(text).parseDocument()

    fun quote(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append(String.format("\\u%04x", c.code))
            else -> sb.append(c)
        }
        return sb.append('"').toString()
    }

    /** Minimal recursive-descent JSON reader. */
    private class Parser(private val s: String) {
        private var i = 0

        fun parseDocument(): Any? {
            val v = value(0)
            ws()
            require(i == s.length) { "trailing data" }
            return v
        }

        private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }

        private fun value(depth: Int): Any? {
            require(depth <= MAX_DEPTH) { "too deep" }
            ws()
            require(i < s.length) { "eof" }
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("unexpected $c")
            }
        }

        private fun lit(word: String, v: Any?): Any? {
            require(s.startsWith(word, i)) { "bad literal" }
            i += word.length
            return v
        }

        private fun num(): Long {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && s[i].isDigit()) i++
            require(i == s.length || s[i] !in ".eE") { "non-integer" }
            return s.substring(start, i).toLongOrNull() ?: throw IllegalArgumentException("bad number")
        }

        private fun str(): String {
            i++ // opening quote
            val sb = StringBuilder()
            while (true) {
                require(i < s.length) { "unterminated string" }
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(i < s.length) { "bad escape" }
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000c')
                            'u' -> {
                                require(i + 4 <= s.length) { "bad unicode escape" }
                                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: throw IllegalArgumentException("bad unicode escape"))
                                i += 4
                            }
                            else -> throw IllegalArgumentException("bad escape")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun arr(depth: Int): List<Any?> {
            i++
            val out = ArrayList<Any?>()
            ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                out += value(depth + 1)
                ws()
                require(i < s.length) { "eof" }
                if (s[i] == ',') { i++; continue }
                require(s[i] == ']') { "expected ]" }
                i++
                return out
            }
        }

        private fun obj(depth: Int): Map<String, Any?> {
            i++
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                ws()
                require(i < s.length && s[i] == '"') { "expected key" }
                val k = str()
                ws()
                require(i < s.length && s[i] == ':') { "expected :" }
                i++
                out[k] = value(depth + 1)
                ws()
                require(i < s.length) { "eof" }
                if (s[i] == ',') { i++; continue }
                require(s[i] == '}') { "expected }" }
                i++
                return out
            }
        }
    }
}
