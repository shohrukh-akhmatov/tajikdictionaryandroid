package com.shohlabs.langlearn.core.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UzbekTransliteratorTest {
    @Test
    fun canonicalizesUzbekApostrophesAndTransliteratesBidirectionally() {
        assertEquals("o\u02BBg\u02BBil", UzbekTransliterator.canonicalizeApostrophes("o'g'il"))
        assertEquals("ma\u02BCno", UzbekTransliterator.canonicalizeApostrophes("ma'no"))

        assertEquals("ўзбекистон", UzbekTransliterator.toCyrillic("o'zbekiston"))
        assertEquals("эркин", UzbekTransliterator.toCyrillic("erkin"))
        assertEquals("ғалла", UzbekTransliterator.toCyrillic("gʻalla"))
        assertEquals("маъно", UzbekTransliterator.toCyrillic("ma'no"))

        assertEquals("kitob", UzbekTransliterator.toLatin("китоб"))
        assertEquals("o\u02BBzbek", UzbekTransliterator.toLatin("ўзбек"))
        assertEquals("g\u02BBalaba", UzbekTransliterator.toLatin("ғалаба"))

        assertTrue(UzbekTransliterator.looksLatin("Oʻzbekiston"))
        assertFalse(UzbekTransliterator.looksLatin("ўзбек"))
        assertTrue(UzbekTransliterator.looksCyrillic("ўзбек"))
    }
}
