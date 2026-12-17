package com.shohlabs.langlearn.core.json

import java.io.BufferedReader
import java.io.Reader
import java.io.StringReader

/**
 * Pure-Kotlin dependency-free JSON parser + streaming skipper.
 * Works identically in Android runtime and plain JVM unit tests (no `org.json` stub issues).
 */
object MiniJson {
    fun parse(text: String): Any? = Scanner(StringReader(text)).parseValue()

    fun parse(reader: Reader): Any? = Scanner(reader).parseValue()

    @Suppress("UNCHECKED_CAST")
    fun asObj(v: Any?): Map<String, Any?> = v as? Map<String, Any?> ?: emptyMap()

    @Suppress("UNCHECKED_CAST")
    fun asArr(v: Any?): List<Any?> = v as? List<Any?> ?: emptyList()

    fun asStr(v: Any?): String? = v as? String

    fun asInt(v: Any?, default: Int = 0): Int = (v as? Number)?.toInt() ?: default

    fun asDouble(v: Any?, default: Double = 0.0): Double = (v as? Number)?.toDouble() ?: default

    fun asBool(v: Any?): Boolean? = v as? Boolean

    fun asStrList(v: Any?): List<String> = asArr(v).mapNotNull { it as? String }

    /**
     * Buffered streaming scanner supporting [skipValue] without allocating strings or collections
     * for skipped subtrees.
     */
    class Scanner(raw: Reader, private val strict: Boolean = false) {
        private var depth = 0

        private val reader: BufferedReader =
            if (raw is BufferedReader) raw else BufferedReader(raw, 16 * 1024)
        private var current: Int = -2 // -2 = uninitialized, -1 = EOF

        fun peek(): Int {
            if (current == -2) current = reader.read()
            return current
        }

        private fun next(): Int {
            val c = peek()
            current = if (c == -1) -1 else reader.read()
            return c
        }

        fun skipWhitespace() {
            while (true) {
                val c = peek()
                if (c == ' '.code || c == '\t'.code || c == '\n'.code || c == '\r'.code) {
                    next()
                } else {
                    break
                }
            }
        }

        fun expect(ch: Char) {
            skipWhitespace()
            val c = next()
            require(c == ch.code) { "Expected '$ch', got '${if (c == -1) "EOF" else c.toChar()}'" }
        }

        fun tryConsume(ch: Char): Boolean {
            skipWhitespace()
            if (peek() == ch.code) {
                next()
                return true
            }
            return false
        }

        fun parseString(): String {
            skipWhitespace()
            require(next() == '"'.code) { "Expected '\"'" }
            val sb = StringBuilder()
            while (true) {
                val c = next()
                require(c != -1) { "Unterminated string" }
                when (c) {
                    '"'.code -> return sb.toString()
                    '\\'.code -> {
                        val esc = next()
                        require(esc != -1) { "Unterminated escape" }
                        when (esc) {
                            '"'.code -> sb.append('"')
                            '\\'.code -> sb.append('\\')
                            '/'.code -> sb.append('/')
                            'b'.code -> sb.append('\b')
                            'f'.code -> sb.append('\u000C')
                            'n'.code -> sb.append('\n')
                            'r'.code -> sb.append('\r')
                            't'.code -> sb.append('\t')
                            'u'.code -> {
                                val hex = CharArray(4) {
                                    val h = next()
                                    require(h != -1) { "Bad \\u escape" }
                                    require(!strict || h.toChar() in "0123456789abcdefABCDEF")
                                    h.toChar()
                                }
                                sb.append(String(hex).toInt(16).toChar())
                            }
                            else -> {
                                require(!strict)
                                sb.append(esc.toChar())
                            }
                        }
                    }
                    else -> {
                        require(!strict || c >= 32)
                        sb.append(c.toChar())
                    }
                }
            }
        }

        fun parseValue(): Any? {
            if (!strict) return readValue()
            require(depth < 32)
            depth++
            return try {
                readValue()
            } finally {
                depth--
            }
        }

        private fun readValue(): Any? {
            skipWhitespace()
            return when (val c = peek()) {
                '{'.code -> parseObject()
                '['.code -> parseArray()
                '"'.code -> parseString()
                't'.code -> {
                    consumeLiteral("true")
                    true
                }
                'f'.code -> {
                    consumeLiteral("false")
                    false
                }
                'n'.code -> {
                    consumeLiteral("null")
                    null
                }
                '-'.code, in '0'.code..'9'.code -> parseNumber()
                else -> error("Unexpected JSON char '${if (c == -1) "EOF" else c.toChar()}'")
            }
        }

        fun parseObject(): Map<String, Any?> {
            expect('{')
            if (tryConsume('}')) return emptyMap()
            val map = LinkedHashMap<String, Any?>()
            while (true) {
                val key = parseString()
                expect(':')
                require(!strict || key !in map)
                map[key] = parseValue()
                skipWhitespace()
                val sep = next()
                if (sep == '}'.code) return map
                require(sep == ','.code) { "Expected ',' or '}' in object" }
            }
        }

        fun parseArray(): List<Any?> {
            expect('[')
            if (tryConsume(']')) return emptyList()
            val list = ArrayList<Any?>()
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                val sep = next()
                if (sep == ']'.code) return list
                require(sep == ','.code) { "Expected ',' or ']' in array" }
            }
        }

        /** Skips any JSON value without allocating strings/maps/lists. */
        fun skipValue() {
            skipWhitespace()
            when (val c = peek()) {
                '"'.code -> skipString()
                '{'.code -> {
                    next()
                    var depth = 1
                    while (depth > 0) {
                        when (next()) {
                            -1 -> error("Unterminated skipped object")
                            '"'.code -> skipStringBody()
                            '{'.code -> depth++
                            '}'.code -> depth--
                        }
                    }
                }
                '['.code -> {
                    next()
                    var depth = 1
                    while (depth > 0) {
                        when (next()) {
                            -1 -> error("Unterminated skipped array")
                            '"'.code -> skipStringBody()
                            '['.code -> depth++
                            ']'.code -> depth--
                        }
                    }
                }
                else -> {
                    while (true) {
                        val p = peek()
                        if (p == -1 || p == ','.code || p == '}'.code || p == ']'.code ||
                            p == ' '.code || p == '\t'.code || p == '\n'.code || p == '\r'.code
                        ) {
                            break
                        }
                        next()
                    }
                }
            }
        }

        private fun skipString() {
            next() // '"'
            skipStringBody()
        }

        private fun skipStringBody() {
            while (true) {
                when (next()) {
                    -1 -> error("Unterminated string")
                    '"'.code -> return
                    '\\'.code -> next()
                }
            }
        }

        private fun consumeLiteral(lit: String) {
            for (expected in lit) {
                val c = next()
                require(c == expected.code) { "Expected '$lit'" }
            }
        }

        private fun parseNumber(): Number {
            val sb = StringBuilder()
            if (peek() == '-'.code) sb.append(next().toChar())
            while (peek() in '0'.code..'9'.code) sb.append(next().toChar())
            var isFloat = false
            if (peek() == '.'.code) {
                isFloat = true
                sb.append(next().toChar())
                while (peek() in '0'.code..'9'.code) sb.append(next().toChar())
            }
            if (peek() == 'e'.code || peek() == 'E'.code) {
                isFloat = true
                sb.append(next().toChar())
                if (peek() == '+'.code || peek() == '-'.code) sb.append(next().toChar())
                while (peek() in '0'.code..'9'.code) sb.append(next().toChar())
            }
            val text = sb.toString()
            if (strict) require(text.matches(Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")))
            return if (isFloat) text.toDouble() else text.toLong()
        }
    }
}
