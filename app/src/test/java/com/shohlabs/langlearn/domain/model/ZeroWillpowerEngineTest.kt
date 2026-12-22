package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.data.user.TodayDueRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ZeroWillpowerEngineTest {
    @Test
    fun weeklyHabitAndPausingRestWeeksWorkGracefully() {
        val monday = LocalDate.of(2026, 12, 7)
        val logs = listOf(
            DailyStudySnapshot("2026-12-07", wordsReviewed = 3, wordsLearned = 1, xpEarned = 20, roundsCompleted = 1),
            DailyStudySnapshot("2026-12-08", wordsReviewed = 5, wordsLearned = 2, xpEarned = 30, roundsCompleted = 1),
            // Week of 2026-11-30 intentionally missed (should pause streak using rest week, not reset).
            DailyStudySnapshot("2026-11-23", wordsReviewed = 4, wordsLearned = 1, xpEarned = 20, roundsCompleted = 1),
            DailyStudySnapshot("2026-11-25", wordsReviewed = 4, wordsLearned = 1, xpEarned = 20, roundsCompleted = 1),
            DailyStudySnapshot("2026-11-27", wordsReviewed = 4, wordsLearned = 1, xpEarned = 20, roundsCompleted = 1),
        )
        val progress = ZeroWillpowerEngine.computeWeeklyHabit(logs, goalDays = 3, today = monday.plusDays(1))
        assertEquals(2, progress.completedDaysThisWeek)
        assertEquals(1, progress.weeklyStreakWeeks)
        assertEquals(1, progress.restWeeksRemainingQuarter)
    }

    @Test
    fun comebackPlanTriggersAfterThreeDaysAbsentAndNeverForTwoDays() {
        val today = LocalDate.of(2026, 12, 10)
        val nowMs = 1_700_000_000_000L
        val cards = listOf(
            WordProgressSnapshot(1L, masteryStage = 2, stabilityDays = 10.0, repetitions = 2, lastReviewedAtMs = nowMs - 4 * 86_400_000L, nextReviewAtMs = nowMs - 1000L),
            WordProgressSnapshot(2L, masteryStage = 1, stabilityDays = 2.0, repetitions = 1, lastReviewedAtMs = nowMs - 4 * 86_400_000L, nextReviewAtMs = nowMs + 86_400_000L),
        )
        assertNull(ZeroWillpowerEngine.buildComebackPlan(cards, listOf(DailyStudySnapshot("2026-12-08", wordsReviewed = 5, wordsLearned = 1, xpEarned = 20, roundsCompleted = 1)), nowMs, today))

        val plan = ZeroWillpowerEngine.buildComebackPlan(cards, listOf(DailyStudySnapshot("2026-12-06", wordsReviewed = 5, wordsLearned = 1, xpEarned = 20, roundsCompleted = 1)), nowMs, today)
        assertNotNull(plan)
        assertEquals(4, plan!!.daysAway)
        assertTrue(plan.retainedPercentEstimate in 55..99)
        assertEquals(listOf(1L, 2L), plan.cardIds)
    }

    @Test
    fun capsDueBacklogAutoCapturesTwoLookupsBuildsHintsAndAdaptsCadence() {
        val now = 1_700_000_000_000L
        val hugeOverdue = (1L..60L).map { id ->
            WordProgressSnapshot(id, stabilityDays = 5.0, repetitions = 1, lastReviewedAtMs = now - 86_400_000L, nextReviewAtMs = now - id)
        }
        val capped = ZeroWillpowerEngine.capVisibleDueQueue(hugeOverdue, now, cap = 25)
        assertEquals(25, capped.size)

        val auto = ZeroWillpowerEngine.autoCaptureCandidateIds(
            lookupCountsByEntryId = mapOf(10L to 1, 11L to 2, 12L to 4, 13L to 3),
            existingFlashcardIds = setOf(13L),
            autoLearnAll = false,
        )
        assertEquals(listOf(12L, 11L), auto)

        assertEquals(0, ProgressiveHintTier.CATEGORY.coinCost)
        assertEquals(5, ProgressiveHintTier.COLLOCATION.coinCost)
        assertEquals("noun · food", ZeroWillpowerEngine.buildProgressiveHint(ProgressiveHintTier.CATEGORY, "noun", "food", null, "non"))
        assertEquals("n·· (3)", ZeroWillpowerEngine.buildProgressiveHint(ProgressiveHintTier.FORM, null, null, null, "non"))

        assertEquals(NotificationCadence.EVERY_TWO_DAYS, ZeroWillpowerEngine.nextNotificationCadence(NotificationCadence.DAILY, 3, false))
        assertEquals(NotificationCadence.WEEKLY_SUMMARY, ZeroWillpowerEngine.nextNotificationCadence(NotificationCadence.EVERY_TWO_DAYS, 7, false))
        assertEquals(NotificationCadence.DAILY, ZeroWillpowerEngine.nextNotificationCadence(NotificationCadence.WEEKLY_SUMMARY, 7, true))
    }

    @Test
    fun dynamicDueCapUsesGoalAndExistingComebackRule() {
        for ((goal, expected) in listOf(
            Int.MIN_VALUE to 25, 0 to 25, 5 to 25, 10 to 25, 15 to 25, 20 to 25,
            25 to 25, 35 to 35, 40 to 40, 50 to 50, 51 to 50, Int.MAX_VALUE to 50,
        )) {
            assertEquals(expected, ZeroWillpowerEngine.effectiveDueCap(goal, false))
            assertEquals(7, ZeroWillpowerEngine.effectiveDueCap(goal, true))
        }
        val today = LocalDate.of(2026, 12, 10)
        val now = 1_700_000_000_000L
        val cards = (1L..60L).map { id ->
            WordProgressSnapshot(id, stabilityDays = id.toDouble(), repetitions = 1,
                lastReviewedAtMs = now - 86_400_000L, nextReviewAtMs = now - id)
        } + listOf(
            WordProgressSnapshot(61L, lastReviewedAtMs = now - 86_400_000L, nextReviewAtMs = now + 1),
            WordProgressSnapshot(62L, isKnownSkipped = true, lastReviewedAtMs = now - 86_400_000L, nextReviewAtMs = now - 1),
            WordProgressSnapshot(63L, lastReviewedAtMs = null, nextReviewAtMs = now - 1),
        )
        val baseline = ZeroWillpowerEngine.capVisibleDueQueue(cards, now, 60)
        assertEquals(60, baseline.size)
        fun logs(date: String, reviewed: Int) =
            listOf(DailyStudySnapshot(date, wordsReviewed = reviewed, wordsLearned = 0, xpEarned = 0, roundsCompleted = 0))
        assertEquals(baseline.take(50), ZeroWillpowerEngine.capVisibleDueQueue(cards, emptyList(), 50, now, today))
        assertEquals(baseline.take(50), ZeroWillpowerEngine.capVisibleDueQueue(cards, logs("2026-12-06", 0), 50, now, today))
        assertEquals(baseline.take(40), ZeroWillpowerEngine.capVisibleDueQueue(cards, logs("2026-12-08", 1), 40, now, today))
        assertEquals(baseline.take(7), ZeroWillpowerEngine.capVisibleDueQueue(cards, logs("2026-12-07", 1), 50, now, today))
        assertEquals(3, ZeroWillpowerEngine.capVisibleDueQueue(cards.take(3), emptyList(), 50, now, today).size)
    }

    @Test
    fun visibleDueRowsFailClosedForOtherLearnerActivationOrGoal() {
        val now = 1_700_000_000_000L
        val selection = SavedRowsOrigin("learner-a", "epoch-1") to 50
        val cards = (1L..60L).map { id ->
            WordProgressSnapshot(id, stabilityDays = 5.0, repetitions = 1,
                lastReviewedAtMs = now - 86_400_000L, nextReviewAtMs = now - id)
        }
        val rows = TodayDueRows(selection, cards, emptyList())
        assertEquals(50, rows.cappedDue(selection, now).size)
        assertTrue(rows.cappedDue(null, now).isEmpty())
        assertTrue(rows.cappedDue(SavedRowsOrigin("learner-b", "epoch-1") to 50, now).isEmpty())
        assertTrue(rows.cappedDue(SavedRowsOrigin("learner-a", "epoch-2") to 50, now).isEmpty())
        assertTrue(rows.cappedDue(selection.first to 35, now).isEmpty())
    }

    @Test
    fun detectsRecurringErrorPatternsAcrossDistinctSessions() {
        val events = listOf(
            // Single session with 4 mistakes -> should NOT trigger (needs >= 2 sessions)
            ErrorEventSnapshot("A1-U01-T02", "s1", 100L),
            ErrorEventSnapshot("A1-U01-T02", "s1", 101L),
            ErrorEventSnapshot("A1-U01-T02", "s1", 102L),
            ErrorEventSnapshot("A1-U01-T02", "s1", 103L),
            // 3 mistakes across 3 sessions -> below minErrors = 4
            ErrorEventSnapshot("A1-U03-T02", "s1", 200L),
            ErrorEventSnapshot("A1-U03-T02", "s2", 201L),
            ErrorEventSnapshot("A1-U03-T02", "s3", 202L),
            // 4 mistakes across 2 sessions -> MUST trigger
            ErrorEventSnapshot("B1-U09-T01", "s1", 300L),
            ErrorEventSnapshot("B1-U09-T01", "s1", 301L),
            ErrorEventSnapshot("B1-U09-T01", "s2", 302L),
            ErrorEventSnapshot("B1-U09-T01", "s2", 303L),
        )
        val patterns = ZeroWillpowerEngine.detectRecurringErrorPatterns(events)
        assertEquals(1, patterns.size)
        assertEquals("B1-U09-T01", patterns.first().category)
        assertEquals(4, patterns.first().errorCount)
        assertEquals(2, patterns.first().distinctSessions)
    }
}
