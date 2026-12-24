package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.admitsClassicStudyRows
import com.shohlabs.langlearn.data.user.classicStudyLearnedDelta
import com.shohlabs.langlearn.data.user.isValidClassicStudySchedule
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.ReviewRating
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.VocabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicStudyOwnershipTest {
    private val mode = DictionaryMode.TJ_EN
    private val favorite = FavoriteEntity(7L, "tg", "fixture", "meaning", 100L)
    private val stored = FlashcardEntity(
        7L, "tg", "fixture", "meaning", 3, 9, 2.5, 1000L, masteryStage = 2,
    )
    private val card = StudyCard(7L, Language.TAJIK, "fixture", "meaning")

    @Test
    fun savedDeckDoesNotRemapByNumericIdOrChangeStoredMeaning() {
        assertEquals(listOf(card), classicSavedCards(listOf(favorite), listOf(card), mode))
        assertTrue(classicSavedCards(listOf(favorite), listOf(card.copy(entryId = 8L)), mode).isEmpty())
        assertTrue(classicSavedCards(listOf(favorite), listOf(card.copy(headword = "other")), mode).isEmpty())
        assertTrue(classicSavedCards(listOf(favorite), listOf(card.copy(preview = "other sense")), mode).isEmpty())
        assertTrue(classicSavedCards(listOf(favorite), listOf(card.copy(language = Language.ENGLISH)), mode).isEmpty())
        assertTrue(classicSavedCards(listOf(favorite, favorite), listOf(card), mode).isEmpty())
        assertTrue(classicSavedCards(listOf(favorite), listOf(card, card), mode).isEmpty())
        assertTrue(classicSavedCards(emptyList(), listOf(card), mode).isEmpty())
    }

    @Test
    fun exactRenderedRowAdmissionPreservesMasteryAndRejectsStaleScheduleOrManualState() {
        fun admits(expectedFavorite: FavoriteEntity?, expected: FlashcardEntity?, actualFavorite: FavoriteEntity?, actual: FlashcardEntity?) =
            admitsClassicStudyRows(expectedFavorite, expected, actualFavorite, actual, 7L, Language.TAJIK,
                "fixture", "meaning", mode)
        assertTrue(admits(null, null, null, null))
        assertTrue(admits(favorite, stored, favorite, stored))
        assertEquals(3, stored.repetitions)
        assertEquals(1000L, stored.nextReviewAt)
        assertFalse(admits(favorite, stored, favorite, stored.copy(nextReviewAt = 2000L)))
        assertFalse(admits(favorite, stored, favorite, stored.copy(repetitions = 4)))
        assertFalse(admits(favorite, stored, null, stored))
        assertFalse(admits(null, null, favorite, stored))
        assertFalse(admits(favorite, null, favorite, stored))
        val other = stored.copy(preview = "changed")
        assertFalse(admits(favorite, other, favorite, other))
        val known = stored.copy(isKnownSkipped = true)
        assertFalse(admits(favorite, known, favorite, known))
        val suspended = stored.copy(isSuspended = 1)
        assertFalse(admits(favorite, suspended, favorite, suspended))
        val knownState = stored.copy(vocabState = VocabState.KNOWN.code)
        assertFalse(admits(favorite, knownState, favorite, knownState))
        val suspendedState = stored.copy(vocabState = VocabState.SUSPENDED.code)
        assertFalse(admits(favorite, suspendedState, favorite, suspendedState))
    }

    @Test
    fun onlyFirstCorrectReviewContributesNewlyLearnedCredit() {
        val now = 20_000L
        fun grade(rating: ReviewRating, existing: com.shohlabs.langlearn.domain.model.WordProgressSnapshot? = null) =
            WordGameEngine.evaluateClassicFlashcard(existing, 7L, rating, 1, now + 86_400_000L, now)
        val (firstGood, goodCorrect) = grade(ReviewRating.GOOD)
        assertEquals(1, classicStudyLearnedDelta(firstGood.newlyLearned, goodCorrect, null))
        val (firstEasy, easyCorrect) = grade(ReviewRating.EASY)
        assertEquals(1, classicStudyLearnedDelta(firstEasy.newlyLearned, easyCorrect, null))
        val (firstAgain, againCorrect) = grade(ReviewRating.AGAIN)
        assertEquals(0, classicStudyLearnedDelta(firstAgain.newlyLearned, againCorrect, null))
        assertFalse(againCorrect)
        for (rating in listOf(ReviewRating.GOOD, ReviewRating.EASY)) {
            val (repeat, correct) = grade(rating, firstGood.updated)
            assertTrue(correct)
            assertEquals(0, classicStudyLearnedDelta(repeat.newlyLearned, correct, null))
        }
        // The existing conservative first-review policy is not a new durable
        // first-success measurement: prior unsuccessful review has a timestamp.
        val (afterAgain, recoveredCorrect) = grade(ReviewRating.GOOD, firstAgain.updated)
        assertEquals(0, classicStudyLearnedDelta(afterAgain.newlyLearned, recoveredCorrect, null))
    }

    @Test
    fun legacyEvidenceWithoutTimestampIsNeverCreditedAsNew() {
        val now = 20_000L
        // Stock legacy fixture explicitly has prior repetitions and mastery,
        // but no review timestamp; the engine alone calls it newly learned.
        val (legacyGrade, correct) = WordGameEngine.evaluateClassicFlashcard(
            stored.toSnapshot(), 7L, ReviewRating.GOOD, 1, now + 86_400_000L, now,
        )
        assertTrue(legacyGrade.newlyLearned)
        assertTrue(correct)
        assertEquals(0, classicStudyLearnedDelta(legacyGrade.newlyLearned, correct, stored))

        val queued = stored.copy(repetitions = 0, masteryStage = 0, intervalDays = 0, stabilityDays = 0.25)
        assertEquals(1, classicStudyLearnedDelta(true, true, queued))
        for (previous in listOf(queued.copy(repetitions = 1), queued.copy(masteryStage = 1),
            queued.copy(intervalDays = 1), queued.copy(stabilityDays = 4.0),
            queued.copy(easeFactor = 2.1), queued.copy(difficulty = 6.0),
            queued.copy(easeFactor = Double.NaN), queued.copy(difficulty = Double.NaN),
            queued.copy(recognitionReps = 1), queued.copy(productionReps = 1),
            queued.copy(contextReps = 1), queued.copy(listeningReps = 1),
            queued.copy(vocabState = VocabState.REVIEW.code), queued.copy(lapses = 1),
            queued.copy(lastReviewedAt = 100L))) {
            assertEquals(0, classicStudyLearnedDelta(true, true, previous))
        }
    }

    @Test
    fun schedulerRejectsCorruptOrOverflowCapableExactRows() {
        val now = 20_000L
        assertTrue(isValidClassicStudySchedule(stored, now))
        assertTrue(isValidClassicStudySchedule(stored.copy(lastReviewedAt = 100L), now))
        val invalid = listOf(
            stored.copy(repetitions = Int.MAX_VALUE),
            stored.copy(lapses = Int.MAX_VALUE),
            stored.copy(recognitionReps = Int.MAX_VALUE),
            stored.copy(collocationReps = Int.MAX_VALUE),
            stored.copy(productionReps = -1),
            stored.copy(masteryStage = 5),
            stored.copy(intervalDays = -1),
            stored.copy(intervalDays = Int.MAX_VALUE),
            stored.copy(lastReviewedAt = now + 1),
            stored.copy(lastReviewedAt = -1L),
            stored.copy(nextReviewAt = 0L),
            stored.copy(stabilityDays = Double.NaN),
            stored.copy(stabilityDays = Double.POSITIVE_INFINITY),
            stored.copy(stabilityDays = -1.0),
            stored.copy(stabilityDays = Int.MAX_VALUE.toDouble()),
            stored.copy(difficulty = 0.0),
            stored.copy(difficulty = Double.POSITIVE_INFINITY),
            stored.copy(easeFactor = Double.NaN),
            stored.copy(vocabState = "UNKNOWN"),
        )
        invalid.forEach { assertFalse(isValidClassicStudySchedule(it, now)) }
    }

    @Test
    fun obsoleteDeckGenerationCannotPublishOrRestartAfterRouteDeparture() {
        val visit = ClassicStudyVisit()
        val first = requireNotNull(visit.current())
        val second = requireNotNull(visit.next(first))
        assertFalse(visit.allows(first))
        assertTrue(visit.allows(second))
        assertNull(visit.next(first))
        val third = requireNotNull(visit.next(second))
        assertFalse(visit.allows(first))
        assertFalse(visit.allows(second))
        assertTrue(visit.allows(third))
        visit.revoke()
        assertFalse(visit.allows(third))
        assertNull(visit.current())
        assertNull(visit.next(third))
    }
}
