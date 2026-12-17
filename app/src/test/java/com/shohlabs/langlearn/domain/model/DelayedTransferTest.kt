package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.domain.model.DelayedTransfer.Scope
import com.shohlabs.langlearn.domain.model.DelayedTransfer.VettedFirst
import com.shohlabs.langlearn.domain.model.DelayedTransfer.VettedProbe
import java.time.Instant
import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DelayedTransferTest {
    private val scope = Scope("synthetic-A", "request-01", "r1")
    private val first = VettedFirst(scope, "attempt-a", "training-A", Instant.parse("2027-03-10T12:00:00.000Z").toEpochMilli())
    private val probe = VettedProbe(scope, "unseen-B", "Synthetic unseen prompt", true)
    private val due = Instant.parse("2027-03-17T12:00:00.000Z").toEpochMilli()

    @Test fun d7_02_03_elapsedBoundaryAndRollbackWithoutShiftingDeadline() {
        val state = checkNotNull(DelayedTransfer.schedule(first, probe))
        assertNull(state.prompt(scope, due - 1))
        assertSame(state, state.submit(scope, due - 1, "early", wasUnaided = true))
        assertEquals(probe.prompt, state.prompt(scope, due))
        assertEquals(probe.prompt, state.prompt(scope, due + 86_400_000L))
        assertEquals(probe.prompt, state.prompt(scope, OffsetDateTime.parse("2027-03-17T17:00:00.000+05:00").toInstant().toEpochMilli()))
        assertNull(state.prompt(scope, due - 10_000))
        assertEquals(probe.prompt, state.prompt(scope, due))
    }

    @Test fun d7_05_scopeCannotSeePromptSubmitOrReadCommittedEvidence() {
        val state = checkNotNull(DelayedTransfer.schedule(first, probe))
        val completed = state.submit(scope, due, "answer", wasUnaided = true)
        for (other in listOf(scope.copy(profileId = "b"), scope.copy(requestId = "b"), scope.copy(revision = "b"))) {
            assertNull(state.prompt(other, due))
            assertSame(state, state.submit(other, due, "answer", wasUnaided = true))
            assertNull(completed.committed(other))
        }
    }

    @Test fun d7_04_06_firstUnscriptedNonblankResponseIsImmutable() {
        val state = checkNotNull(DelayedTransfer.schedule(first, probe))
        assertSame(state, state.submit(scope, due, " \t\n ", wasUnaided = true))
        assertSame(state, state.submit(scope, due, "😀".repeat(1001), wasUnaided = true))
        assertSame(state, state.submit(scope, due, "guided", wasUnaided = false))
        val completed = state.submit(scope, due, "  original response  ", wasUnaided = true)
        val record = checkNotNull(completed.committed(scope))
        assertEquals("  original response  ", record.originalResponse)
        assertEquals(due, record.submittedAtMs)
        assertEquals(first.attemptId, record.firstAttemptId)
        assertEquals(probe.unseenContextId, record.unseenContextId)
        assertNull(completed.prompt(scope, due + 1))
        assertNull(completed.prompt(scope, due - 1))
        assertSame(completed, completed.submit(scope, due + 1, "replacement", wasUnaided = true))
        assertEquals(record, completed.committed(scope))
    }

    @Test fun d7_unicodeWhitespaceMatchesTheSharedScalarSet() {
        val state = checkNotNull(DelayedTransfer.schedule(first, probe))
        val sharedWhitespace = "\u0085\u00A0"
        assertSame(state, state.submit(scope, due, sharedWhitespace, wasUnaided = true))
        assertNull(DelayedTransfer.schedule(first.copy(attemptId = sharedWhitespace), probe))
        assertNull(DelayedTransfer.schedule(first, probe.copy(prompt = sharedWhitespace)))
        val original = sharedWhitespace + "valid response"
        assertEquals(original, state.submit(scope, due, original, wasUnaided = true).committed(scope)?.originalResponse)
    }

    @Test fun d7_01_invalidVettedEvidenceCannotSchedule() {
        assertNull(DelayedTransfer.schedule(first.copy(attemptId = " "), probe))
        assertNull(DelayedTransfer.schedule(first.copy(submittedAtMs = 0), probe))
        assertNull(DelayedTransfer.schedule(first.copy(submittedAtMs = Long.MAX_VALUE), probe))
        assertNull(DelayedTransfer.schedule(first, probe.copy(scope = scope.copy(revision = "b"))))
        assertNull(DelayedTransfer.schedule(first, probe.copy(unseenContextId = first.originalContextId)))
        assertNull(DelayedTransfer.schedule(first, probe.copy(sameSkillAndUnseenReviewed = false)))
        assertNull(DelayedTransfer.schedule(first, probe.copy(prompt = " ")))
    }
}
