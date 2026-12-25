package com.shohlabs.langlearn.ui.study

import org.junit.Assert.*
import org.junit.Test

class WordGameMistakeAttemptTest {
    @Test fun laterActualAttemptRetiresExplanationEvenWhenBytesReturnToOriginal() {
        val exercise = Any()
        val revisionA = Any()
        val renderedA = WordGameMistakeAttempt(revisionA, exercise, "wrong A")
        assertTrue(renderedA.matches(revisionA, exercise, "wrong A"))
        val revisionB = Any()
        val renderedB = WordGameMistakeAttempt(revisionB, exercise, "wrong B")
        assertFalse(renderedA.matches(revisionB, exercise, "wrong B"))
        val revisionAgainA = Any()
        assertFalse(renderedA.matches(revisionAgainA, exercise, "wrong A"))
        assertFalse(renderedB.matches(revisionAgainA, exercise, "wrong A"))
        assertTrue(WordGameMistakeAttempt(revisionAgainA, exercise, "wrong A")
            .matches(revisionAgainA, exercise, "wrong A"))
    }

    @Test fun exactRenderedExerciseAndAnswerAreAlsoRequired() {
        val revision = Any()
        val exercise = Any()
        val attempt = WordGameMistakeAttempt(revision, exercise, "wrong")
        assertFalse(attempt.matches(revision, Any(), "wrong"))
        assertFalse(attempt.matches(revision, exercise, "different"))
        assertFalse(attempt.matches(revision, null, "wrong"))
        assertFalse(WordGameMistakeAttempt(revision, null, "").matches(revision, null, ""))
        // A direct reveal without an attempted answer keeps its existing generic explanation.
        assertTrue(WordGameMistakeAttempt(revision, exercise, "").matches(revision, exercise, ""))
    }
}
