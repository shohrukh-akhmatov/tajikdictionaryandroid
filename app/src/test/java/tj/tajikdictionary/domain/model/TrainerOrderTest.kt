package tj.tajikdictionary.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainerOrderTest {

    private fun card(id: Long, freq: Int, rank: Int?) = WordCardCandidate(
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
    )

    @Test
    fun `most used partner word comes first regardless of dictionary frequency`() {
        val rareButCommonTarget = card(1, freq = 50, rank = 2)   // translation is "you"
        val frequentTajik = card(2, freq = 99, rank = null)      // unranked translation
        val top = card(3, freq = 60, rank = 1)                   // translation is "I"

        val sorted = listOf(rareButCommonTarget, frequentTajik, top)
            .sortedWith { a, b -> WordGameEngine.trainerOrder(a, b) }

        assertEquals(listOf(3L, 1L, 2L), sorted.map { it.entryId })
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
