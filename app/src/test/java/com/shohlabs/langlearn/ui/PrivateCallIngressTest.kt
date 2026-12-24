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

    @Test fun coldOfferCapturesUnboundAndBindsOnceOnlyWhenAllProofsHoldSimultaneously() {
        var now = 1_000L
        val receiver = PrivateCallIngress<Any> { now }
        val owner = Any()
        val route = Any()
        val duels = Any()

        // Cold capture works only before foreground resume and without competing route/offer.
        val cold = requireNotNull(receiver.receiveCold(capability))
        assertFalse(cold.toString().contains("A".repeat(43)))
        assertNull(receiver.receiveCold(capability)) // single-slot only
        assertNull(receiver.offer.value)

        // Cannot bind while backgrounded.
        assertNull(receiver.bindColdOffer(owner, route, startupResolved = true, adultRegistered = true, noCompetingModal = true))
        receiver.resume()
        // Cannot bind before startup resolves or before owner/route observed.
        assertNull(receiver.bindColdOffer(owner, route, startupResolved = false, adultRegistered = true, noCompetingModal = true))
        receiver.observe(owner, route, canObserve = true)
        assertNull(receiver.bindColdOffer(owner, route, startupResolved = false, adultRegistered = true, noCompetingModal = true))

        // Binding succeeds ONCE when ALL proofs hold simultaneously.
        val bound = requireNotNull(
            receiver.bindColdOffer(owner, route, startupResolved = true, adultRegistered = true, noCompetingModal = true),
        )
        assertFalse(bound.toString().contains("A".repeat(43)))
        assertNull(receiver.coldOffer.value)
        assertSame(bound, receiver.offer.value)
        assertNull(receiver.bindColdOffer(owner, route, startupResolved = true, adultRegistered = true, noCompetingModal = true))

        // Still requires separate explicit Open (consume -> navigate) + Accept (claimForAcceptance).
        assertTrue(receiver.canOffer(bound, owner, route))
        val preview = requireNotNull(receiver.consume(bound, owner, route))
        assertTrue(receiver.beginDestination(preview, owner, route))
        receiver.routeChanged(duels, isPlainDuels = true)
        assertTrue(receiver.finishDestination(preview, duels, isPlainDuels = true))
        receiver.observe(owner, duels, canObserve = true)
        assertEquals(capability, receiver.claimForAcceptance(preview, owner, duels))
        assertNull(receiver.claimForAcceptance(preview, owner, duels))
    }

    @Test fun coldOfferRevokedByCompetingIntentOwnerChangePauseStopExpiryAndRedactsToString() {
        var now = 500L
        val receiver = PrivateCallIngress<Any> { now }
        val ownerA = Any()
        val ownerB = Any()
        val route = Any()

        // Competing intent revokes unbound cold offer.
        val c1 = requireNotNull(receiver.receiveCold(capability))
        assertFalse(c1.toString().contains("A".repeat(43)))
        receiver.competingIntent()
        assertNull(receiver.coldOffer.value)

        // Pause revokes unbound cold offer.
        requireNotNull(receiver.receiveCold(capability))
        receiver.resume()
        receiver.pause()
        assertNull(receiver.coldOffer.value)

        // Stop revokes unbound cold offer.
        requireNotNull(receiver.receiveCold(capability))
        receiver.stop()
        assertNull(receiver.coldOffer.value)

        // Expiry revokes unbound cold offer.
        val c4 = requireNotNull(receiver.receiveCold(capability))
        now = c4.deadlineMs
        receiver.expire(c4.generation)
        assertNull(receiver.coldOffer.value)

        // Owner change revokes bound offer.
        val c5 = requireNotNull(receiver.receiveCold(capability))
        assertEquals(now + PrivateCallIngress.OFFER_LIFETIME_MS, c5.deadlineMs)
        receiver.resume()
        receiver.observe(ownerA, route, canObserve = true)
        val offerA = requireNotNull(
            receiver.bindColdOffer(ownerA, route, startupResolved = true, adultRegistered = true, noCompetingModal = true),
        )
        receiver.observe(ownerB, route, canObserve = true)
        assertFalse(receiver.canOffer(offerA, ownerA, route))
        receiver.observe(ownerA, route, canObserve = true)
        assertFalse(receiver.canOffer(offerA, ownerA, route))
    }

    @Test fun coldOfferNeverRevivesOnModalCloseOrChildToAdultRoleSwitch() {
        val receiver = PrivateCallIngress<Any> { 200L }
        val owner = Any()
        val route = Any()

        // Child / unregistered role revokes immediately when startup resolves.
        requireNotNull(receiver.receiveCold(capability))
        receiver.resume()
        receiver.observe(owner, route, canObserve = true)
        assertNull(receiver.bindColdOffer(owner, route, startupResolved = true, adultRegistered = false, noCompetingModal = true))
        assertNull(receiver.coldOffer.value)
        // Switching to adult later cannot revive it.
        assertNull(receiver.bindColdOffer(owner, route, startupResolved = true, adultRegistered = true, noCompetingModal = true))

        // Competing modal revokes immediately when startup resolves.
        receiver.stop()
        requireNotNull(receiver.receiveCold(capability))
        receiver.resume()
        receiver.observe(owner, route, canObserve = true)
        assertNull(receiver.bindColdOffer(owner, route, startupResolved = true, adultRegistered = true, noCompetingModal = false))
        assertNull(receiver.coldOffer.value)
        // Closing modal later cannot revive it.
        assertNull(receiver.bindColdOffer(owner, route, startupResolved = true, adultRegistered = true, noCompetingModal = true))
    }

    @Test fun creatorEpochCannotReviveAcrossSameRouteIncomingPreviewOrOwnerABA() {
        val ingress = PrivateCallIngress<Any> { 200L }
        val owner = Any()
        val route = Any()
        ingress.resume()
        ingress.observe(owner, route, true)
        val before = ingress.creatorEpoch.value
        assertTrue(ingress.canCreatorAct(before, owner, route))
        ingress.observe(owner, route, true)
        assertSame(before, ingress.creatorEpoch.value)
        ingress.observe(owner, route, false)
        assertFalse(ingress.canCreatorAct(before, owner, route))
        assertFalse(ingress.canCreatorAct(ingress.creatorEpoch.value, owner, route))
        val suspendedEpoch = ingress.creatorEpoch.value
        ingress.observe(owner, route, false)
        assertSame(suspendedEpoch, ingress.creatorEpoch.value)
        ingress.observe(owner, route, true)
        assertFalse(ingress.canCreatorAct(before, owner, route))
        assertTrue(ingress.canCreatorAct(ingress.creatorEpoch.value, owner, route))

        ingress.pause()
        val offer = requireNotNull(ingress.receive(capability))
        ingress.resume()
        ingress.observe(owner, route, true)
        assertFalse(ingress.canCreatorAct(ingress.creatorEpoch.value, owner, route))
        val first = requireNotNull(ingress.consume(offer, owner, route))
        assertTrue(ingress.beginDestination(first, owner, route))
        ingress.routeChanged(route, true)
        assertTrue(ingress.finishDestination(first, route, true))
        ingress.observe(owner, route, true)
        assertFalse(ingress.canCreatorAct(ingress.creatorEpoch.value, owner, route))
        assertEquals(capability, ingress.claimForAcceptance(first, owner, route))
        assertFalse(ingress.canCreatorAct(ingress.creatorEpoch.value, owner, route))
        ingress.discardPreview(first)
        val after = ingress.creatorEpoch.value
        assertNotSame(before, after)
        assertFalse(ingress.canCreatorAct(before, owner, route))
        assertTrue(ingress.canCreatorAct(after, owner, route))

        ingress.pause()
        val newOffer = requireNotNull(ingress.receive(capability))
        ingress.resume()
        ingress.observe(owner, route, true)
        val second = requireNotNull(ingress.consume(newOffer, owner, route))
        ingress.discardPreview(first)
        assertSame(second, ingress.destinationPreview.value)
        assertFalse(ingress.canCreatorAct(after, owner, route))
        ingress.discardPreview(second)
        val beforeOwnerChange = ingress.creatorEpoch.value
        ingress.observe(Any(), route, true)
        ingress.observe(owner, route, true)
        assertFalse(ingress.canCreatorAct(beforeOwnerChange, owner, route))
        assertTrue(ingress.canCreatorAct(ingress.creatorEpoch.value, owner, route))
    }
}
