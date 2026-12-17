package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.domain.model.LookupToUseNextStep.Action
import com.shohlabs.langlearn.domain.model.LookupToUseRouteGuard.ProfileScope
import com.shohlabs.langlearn.domain.model.LookupToUseRouteGuard.RouteBinding
import com.shohlabs.langlearn.ui.today.LookupToUseTodayChoices.Choice
import com.shohlabs.langlearn.ui.today.LookupToUseTodayChoices.Display
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test

class LookupToUseTodayChoicesTest {
    private val route = RouteBinding(ProfileScope("adult", 1), Action.RECALL, "saved:entry", "recall-route")

    @Test fun laterCanBeShownAgainWithoutDispatchOrPersistence() {
        val initial = LookupToUseTodayChoices<RouteBinding>().observe(route)
        assertEquals(Display.Ready, initial.presentation(route))
        val later = initial.choose(route, Choice.Later)
        assertEquals(Display.Later, later.presentation(route))
        assertNull(later.presentation(null))
        assertSame(later, later.observe(null))
        assertEquals(Display.Ready, later.choose(route, Choice.ShowAgain).presentation(route))
    }

    @Test fun skipCannotRestoreTheSameOfferAndDoesNotSurviveAnotherIdentity() {
        val skipped = LookupToUseTodayChoices<RouteBinding>().observe(route).choose(route, Choice.Skip)
        assertEquals(Display.Skipped, skipped.observe(null).presentation(route))
        assertSame(skipped, skipped.choose(route, Choice.ShowAgain))
        for (newOffer in listOf(
            route.copy(scope = ProfileScope("adult", 2)),
            route.copy(scope = ProfileScope("other", 1)),
            route.copy(action = Action.AUTHENTIC_TASK),
            route.copy(targetId = "saved:other"),
            route.copy(routeKey = "different"),
        )) {
            val changed = skipped.observe(newOffer)
            assertEquals(Display.Ready, changed.presentation(newOffer))
            assertEquals(Display.Ready, changed.observe(route).presentation(route))
            assertSame(changed, changed.choose(route, Choice.Skip))
        }
    }
    @Test fun startRequiresObservedReadyOfferAndStaleActionsCannotReplaceChoice() {
        val newOffer = route.copy(routeKey = "new")
        val fresh = LookupToUseTodayChoices<RouteBinding>().observe(newOffer)
        assertFalse(LookupToUseTodayChoices<RouteBinding>().canStart(newOffer))
        assertFalse(fresh.canStart(route))
        assertTrue(fresh.canStart(newOffer))
        val later = fresh.choose(newOffer, Choice.Later)
        assertSame(later, later.choose(route, Choice.Skip))
        assertFalse(later.canStart(newOffer))
        assertTrue(later.choose(newOffer, Choice.ShowAgain).canStart(newOffer))
    }
}
