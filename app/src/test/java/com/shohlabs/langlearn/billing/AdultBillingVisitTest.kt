package com.shohlabs.langlearn.billing

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultBillingVisitTest {
    private val settings = Any()
    private val adult = PracticeOwnership(
        learner = SavedRowsOrigin("parent", "activation"),
        mode = DictionaryMode.TJ_EN,
        studyModeEpoch = "mode",
        kind = ProfileKind.ADULT,
        createdAtMs = 1L,
        registered = true,
        settingsIdentity = settings,
    )

    @Test
    fun pricesRestoreAndLaunchNeedExactRegisteredAdultAndFrame() {
        val frame = PracticePresentation()
        val visit = AdultBillingVisit(adult, frame) { true }
        var dispatches = 0
        assertTrue(visit.dispatchIfPermitted(adult, frame) { dispatches++ })
        for (changed in listOf(
            null,
            adult.copy(kind = ProfileKind.CHILD),
            adult.copy(registered = false),
            adult.copy(learner = SavedRowsOrigin("other", "activation")),
            adult.copy(learner = SavedRowsOrigin("parent", "restored")),
            adult.copy(createdAtMs = 2L),
            adult.copy(mode = DictionaryMode.TJ_RU),
            adult.copy(studyModeEpoch = "mode-aba"),
            adult.copy(settingsIdentity = Any()),
        )) {
            assertFalse(visit.permits(changed, frame))
            assertFalse(visit.dispatchIfPermitted(changed, frame) { error("not an adult visit") })
        }
        assertFalse(visit.dispatchIfPermitted(adult, PracticePresentation()) { error("frame changed") })
        assertEquals(1, dispatches)
    }

    @Test
    fun staleModalCannotDispatchAfterPauseDismissalOrAwayAndBack() {
        var mounted = true
        val frame = PracticePresentation()
        val visit = AdultBillingVisit(adult, frame) { mounted }
        assertTrue(visit.permits(adult, frame))
        mounted = false
        assertFalse(visit.dispatchIfPermitted(adult, frame) { error("offscreen") })
        visit.close()
        mounted = true
        assertFalse(visit.dispatchIfPermitted(adult, frame) { error("retired modal") })
        val fresh = AdultBillingVisit(adult, frame) { mounted }
        assertTrue(fresh.dispatchIfPermitted(adult, frame) {})
        assertFalse(visit.dispatchIfPermitted(adult, frame) { error("old callback") })
    }

    @Test
    fun childUnknownAndBlockedFrameCannotEvenStartFakeStoreAction() {
        val frame = PracticePresentation()
        for (owner in listOf(adult.copy(kind = ProfileKind.CHILD), adult.copy(registered = false))) {
            val visit = AdultBillingVisit(owner, frame) { true }
            assertFalse(visit.dispatchIfPermitted(owner, frame) { error("denied") })
        }
        val blocked = PracticePresentation(blocked = true)
        val visit = AdultBillingVisit(adult, blocked) { true }
        assertFalse(visit.dispatchIfPermitted(adult, blocked) { error("restore pending") })
    }
}
