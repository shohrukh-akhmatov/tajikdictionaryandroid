package com.shohlabs.langlearn.ui.duels

import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LegacyLeagueReadTest {
    @Test
    fun onlyVisibleEligibleLeagueReadsAreAllowed() {
        assertTrue(shouldReadLegacyLeague(DuelsSegment.LEAGUES, true, true, false, false))
        assertFalse(shouldReadLegacyLeague(DuelsSegment.CHAIN, true, true, false, false))
        assertFalse(shouldReadLegacyLeague(DuelsSegment.CHAMPIONSHIP, true, true, false, false))
        assertFalse(shouldReadLegacyLeague(DuelsSegment.LEAGUES, false, true, false, false))
        assertFalse(shouldReadLegacyLeague(DuelsSegment.LEAGUES, true, false, false, false))
        assertFalse(shouldReadLegacyLeague(DuelsSegment.LEAGUES, true, true, true, false))
        assertFalse(shouldReadLegacyLeague(DuelsSegment.LEAGUES, true, true, false, true))
    }

    @Test
    fun cacheCannotSurviveLearnerLanguagePrivacyOrWeekChange() {
        val owner = SavedRowsOrigin("a", "epoch-1")
        val week = LocalDate.of(2026, 12, 21)
        val stamp = LegacyLeagueCacheStamp(owner, "en", false, 1_000L, week)
        assertTrue(stamp.isFresh(owner, "en", false, 1_000L, week))
        assertTrue(stamp.isFresh(owner, "en", false, 600_999L, week))
        assertFalse(stamp.isFresh(owner, "en", false, 601_000L, week))
        assertFalse(stamp.isFresh(owner, "en", false, 999L, week))
        assertFalse(stamp.isFresh(null, "en", false, 2_000L, week))
        assertFalse(stamp.isFresh(SavedRowsOrigin("b", "epoch-1"), "en", false, 2_000L, week))
        assertFalse(stamp.isFresh(SavedRowsOrigin("a", "epoch-2"), "en", false, 2_000L, week))
        assertFalse(stamp.isFresh(owner, "ru", false, 2_000L, week))
        assertFalse(stamp.isFresh(owner, "en", true, 2_000L, week))
        assertFalse(stamp.isFresh(owner, "en", false, 2_000L, week.plusWeeks(1)))
    }
}
