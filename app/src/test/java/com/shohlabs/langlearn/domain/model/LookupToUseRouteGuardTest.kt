package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.domain.model.LookupToUseNextStep.Action
import com.shohlabs.langlearn.domain.model.LookupToUseNextStep.Source
import com.shohlabs.langlearn.domain.model.LookupToUseNextStep.Target
import com.shohlabs.langlearn.domain.model.LookupToUseRouteGuard.ProfileScope
import com.shohlabs.langlearn.domain.model.LookupToUseRouteGuard.RouteBinding
import com.shohlabs.langlearn.domain.model.LookupToUseRouteGuard.Snapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LookupToUseRouteGuardTest {
    private val a = ProfileScope("a", 1)
    private val target = Target("saved:1", Source.SAVED, approved = true)
    private val selector = LookupToUseNextStep.Snapshot(target, 100, recallDueAtMs = 100)
    private val route = RouteBinding(a, Action.RECALL, target.id, "bound-recall")
    private val current = Snapshot(a, a, selector, route)

    @Test fun requiresApprovedTargetAndExactExplicitRoute() {
        for (snapshot in listOf(
            current.copy(route = null),
            current.copy(route = route.copy(routeKey = " ")),
            current.copy(route = route.copy(targetId = "saved:2")),
            current.copy(route = route.copy(action = Action.AUTHENTIC_TASK)),
            current.copy(selector = selector.copy(target = target.copy(approved = false))),
        )) assertNull(LookupToUseRouteGuard.offer(snapshot))
        val displayed = checkNotNull(LookupToUseRouteGuard.offer(current))
        assertEquals(route, LookupToUseRouteGuard.authorize(displayed, current))
    }

    @Test fun rejectsStaleProfileAndReturnToSameProfile() {
        val displayed = checkNotNull(LookupToUseRouteGuard.offer(current))
        val other = ProfileScope("b", 2)
        val returned = ProfileScope("a", 3)
        assertNull(LookupToUseRouteGuard.offer(current.copy(activeScope = other)))
        assertNull(LookupToUseRouteGuard.offer(current.copy(activeScope = returned, contentScope = returned)))
        for (scope in listOf(other, returned)) {
            val refreshed = current.copy(activeScope = scope, contentScope = scope, route = route.copy(scope = scope))
            checkNotNull(LookupToUseRouteGuard.offer(refreshed))
            assertNull(LookupToUseRouteGuard.authorize(displayed, refreshed))
        }
    }

    @Test fun rejectsRouteReplacementAndNewlyHigherPriorityAction() {
        val displayed = checkNotNull(LookupToUseRouteGuard.offer(current))
        assertNull(LookupToUseRouteGuard.authorize(displayed, current.copy(route = null)))
        assertNull(LookupToUseRouteGuard.authorize(displayed, current.copy(route = route.copy(routeKey = "replacement"))))
        val delayed = current.copy(
            selector = selector.copy(delayedDueAtMs = 100),
            route = route.copy(action = Action.DELAYED_RECALL, routeKey = "bound-delayed"),
        )
        checkNotNull(LookupToUseRouteGuard.offer(delayed))
        assertNull(LookupToUseRouteGuard.authorize(displayed, delayed))
    }
}
