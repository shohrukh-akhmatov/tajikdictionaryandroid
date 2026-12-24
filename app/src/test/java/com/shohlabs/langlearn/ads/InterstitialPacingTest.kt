package com.shohlabs.langlearn.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterstitialPacingTest {
    private val minGapMs = AdConfig.minSecondsBetweenInterstitials * 1000

    @Test
    fun adultAdmissionRetiresOnChildSwitchAndDoesNotReviveFromABA() {
        val oldChild = AdsManager.isChildProfileActive
        val first = AdsManager.AdultAuthority { true }
        val next = AdsManager.AdultAuthority { true }
        val unresolved = AdsManager.AdultAuthority { false }
        try {
            AdsManager.isChildProfileActive = false
            AdsManager.bindAdultAuthority(unresolved)
            assertFalse(AdsManager.admitsAdSdkStart(unresolved))
            AdsManager.bindAdultAuthority(first)
            assertTrue(AdsManager.admitsAdSdkStart(first))
            AdsManager.isChildProfileActive = true
            assertFalse(AdsManager.admitsAdSdkStart(first))
            AdsManager.isChildProfileActive = false
            AdsManager.bindAdultAuthority(first)
            assertFalse(AdsManager.admitsAdSdkStart(first))
            AdsManager.bindAdultAuthority(next)
            assertTrue(AdsManager.admitsAdSdkStart(next))
            AdsManager.releaseAdultAuthority(first) // cannot revoke a newer owner
            assertTrue(AdsManager.admitsAdSdkStart(next))
        } finally {
            AdsManager.releaseAdultAuthority(next)
            AdsManager.releaseAdultAuthority(first)
            AdsManager.isChildProfileActive = oldChild
        }
    }

    @Test
    fun ownerPredicateIsCheckedOnEveryAdmission() {
        val oldChild = AdsManager.isChildProfileActive
        var current = true
        val owner = AdsManager.AdultAuthority { current }
        try {
            AdsManager.isChildProfileActive = false
            AdsManager.bindAdultAuthority(owner)
            assertTrue(AdsManager.admitsAdSdkStart(owner))
            current = false
            assertFalse(AdsManager.admitsAdSdkStart(owner))
            current = true
            AdsManager.bindAdultAuthority(owner)
            assertFalse(AdsManager.admitsAdSdkStart(owner))
            AdsManager.releaseAdultAuthority(owner)
        } finally {
            AdsManager.releaseAdultAuthority(owner)
            AdsManager.isChildProfileActive = oldChild
        }
    }

    @Test
    fun staleBindCannotRevokeCurrentAdultAndFocusIsNotIdentity() {
        val oldChild = AdsManager.isChildProfileActive
        var firstCurrent = true
        var focused = true
        val a = AdsManager.AdultAuthority { firstCurrent }
        val b = AdsManager.AdultAuthority(stillCurrent = { true }, mayDispatch = { focused })
        val unknown = AdsManager.AdultAuthority { false }
        try {
            AdsManager.isChildProfileActive = false
            AdsManager.bindAdultAuthority(a)
            firstCurrent = false
            AdsManager.bindAdultAuthority(b)
            AdsManager.bindAdultAuthority(a)
            AdsManager.bindAdultAuthority(unknown)
            assertTrue(AdsManager.admitsAdSdkStart(b))
            focused = false
            assertFalse(AdsManager.admitsAdSdkStart(b))
            focused = true
            assertTrue(AdsManager.admitsAdSdkStart(b))
        } finally {
            AdsManager.releaseAdultAuthority(a)
            AdsManager.releaseAdultAuthority(b)
            AdsManager.isChildProfileActive = oldChild
        }
    }

    @Test
    fun pendingFallbackIsExactProofScopedAndTakenOnlyOnce() {
        val fallback = AdsManager.DeferredGoogleFallback()
        val original = Any()
        val newConsent = Any()
        fallback.deferFor(original)
        assertTrue(fallback.pendingFor(original))
        assertFalse(fallback.pendingFor(null))
        assertFalse(fallback.takeFor(newConsent))
        assertTrue(fallback.pendingFor(original))
        assertTrue(fallback.takeFor(original))
        assertFalse(fallback.takeFor(original))
        fallback.deferFor(original)
        fallback.clear()
        assertFalse(fallback.pendingFor(original))
    }

    @Test
    fun sdkLegNeverRetriesAmbiguousDispatchOrAcceptsLateAcknowledgement() {
        val unknown = AdsManager.SdkInitLeg()
        assertTrue(unknown.result == null)
        unknown.begin()
        unknown.finish(false)
        unknown.finish(true)
        assertFalse(unknown.acknowledged)
        assertTrue(unknown.result?.isCompleted == true)
        val other = AdsManager.SdkInitLeg()
        assertTrue(other.result == null)
        other.begin()
        other.finish(true)
        other.finish(false)
        assertTrue(other.acknowledged)
        val skipped = AdsManager.SdkInitLeg()
        skipped.skipIfUndispatched()
        assertTrue(skipped.ready)
        assertFalse(skipped.acknowledged)
        assertEquals(AdsManager.SdkInitLeg.State.SKIPPED, skipped.state)
    }

    @Test
    fun saferLaunchPacingDefaults() {
        assertEquals(300L, AdConfig.minSecondsBetweenInterstitials)
        assertEquals(3, AdConfig.maxInterstitialsPerDay)
        assertEquals(3, AdConfig.roundsPerInterstitial)
        assertEquals(3, AdConfig.newUserGraceDays)
        assertEquals(5, AdConfig.newUserGraceRounds)
    }

    @Test
    fun notDueBeforeEnoughRounds() {
        assertFalse(AdsManager.isInterstitialDue(AdConfig.roundsPerInterstitial - 1, null, nowMs = 1_000_000))
    }

    @Test
    fun dueAfterEnoughRoundsWhenNeverShown() {
        assertTrue(AdsManager.isInterstitialDue(AdConfig.roundsPerInterstitial, null, nowMs = 1_000_000))
    }

    @Test
    fun cooldownBlocksUntilMinimumGapPasses() {
        val last = 1_000_000L
        val rounds = AdConfig.roundsPerInterstitial
        assertFalse(AdsManager.isInterstitialDue(rounds, last, nowMs = last + minGapMs - 1))
        assertTrue(AdsManager.isInterstitialDue(rounds, last, nowMs = last + minGapMs))
    }

    @Test
    fun newUserGracePeriodDailyCapAndPlusSuppression() {
        val rounds = AdConfig.roundsPerInterstitial
        assertFalse(AdsManager.isInterstitialDue(rounds, null, 1_000_000L, daysSinceInstall = 2, lifetimeRounds = 10))
        assertFalse(AdsManager.isInterstitialDue(rounds, null, 1_000_000L, daysSinceInstall = 5, lifetimeRounds = 4))
        assertFalse(AdsManager.isInterstitialDue(rounds, null, 1_000_000L, interstitialsShownToday = AdConfig.maxInterstitialsPerDay))
        assertFalse(AdsManager.isInterstitialDue(rounds, null, 1_000_000L, adsSuppressed = true))
        assertTrue(AdsManager.isInterstitialDue(rounds, null, 1_000_000L, daysSinceInstall = 3, lifetimeRounds = 5, interstitialsShownToday = 0))
    }

    @Test
    fun transitionInterstitialEligibilityChecksCapCooldownChildAndSuppression() {
        val last = 1_000_000L
        assertTrue(AdsManager.isTransitionInterstitialEligible(null, nowMs = last, interstitialsShownToday = 0))
        assertFalse(AdsManager.isTransitionInterstitialEligible(last, nowMs = last + minGapMs - 1, interstitialsShownToday = 1))
        assertTrue(AdsManager.isTransitionInterstitialEligible(last, nowMs = last + minGapMs, interstitialsShownToday = 1))
        assertFalse(AdsManager.isTransitionInterstitialEligible(null, nowMs = last, interstitialsShownToday = AdConfig.maxInterstitialsPerDay))
        assertFalse(AdsManager.isTransitionInterstitialEligible(null, nowMs = last, interstitialsShownToday = 0, isChildProfile = true))
        assertFalse(AdsManager.isTransitionInterstitialEligible(null, nowMs = last, interstitialsShownToday = 0, adsSuppressed = true))
    }
}
