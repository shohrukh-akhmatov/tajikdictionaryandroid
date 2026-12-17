package com.shohlabs.langlearn.ui.today

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateTodayRouteTest {
    private val route = PrivateTodayRoute("adult-A", "approved-revision", Any())

    @Test fun routeRequiresCurrentAdultAndExactLoadedCandidate() {
        assertTrue(route.permits("adult-A", false, "approved-revision"))
        assertFalse(route.permits("adult-A", true, "approved-revision"))
        assertFalse(route.permits("adult-B", false, "approved-revision"))
        assertFalse(route.permits(null, false, "approved-revision"))
        assertFalse(route.permits("adult-A", false, "different-revision"))
        assertFalse(route.permits("adult-A", false, null))
    }

    @Test fun privateChoicesPreventStartAfterLaterOrSkipAndResetForNewScope() {
        val ready = LookupToUseTodayChoices<PrivateTodayRoute>().observe(route)
        assertTrue(ready.canStart(route))
        val later = ready.choose(route, LookupToUseTodayChoices.Choice.Later)
        assertFalse(later.canStart(route))
        val restored = later.choose(route, LookupToUseTodayChoices.Choice.ShowAgain)
        assertTrue(restored.canStart(route))
        val skipped = restored.choose(route, LookupToUseTodayChoices.Choice.Skip)
        assertFalse(skipped.canStart(route))
        val newRoute = route.copy(profileId = "adult-B")
        val next = skipped.observe(newRoute)
        assertEquals(LookupToUseTodayChoices.Display.Ready, next.presentation(newRoute))
        assertFalse(next.canStart(route))
        assertTrue(next.canStart(newRoute))
    }
}
