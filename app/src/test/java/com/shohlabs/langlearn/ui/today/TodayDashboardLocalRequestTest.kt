package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.data.user.FlashcardEntity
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
    fun primaryStartsNewSmartMixWithAllowedTargetAndStarterEvidence() {
        assertEquals(1, todayRoundTarget(1))
        assertEquals(5, todayRoundTarget(5))
        assertEquals(10, todayRoundTarget(10))
        assertEquals(5, todayRoundTarget(3))
        assertEquals(5, todayRoundTarget(Int.MAX_VALUE))
        assertEquals(5, todayRoundTarget(Int.MIN_VALUE))
        assertTrue(todayPrimaryStarter(hasCards = false, completedRounds = listOf(5)))
        assertTrue(todayPrimaryStarter(hasCards = true, completedRounds = emptyList()))
        assertTrue(todayPrimaryStarter(hasCards = true, completedRounds = listOf(0, -1)))
        assertFalse(todayPrimaryStarter(hasCards = true, completedRounds = listOf(0, 1)))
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
