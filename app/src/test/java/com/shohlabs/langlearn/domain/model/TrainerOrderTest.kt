package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainerOrderTest {

    private fun card(id: Long, freq: Int, rank: Int?, primary: Boolean = true) = WordCardCandidate(
        entryId = id,
        language = Language.TAJIK,
        headword = "tg$id",
        preview = "preview$id",
        pos = PartOfSpeech.NOUN,
        frequency = freq,
        topic = null,
        exampleTg = null,
        examplePartner = null,
        partnerRank = rank,
        isPrimaryConcept = primary,
    )

    @Test
    fun `most used partner word comes first regardless of dictionary frequency`() {
        val rareButCommonTarget = card(1, freq = 75, rank = 2)   // everyday translation "you"
        val frequentTajik = card(2, freq = 99, rank = null)      // unranked translation
        val top = card(3, freq = 72, rank = 1)                   // everyday translation "I"

        val sorted = listOf(rareButCommonTarget, frequentTajik, top)
            .sortedWith { a, b -> WordGameEngine.trainerOrder(a, b) }

        assertEquals(listOf(3L, 1L, 2L), sorted.map { it.entryId })
    }

    @Test
    fun `primary concept and everyday band outrank secondary synonyms and rarer words`() {
        val secondarySynonym = card(1, freq = 90, rank = 1, primary = false)
        val rarerPrimary = card(2, freq = 60, rank = 1, primary = true)
        val everydayPrimary = card(3, freq = 70, rank = 5, primary = true)

        val sorted = listOf(secondarySynonym, rarerPrimary, everydayPrimary)
            .sortedWith { a, b -> WordGameEngine.trainerOrder(a, b) }

        assertEquals(listOf(3L, 2L, 1L), sorted.map { it.entryId })
    }

    @Test
    fun `ties fall back to dictionary frequency then id`() {
        val a = card(10, freq = 90, rank = 5)
        val b = card(11, freq = 90, rank = 5)
        val c = card(12, freq = 95, rank = 5)
        val sorted = listOf(a, b, c).sortedWith { x, y -> WordGameEngine.trainerOrder(x, y) }
        assertEquals(listOf(12L, 10L, 11L), sorted.map { it.entryId })
        assertTrue(WordGameEngine.trainerOrder(card(1, 10, null), card(2, 10, 500)) > 0)
    }
}
