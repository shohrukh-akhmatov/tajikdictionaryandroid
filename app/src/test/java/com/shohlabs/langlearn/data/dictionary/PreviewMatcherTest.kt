package com.shohlabs.langlearn.data.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewMatcherTest {

    @Test
    fun `picks the homograph whose gloss matches the stored preview`() {
        val candidates = listOf(
            "мир; вселенная",          // world
            "мир; согласие",           // peace
            "ключ; родник",            // spring
        )
        assertEquals(1, PreviewMatcher.bestIndex("согласие", candidates))
        assertEquals(0, PreviewMatcher.bestIndex("вселенная", candidates))
        assertEquals(2, PreviewMatcher.bestIndex("родник", candidates))
    }

    @Test
    fun `returns null when no choice is needed or possible`() {
        assertNull(PreviewMatcher.bestIndex("anything", emptyList()))
        assertEquals(0, PreviewMatcher.bestIndex("anything", listOf("only")))
        assertNull(PreviewMatcher.bestIndex("", listOf("а", "б")))
        assertNull(PreviewMatcher.bestIndex("x", listOf("а", "б")))
    }

    @Test
    fun `is case and punctuation insensitive`() {
        val candidates = listOf("лук (растение); onion", "лук (оружие); bow")
        assertEquals(0, PreviewMatcher.bestIndex("ONION", candidates))
        assertEquals(1, PreviewMatcher.bestIndex("bow!", candidates))
    }

    @Test
    fun `ties keep the earlier candidate (frequency order)`() {
        val candidates = listOf("дом; house", "дом; house")
        assertEquals(0, PreviewMatcher.bestIndex("house", candidates))
    }
}
