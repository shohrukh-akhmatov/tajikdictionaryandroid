package com.shohlabs.langlearn.data.dictionary

import android.content.Context
import com.shohlabs.langlearn.domain.model.Language
import java.time.LocalDate
import java.util.Locale

/**
 * Offline index of curated word illustrations bundled under `assets/word_images/`.
 *
 * Parsed with a tiny pure-Kotlin reader so unit tests can load `word_images.json` directly on
 * the JVM without Android framework JSON stubs.
 */
class WordImageCatalog internal constructor(
    val dailyPool: List<String>,
    private val byLanguage: Map<Language, Map<String, String>>,
) {
    val totalMappedWords: Int get() = byLanguage.values.sumOf { it.size }

    fun imageKeyFor(language: Language, headword: String): String? {
        val key = headword.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) return null
        return byLanguage[language]?.get(key)
    }

    fun headwordsFor(language: Language): List<String> =
        byLanguage[language]?.keys?.toList().orEmpty()

    fun dailyHeadwordFor(date: LocalDate = LocalDate.now()): String? {
        if (dailyPool.isEmpty()) return null
        val index = Math.floorMod(date.toEpochDay(), dailyPool.size.toLong()).toInt()
        return dailyPool[index]
    }

    companion object {
        const val ASSET_DIR = "word_images"
        const val MANIFEST_ASSET = "$ASSET_DIR/word_images.json"

        val Empty = WordImageCatalog(emptyList(), emptyMap())

        fun fromAssets(context: Context): WordImageCatalog = runCatching {
            context.assets.open(MANIFEST_ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
                fromJson(reader.readText())
            }
        }.getOrElse { error ->
            android.util.Log.w("WordImageCatalog", "Failed to load $MANIFEST_ASSET; illustrations disabled", error)
            Empty
        }

        fun fromJson(raw: String): WordImageCatalog {
            val root = SimpleJsonReader(raw).readObject()
            val dailyPool = (root["dailyPool"] as? List<*>)
                ?.mapNotNull { it as? String }
                ?.filter { it.isNotBlank() }
                .orEmpty()

            val maps = EnumMapBuilder()
            for (lang in Language.entries) {
                val obj = root[lang.code] as? Map<*, *> ?: continue
                val langMap = HashMap<String, String>(obj.size)
                for ((k, v) in obj) {
                    val key = (k as? String)?.trim()?.lowercase(Locale.ROOT) ?: continue
                    val value = (v as? String)?.trim() ?: continue
                    if (key.isNotEmpty() && value.isNotEmpty()) {
                        langMap[key] = value
                    }
                }
                maps[lang] = langMap
            }
            return WordImageCatalog(dailyPool = dailyPool, byLanguage = maps)
        }

        private fun EnumMapBuilder(): MutableMap<Language, Map<String, String>> =
            java.util.EnumMap(Language::class.java)
    }
}

private class SimpleJsonReader(private val text: String) {
    private var pos = 0

    fun readObject(): Map<String, Any?> {
        skipWs()
        check(pos < text.length && text[pos] == '{') { "Expected '{' at $pos" }
        pos++
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (pos < text.length && text[pos] == '}') {
            pos++
            return map
        }
        while (pos < text.length) {
            skipWs()
            val key = readString()
            skipWs()
            check(pos < text.length && text[pos] == ':') { "Expected ':' at $pos" }
            pos++
            map[key] = readValue()
            skipWs()
            if (pos < text.length && text[pos] == ',') {
                pos++
            } else {
                break
            }
        }
        skipWs()
        check(pos < text.length && text[pos] == '}') { "Expected '}' at $pos" }
        pos++
        return map
    }

    private fun readValue(): Any? {
        skipWs()
        check(pos < text.length) { "Unexpected EOF" }
        return when (val ch = text[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't' -> { pos += 4; true }
            'f' -> { pos += 5; false }
            'n' -> { pos += 4; null }
            '-', in '0'..'9' -> readNumber()
            else -> error("Unexpected char '$ch' at $pos")
        }
    }

    private fun readArray(): List<Any?> {
        pos++ // '['
        val list = ArrayList<Any?>()
        skipWs()
        if (pos < text.length && text[pos] == ']') {
            pos++
            return list
        }
        while (pos < text.length) {
            list.add(readValue())
            skipWs()
            if (pos < text.length && text[pos] == ',') {
                pos++
            } else {
                break
            }
        }
        skipWs()
        check(pos < text.length && text[pos] == ']') { "Expected ']' at $pos" }
        pos++
        return list
    }

    private fun readString(): String {
        check(pos < text.length && text[pos] == '"') { "Expected '\"' at $pos" }
        pos++
        val sb = StringBuilder()
        while (pos < text.length) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    check(pos < text.length) { "Dangling escape" }
                    when (val esc = text[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            val hex = text.substring(pos, pos + 4)
                            pos += 4
                            sb.append(hex.toInt(16).toChar())
                        }
                        else -> sb.append(esc)
                    }
                }
                else -> sb.append(ch)
            }
        }
        error("Unterminated string")
    }

    private fun readNumber(): Long {
        val start = pos
        while (pos < text.length && text[pos] in "-0123456789.eE+") pos++
        return text.substring(start, pos).toDouble().toLong()
    }

    private fun skipWs() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }
}
