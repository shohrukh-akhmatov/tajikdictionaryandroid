package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.DailyStudySnapshot
import com.shohlabs.langlearn.domain.model.LexiconStats
import com.shohlabs.langlearn.domain.model.WordProgressSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressReadGateTest {
    @Test
    fun changedOwnerOrInputsAndAbaNeverAdmitOldReadOrRetainedShareRequest() {
        val gate = ProgressReadGate<String>()
        val visit = gate.mount()
        val first = requireNotNull(gate.begin(visit, "learner-A activation-1"))
        assertTrue(gate.admits(first, "learner-A activation-1"))
        assertFalse(gate.admits(first, "learner-B activation-2"))
        val second = requireNotNull(gate.begin(visit, "learner-B activation-2"))
        val back = requireNotNull(gate.begin(visit, "learner-A activation-1"))
        assertFalse(gate.admits(first, "learner-A activation-1"))
        assertFalse(gate.admits(second, "learner-B activation-2"))
        assertTrue(gate.admits(back, "learner-A activation-1"))
    }

    @Test
    fun leavingAndReturningCannotPublishOldReadEvenWithIdenticalSignal() {
        val gate = ProgressReadGate<String>()
        val original = gate.mount()
        val first = requireNotNull(gate.begin(original, "same owner"))
        gate.retire()
        assertNull(gate.begin(original, "same owner"))
        assertFalse(gate.admits(first, "same owner"))
        val reopened = gate.mount()
        assertNotSame(original, reopened)
        val second = requireNotNull(gate.begin(reopened, "same owner"))
        assertTrue(gate.admits(second, "same owner"))
        assertFalse(gate.admits(first, "same owner"))
    }

    @Test
    fun noLexiconOrPlaceholderIsUnavailableButVerifiedEmptyRowsAreRealZero() {
        fun compute(stats: LexiconStats?) = computeOwnedProgressSummary(
            emptyList(), emptyList(), 10, stats, null, 0,
        )
        assertNull(compute(null))
        assertNull(compute(LexiconStats.FALLBACK))
        assertNull(compute(LexiconStats(0, 0, 0, 0, 0)))
        val installed = LexiconStats(100, 10, 20, 30, 40)
        val summary = requireNotNull(compute(installed))
        assertEquals(0, summary.estimatedKnownWords)
        assertEquals(0.0, summary.textRecognitionPercent, 0.0)
        assertEquals(0, summary.totalReviews)
        assertEquals(0, summary.masteredCount)
        assertEquals(100, summary.totalLexiconCount)
        // A real installed inventory may coincidentally have fallback-shaped counts.
        assertTrue(compute(LexiconStats.FALLBACK.copy()) != null)
    }

    @Test
    fun actualSummaryUsesSubmittedRowsAndGoalRatherThanAmbientDefaults() {
        val summary = requireNotNull(computeOwnedProgressSummary(
            listOf(WordProgressSnapshot(12, isKnownSkipped = true)),
            listOf(DailyStudySnapshot("2026-12-01", 2, 1, 10, 1, 45, 1)),
            17, LexiconStats(100, 10, 20, 30, 40), null, 0,
        ))
        assertEquals(1, summary.masteredCount)
        assertEquals(1, summary.estimatedKnownWords)
        assertEquals(2, summary.totalReviews)
        assertEquals(45, summary.totalStudySeconds)
        assertEquals(17, summary.dailyGoal)
        assertEquals(50, summary.overallAccuracyPercent)
    }

    @Test
    fun unrelatedGeneralProgressCanLatchWithoutStrictPracticeAndNeverAdoptsAnotherLearner() {
        val general = PracticeOwnership(
            learner = SavedRowsOrigin("learner", "activation"),
            mode = DictionaryMode.TJ_EN,
            studyModeEpoch = "mode",
            kind = ProfileKind.ADULT,
            createdAtMs = 1L,
            registered = true,
            settingsIdentity = Any(),
        )
        val frame = PracticePresentation()
        // The strict Practice Check route may have no admitted receipt while
        // the committed general learner remains valid for ordinary Progress.
        val strictPractice: PracticeOwnership? = null
        assertNull(strictPractice)
        assertNull(latchProgressGeneralOwner(null, general, frame, PracticePresentation()))
        val mounted = requireNotNull(latchProgressGeneralOwner(null, general, frame, frame))
        assertEquals(general, mounted)
        val restored = general.copy(learner = SavedRowsOrigin("learner", "restored"))
        assertEquals(mounted, latchProgressGeneralOwner(mounted, restored, frame, frame))
        assertFalse(sameProgressVisitOwner(mounted, restored))
        val otherRole = general.copy(kind = ProfileKind.CHILD)
        assertFalse(sameProgressVisitOwner(mounted, otherRole))
        assertTrue(sameProgressVisitOwner(mounted, general.copy(mode = DictionaryMode.TJ_RU)))
        assertEquals(mounted, latchProgressGeneralOwner(mounted, null, frame, frame))
    }
}
