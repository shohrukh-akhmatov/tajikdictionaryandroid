package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.domain.model.FsrsRating
import com.shohlabs.langlearn.domain.model.FsrsScheduler
import com.shohlabs.langlearn.domain.model.FsrsState
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.ReviewRating
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WitnessedSavedPracticeGradeTest {
    private val sha = "a".repeat(64)
    private val now = 1_700_000_000_000L
    private val source = FavoriteEntity(41, "en", "water", "об", 100,
        savedSourceReceipt = "dictionary-entry:v1:$sha:41")
    private val card = WordCardCandidate(161, Language.TAJIK, "об", "water", null, 20, null, null, null)
    private val proof = SavedPracticeAdmission.targetReceipt(sha, card.entryId)
    private val fresh = WitnessedSavedPracticeCandidate(source.entryId, card, proof, source, null)

    @Test
    fun plansOnlyCanonicalScheduleAndRejectsReplayOfTheSameExpectedState() {
        val result = checkNotNull(prepareWitnessedSavedPracticeGrade(
            fresh, fresh, source, null, ReviewRating.GOOD, now,
        ))
        val expected = FsrsScheduler.review(
            current = FsrsState(), rating = FsrsRating.GOOD, elapsedDays = 0.0,
            nowMs = now, skill = LearningSkill.RECOGNITION,
        )
        assertEquals(161L, result.entryId)
        assertEquals(proof, result.canonicalReviewReceipt)
        assertEquals(expected.nextReviewAtMs, result.nextReviewAt)
        assertEquals(expected.state.recognitionReps, result.recognitionReps)
        assertEquals(now, result.lastReviewedAt)
        assertNull(prepareWitnessedSavedPracticeGrade(fresh, fresh, source, result, ReviewRating.GOOD, now + 1))
        val prior = result.copy(preview = "stored display from another partner mode")
        val resumed = fresh.copy(expectedProgress = prior)
        val next = checkNotNull(prepareWitnessedSavedPracticeGrade(
            resumed, resumed, source, prior, ReviewRating.GOOD, now + FsrsScheduler.DAY_MS,
        ))
        assertEquals(prior.preview, next.preview)
        assertEquals(prior.canonicalReviewReceipt, next.canonicalReviewReceipt)
        assertNull(prepareWitnessedSavedPracticeGrade(
            resumed, resumed, source, prior.copy(repetitions = prior.repetitions + 1),
            ReviewRating.GOOD, now + FsrsScheduler.DAY_MS,
        ))
    }

    @Test
    fun rejectsChangedSourceTargetOrExistingUnprovedRow() {
        val legacy = FlashcardEntity(161, "tg", "об", "old saved meaning", 4, 7, 2.5, 123)
        assertNull(prepareWitnessedSavedPracticeGrade(fresh, fresh, source, legacy, ReviewRating.GOOD, now))
        val collision = fresh.copy(expectedProgress = legacy)
        assertNull(prepareWitnessedSavedPracticeGrade(collision, collision, source, legacy, ReviewRating.GOOD, now))
        assertNull(prepareWitnessedSavedPracticeGrade(
            fresh, fresh, source.copy(savedSourceReceipt = null), null, ReviewRating.GOOD, now,
        ))
        assertNull(prepareWitnessedSavedPracticeGrade(
            fresh, fresh.copy(canonicalTargetReceipt = SavedPracticeAdmission.targetReceipt(sha, source.entryId)),
            source, null, ReviewRating.GOOD, now,
        ))
        assertEquals("old saved meaning", legacy.preview)
        assertNull(legacy.canonicalReviewReceipt)
        assertNotNull(prepareWitnessedSavedPracticeGrade(fresh, fresh, source, null, ReviewRating.AGAIN, now))
    }
}
