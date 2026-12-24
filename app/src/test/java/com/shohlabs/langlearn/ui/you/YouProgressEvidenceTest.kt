package com.shohlabs.langlearn.ui.you

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.VocabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouProgressEvidenceTest {
    private val learner = LearnerProfile.defaultProfile().copy(
        id = "local", kind = ProfileKind.ADULT, createdAtMs = 100L,
    )
    private val owner = PracticeOwnership(
        learner = SavedRowsOrigin(learner.id, "activation"),
        mode = DictionaryMode.TJ_EN,
        studyModeEpoch = "direction",
        kind = learner.kind,
        createdAtMs = learner.createdAtMs,
        registered = false,
        settingsIdentity = Any(),
    )
    private val frame = PracticePresentation(savedEpoch = "activation")

    private fun card(id: Long) = FlashcardEntity(
        entryId = id, lang = "en", headword = "synthetic", preview = "fixture",
        repetitions = 0, intervalDays = 0, easeFactor = 2.5, nextReviewAt = 1000L,
    )

    @Test
    fun markedKnownAndReviewStageCannotInventDimensionalEvidence() {
        val marked = card(1).copy(isKnownSkipped = true, vocabState = VocabState.KNOWN.code, masteryStage = 4,
            lastReviewedAt = 100L, repetitions = 1, stabilityDays = 180.0)
        val genericReview = card(2).copy(lastReviewedAt = 100L, repetitions = 5, masteryStage = 2)
        val genuineRecognition = card(3).copy(lastReviewedAt = 100L, recognitionReps = 2)
        val reviewedProduction = card(4).copy(lastReviewedAt = 200L, masteryStage = 4, productionReps = 2,
            vocabState = VocabState.KNOWN.code, isKnownSkipped = false)
        val countsWithoutReview = card(5).copy(recognitionReps = 7, productionReps = 7, masteryStage = 4)
        val manualAfterReview = card(6).copy(lastReviewedAt = 300L, isKnownSkipped = true,
            vocabState = VocabState.KNOWN.code, masteryStage = 4, listeningReps = 2)
        val lowerStageProduction = card(7).copy(lastReviewedAt = 400L, masteryStage = 2, productionReps = 1,
            formReps = 1, collocationReps = 2, contextReps = 3)
        val evidence = computeYouPracticeEvidence(listOf(marked, genericReview, genuineRecognition,
            reviewedProduction, countsWithoutReview, manualAfterReview, lowerStageProduction))
        assertEquals(2, evidence.markedKnown)
        assertEquals(4, evidence.reviewed)
        assertEquals(1, evidence.higherReviewStage)
        assertEquals(1, evidence.recognition)
        assertEquals(1, evidence.context)
        assertEquals(2, evidence.production)
        assertEquals(1, evidence.listening)
        assertEquals(1, evidence.form)
        assertEquals(1, evidence.collocation)
        assertEquals(1, evidence.milestoneWords)
    }

    @Test
    fun duplicateInvalidAndNonpositiveCountersAreNotInventedEvidence() {
        val duplicated = card(42).copy(lastReviewedAt = 200L, productionReps = 1, masteryStage = 4)
        val invalid = card(0).copy(lastReviewedAt = 200L, productionReps = 1, masteryStage = 4)
        val recorded = card(43).copy(lastReviewedAt = 200L, recognitionReps = -1, contextReps = -1)
        val counts = computeYouPracticeEvidence(listOf(duplicated, duplicated, invalid, recorded))
        assertEquals(0, counts.reviewed)
        assertEquals(0, counts.recognition)
        assertEquals(0, counts.context)
        assertEquals(0, counts.production)
        assertEquals(0, counts.milestoneWords)
        assertEquals(0, counts.higherReviewStage)
    }

    @Test
    fun invalidWordIdentityIsExcludedAndSuspendedPracticeRemainsHistoricalOnly() {
        val reviewed = card(50).copy(lastReviewedAt = 200L, productionReps = 1, masteryStage = 4)
        val suspended = reviewed.copy(entryId = 51, isSuspended = 1)
        val unknownSuspension = reviewed.copy(entryId = 52, isSuspended = 2)
        val wrongLanguage = reviewed.copy(entryId = 53, lang = "xx")
        val blankHeadword = reviewed.copy(entryId = 54, headword = "  ")
        val duplicate = reviewed.copy(entryId = 55)
        val invalidDuplicate = duplicate.copy(lang = "xx")
        val evidence = computeYouPracticeEvidence(listOf(reviewed, suspended, unknownSuspension,
            wrongLanguage, blankHeadword, duplicate, invalidDuplicate))
        assertEquals(3, evidence.reviewed)
        assertEquals(3, evidence.production)
        assertEquals(1, evidence.higherReviewStage)
        assertEquals(1, evidence.milestoneWords)
        assertEquals(0, evidence.markedKnown)
    }

    @Test
    fun positiveReviewTimestampMustNotBeFromTheFuture() {
        val card = card(60).copy(productionReps = 1, masteryStage = 4, lastReviewedAt = 100L)
        val future = card.copy(entryId = 61, lastReviewedAt = 101L)
        val zero = card.copy(entryId = 62, lastReviewedAt = 0L)
        val negative = card.copy(entryId = 63, lastReviewedAt = -1L)
        val missing = card.copy(entryId = 64, lastReviewedAt = null)
        val evidence = computeYouPracticeEvidence(listOf(card, future, zero, negative, missing), nowMs = 100L)
        assertEquals(1, evidence.reviewed)
        assertEquals(1, evidence.production)
        assertEquals(1, evidence.higherReviewStage)
        assertEquals(1, evidence.milestoneWords)
        assertEquals(0, computeYouPracticeEvidence(listOf(card), nowMs = 99L).reviewed)
    }

    @Test
    fun profileActivationAndFrameMustMatchBeforeProgressCanBePresented() {
        assertTrue(admitsYouProgress(owner, owner, learner, frame, frame))
        assertFalse(admitsYouProgress(null, owner, learner, frame, frame))
        assertFalse(admitsYouProgress(owner, null, learner, frame, frame))
        assertFalse(admitsYouProgress(owner, owner, learner.copy(id = "other"), frame, frame))
        assertFalse(admitsYouProgress(owner, owner, learner.copy(createdAtMs = 101L), frame, frame))
        assertFalse(admitsYouProgress(owner, owner, learner.copy(kind = ProfileKind.CHILD), frame, frame))
        val replacedFrame = PracticePresentation(savedEpoch = "activation")
        assertFalse(admitsYouProgress(owner, owner, learner, frame, replacedFrame))
        val restored = owner.copy(learner = SavedRowsOrigin(learner.id, "restored"))
        val restoredFrame = PracticePresentation(savedEpoch = "restored")
        assertFalse(admitsYouProgress(owner, restored, learner, restoredFrame, restoredFrame))
        assertTrue(admitsYouProgress(restored, restored, learner, restoredFrame, restoredFrame))
        val child = learner.copy(kind = ProfileKind.CHILD)
        val childOwner = owner.copy(kind = child.kind)
        assertTrue(admitsYouProgress(childOwner, childOwner, child, frame, frame))
        val blocked = PracticePresentation(blocked = true)
        assertFalse(admitsYouProgress(owner, owner, learner, blocked, blocked))
    }
}
