package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.domain.model.DelayedTransfer.Availability
import com.shohlabs.langlearn.domain.model.DelayedTransfer.Scope
import com.shohlabs.langlearn.domain.model.DelayedTransfer.VettedFirst
import com.shohlabs.langlearn.domain.model.DelayedTransfer.VettedProbe
import java.time.Instant
import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DelayedTransferTest {
    private val scope = Scope("synthetic-A", "request-01", "r1")
    private val initialAt = Instant.parse("2027-03-10T12:00:00.000Z").toEpochMilli()
    private val first = VettedFirst(scope, "attempt-a", "training-A", initialAt)
    private val probe = VettedProbe(scope, "unseen-B", "Synthetic unseen prompt", true)
    private val due = Instant.parse("2027-03-17T12:00:00.000Z").toEpochMilli()

    @Test
    fun d7_01_nonQualifyingOrBlankCannotScheduleAndRepeatRetainsFirstTimestampAndDue() {
        // Non-qualifying / blank submission produces no VettedFirst and no schedule.
        val unicodeWhitespaceSubmission = TodayLearningSlot.Submission("\u0085\u00A0\u2003\u3000", initialAt)
        assertNull(VettedFirst.fromSubmission(scope, unicodeWhitespaceSubmission, "training-A"))
        val overLimitSubmission = TodayLearningSlot.Submission("😀".repeat(1001), initialAt)
        assertNull(VettedFirst.fromSubmission(scope, overLimitSubmission, "training-A"))
        val invalidTimeSubmission = TodayLearningSlot.Submission("first answer", 0L)
        assertNull(VettedFirst.fromSubmission(scope, invalidTimeSubmission, "training-A"))
        val overflowResult = runCatching { TodayLearningSlot.Submission("first answer", Long.MAX_VALUE) }
        assertTrue(overflowResult.exceptionOrNull() is ArithmeticException)
        assertNull(DelayedTransfer.schedule(VettedFirst(scope, "attempt-overflow", "training-A", Long.MAX_VALUE), probe))

        // First qualifying submission schedules D7 exactly 604,800,000 ms later.
        val qualifyingSubmission = TodayLearningSlot.Submission("Could you bring water?", initialAt)
        val firstVetted = checkNotNull(VettedFirst.fromSubmission(scope, qualifyingSubmission, "training-A"))
        val scheduled = checkNotNull(DelayedTransfer.scheduleIfAbsent(null, firstVetted, probe))
        assertEquals(initialAt, scheduled.initialQualifyingAtMs)
        assertEquals(due, scheduled.dueAtEpochMs)
        assertEquals(604_800_000L, scheduled.dueAtEpochMs - scheduled.initialQualifyingAtMs)

        // Repeat qualifying attempt deduplicates and retains the original timestamp and due instant.
        val repeatVetted = VettedFirst(scope, "attempt-repeat", "training-A", initialAt + 99_000L)
        val deduplicated = checkNotNull(DelayedTransfer.scheduleIfAbsent(scheduled, repeatVetted, probe))
        assertSame(scheduled, deduplicated)
        assertEquals(initialAt, deduplicated.initialQualifyingAtMs)
        assertEquals(due, deduplicated.dueAtEpochMs)
        assertEquals(firstVetted.attemptId, deduplicated.firstAttemptId)
    }

    @Test
    fun d7_02_03_elapsedBoundaryAndRollbackWithoutShiftingDeadline() {
        val state = checkNotNull(DelayedTransfer.schedule(first, probe))
        assertNull(state.prompt(scope, due - 1))
        assertEquals(Availability.HiddenNotDue(due), state.availability(scope, due - 1))
        assertSame(state, state.submit(scope, due - 1, "early", wasUnaided = true))

        // Exact UTC boundary 2027-03-17T12:00:00.000Z -> unseen prompt only, no penalty.
        val atDue = state.availability(scope, due) as Availability.Eligible
        assertEquals(probe.unseenContextId, atDue.promptView.transferPromptId)
        assertNotEquals(first.originalContextId, atDue.promptView.transferPromptId)
        assertEquals(probe.prompt, atDue.promptView.prompt)
        assertFalse(atDue.promptView.isOverdue)
        assertEquals(0, atDue.promptView.missedDayPenalty)
        assertEquals(probe.prompt, state.prompt(scope, due))

        // +1 day overdue (2027-03-18T12:00:00.000Z) -> same unseen prompt, no penalty.
        val overdue = state.availability(scope, due + 86_400_000L) as Availability.Eligible
        assertEquals(probe.unseenContextId, overdue.promptView.transferPromptId)
        assertEquals(probe.prompt, overdue.promptView.prompt)
        assertTrue(overdue.promptView.isOverdue)
        assertEquals(0, overdue.promptView.missedDayPenalty)
        assertEquals(probe.prompt, state.prompt(scope, due + 86_400_000L))

        // +05:00 offset equivalence (2027-03-17T17:00:00.000+05:00 == 2027-03-17T12:00:00.000Z).
        val offsetDue = OffsetDateTime.parse("2027-03-17T17:00:00.000+05:00").toInstant().toEpochMilli()
        assertEquals(due, offsetDue)
        assertEquals(probe.prompt, state.prompt(scope, offsetDue))

        // Clock rollback before due hides without shifting deadline; recovery restores same eligible attempt.
        assertEquals(Availability.HiddenNotDue(due), state.availability(scope, due - 10_000))
        assertNull(state.prompt(scope, due - 10_000))
        assertEquals(probe.prompt, state.prompt(scope, due))
        assertEquals(due, state.dueAtEpochMs)
    }

    @Test
    fun d7_05_scopeCannotSeePromptSubmitOrReadCommittedEvidence() {
        val state = checkNotNull(DelayedTransfer.schedule(first, probe))
        val completed = state.submit(scope, due, "answer", wasUnaided = true)
        for (other in listOf(scope.copy(profileId = "b"), scope.copy(requestId = "b"), scope.copy(revision = "b"))) {
            assertEquals(Availability.ScopeMismatch, state.availability(other, due))
            assertNull(state.prompt(other, due))
            assertSame(state, state.submit(other, due, "answer", wasUnaided = true))
            assertNull(completed.committed(other))
            assertTrue(completed.guidedReplays(other).isEmpty())
        }
        // Returning to same scope restores pending or completed state.
        assertEquals(probe.prompt, state.prompt(scope, due))
        assertEquals("answer", completed.committed(scope)?.originalResponse)
    }

    @Test
    fun d7_04_06_firstUnscriptedNonblankResponseIsImmutableAndGuidedIsSeparate() {
        val state = checkNotNull(DelayedTransfer.schedule(first, probe))
        // PromptView before commit exposes only unseen transfer prompt ID & text, zero hints/answers/models.
        val view = checkNotNull(state.promptView(scope, due))
        assertEquals(probe.unseenContextId, view.transferPromptId)
        assertEquals(probe.prompt, view.prompt)

        // Whitespace, over-limit, and guided-as-unaided cannot commit independent evidence.
        assertSame(state, state.submit(scope, due, " \t\n ", wasUnaided = true))
        assertSame(state, state.submit(scope, due, "😀".repeat(1001), wasUnaided = true))
        assertSame(state, state.submit(scope, due, "guided", wasUnaided = false))

        // Separate guided replay before unaided commit leaves independent committed evidence null.
        val withGuidedBeforeCommit = state.recordGuidedReplay(scope, due, "guided draft")
        assertNull(withGuidedBeforeCommit.committed(scope))
        assertEquals(1, withGuidedBeforeCommit.guidedReplays(scope).size)
        assertFalse(withGuidedBeforeCommit.guidedReplays(scope).single().isIndependentEvidence)

        // First valid unaided commit preserves exact original text and never reopens.
        val completed = withGuidedBeforeCommit.submit(scope, due, "  original response  ", wasUnaided = true)
        val record = checkNotNull(completed.committed(scope))
        assertEquals("  original response  ", record.originalResponse)
        assertEquals(due, record.submittedAtMs)
        assertEquals(first.attemptId, record.firstAttemptId)
        assertEquals(probe.unseenContextId, record.unseenContextId)
        assertNull(completed.prompt(scope, due + 1))
        assertNull(completed.prompt(scope, due - 1))
        assertTrue(completed.availability(scope, due - 1) is Availability.Completed)
        assertSame(completed, completed.submit(scope, due + 1, "replacement", wasUnaided = true))
        assertEquals(record, completed.committed(scope))

        // Guided replay after commit remains separate and never overwrites original unaided evidence.
        val withGuidedAfterCommit = completed.recordGuidedReplay(scope, due + 10, "guided follow-up")
        assertEquals(record, withGuidedAfterCommit.committed(scope))
        assertEquals(2, withGuidedAfterCommit.guidedReplays(scope).size)
    }

    @Test
    fun d7_unicodeWhitespaceMatchesTheSharedScalarSet() {
        val state = checkNotNull(DelayedTransfer.schedule(first, probe))
        val sharedWhitespace = "\u0085\u00A0"
        assertSame(state, state.submit(scope, due, sharedWhitespace, wasUnaided = true))
        assertNull(DelayedTransfer.schedule(first.copy(attemptId = sharedWhitespace), probe))
        assertNull(DelayedTransfer.schedule(first, probe.copy(prompt = sharedWhitespace)))
        val original = sharedWhitespace + "valid response"
        assertEquals(original, state.submit(scope, due, original, wasUnaided = true).committed(scope)?.originalResponse)
    }

    @Test
    fun d7_01_invalidVettedEvidenceCannotSchedule() {
        assertNull(DelayedTransfer.schedule(first.copy(attemptId = " "), probe))
        assertNull(DelayedTransfer.schedule(first.copy(submittedAtMs = 0), probe))
        assertNull(DelayedTransfer.schedule(first.copy(submittedAtMs = Long.MAX_VALUE), probe))
        assertNull(DelayedTransfer.schedule(first, probe.copy(scope = scope.copy(revision = "b"))))
        assertNull(DelayedTransfer.schedule(first, probe.copy(unseenContextId = first.originalContextId)))
        assertNull(DelayedTransfer.schedule(first, probe.copy(sameSkillAndUnseenReviewed = false)))
        assertNull(DelayedTransfer.schedule(first, probe.copy(prompt = " ")))
    }
}
