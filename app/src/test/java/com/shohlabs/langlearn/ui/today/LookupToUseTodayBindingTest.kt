package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.domain.model.LookupToUseNextStep as Selector
import com.shohlabs.langlearn.domain.model.LookupToUseRouteGuard as Guard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class LookupToUseTodayBindingTest {
    private val scope = Guard.ProfileScope("learner", 1)
    private val route = Guard.RouteBinding(scope, Selector.Action.RECALL, "target", "local-recall")
    private val rendered = Guard.Snapshot(
        scope, scope,
        Selector.Snapshot(Selector.Target("target", Selector.Source.SAVED, true), 100, recallDueAtMs = 50),
        route,
    )

    @Test fun absentRouteHasNoOffer() {
        val binding = LookupToUseTodayBinding(rendered.copy(route = null), { rendered }) { error("unexpected dispatch") }
        assertNull(binding.offer(scope.profileId, false))
    }

    @Test fun noCardOrClickForChildMissingOrDifferentProfile() {
        val binding = LookupToUseTodayBinding(rendered, { rendered }) { error("unexpected dispatch") }
        val adultOffer = checkNotNull(binding.offer(scope.profileId, false))
        for ((profileId, child) in listOf(scope.profileId to true, null to false, "other" to false)) {
            assertNull(binding.offer(profileId, child))
            binding.open(adultOffer, profileId, child)
        }
    }

    @Test fun clickReadsFreshScopeAndDispatchesOnlyAuthorizedRoute() {
        var fresh: Guard.Snapshot? = null
        val dispatched = mutableListOf<Guard.RouteBinding>()
        var reads = 0
        val binding = LookupToUseTodayBinding(rendered, { reads++; fresh }, { dispatched.add(it) })
        val displayed = checkNotNull(binding.offer(scope.profileId, false))
        assertEquals(0, reads)
        binding.open(displayed, scope.profileId, false)
        fresh = rendered.copy(activeScope = scope.copy(activationGeneration = 2))
        binding.open(displayed, scope.profileId, false)
        fresh = rendered.copy(route = route.copy(routeKey = "replacement"))
        binding.open(displayed, scope.profileId, false)
        assertEquals(emptyList<Guard.RouteBinding>(), dispatched)
        fresh = rendered
        binding.open(displayed, scope.profileId, false)
        assertEquals(listOf(route), dispatched)
        assertEquals(4, reads)
    }
    @Test fun sessionChoiceRequiresFreshOfferButDoesNotDispatch() {
        var fresh: Guard.Snapshot? = rendered
        val binding = LookupToUseTodayBinding(rendered, { fresh }) { error("session choice must not dispatch") }
        val displayed = checkNotNull(binding.offer(scope.profileId, false))
        assertTrue(binding.isCurrent(displayed, scope.profileId, false))
        assertFalse(binding.isCurrent(displayed, scope.profileId, true))
        fresh = rendered.copy(route = route.copy(routeKey = "replacement"))
        assertFalse(binding.isCurrent(displayed, scope.profileId, false))
        fresh = null
        assertFalse(binding.isCurrent(displayed, scope.profileId, false))
    }
}
