package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.FluencyCheckpointJson
import com.shohlabs.langlearn.domain.model.FluencyCtaMode
import com.shohlabs.langlearn.domain.model.FluencyResumePolicy
import com.shohlabs.langlearn.domain.model.FluencySprintCheckpoint
import com.shohlabs.langlearn.domain.model.JsonFluencyCheckpointStore
import com.shohlabs.langlearn.domain.model.TodaySummaryPolicy
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.WordProgressSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AUTHORED / UNRUN (source-only worktree; Gradle execution prohibited in this wave).
 */
class LearnTodayFluencyResumeTest {

    @Test
    fun dueQueueEnforcesCap50AndShowsPost50RestCue() {
        val belowCap = TodaySummaryPolicy.evaluateDueQueue(
            totalDueCount = 120,
            completedTodayCount = 49,
            isComebackMode = false,
            requestedDailyGoal = 80,
        )
        assertEquals(50, belowCap.dailyCap)
        assertEquals(50, belowCap.visibleDueCount)
        assertEquals(70, belowCap.overflowCount)
        assertFalse(belowCap.showPost50RestCue)

        val atCap = TodaySummaryPolicy.evaluateDueQueue(
            totalDueCount = 65,
            completedTodayCount = 50,
            isComebackMode = false,
            requestedDailyGoal = 50,
        )
        assertEquals(50, atCap.visibleDueCount)
        assertEquals(15, atCap.overflowCount)
        assertTrue(atCap.showPost50RestCue)

        val comeback = TodaySummaryPolicy.evaluateDueQueue(
            totalDueCount = 40,
            completedTodayCount = 0,
            isComebackMode = true,
            requestedDailyGoal = 50,
        )
        assertEquals(7, comeback.dailyCap)
        assertEquals(7, comeback.visibleDueCount)
        assertEquals(33, comeback.overflowCount)
        assertFalse(comeback.showPost50RestCue)
    }

    @Test
    fun honestCountsAndWeeklyDenominatorExcludeFakePercentAndCefrClaims() {
        val cards = listOf(
            WordProgressSnapshot(entryId = 1L, masteryStage = 0, lastReviewedAtMs = null, isKnownSkipped = true, vocabState = VocabState.KNOWN.code),
            WordProgressSnapshot(entryId = 2L, masteryStage = 4, lastReviewedAtMs = 1_000L, isKnownSkipped = false, vocabState = VocabState.REVIEW.code),
            WordProgressSnapshot(entryId = 3L, masteryStage = 2, lastReviewedAtMs = 2_000L, isKnownSkipped = false, vocabState = VocabState.LEARNING.code),
            WordProgressSnapshot(entryId = 4L, masteryStage = 0, lastReviewedAtMs = null, isKnownSkipped = false, vocabState = VocabState.NEW.code),
        )
        val counts = TodaySummaryPolicy.computeHonestCounts(
            cards = cards,
            weeklyCompletedDays = 2,
            weeklyGoalDays = 5,
        )
        assertEquals(1, counts.knownCount)
        assertEquals(1, counts.masteredCount)
        assertEquals(2, counts.appLearnedCount)
        assertEquals(2, counts.weeklyCompletedDays)
        assertEquals(5, counts.weeklyGoalDays)
        assertEquals(5, counts.weeklyDenominator)
        assertEquals("2 / 5", counts.weeklyRatioLabel)
        assertFalse(counts.weeklyRatioLabel.contains("%"))
        assertFalse(counts.weeklyRatioLabel.contains("CEFR", ignoreCase = true))
    }

    @Test
    fun fluencyCheckpointShowsContinueOnlyForExactOwnerAndIncarnation() {
        var raw: String? = null
        var durableConfirmed = true
        val store = JsonFluencyCheckpointStore(
            readRaw = { raw },
            writeRaw = { next ->
                raw = next
                durableConfirmed
            },
            isDurableConfirmed = { durableConfirmed },
        )

        // No checkpoint -> Start.
        assertNull(store.loadConfirmed("owner-a", "inc-1"))
        assertEquals(
            FluencyCtaMode.START,
            FluencyResumePolicy.ctaMode(null, "owner-a", "inc-1", confirmedDurable = true),
        )

        val cp = FluencySprintCheckpoint(
            ownerId = "owner-a",
            storeIncarnation = "inc-1",
            stageIndex = 3,
            completedIds = listOf(11L, 22L, 33L),
            updatedAtMs = 1_700_000_000_000L,
        )
        assertTrue(store.saveConfirmed(cp))

        // Exact owner + incarnation + confirmed durable -> Continue.
        val loaded = store.loadConfirmed("owner-a", "inc-1")
        assertNotNull(loaded)
        assertEquals(3, loaded?.stageIndex)
        assertEquals(
            FluencyCtaMode.CONTINUE,
            FluencyResumePolicy.ctaMode(loaded, "owner-a", "inc-1", confirmedDurable = true),
        )

        // Unconfirmed durable flag -> Start.
        assertEquals(
            FluencyCtaMode.START,
            FluencyResumePolicy.ctaMode(loaded, "owner-a", "inc-1", confirmedDurable = false),
        )
        durableConfirmed = false
        assertNull(store.loadConfirmed("owner-a", "inc-1"))
        durableConfirmed = true

        // Wrong owner -> Start.
        assertNull(store.loadConfirmed("owner-b", "inc-1"))
        assertEquals(
            FluencyCtaMode.START,
            FluencyResumePolicy.ctaMode(cp, "owner-b", "inc-1", confirmedDurable = true),
        )

        // A->B->A replacement changes incarnation -> Start.
        assertNull(store.loadConfirmed("owner-a", "inc-3"))
        assertEquals(
            FluencyCtaMode.START,
            FluencyResumePolicy.ctaMode(cp, "owner-a", "inc-3", confirmedDurable = true),
        )

        // Corrupt JSON fails closed to Start.
        raw = "{corrupt-json"
        assertNull(FluencyCheckpointJson.decodeValidated(raw))
        assertNull(store.loadConfirmed("owner-a", "inc-1"))

        // Negative stage or invalid ID fails closed.
        raw = """{"ownerId":"owner-a","storeIncarnation":"inc-1","stageIndex":-1,"completedIds":[1],"updatedAtMs":100}"""
        assertNull(FluencyCheckpointJson.decodeValidated(raw))
        raw = """{"ownerId":"owner-a","storeIncarnation":"inc-1","stageIndex":1,"completedIds":[0],"updatedAtMs":100}"""
        assertNull(FluencyCheckpointJson.decodeValidated(raw))
    }
}
