package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnaidedRecallEvidenceTest {

    @Test
    fun blankInputReturnsNullAcrossEveryMode() {
        for (mode in RecallAttemptMode.entries) {
            assertNull(
                "Blank input for $mode must not produce qualifying evidence",
                RecallEvidenceClassifier.classify(mode = mode, usedHint = false, isRetry = false, blankInput = true),
            )
            assertNull(
                "Blank input with hint/retry for $mode must not produce qualifying evidence",
                RecallEvidenceClassifier.classify(mode = mode, usedHint = true, isRetry = true, blankInput = true),
            )
        }
    }

    @Test
    fun typedFirstAttemptWithoutHintOrRetryCountsAsUnaidedProduction() {
        val result = RecallEvidenceClassifier.classify(
            mode = RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED,
            usedHint = false,
            isRetry = false,
            blankInput = false,
        )
        assertNotNull(result)
        assertEquals(RecallEvidenceKind.UNAIDED_PRODUCTION, result!!.kind)
        assertTrue(result.countsTowardUnaidedProduction)
        assertFalse(result.countsTowardRecognition)
    }

    @Test
    fun typedModesWithHintsWordBuilderOrRetriesDowngradeToAssistedProduction() {
        val assistedCases = listOf(
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED, usedHint = true, isRetry = false, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED, usedHint = false, isRetry = true, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED, usedHint = true, isRetry = true, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_WITH_HINT, usedHint = false, isRetry = false, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_WITH_HINT, usedHint = true, isRetry = false, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.WORD_BUILDER, usedHint = false, isRetry = false, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.WORD_BUILDER, usedHint = true, isRetry = true, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_RETRY, usedHint = false, isRetry = false, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_RETRY, usedHint = false, isRetry = true, blankInput = false),
        )
        for (item in assistedCases) {
            assertNotNull(item)
            assertEquals(RecallEvidenceKind.ASSISTED_PRODUCTION, item!!.kind)
            assertFalse("Assisted mode ${item.mode} must not count toward unaided production", item.countsTowardUnaidedProduction)
            assertFalse("Assisted mode ${item.mode} must not count toward recognition", item.countsTowardRecognition)
        }
    }

    @Test
    fun multipleChoiceAndFlashcardModesClassifyAsRecognitionOnly() {
        for (mode in listOf(RecallAttemptMode.MULTIPLE_CHOICE, RecallAttemptMode.FLASHCARD_RECOGNITION)) {
            for (usedHint in listOf(false, true)) {
                for (isRetry in listOf(false, true)) {
                    val item = RecallEvidenceClassifier.classify(
                        mode = mode,
                        usedHint = usedHint,
                        isRetry = isRetry,
                        blankInput = false,
                    )
                    assertNotNull(item)
                    assertEquals(RecallEvidenceKind.RECOGNITION_ONLY, item!!.kind)
                    assertFalse(item.countsTowardUnaidedProduction)
                    assertTrue(item.countsTowardRecognition)
                }
            }
        }
    }

    @Test
    fun multipleChoiceHintedWordBuilderAndRetryAloneCannotSatisfyUnaidedMastery() {
        assertFalse(canSatisfyUnaidedMastery(emptyList()))
        assertFalse(
            canSatisfyUnaidedMastery(
                listOf(
                    RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED, blankInput = true),
                ),
            ),
        )

        val recognitionOnly = listOf(
            RecallEvidenceClassifier.classify(RecallAttemptMode.MULTIPLE_CHOICE, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.FLASHCARD_RECOGNITION, blankInput = false),
        )
        assertFalse(canSatisfyUnaidedMastery(recognitionOnly))
        assertFalse(RecallEvidenceClassifier.canSatisfyUnaidedMastery(recognitionOnly))

        val assistedAndRecognition = listOf(
            RecallEvidenceClassifier.classify(RecallAttemptMode.MULTIPLE_CHOICE, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.FLASHCARD_RECOGNITION, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_WITH_HINT, usedHint = true, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.WORD_BUILDER, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_RETRY, isRetry = true, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED, usedHint = true, blankInput = false),
            RecallEvidenceClassifier.classify(RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED, isRetry = true, blankInput = false),
        )
        assertFalse(canSatisfyUnaidedMastery(assistedAndRecognition))

        val withUnaided = assistedAndRecognition + RecallEvidenceClassifier.classify(
            mode = RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED,
            usedHint = false,
            isRetry = false,
            blankInput = false,
        )
        assertTrue(canSatisfyUnaidedMastery(withUnaided))
        assertTrue(RecallEvidenceClassifier.canSatisfyUnaidedMastery(withUnaided))
    }
}
