package com.shohlabs.langlearn.data.settings

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeMilestonesTest {
    private val monday = LocalDate.of(2026, 12, 21)
    private val dayMs = PracticeMilestones.DAY_MS

    @Test fun thirdActiveDayAndFiftiethItemAreEachAppliedOnceAcrossRestart() {
        var state = PracticeMilestones.empty(monday, 5)
        for (day in listOf(0L, 2L, 4L)) {
            for (id in 1L..5L) {
                state = state.record(monday.plusDays(day), day * dayMs + id, id, id <= 4, 5)
            }
            state = requireNotNull(PracticeMilestones.decode(state.encode()))
            if (day < 4) assertEquals(0L, state.untilMs)
        }
        val friday = monday.plusDays(4)
        assertEquals(5 * dayMs + 1, state.untilMs)
        assertNull(state.suggestion(friday, 5)) // Weekly habit allows gaps. Goal increase requires consecutive days.
        var consecutive = PracticeMilestones.empty(monday, 5)
        repeat(3) { day ->
            for (id in 1L..5L) consecutive = consecutive.record(monday.plusDays(day.toLong()), day * dayMs + id, id, id <= 4, 5)
        }
        assertEquals(10, consecutive.suggestion(monday.plusDays(2), 5))
        assertNull(state.suggestion(friday, 10))
        assertEquals(state, state.record(friday, 4 * dayMs + 100, 5, true, 5))
        assertEquals(state, state.record(monday, 5 * dayMs, 6, true, 5))
        for (id in 6L..49L) state = state.record(friday, 4 * dayMs + id, id, true, 5)
        assertEquals(5 * dayMs + 1, state.untilMs)
        state = state.record(friday, 4 * dayMs + 50, 50, true, 5)
        assertEquals(5 * dayMs + 50, state.untilMs)
        assertEquals(state, state.record(friday, 4 * dayMs + 51, 51, true, 5))
        val next = state.record(monday.plusWeeks(1), 7 * dayMs, 1, true, 5)
        assertEquals(1, next.weekDays)
        assertEquals(state.untilMs, next.untilMs)
        assertNull(PracticeMilestones.decode(state.encode() + ",50"))
    }

    @Test fun missesOfferLowerGoalWithoutResetOrAutomaticChange() {
        var state = PracticeMilestones.empty(monday, 15)
        repeat(3) { state = state.record(monday.plusDays(it.toLong()), it * dayMs + 1, 1, true, 15) }
        assertEquals(10, state.suggestion(monday.plusDays(2), 15))
        assertEquals(15, state.goal)
        assertNull(state.suggestion(monday.plusDays(3), 15))
    }

    @Test fun crashRecoveryPendingJournalReplaysReceiptIdempotentlyAcrossRestart() {
        val t0 = 1_000_000L
        val r1 = QualifiedPracticeReceipt(
            receiptId = "wg-1", activityKind = QualifiedPracticeActivity.WORD_GAME,
            ownerId = "guest", itemId = 10L, unaided = true, completedAtEpochMs = t0,
            localDayKey = monday.toString(), isoWeekKey = QualifiedPracticeReceipt.isoWeekKeyOf(monday),
        )
        val r2 = r1.copy(receiptId = "lu-2", activityKind = QualifiedPracticeActivity.LOOKUP_TO_USE, itemId = 11L, completedAtEpochMs = t0 + 1000L)
        var journal = PendingPracticeReceiptJournal("guest").enqueue(r1).enqueue(r1).enqueue(r2)
        assertEquals(2, journal.pending.size)
        val decoded = requireNotNull(PendingPracticeReceiptJournal.decode(journal.encode(), "guest"))
        assertNull(PendingPracticeReceiptJournal.decode(journal.encode(), "other"))

        val base = PracticeMilestones.empty(monday, 5)
        // Unconfirmed persist keeps pending journal intact and milestones unchanged.
        val (unconfirmed, keptJournal) = decoded.replayOnto(base, 5, persistConfirmed = false)
        assertEquals(base, unconfirmed)
        assertEquals(2, keptJournal.pending.size)

        // Confirmed persist applies each receipt exactly once and clears journal.
        val (applied, cleared) = keptJournal.replayOnto(base, 5, persistConfirmed = true)
        assertEquals(setOf(10L, 11L), applied.items)
        assertTrue(cleared.pending.isEmpty())
        assertEquals(applied, applied.applyQualifiedReceipt(r1, "guest", 5))
    }

    @Test fun crossActivityReceiptsRequireVerifiedDurableFlagAndMatchingOwner() {
        val t0 = 2_000_000L
        val base = PracticeMilestones.empty(monday, 5)
        val week = QualifiedPracticeReceipt.isoWeekKeyOf(monday)
        val unverified = QualifiedPracticeReceipt("g-bad", QualifiedPracticeActivity.GRAMMAR, "owner-a", 1L, true, t0, monday.toString(), week, verifiedDurable = false)
        val wrongOwner = unverified.copy(receiptId = "g-wrong", ownerId = "owner-b", verifiedDurable = true)
        assertEquals(base, base.applyQualifiedReceipt(unverified, "owner-a", 5))
        assertEquals(base, base.applyQualifiedReceipt(wrongOwner, "owner-a", 5))

        val grammar = unverified.copy(receiptId = "g-ok", verifiedDurable = true, itemId = 2L)
        val fluency = grammar.copy(receiptId = "f-ok", activityKind = QualifiedPracticeActivity.FLUENCY, itemId = 3L, completedAtEpochMs = t0 + 100L)
        val after = base.applyQualifiedReceipt(grammar, "owner-a", 5).applyQualifiedReceipt(fluency, "owner-a", 5)
        assertEquals(setOf(2L, 3L), after.items)
    }

    @Test fun backwardClockSkewCannotReGrantOrExtendExpired24hGrant() {
        var state = PracticeMilestones.empty(monday, 5)
        for (d in listOf(0L, 2L, 4L)) {
            state = state.record(monday.plusDays(d), (d + 1) * dayMs, d + 1, true, 5)
        }
        val expiry = state.untilMs
        assertTrue(state.isGrantActive(expiry - 1L))
        assertFalse(state.isGrantActive(expiry))
        state = state.observeClock(expiry)

        // Clock rolled back after expiry: grant stays expired and update is rejected.
        val rolledBack = state.record(monday.plusDays(4), expiry - dayMs, 99L, true, 5)
        assertEquals(state, rolledBack)
        assertFalse(rolledBack.isGrantActive(expiry - dayMs))
    }

    @Test fun missedSessionsAreDistinctFromCalendarDaysAndChildIsAlwaysAdFree() {
        var state = PracticeMilestones.empty(monday, 15)
        // 3 calendar days pass without practice: missedDays increments, NOT missedSessions.
        val day3 = monday.plusDays(3)
        val day3Ms = day3.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        state = state.observeCalendarDays(day3, day3Ms)
        assertEquals(3, state.missedDays)
        // Repeated observation on the same day is idempotent.
        state = state.observeCalendarDays(day3, day3Ms + 1000L)
        assertEquals(3, state.missedDays)
        assertEquals(0, state.missedSessions)
        assertNull(state.missedSessionsSuggestion())

        // 3 consecutive missed planned sessions trigger consent-gated suggestion without auto-change.
        repeat(3) { i -> state = state.recordMissedPlannedSession(day3Ms + dayMs + (i + 1) * 1000L) }
        assertEquals(3, state.missedSessions)
        assertEquals(10, state.missedSessionsSuggestion())
        assertEquals(15, state.goal)

        // Unconsented or invalid ladder step rejected.
        assertEquals(15, state.applyConsentedGoalChange(10, userConsented = false).goal)
        assertEquals(15, state.applyConsentedGoalChange(12, userConsented = true).goal)
        assertEquals(10, state.applyConsentedGoalChange(10, userConsented = true).goal)

        // Accountless child remains ad-free without any earned grant.
        assertTrue(PracticeMilestones.empty(monday, 5).isEffectiveAdFree(dayMs, isChild = true, hasPaidAdFree = false))
        assertFalse(PracticeMilestones.empty(monday, 5).isEffectiveAdFree(dayMs, isChild = false, hasPaidAdFree = false))
    }

    @Test fun encodeDecodeSupportsLegacySevenPartAndExtendedElevenPartRoundTrip() {
        // Legacy 7-part string decodes cleanly with zero defaults for new fields.
        val legacyRaw = "2026-12-21|1|0|1|5||1"
        val legacy = requireNotNull(PracticeMilestones.decode(legacyRaw))
        assertEquals(legacyRaw, legacy.encode())
        assertEquals(0L, legacy.lastObservedEpochMs)
        assertEquals(0, legacy.missedSessions)
        assertEquals(0, legacy.missedDays)
        assertTrue(legacy.appliedReceiptIds.isEmpty())

        // Extended 11-part round-trip preserves clock floor, missedSessions, missedDays, and receipt IDs.
        val week = QualifiedPracticeReceipt.isoWeekKeyOf(monday)
        val r = QualifiedPracticeReceipt("wg-1", QualifiedPracticeActivity.WORD_GAME, "guest", 1L, true, 5 * dayMs, monday.toString(), week)
        val extended = legacy.applyQualifiedReceipt(r, "guest", 5)
            .observeCalendarDays(monday.plusDays(2), 7 * dayMs)
            .recordMissedPlannedSession(7 * dayMs + 1000L)
        val encoded = extended.encode()
        assertEquals(11, encoded.split('|').size)
        val decoded = requireNotNull(PracticeMilestones.decode(encoded))
        assertEquals(extended, decoded)
    }
}
