package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayDashboardLocalRequestTest {
    private fun card(id: Long) = FlashcardEntity(
        entryId = id, lang = "en", headword = "synthetic", preview = "fixture",
        repetitions = 1, intervalDays = 1, easeFactor = 2.5, nextReviewAt = 1000L,
        lastReviewedAt = 100L,
    )

    @Test
    fun firstHomeStartIsPlacementOrReaderNotAnEmptyWordGame() {
        assertEquals(TodayHomeActivity.LEVEL_CHECK, todayHomeActivity(false, true))
        assertEquals(TodayHomeActivity.READ, todayHomeActivity(false, false))
        assertEquals(TodayHomeActivity.REVIEW, todayHomeActivity(true, false))
    }

    @Test
    fun reviewNeedsExactOwnedDueCardAndCurrentDictionaryIdentity() {
        val mode = DictionaryMode.TJ_EN
        val confirmed = card(1).copy(lang = mode.base.code)
        val duplicate = card(2).copy(lang = mode.base.code)
        val rows = todayReviewRows(listOf(confirmed, duplicate, duplicate,
            card(3).copy(lang = mode.base.code, isSuspended = 1),
            card(4).copy(lang = mode.base.code, nextReviewAt = 1001L),
            card(5), card(6).copy(lang = mode.base.code, lastReviewedAt = null)), mode, 1000L)
        assertEquals(listOf(confirmed), rows)
        val candidate = WordCardCandidate(confirmed.entryId, Language.TAJIK, confirmed.headword,
            confirmed.preview, null, 1, null, null, null)
        assertEquals(listOf(1L), todayExactReviewIds(rows, listOf(candidate), mode))
        assertTrue(todayExactReviewIds(rows, listOf(candidate.copy(preview = "different")), mode).isEmpty())
        assertTrue(todayExactReviewIds(rows, listOf(candidate, candidate), mode).isEmpty())
        assertTrue(todayExactReviewIds(rows, listOf(candidate.copy(language = Language.ENGLISH)), mode).isEmpty())
    }

    @Test
    fun launchFailureCanOnlyRetryOnExactCurrentMountedRequest() {
        val visit = Any()
        val token = Any()
        val newVisit = Any()
        val newToken = Any()
        fun completion(currentVisit: Any?, currentToken: Any?, owner: Boolean = true,
                       resumed: Boolean = true, launched: Boolean = false) =
            todayHomeCompletion(visit, currentVisit, token, currentToken, owner, resumed, launched)
        assertEquals(TodayHomeCompletion.RETRY, completion(visit, token))
        assertEquals(TodayHomeCompletion.CLEAR, completion(visit, token, launched = true))
        assertEquals(TodayHomeCompletion.CLEAR, completion(visit, token, owner = false))
        assertEquals(TodayHomeCompletion.CLEAR, completion(visit, token, resumed = false))
        assertEquals(TodayHomeCompletion.CLEAR, completion(newVisit, token))
        assertEquals(TodayHomeCompletion.CLEAR, completion(null, token))
        assertEquals(TodayHomeCompletion.IGNORE, completion(newVisit, newToken))
        assertEquals(TodayHomeCompletion.IGNORE, completion(visit, newToken))
        assertEquals(TodayHomeCompletion.IGNORE, completion(visit, null))
        assertEquals(TodayHomeCompletion.IGNORE, completion(visit, null, launched = true))
    }

    @Test
    fun comebackRequiresExactDistinctBoundedReviewCardsAndCurrentClock() {
        val a = card(1)
        val b = card(2)
        assertTrue(admitsTodayComebackCards(listOf(a, b), listOf(1L, 2L), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a, b), listOf(1L, 1L), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a, a), listOf(1L), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a), emptyList(), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a, b), listOf(1L, 3L), 100L))
        assertFalse(admitsTodayComebackCards(listOf(card(0)), listOf(0L), 100L))
        assertFalse(admitsTodayComebackCards((1L..8L).map(::card), (1L..8L).toList(), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a), listOf(1L), 99L))
        assertFalse(admitsTodayComebackCards(listOf(a.copy(lastReviewedAt = null)), listOf(1L), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a.copy(lastReviewedAt = 0L)), listOf(1L), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a.copy(isKnownSkipped = true)), listOf(1L), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a.copy(isSuspended = 1)), listOf(1L), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a.copy(lang = "invalid")), listOf(1L), 100L))
        assertFalse(admitsTodayComebackCards(listOf(a.copy(headword = " ")), listOf(1L), 100L))
    }

    @Test
    fun sameLogicalOwnerNeedsCurrentPhysicalReceiptAtRenderAndTap() {
        val original = Any()
        val replacement = Any()
        assertTrue(admitsTodayPhysicalMount(original, original, original, true, true))
        // A replacement can arrive before the UI observes it, or vice versa.
        assertFalse(admitsTodayPhysicalMount(original, original, replacement, true, true))
        assertFalse(admitsTodayPhysicalMount(replacement, original, replacement, true, true))
        assertFalse(admitsTodayPhysicalMount(replacement, replacement, original, true, true))
        assertFalse(admitsTodayPhysicalMount(original, original, original, false, true))
        assertFalse(admitsTodayPhysicalMount(original, original, original, true, false))
        assertFalse(admitsTodayPhysicalMount(null, original, original, true, true))
        assertFalse(admitsTodayPhysicalMount(original, null, original, true, true))
        // Returning to equal logical owner data still cannot re-mint the old receipt.
        val laterActivation = Any()
        assertFalse(admitsTodayPhysicalMount(laterActivation, original, laterActivation, true, true))
        assertTrue(admitsTodayPhysicalMount(laterActivation, laterActivation, laterActivation, true, true))
    }
}
