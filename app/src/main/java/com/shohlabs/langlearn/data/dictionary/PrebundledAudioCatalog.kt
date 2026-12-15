package com.shohlabs.langlearn.data.dictionary

import android.content.Context
import com.shohlabs.langlearn.domain.model.Language
import java.util.EnumMap
import java.util.Locale

/**
 * Offline index of pre-bundled practice sentence audio assets under `assets/audio/`.
 *
 * Parsed with a tiny pure-Kotlin JSON reader so JVM unit tests can load `audio_index.json`
 * directly without Android framework dependencies.
 */
class PrebundledAudioCatalog internal constructor(
    private val byLanguage: Map<Language, Map<String, String>>,
    private val byEntryId: Map<Long, String>,
) {
    val totalAudioTracks: Int get() = byLanguage.values.sumOf { it.size } + byEntryId.size

    fun audioAssetFor(language: Language, text: String): String? {
        val key = text.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) return null
        return byLanguage[language]?.get(key)
    }

    fun audioAssetForEntry(entryId: Long): String? {
        if (entryId <= 0) return null
        return byEntryId[entryId]
    }

    fun hasAudioFor(language: Language, text: String): Boolean =
        audioAssetFor(language, text) != null

    /** Returns `(sentenceText, assetPath)` pairs for bundled sentence audio in [language]. */
    fun sentenceEntriesFor(
        language: Language,
        naturalOnly: Boolean = true,
    ): List<Pair<String, String>> {
        val entries = byLanguage[language].orEmpty()
        return entries.entries
            .asSequence()
            .filter { (_, path) ->
                val isSentence = "_sentence_" in path || "_diag_" in path
                if (!isSentence) return@filter false
                if (!naturalOnly) return@filter true
                val match = Regex("_(?:en|ru)_sentence_(\\d+)\\.mp3$|(?:en|ru)_sentence_(\\d+)\\.mp3$").find(path)
                val num = match?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()
                num == null || num !in 89..200
            }
            .sortedBy { it.value }
            .map { it.key to it.value }
            .toList()
    }

    fun mergeWith(other: PrebundledAudioCatalog): PrebundledAudioCatalog {
        val mergedLang = EnumMap<Language, Map<String, String>>(Language::class.java)
        for (lang in Language.entries) {
            val baseMap = byLanguage[lang].orEmpty()
            val extraMap = other.byLanguage[lang].orEmpty()
            if (baseMap.isNotEmpty() || extraMap.isNotEmpty()) {
                mergedLang[lang] = HashMap<String, String>(baseMap.size + extraMap.size).apply {
                    putAll(baseMap)
                    putAll(extraMap)
                }
            }
        }
        val mergedEntries = HashMap<Long, String>(byEntryId.size + other.byEntryId.size).apply {
            putAll(byEntryId)
            putAll(other.byEntryId)
        }
        return PrebundledAudioCatalog(byLanguage = mergedLang, byEntryId = mergedEntries)
    }

    companion object {
        const val ASSET_DIR = "audio"
        const val MANIFEST_ASSET = "$ASSET_DIR/audio_index.json"
        const val EN_WORDS_MANIFEST_ASSET = "$ASSET_DIR/en_words_index.json"

        val Empty = PrebundledAudioCatalog(emptyMap(), emptyMap())

        fun fromAssets(context: Context): PrebundledAudioCatalog {
            val base = runCatching {
                context.assets.open(MANIFEST_ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
                    fromJson(reader.readText())
                }
            }.getOrDefault(Empty)
            val enWords = runCatching {
                context.assets.open(EN_WORDS_MANIFEST_ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
                    fromJson(reader.readText())
                }
            }.getOrNull() ?: return base
            return base.mergeWith(enWords)
        }

        fun fromJson(raw: String): PrebundledAudioCatalog {
            val root = AudioJsonReader(raw).readObject()
            val maps = EnumMap<Language, Map<String, String>>(Language::class.java)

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

            val entryMap = HashMap<Long, String>()
            val entriesObj = root["entries"] as? Map<*, *>
            if (entriesObj != null) {
                for ((k, v) in entriesObj) {
                    val id = (k as? String)?.toLongOrNull() ?: continue
                    val value = (v as? String)?.trim() ?: continue
                    if (value.isNotEmpty()) {
                        entryMap[id] = value
                    }
                }
            }

            return PrebundledAudioCatalog(byLanguage = maps, byEntryId = entryMap)
        }
    }
}

private class AudioJsonReader(private val text: String) {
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
        pos++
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
