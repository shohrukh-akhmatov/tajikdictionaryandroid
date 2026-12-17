package com.shohlabs.langlearn.core.text

import org.junit.Assert.assertEquals
import org.junit.Test
import com.shohlabs.langlearn.domain.model.Language

class LanguageDetectorTest {
    @Test
    fun detectsCandidateLanguagesPerSpec() {
        assertEquals(setOf(Language.ENGLISH), LanguageDetector.candidates("hello"))
        assertEquals(setOf(Language.TAJIK), LanguageDetector.candidates("ҳафта"))
        assertEquals(setOf(Language.RUSSIAN), LanguageDetector.candidates("цветок"))
        assertEquals(setOf(Language.TAJIK, Language.RUSSIAN), LanguageDetector.candidates("дар"))
        assertEquals(Language.entries.toSet(), LanguageDetector.candidates("123"))
    }
    @Test
    fun canonicalTajikMarkersRouteIdenticallyWithoutChangingOtherCases() {
        val tajik = setOf(Language.TAJIK)
        val ambiguous = setOf(Language.TAJIK, Language.RUSSIAN)
        for ((composed, decomposed) in listOf("ӣ" to "и\u0304", "ӯ" to "у\u0304", "Ӯ" to "У\u0304")) {
            assertEquals(tajik, LanguageDetector.candidates(composed))
            assertEquals(tajik, LanguageDetector.candidates(decomposed))
            assertEquals(TextNormalizer.searchKey(composed), TextNormalizer.searchKey(decomposed))
        }
        for (plain in listOf("и", "у", "й", "и\u0306")) {
            assertEquals(ambiguous, LanguageDetector.candidates(plain))
        }
        assertEquals(TextNormalizer.searchKey("й"), TextNormalizer.searchKey("и\u0306"))
        assertEquals(setOf(Language.ENGLISH), LanguageDetector.candidates("e\u0301"))
        assertEquals(setOf(Language.ENGLISH), LanguageDetector.candidates("aи\u0304"))
        assertEquals(setOf(Language.RUSSIAN), LanguageDetector.candidates("щ"))
        assertEquals(Language.entries.toSet(), LanguageDetector.candidates("日本語"))
    }
}
