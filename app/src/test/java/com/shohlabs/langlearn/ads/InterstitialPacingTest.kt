package com.shohlabs.langlearn.ads

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterstitialPacingTest {
    private val minGapMs = AdConfig.minSecondsBetweenInterstitials * 1000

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
}
