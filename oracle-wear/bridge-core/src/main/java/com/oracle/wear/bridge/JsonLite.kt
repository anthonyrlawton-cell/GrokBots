package com.oracle.wear.bridge

/**
 * Minimal JSON object codec for the proposed bridge envelope.
 * Avoids inventing a production schema library and keeps unit tests JVM-friendly.
 */
object JsonLite {
    fun encode(fields: Map<String, Any?>): String {
        val sb = StringBuilder()
        sb.append('{')
        var first = true
        for ((key, value) in fields) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(escape(key)).append('"').append(':')
            appendValue(sb, value)
        }
        sb.append('}')
        return sb.toString()
    }

    fun decodeObject(text: String): Map<String, Any?> {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWs()
        if (!parser.eof()) error("trailing json")
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?> ?: error("json root must be object")
    }

    fun decodeObjectOrNull(text: String): Map<String, Any?>? = try {
        decodeObject(text)
    } catch (_: Throwable) {
        null
    }

    private fun appendValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(value)
            is Int -> sb.append(value)
            is Long -> sb.append(value)
            is Double -> sb.append(value)
            is Float -> sb.append(value)
            is String -> sb.append('"').append(escape(value)).append('"')
            else -> sb.append('"').append(escape(value.toString())).append('"')
        }
    }

    private fun escape(text: String): String = buildString(text.length) {
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private class Parser(private val text: String) {
        private var i = 0

        fun eof(): Boolean = i >= text.length

        fun skipWs() {
            while (i < text.length && text[i].isWhitespace()) i++
        }

        fun parseValue(): Any? {
            skipWs()
            if (eof()) error("unexpected eof")
            return when (text[i]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val out = linkedMapOf<String, Any?>()
            skipWs()
            if (peek('}')) {
                i++
                return out
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                expect(':')
                out[key] = parseValue()
                skipWs()
                when {
                    peek(',') -> i++
                    peek('}') -> {
                        i++
                        return out
                    }
                    else -> error("expected comma or end object")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val out = mutableListOf<Any?>()
            skipWs()
            if (peek(']')) {
                i++
                return out
            }
            while (true) {
                out += parseValue()
                skipWs()
                when {
                    peek(',') -> i++
                    peek(']') -> {
                        i++
                        return out
                    }
                    else -> error("expected comma or end array")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (!eof()) {
                val ch = text[i++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (eof()) error("bad escape")
                        when (val esc = text[i++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("unterminated string")
        }

        private fun parseNumber(): Number {
            val start = i
            if (peek('-')) i++
            while (i < text.length && (text[i].isDigit() || text[i] == '.')) i++
            val raw = text.substring(start, i)
            return if (raw.contains('.')) raw.toDouble() else raw.toLong()
        }

        private fun literal(token: String, value: Any?): Any? {
            if (!text.startsWith(token, i)) error("bad literal")
            i += token.length
            return value
        }

        private fun expect(ch: Char) {
            skipWs()
            if (eof() || text[i] != ch) error("expected $ch")
            i++
        }

        private fun peek(ch: Char): Boolean = i < text.length && text[i] == ch
    }
}

fun Map<String, Any?>.str(key: String): String? = this[key] as? String
fun Map<String, Any?>.int(key: String): Int? = when (val v = this[key]) {
    is Int -> v
    is Long -> v.toInt()
    is Double -> v.toInt()
    else -> null
}
fun Map<String, Any?>.long(key: String): Long? = when (val v = this[key]) {
    is Int -> v.toLong()
    is Long -> v
    is Double -> v.toLong()
    else -> null
}
fun Map<String, Any?>.bool(key: String): Boolean? = this[key] as? Boolean
