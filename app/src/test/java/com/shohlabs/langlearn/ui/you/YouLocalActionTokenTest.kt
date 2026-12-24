package com.shohlabs.langlearn.ui.you

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouLocalActionTokenTest {
    private val owner = PracticeOwnership(
        learner = SavedRowsOrigin("learner", "current-activation"),
        mode = DictionaryMode.TJ_EN,
        studyModeEpoch = "direction",
        kind = ProfileKind.CHILD,
        createdAtMs = 100L,
        registered = true,
        settingsIdentity = Any(),
    )
    private val frame = PracticePresentation(savedEpoch = "current-activation")
    private val visit = Any()

    @Test
    fun actionRequiresExactCurrentOwnerFrameAndVisit() {
        val action = YouLocalActionToken(owner, frame, visit, YouLocalAction.SETTINGS)
        assertTrue(action.permits(owner, frame, visit))
        assertFalse(action.permits(null, frame, visit))
        assertFalse(action.permits(owner, frame, null))
        assertFalse(action.permits(owner, frame, Any()))
        assertFalse(action.permits(owner, PracticePresentation(savedEpoch = "current-activation"), visit))
        assertFalse(action.permits(owner.copy(learner = SavedRowsOrigin("learner", "replacement")), frame, visit))
        assertFalse(action.permits(owner.copy(kind = ProfileKind.ADULT), frame, visit))
        assertFalse(action.permits(owner.copy(studyModeEpoch = "new-direction"), frame, visit))
        assertFalse(action.permits(owner.copy(createdAtMs = 101L), frame, visit))
        assertFalse(action.permits(owner.copy(settingsIdentity = Any()), frame, visit))
        val blocked = PracticePresentation(blocked = true)
        assertFalse(YouLocalActionToken(owner, blocked, visit, YouLocalAction.PROFILES).permits(owner, blocked, visit))
    }

    @Test
    fun parentApprovalBelongsOnlyToPresentedChildActionEvenOnSameOwner() {
        val first = YouLocalActionToken(owner, frame, visit, YouLocalAction.PROFILES)
        val otherAction = YouLocalActionToken(owner, frame, visit, YouLocalAction.SETTINGS)
        val sameActionReplacement = YouLocalActionToken(owner, frame, visit, YouLocalAction.PROFILES)
        assertTrue(first.canApprove(first, owner, frame, visit))
        assertFalse(first.canApprove(null, owner, frame, visit))
        assertFalse(first.canApprove(otherAction, owner, frame, visit))
        assertFalse(first.canApprove(sameActionReplacement, owner, frame, visit))
        assertFalse(first.canApprove(first, owner, frame, Any()))
        val restored = owner.copy(learner = SavedRowsOrigin("learner", "replacement"))
        assertFalse(first.canApprove(first, restored, PracticePresentation(savedEpoch = "replacement"), visit))
        val adult = owner.copy(kind = ProfileKind.ADULT)
        val adultAction = YouLocalActionToken(adult, frame, visit, YouLocalAction.SETTINGS)
        assertTrue(adultAction.permits(adult, frame, visit))
        assertFalse(adultAction.canApprove(adultAction, adult, frame, visit))
    }

    @Test
    fun metricsOnlyDisablesExistingPreferenceForExactRegisteredAdult() {
        val adult = owner.copy(kind = ProfileKind.ADULT)
        assertTrue(admitsYouMetricsDisable(false, true, adult, true))
        assertFalse(admitsYouMetricsDisable(true, true, adult, true))
        assertFalse(admitsYouMetricsDisable(true, false, adult, true))
        assertFalse(admitsYouMetricsDisable(false, false, adult, true))
        assertFalse(admitsYouMetricsDisable(false, null, adult, true))
        assertFalse(admitsYouMetricsDisable(false, true, owner, true))
        assertFalse(admitsYouMetricsDisable(false, true, adult.copy(registered = false), true))
        assertFalse(admitsYouMetricsDisable(false, true, null, true))
        assertFalse(admitsYouMetricsDisable(false, true, adult, false))
    }
}
