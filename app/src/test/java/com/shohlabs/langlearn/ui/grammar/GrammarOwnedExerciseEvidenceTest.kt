package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.data.user.UserDataRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarOwnedExerciseEvidenceTest {
    @Test fun lateOldLoadCannotBeRenderedForRetakeOrDifferentRoute() {
        val original = Any()
        val retake = Any()
        val old = GrammarExerciseLoadResult(original, listOf("old-question"))
        assertTrue(old.matches(original))
        assertFalse(old.matches(retake))
        val failedCurrent = GrammarExerciseLoadResult<List<String>>(retake, null)
        assertTrue(failedCurrent.matches(retake))
        assertNull(failedCurrent.value)
        assertFalse(failedCurrent.matches(original))
    }

    @Test fun retiringOldGenerationDoesNotRetireNewOneAndOldCallbacksFail() {
        val gate = GrammarExerciseGenerationGate()
        val first = Any()
        val second = Any()
        gate.mount(first)
        assertTrue(gate.isCurrent(first))
        assertTrue(gate.retire(first))
        assertFalse(gate.isCurrent(first))
        gate.mount(second)
        assertFalse(gate.retire(first))
        assertFalse(gate.isCurrent(first))
        assertTrue(gate.isCurrent(second))
    }

    @Test fun missingModalityIsNotMidpointOrAssessedZero() {
        assertNull(grammarModalityRatio(emptyList(), mapOf(1 to true)))
        assertNull(grammarModalityRatio(listOf(1, 2), mapOf(1 to true)))
        assertEquals(0.0, grammarModalityRatio(listOf(1), mapOf(1 to false))!!, 0.0)
        assertEquals(1.0, grammarModalityRatio(listOf(1), mapOf(1 to true))!!, 0.0)
        assertEquals(0.5, grammarModalityRatio(listOf(1, 2), mapOf(1 to true, 2 to false))!!, 0.0)
    }

    private fun evidence() = UserDataRepository.GrammarExerciseEvidence(
        scope = "practice", targetId = "a1-u1-t1", unitId = "a1-u1", levelId = "a1",
        practiceStage = 0, correct = 2, total = 2, passMark = 0.75,
        receptive = 1.0, productive = null, freeWrite = false,
        missedTargets = emptyList(), mistakes = emptyList(),
    )

    @Test fun fixedExerciseAcceptsOnlyRealBoundedEvidence() {
        assertTrue(evidence().isValid())
        assertTrue(evidence().copy(receptive = null, productive = 0.0, correct = 0).isValid())
        assertFalse(evidence().copy(receptive = Double.NaN).isValid())
        assertFalse(evidence().copy(productive = 1.01).isValid())
        assertFalse(evidence().copy(practiceStage = 4).isValid())
        assertFalse(evidence().copy(correct = 3).isValid())
    }

    @Test fun writingCanBeSelfCheckedButDoesNotManufactureAutoGradeOrSchedule() {
        val writing = evidence().copy(
            correct = 0, total = 0, receptive = null, productive = null, freeWrite = true,
        )
        assertTrue(writing.isValid())
        assertFalse(writing.copy(receptive = 0.5).isValid())
        assertFalse(writing.copy(scope = "topic").isValid())
        assertFalse(writing.copy(scope = "fsrs_review").isValid())
    }
}
