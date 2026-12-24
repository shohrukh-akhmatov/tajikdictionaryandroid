package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.VocabState
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import kotlin.random.Random

class FluencyLocalRoundTest {
    private fun card(id: Long, headword: String = "prompt-$id", meaning: String = "meaning-$id") =
        FlashcardEntity(entryId = id, lang = "tg", headword = headword, preview = meaning,
            repetitions = 2, intervalDays = 8, easeFactor = 2.5, nextReviewAt = 1L,
            stabilityDays = 8.0, lastReviewedAt = 1L, vocabState = VocabState.REVIEW.code)

    private fun deck() = FluencyLocalDeck.build((1L..4L).map { card(it) }, DictionaryMode.TJ_EN, Random(1))

    @Test
    fun onlyKnownSameBaseUnambiguousStoredRowsWithDifferentOptions() {
        val rows = listOf(card(1), card(2), card(3), card(4).copy(vocabState = VocabState.KNOWN.code),
            card(5).copy(lang = "ru"), card(6).copy(vocabState = VocabState.NEW.code),
            card(7).copy(vocabState = VocabState.RELEARNING.code),
            card(8).copy(isSuspended = 1), card(9).copy(stabilityDays = Double.NaN),
            card(10).copy(lastReviewedAt = null), card(11).copy(vocabState = "UNKNOWN"),
            card(12, "same prompt"), card(13, "SAME PROMPT"),
            card(14, meaning = " "))
        val result = FluencyLocalDeck.build(rows, DictionaryMode.TJ_EN, Random(2))
        assertEquals(setOf(1L, 2L, 3L, 4L), result.map { it.entryId }.toSet())
        result.forEach { item ->
            assertEquals(rows.first { it.entryId == item.entryId }.preview, item.correctMeaning)
            assertNotEquals(item.correctMeaning.trim().lowercase(), item.distractorMeaning.trim().lowercase())
        }
        assertTrue(FluencyLocalDeck.build(rows + card(1), DictionaryMode.TJ_EN).isEmpty())
        assertTrue(FluencyLocalDeck.build(listOf(card(1), card(2), card(3)), DictionaryMode.TJ_EN).isEmpty())
        val allSame = (1L..4L).map { card(it, meaning = "same") }
        assertTrue(FluencyLocalDeck.build(allSame, DictionaryMode.TJ_EN).isEmpty())
        val overlapping = listOf(card(1, meaning = "one, shared"),
            card(2, meaning = "shared; two"), card(3, meaning = "three"), card(4, meaning = "four"))
        val separated = FluencyLocalDeck.build(overlapping, DictionaryMode.TJ_EN, Random(3))
        assertEquals(4, separated.size)
        assertFalse(separated.any { it.correctMeaning.contains("shared") && it.distractorMeaning.contains("shared") })
    }

    @Test
    fun actualMonotonicDeadlinePreventsZeroOrLateAnswerAndClockRegression() {
        val start = requireNotNull(FluencyLocalRound.start(deck(), 1_000L))
        assertEquals(45, start.secondsLeft)
        assertEquals(44, requireNotNull(start.observe(2_000L)).secondsLeft)
        assertNull(start.observe(999L))
        val afterTick = requireNotNull(start.observe(2_000L))
        assertNull(afterTick.observe(1_999L))
        val timed = requireNotNull(afterTick.answer(afterTick.id, 0, true, 46_000L))
        assertTrue(timed.done)
        assertEquals(0, timed.answered)
        assertEquals(0, timed.correct)
        assertEquals(0, timed.cardsPerMinute)
        assertEquals(46_000L, requireNotNull(timed.finishedMs))
        assertEquals(timed, timed.answer(timed.id, 0, true, 46_100L))
        assertNull(FluencyLocalRound.start(deck(), Long.MAX_VALUE))
        val invalid = deck().mapIndexed { index, item -> if (index == 0) item.copy(distractorMeaning = item.correctMeaning) else item }
        assertNull(FluencyLocalRound.start(invalid, 1L))
    }

    @Test
    fun staleStageAndRestartCannotCountOneAnswerTwice() {
        val start = requireNotNull(FluencyLocalRound.start(deck(), 10L))
        val first = requireNotNull(start.answer(start.id, 0, requireNotNull(start.current).correctOnRight, 1_010L))
        assertEquals(1, first.answered)
        assertEquals(1, first.correct)
        assertEquals(first, first.answer(start.id, 0, true, 1_011L))
        assertEquals(first, first.answer(UUID.randomUUID(), 1, true, 1_011L))
        var live = first
        while (!live.done) {
            live = requireNotNull(live.answer(live.id, live.answered, requireNotNull(live.current).correctOnRight,
                live.observedMs + 1_000L))
        }
        assertEquals(4, live.answered)
        assertEquals(4, live.correct)
        assertEquals(60, live.cardsPerMinute)
        assertNull(live.current)
        val restarted = requireNotNull(FluencyLocalRound.start(deck(), live.observedMs + 1L))
        assertNotEquals(live.id, restarted.id)
        assertEquals(0, restarted.answered)
        assertEquals(restarted, restarted.answer(live.id, 0, true, restarted.observedMs))
    }
    @Test
    fun observedSameValueIsNotCurrentPhysicalStoreAndNullDoesNotAdmit() {
        data class SyntheticWitness(val name: String)
        val original = SyntheticWitness("same-profile")
        val replaced = SyntheticWitness("same-profile")
        val away = SyntheticWitness("other-profile")
        assertEquals(original, replaced)
        assertTrue(fluencyExactPhysicalWitness(original, original, original))
        assertFalse(fluencyExactPhysicalWitness(null, null, null))
        assertFalse(fluencyExactPhysicalWitness(original, original, replaced))
        assertFalse(fluencyExactPhysicalWitness(original, replaced, original))
        assertFalse(fluencyExactPhysicalWitness(original, away, away))
        assertFalse(fluencyExactPhysicalWitness(original, original, null))
        assertFalse(fluencyExactPhysicalWitness(original, replaced, replaced))
    }

}
