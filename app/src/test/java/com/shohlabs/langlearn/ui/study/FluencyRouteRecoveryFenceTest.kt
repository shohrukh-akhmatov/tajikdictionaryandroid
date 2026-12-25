package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FluencyRouteRecoveryFenceTest {
    @Test fun sameExactSourceRequiresExplicitForegroundFreshVisit() {
        val route = FluencyRouteRecoveryFence<String>()
        val original = route.ticket()
        val frame = Any()
        val witness = Any()
        assertTrue(route.permitsOffer(original, "A/epoch1", frame, witness))
        assertTrue(route.pin(original, "A/epoch1", frame, witness))
        route.retire(original, "A/epoch1", frame, witness, recoverable = true)
        assertFalse(route.isActive(original))
        assertFalse(route.canRetry(original, "A/epoch1", frame, witness, foreground = false))
        assertNull(route.restart(original, "A/epoch1", frame, witness, foreground = false))
        val next = checkNotNull(route.restart(original, "A/epoch1", frame, witness, foreground = true))
        assertNotSame(original, next)
        assertFalse(route.isActive(original))
        assertNull(route.restart(original, "A/epoch1", frame, witness, foreground = true))
        route.retire(original, "A/epoch1", frame, witness, recoverable = false)
        assertTrue(route.isActive(next))
        assertTrue(route.permitsOffer(next, "A/epoch1", frame, witness))
        assertFalse(route.pin(next, "B/epoch2", frame, witness))
        assertTrue(route.pin(next, "A/epoch1", frame, witness))
    }

    @Test fun observedLossOrReplacementPermanentlyFencesOriginalSource() {
        val frame = Any()
        val witness = Any()
        val replacements = listOf(
            Triple(null, frame, witness),
            Triple("B/epoch2", frame, witness),
            Triple("A/epoch2", frame, witness),
            Triple("A/epoch1", Any(), witness),
            Triple("A/epoch1", frame, Any()),
        )
        for ((owner, changedFrame, changedWitness) in replacements) {
            val route = FluencyRouteRecoveryFence<String>()
            val original = route.ticket()
            assertTrue(route.pin(original, "A/epoch1", frame, witness))
            route.retire(original, "A/epoch1", frame, witness, recoverable = true)
            assertFalse(route.observe(original, owner, changedFrame, changedWitness))
            assertFalse(route.observe(original, "A/epoch1", frame, witness))
            assertNull(route.restart(original, "A/epoch1", frame, witness, foreground = true))
        }
    }

    @Test fun noOriginalSourceOrPermanentDismissCannotRetry() {
        val frame = Any()
        val witness = Any()
        val unbound = FluencyRouteRecoveryFence<String>()
        val original = unbound.ticket()
        unbound.retire(original, "A", frame, witness, recoverable = true)
        assertNull(unbound.restart(original, "A", frame, witness, foreground = true))
        val closed = FluencyRouteRecoveryFence<String>()
        val prior = closed.ticket()
        assertTrue(closed.pin(prior, "A", frame, witness))
        closed.retire(prior, "A", frame, witness, recoverable = false)
        assertNull(closed.restart(prior, "A", frame, witness, foreground = true))
    }
}
