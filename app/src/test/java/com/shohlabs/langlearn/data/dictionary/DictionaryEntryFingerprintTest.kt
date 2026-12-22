package com.shohlabs.langlearn.data.dictionary

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DictionaryEntryFingerprintTest {
    private val entry = DictionaryIdentityEntry(42, "tg", "китоб", null)
    private val relations = listOf(
        DictionaryIdentityRelation(7, 91, "en", "book", "n", 0, null),
        DictionaryIdentityRelation(11, 92, "ru", "книга", null, 1, ""),
    )

    @Test
    fun sharedIosCanonicalUtf8VectorMatches() {
        assertEquals(
            "36a0013ffe72a6daf0da775b257c8e690ae545eedd1287af7fbf9e7fbf7487ae",
            DictionaryEntryFingerprint.fingerprint(entry, relations),
        )
        assertNotEquals(
            DictionaryEntryFingerprint.fingerprint(entry, relations),
            DictionaryEntryFingerprint.fingerprint(entry.copy(pos = ""), relations),
        )
        assertNotEquals(
            DictionaryEntryFingerprint.fingerprint(entry, relations),
            DictionaryEntryFingerprint.fingerprint(entry, listOf(relations[0], relations[1].copy(note = null))),
        )
        assertNotEquals(
            DictionaryEntryFingerprint.fingerprint(entry.copy(headword = "é"), relations),
            DictionaryEntryFingerprint.fingerprint(entry.copy(headword = "e\u0301"), relations),
        )
    }

    @Test
    fun refusesAmbiguousOrMalformedExactRowsWithoutSortingOrNormalization() {
        assertNull(DictionaryEntryFingerprint.fingerprint(entry, emptyList()))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry, relations.reversed()))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry, listOf(relations[0], relations[1].copy(id = 7))))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry, listOf(relations[0], relations[1].copy(targetId = 91))))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry.copy(id = 0), relations))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry.copy(id = 9_007_199_254_740_992L), relations))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry.copy(lang = "xx"), relations))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry.copy(headword = "\t\n "), relations))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry.copy(headword = "a\u0000b"), relations))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry.copy(headword = "\uD800"), relations))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry, listOf(relations[0].copy(position = -1))))
        assertNull(DictionaryEntryFingerprint.fingerprint(entry, listOf(relations[0].copy(note = "\u0000"))))
        assertNull(dictionaryIdentityText(byteArrayOf(0xc3.toByte())))
        assertNull(dictionaryIdentityText(byteArrayOf(65, 0, 66)))
        assertEquals("китоб", dictionaryIdentityText("китоб".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun packageSha256StreamsSyntheticBytesNotDictionaryVersion() {
        val abc = ByteArrayInputStream("abc".toByteArray(Charsets.UTF_8)).use(::dictionaryPackageSha256)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", abc)
        assertNotEquals(abc, ByteArrayInputStream("abd".toByteArray(Charsets.UTF_8)).use(::dictionaryPackageSha256))
    }
}
