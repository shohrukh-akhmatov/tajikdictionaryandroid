package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.user.FlashcardEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class LearnProgressPracticeEvidenceTest {
    private fun card(id: Long, language: String = "en") = FlashcardEntity(
        entryId = id, lang = language, headword = "synthetic", preview = "fixture",
        repetitions = 0, intervalDays = 0, easeFactor = 2.5, nextReviewAt = 1000L,
    )

    @Test
    fun noRecordedRowsMeansNoPracticeEvidenceEvenWithPlacementOutsideTheseRows() {
        val evidence = computeProgressPracticeEvidence(emptyList(), nowMs = 100L)
        assertEquals(0, evidence.markedKnown)
        assertEquals(0, evidence.reviewed)
        assertEquals(0, evidence.higherReviewStage)
    }

    @Test
    fun englishAndUzbekRowsAreOnlyRecordedPracticeNotTajikCoverage() {
        val english = card(1).copy(lastReviewedAt = 50L, recognitionReps = 2, masteryStage = 4)
        val uzbek = card(2, "uz").copy(lastReviewedAt = 50L, contextReps = 2, isSuspended = 1, masteryStage = 4)
        val manual = card(3).copy(lastReviewedAt = 50L, isKnownSkipped = true, masteryStage = 4)
        val unverified = card(4).copy(lastReviewedAt = 50L, masteryStage = 4, repetitions = 3)
        val duplicate = card(5).copy(lastReviewedAt = 50L, recognitionReps = 2, masteryStage = 4)
        val evidence = computeProgressPracticeEvidence(listOf(english, uzbek, manual, unverified, duplicate, duplicate), nowMs = 100L)
        assertEquals(1, evidence.markedKnown)
        assertEquals(2, evidence.reviewed)
        assertEquals(1, evidence.higherReviewStage)
    }
}
