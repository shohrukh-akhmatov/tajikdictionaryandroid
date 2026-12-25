package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.user.FlashcardEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnPresentationReadinessTest {
    private fun card(id: Long) =
        FlashcardEntity(id, "tg", "word-$id", "fixture", 0, 0, 2.5, id,
            stabilityDays = 3.0)

    @Test fun landingRequiresSettingsAndAnAdmittedSourceNotAnAmbientLogSubscription() {
        assertTrue(learnLandingDataReady(settingsReady = true, sourceReady = true))
        assertFalse(learnLandingDataReady(settingsReady = true, sourceReady = false))
        assertFalse(learnLandingDataReady(settingsReady = false, sourceReady = true))
        assertFalse(learnLandingDataReady(settingsReady = false, sourceReady = false))
    }

    @Test fun advancedWeakChipPreservesItsExistingPresentationPredicate() {
        val healthy = card(1L)
        val lapsed = card(2L).copy(lapses = 1)
        val earlyReview = card(3L).copy(lastReviewedAt = 1L, masteryStage = 1)
        val lowStability = card(4L).copy(stabilityDays = 1.9)
        val threshold = card(5L).copy(stabilityDays = 2.0)
        val known = card(6L).copy(lapses = 2, stabilityDays = 0.1, isKnownSkipped = true)
        val existingSuspendedHint = card(7L).copy(isSuspended = 1, lapses = 1)
        assertEquals(0, learnOptionsWeakWordCount(emptyList()))
        assertEquals(0, learnOptionsWeakWordCount(listOf(healthy, threshold, known)))
        assertEquals(4, learnOptionsWeakWordCount(listOf(
            healthy, lapsed, earlyReview, lowStability, threshold, known, existingSuspendedHint,
        )))
    }
}
