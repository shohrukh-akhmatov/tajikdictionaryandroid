package com.shohlabs.langlearn.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterstitialPacingTest {
    private val minGapMs = AdConfig.minSecondsBetweenInterstitials * 1000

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
