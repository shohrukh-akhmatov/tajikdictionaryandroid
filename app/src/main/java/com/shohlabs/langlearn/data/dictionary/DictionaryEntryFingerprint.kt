package com.shohlabs.langlearn.data.dictionary

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

internal data class DictionaryIdentityEntry(
    val id: Long,
    val lang: String,
    val headword: String,
    val pos: String?,
)

internal data class DictionaryIdentityRelation(
    val id: Long,
    val targetId: Long,
    val lang: String,
    val headword: String,
    val pos: String?,
    val position: Long,
    val note: String?,
)

internal fun dictionaryHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
    val alphabet = "0123456789abcdef"
    for (byte in bytes) {
        val value = byte.toInt() and 255
        append(alphabet[value ushr 4])
        append(alphabet[value and 15])
    }
}

/** Raw text must be strict UTF-8. Never truncate an embedded NUL or normalize text. */
internal fun dictionaryIdentityText(bytes: ByteArray): String? = try {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()
        .takeUnless { '\u0000' in it }
} catch (_: CharacterCodingException) {
    null
}

/**
 * Same-package entry identity shared with iOS. Package SHA-256 is separate.
 * Domain tag and each field are framed as ASCII UTF-8 byte length + ':' + bytes;
 * null is '-1:'. Do not normalize, truncate, rank, or substitute relation rows.
 * This proves no cross-package semantic equivalence.
 */
internal object DictionaryEntryFingerprint {
    const val DOMAIN = "jahon-favorite-identity-v1"
    const val MAX_SAFE_ID = 9_007_199_254_740_991L
    private val LANGUAGES = setOf("tg", "ru", "en", "uz")

    fun validId(id: Long): Boolean = id in 1L..MAX_SAFE_ID
    private fun requiredText(value: String): Boolean = value.any { it != ' ' && it !in '\u0009'..'\u000D' }

    fun fingerprint(entry: DictionaryIdentityEntry, orderedRelations: List<DictionaryIdentityRelation>): String? {
        if (!validId(entry.id) || entry.lang !in LANGUAGES || !requiredText(entry.headword) ||
            orderedRelations.isEmpty() || orderedRelations.any {
                !validId(it.id) || !validId(it.targetId) || it.lang !in LANGUAGES ||
                    !requiredText(it.headword) || it.position !in 0L..MAX_SAFE_ID
            } ||
            orderedRelations.zipWithNext().any { (left, right) -> left.id >= right.id } ||
            orderedRelations.map { it.targetId }.distinct().size != orderedRelations.size
        ) return null
        val digest = MessageDigest.getInstance("SHA-256")
        fun field(value: String?) {
            if (value == null) {
                digest.update("-1:".toByteArray(Charsets.US_ASCII))
                return
            }
            require('\u0000' !in value)
            val encoded = Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(value))
            val bytes = ByteArray(encoded.remaining())
            encoded.get(bytes)
            digest.update((bytes.size.toString() + ":").toByteArray(Charsets.US_ASCII))
            digest.update(bytes)
        }
        return try {
            field(DOMAIN)
            field(entry.id.toString())
            field(entry.lang)
            field(entry.headword)
            field(entry.pos)
            field(orderedRelations.size.toString())
            for (relation in orderedRelations) {
                field(relation.id.toString())
                field(relation.targetId.toString())
                field(relation.lang)
                field(relation.headword)
                field(relation.pos)
                field(relation.position.toString())
                field(relation.note)
            }
            dictionaryHex(digest.digest())
        } catch (_: CharacterCodingException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
