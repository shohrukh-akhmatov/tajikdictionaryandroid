package com.shohlabs.langlearn.ui

import com.shohlabs.langlearn.core.PrivateChallengeCapability
import org.junit.Assert.*
import org.junit.Test

class PrivateCallIngressTest {
    private val capability = requireNotNull(PrivateChallengeCapability.parse("A".repeat(43)))

    @Test fun pausedDeliveryRequiresPriorRegisteredObservationAndFreshExplicitResumeAction() {
        var now = 100L
        val receiver = PrivateCallIngress<Any> { now }
        val owner = Any()
        val route = Any()
        val duels = Any()
        assertNull(receiver.receive(capability)) // cold/unknown
        receiver.resume()
        receiver.observe(owner, route, canObserve = true)
        receiver.pause() // Android always pauses before onNewIntent
        val offer = requireNotNull(receiver.receive(capability))
        assertFalse(receiver.canOffer(offer, owner, route))
        assertNull(receiver.consume(offer, owner, route))
        assertFalse(offer.toString().contains("A".repeat(43)))
        receiver.resume()
        receiver.observe(owner, route, canObserve = true)
        assertTrue(receiver.canOffer(offer, owner, route))
        val preview = requireNotNull(receiver.consume(offer, owner, route))
        assertNull(receiver.consume(offer, owner, route))
        assertNull(receiver.takePreview(preview, owner, route))
        assertTrue(receiver.beginDestination(preview, owner, route))
        receiver.routeChanged(duels, true)
        assertTrue(receiver.finishDestination(preview, duels, true))
        assertNull(receiver.previewFor(owner, duels)) // no observation of actual mounted Duels yet
        receiver.observe(owner, duels, canObserve = true)
        assertSame(preview, receiver.previewFor(owner, duels))
        assertEquals(capability, receiver.takePreview(preview, owner, duels))
        assertNull(receiver.takePreview(preview, owner, duels))
    }

    @Test fun competingIntentOwnerChangeRouteChangeStopAndExpiredOfferDenyWithoutRemint() {
        var now = 1L
        val receiver = PrivateCallIngress<Any> { now }
        val originalOwner = Any()
        val originalRoute = Any()
        receiver.resume()
        receiver.observe(originalOwner, originalRoute, true)
        receiver.pause()
        val first = requireNotNull(receiver.receive(capability))
        receiver.competingIntent()
        receiver.resume()
        assertFalse(receiver.canOffer(first, originalOwner, originalRoute))
        receiver.pause()
        val second = requireNotNull(receiver.receive(capability))
        receiver.resume()
        receiver.observe(Any(), originalRoute, true)
        assertFalse(receiver.canOffer(second, originalOwner, originalRoute))
        receiver.observe(originalOwner, originalRoute, true)
        assertFalse(receiver.canOffer(second, originalOwner, originalRoute))
        receiver.pause()
        val third = requireNotNull(receiver.receive(capability))
        receiver.resume()
        receiver.routeChanged(Any(), false)
        assertFalse(receiver.canOffer(third, originalOwner, originalRoute))
        receiver.observe(originalOwner, originalRoute, true)
        receiver.pause()
        val fourth = requireNotNull(receiver.receive(capability))
        receiver.resume()
        now = fourth.deadlineMs
        receiver.expire(fourth.generation)
        assertNull(receiver.offer.value)
        assertFalse(receiver.canOffer(fourth, originalOwner, originalRoute))
        receiver.stop()
        assertNull(receiver.receive(capability))
    }

    @Test fun laterPauseOrOldDismissalCannotRetainOrClearNewCapability() {
        val receiver = PrivateCallIngress<Any> { 100L }
        val owner = Any()
        val route = Any()
        receiver.resume()
        receiver.observe(owner, route, true)
        assertNull(receiver.receive(capability)) // never admit a direct resumed delivery
        receiver.pause()
        val a = requireNotNull(receiver.receive(capability))
        receiver.resume()
        receiver.pause()
        assertNull(receiver.offer.value)
        val b = requireNotNull(receiver.receive(capability))
        receiver.resume()
        receiver.dismiss(a)
        assertSame(b, receiver.offer.value)
        assertFalse(receiver.canOffer(a, owner, route))
        val preview = requireNotNull(receiver.consume(b, owner, route))
        receiver.pause()
        assertFalse(receiver.beginDestination(preview, owner, route))
        assertNull(receiver.takePreview(preview, owner, route))
    }
}
