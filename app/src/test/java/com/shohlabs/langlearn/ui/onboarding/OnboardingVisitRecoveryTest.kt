package com.shohlabs.langlearn.ui.onboarding

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingVisitRecoveryTest {
    @Test fun onlyDeliberateForwardHorizontalSwipeAtLastPageCanFinish() {
        assertTrue(shouldFinishIntroBySwipe(3, 3, 80f, 20f, 64f, false))
        assertFalse(shouldFinishIntroBySwipe(2, 3, 80f, 20f, 64f, false))
        assertFalse(shouldFinishIntroBySwipe(3, 2, 80f, 20f, 64f, false))
        assertFalse(shouldFinishIntroBySwipe(3, 3, -80f, 20f, 64f, false))
        assertFalse(shouldFinishIntroBySwipe(3, 3, 63f, 0f, 64f, false))
        assertFalse(shouldFinishIntroBySwipe(3, 3, 80f, 100f, 64f, false))
        assertFalse(shouldFinishIntroBySwipe(3, 3, 80f, 20f, 64f, true))
        assertFalse(shouldFinishIntroBySwipe(3, 3, 80f, 20f, 0f, false))
    }

    @Test fun retiredPreSaveVisitAllowsOneExplicitReplacementOnly() {
        val visit = OnboardingVisit()
        assertTrue(visit.isActive())
        visit.retire()
        assertFalse(visit.isActive())
        assertFalse(visit.beginSubmission())
        assertTrue(visit.canRetryBeforeSubmission())
        assertTrue(visit.replaceBeforeSubmission())
        assertFalse(visit.canRetryBeforeSubmission())
        assertFalse(visit.replaceBeforeSubmission())
        assertFalse(visit.beginSubmission())
        val replacement = OnboardingVisit()
        assertTrue(replacement.isActive())
        assertTrue(replacement.beginSubmission())
    }

    @Test fun captureFailureCanRetireAnActivePreSaveVisitWithoutSubmitting() {
        val visit = OnboardingVisit()
        assertTrue(visit.replaceBeforeSubmission())
        assertFalse(visit.isActive())
        assertFalse(visit.beginSubmission())
        assertFalse(visit.replaceBeforeSubmission())
    }

    @Test fun attemptedCommitNeverPermitsRetryWhetherStillActiveOrRetired() {
        val visit = OnboardingVisit()
        assertTrue(visit.beginSubmission())
        assertTrue(visit.isActive()) // exact owner remains live during its one write
        assertFalse(visit.beginSubmission())
        assertFalse(visit.canRetryBeforeSubmission())
        assertFalse(visit.replaceBeforeSubmission())
        visit.retire()
        assertFalse(visit.isActive())
        assertFalse(visit.canRetryBeforeSubmission())
        assertFalse(visit.replaceBeforeSubmission())
        assertFalse(visit.beginSubmission())
    }
}
