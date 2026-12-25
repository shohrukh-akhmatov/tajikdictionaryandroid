package com.shohlabs.langlearn.domain.model

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckedGamificationAggregateTest {
    private val today = LocalDate.of(2026, 12, 25)
    private val now = today.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private val day = DailyStudySnapshot(today.toString(), 4, 2, 12, 1, studySeconds = 60, correctReviews = 3)
    private val yesterday = day.copy(dateKey = today.minusDays(1).toString())
    private fun summary(logs: List<DailyStudySnapshot>, baseline: Int = 0,
                        progress: List<WordProgressSnapshot> = emptyList(),
                        lexicon: LexiconStats = LexiconStats.FALLBACK): GamificationSummary? =
        WordGameEngine.computeSummary(progress, logs, 5, lexicon, placementBaselineWords = baseline,
            nowMs = now, zoneId = ZoneOffset.UTC)

    @Test fun normalCountersAndEmptyHistoryPreserveExistingSemantics() {
        val result = requireNotNull(summary(listOf(day, yesterday)))
        assertEquals(24, result.totalXp)
        assertEquals(8, result.totalReviews)
        assertEquals(120, result.totalStudySeconds)
        assertEquals(75, result.overallAccuracyPercent)
        assertEquals(4, result.todayReviewed)
        assertEquals(2, result.currentStreakDays)
        assertEquals(2, WordGameEngine.checkedCompletedRounds(listOf(day, yesterday)))
        val empty = requireNotNull(summary(emptyList()))
        assertEquals(0, empty.totalXp)
        assertEquals(100, empty.overallAccuracyPercent)
        assertEquals(0, WordGameEngine.checkedCompletedRounds(emptyList()))
    }

    @Test fun duplicateOrNoncanonicalDateAndInvalidCountersAreUnavailable() {
        assertNull(summary(listOf(day, day.copy(xpEarned = 99))))
        for (invalid in listOf(day.copy(dateKey = ""), day.copy(dateKey = "2026-2-25"),
            day.copy(dateKey = "2026-02-30"), day.copy(dateKey = "0000-12-25"),
            day.copy(wordsReviewed = -1), day.copy(wordsLearned = -1), day.copy(xpEarned = -1),
            day.copy(studySeconds = -1), day.copy(roundsCompleted = -1),
            day.copy(correctReviews = -1), day.copy(correctReviews = 5))) {
            assertNull(summary(listOf(invalid)))
            assertFalse(WordGameEngine.isDailyHistorySummarizable(listOf(invalid)))
        }
        assertTrue(WordGameEngine.isDailyHistorySummarizable(listOf(day.copy(dateKey = "2024-02-29"))))
        assertNull(WordGameEngine.checkedCompletedRounds(listOf(day, day)))
        assertNull(WordGameEngine.checkedCompletedRounds(listOf(day.copy(dateKey = "2026-02-30"))))
        assertNull(WordGameEngine.checkedCompletedRounds(listOf(day.copy(roundsCompleted = -1))))
    }

    @Test fun IntBoundaryIsExactAndOverflowDoesNotSaturateOrWrap() {
        assertEquals(Int.MAX_VALUE, requireNotNull(summary(listOf(day.copy(xpEarned = Int.MAX_VALUE)))).totalXp)
        assertNull(summary(listOf(day.copy(xpEarned = Int.MAX_VALUE), yesterday)))
        assertNull(summary(listOf(day.copy(studySeconds = Int.MAX_VALUE), yesterday)))
        assertNull(summary(listOf(day.copy(wordsReviewed = Int.MAX_VALUE), yesterday)))
        assertNull(summary(listOf(day.copy(roundsCompleted = Int.MAX_VALUE), yesterday)))
        assertNull(WordGameEngine.checkedCompletedRounds(listOf(day.copy(roundsCompleted = Int.MAX_VALUE), yesterday)))
        assertEquals(Int.MAX_VALUE, WordGameEngine.checkedCompletedRounds(listOf(day.copy(roundsCompleted = Int.MAX_VALUE))))
        assertNull(summary(listOf(day), baseline = -1))
        assertNull(summary(listOf(day), baseline = Int.MAX_VALUE,
            progress = listOf(WordProgressSnapshot(1L, masteryStage = 4))))
        assertNull(summary(listOf(day), lexicon = LexiconStats.FALLBACK.copy(tier90Count = -1)))
    }

    @Test fun UnknownHistoryDoesNotClaimStarterButKeepsRoundUsable() {
        assertEquals(5, WordGameEngine.recommendedRoundSize(null, ProfileKind.ADULT))
        assertEquals(5, WordGameEngine.recommendedRoundSize(null, ProfileKind.CHILD))
        assertFalse(WordGameEngine.isStarterWarmUp(null))
        assertEquals(3, WordGameEngine.recommendedRoundSize(0, ProfileKind.ADULT))
        assertTrue(WordGameEngine.isStarterWarmUp(0))
        // An unrelated XP defect is not evidence of an unknown round count.
        assertEquals(1, WordGameEngine.checkedCompletedRounds(listOf(day.copy(xpEarned = -1))))
    }
}
