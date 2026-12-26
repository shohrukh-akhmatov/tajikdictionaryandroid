package com.shohlabs.langlearn.ui

import org.junit.Assert.*
import org.junit.Test

class IntroNotificationSurfacePolicyTest {
    private fun admits(
        route: String? = "search", entryCurrent: Boolean = true, routeResumed: Boolean = true,
        onboarding: Boolean = false, placementPending: Boolean = false,
        resumed: Boolean = true, focused: Boolean = true, keyboard: Boolean = false,
        dictionaryIdle: Boolean = true, competingModal: Boolean = false,
    ) = permitsFreshIntroNotificationSurface(route, entryCurrent, routeResumed,
        onboarding, placementPending, resumed, focused, keyboard, dictionaryIdle, competingModal)

    @Test fun freshIdleDictionaryAllowsCountdownButPlacementAndOtherRoutesNeverDo() {
        assertTrue(admits())
        assertFalse(admits(onboarding = true))
        assertFalse(admits(placementPending = true))
        listOf(null, "placement", "learn", "entry/{entryId}", "word_game", "grammar_test/{scopeType}/{targetId}",
            "duels", "settings", "watch").forEach { assertFalse(admits(route = it)) }
    }

    @Test fun noPromptDuringNavigationAnimationKeyboardSearchOrCompetingModal() {
        assertFalse(admits(entryCurrent = false))
        assertFalse(admits(routeResumed = false))
        assertFalse(admits(resumed = false))
        assertFalse(admits(focused = false))
        assertFalse(admits(keyboard = true))
        assertFalse(admits(dictionaryIdle = false))
        assertFalse(admits(competingModal = true))
        // Once those temporary conditions clear, the same eligible pending
        // request may start a fresh idle countdown (not a new owner receipt).
        assertTrue(admits())
    }

    @Test fun sameRouteAfterAwayAndBackCannotReuseAnOldCountdownGeneration() {
        val original = Any()
        assertTrue(exactIntroPromptRoute(original, original))
        assertFalse(exactIntroPromptRoute(original, Any()))
    }
}
