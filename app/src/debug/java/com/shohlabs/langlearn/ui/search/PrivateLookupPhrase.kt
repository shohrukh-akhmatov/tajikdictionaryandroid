package com.shohlabs.langlearn.ui.search

import com.shohlabs.langlearn.core.json.MiniJson
import java.io.StringReader

internal data class PrivateLookupPhrase(
    val lessonId: String,
    val lessonSha256: String,
    private val aliases: Set<String>,
) {
    fun matches(query: String, englishTajikPair: Boolean, validLessonId: String, validLessonSha256: String): Boolean =
        englishTajikPair && validLessonId == lessonId && validLessonSha256 == lessonSha256 &&
            query.length <= MAX_QUERY_LENGTH && normalizeLookupAlias(query)?.let(aliases::contains) == true

    companion object {
        private const val MAX_ALIAS_LENGTH = 128
        private const val MAX_QUERY_LENGTH = 256
        private val sha = Regex("[0-9a-f]{64}")
        private val phraseId = Regex("[a-z0-9.-]{1,128}")
        private val englishAlias = Regex("[a-z]+(?:[ '][a-z]+)*")

        /** The Debug caller must independently verify exact file bytes before parsing. */
        fun decodeVerified(json: String): PrivateLookupPhrase? {
            return try {
                val scanner = MiniJson.Scanner(StringReader(json), strict = true)
                val root = MiniJson.asObj(scanner.parseValue())
                scanner.skipWhitespace()
                require(scanner.peek() == -1)
                require(root.keys == setOf("schema_version", "scope", "phrase_id", "phrase_revision",
                    "direction", "aliases", "lesson_id", "lesson_sha256"))
                require(root["schema_version"] == 1L && root["phrase_revision"] == 1L)
                require(root["scope"] == "owner_local_debug_only" && root["direction"] == "en-tg")
                require(phraseId.matches(root["phrase_id"] as? String ?: ""))
                val lesson = root["lesson_id"] as? String ?: return null
                require(phraseId.matches(lesson))
                val digest = root["lesson_sha256"] as? String ?: return null
                require(sha.matches(digest))
                val rawAliases = MiniJson.asArr(root["aliases"]).map {
                    (it as? String)?.takeIf { text -> text.length <= MAX_ALIAS_LENGTH } ?: return null
                }
                require(rawAliases.size == 3 && rawAliases.distinct().size == 3)
                val aliases = rawAliases.map { text ->
                    requireNotNull(normalizeLookupAlias(text)).also { require(englishAlias.matches(it)) }
                }.toSet()
                // The reviewed straight/curly contraction variants intentionally share one match.
                require(aliases.size == 2)
                PrivateLookupPhrase(lesson, digest, aliases)
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: IllegalStateException) {
                null
            }
        }
    }
}

/** Exact ASCII English alphabet with paired D7 Unicode White_Space, not locale folding. */
private fun normalizeLookupAlias(raw: String): String? = buildString {
    var pendingSpace = false
    for (char in raw) {
        when (char) {
            in '\u0009'..'\u000D', '\u0020', '\u0085', '\u00A0', '\u1680',
            in '\u2000'..'\u200A', '\u2028', '\u2029', '\u202F', '\u205F', '\u3000' -> {
                pendingSpace = isNotEmpty()
                continue
            }
        }
        val canonical = when (char) {
            in 'A'..'Z' -> char + ('a' - 'A')
            in 'a'..'z', '\'' -> char
            '\u2019' -> '\''
            else -> return null
        }
        if (pendingSpace) append(' ')
        append(canonical)
        pendingSpace = false
    }
}
