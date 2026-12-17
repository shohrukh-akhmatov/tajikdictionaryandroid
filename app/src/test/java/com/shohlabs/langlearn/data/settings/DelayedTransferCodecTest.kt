package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.domain.model.DelayedTransfer
import com.shohlabs.langlearn.domain.model.DelayedTransfer.Scope
import com.shohlabs.langlearn.domain.model.DelayedTransfer.VettedFirst
import com.shohlabs.langlearn.domain.model.DelayedTransfer.VettedProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DelayedTransferCodecTest {
    private val scope = Scope("a:b", "req:1", "rev:1")
    private val start = 1_700_000_000_000L
    private val due = start + DelayedTransfer.SEVEN_DAYS_MS
    private val first = VettedFirst(scope, "att:1", "orig:ctx", start)
    private val probe = VettedProbe(scope, "unseen:ctx", "Prompt:\n🌱", true)

    @Test
    fun roundTripPreservesPendingCompletedAndGuidedReplayRecords() {
        val pending = checkNotNull(DelayedTransfer.schedule(first, probe))
        val pendingRecord = pending.toRecord()
        val decodedPending = checkNotNull(DelayedTransferCodec.decode(scope, DelayedTransferCodec.encode(pendingRecord)))
        assertEquals(pendingRecord, decodedPending)

        val completed = pending
            .recordGuidedReplay(scope, due, "guided:\n1")
            .submit(scope, due + 50, "  unaided:\n🌱  ", wasUnaided = true)
            .recordGuidedReplay(scope, due + 100, "guided:\n2")
        val completedRecord = completed.toRecord()
        val decodedCompleted = checkNotNull(DelayedTransferCodec.decode(scope, DelayedTransferCodec.encode(completedRecord)))
        assertEquals(completedRecord, decodedCompleted)
        assertEquals("  unaided:\n🌱  ", decodedCompleted.evidence?.originalResponse)
        assertEquals(2, decodedCompleted.guidedReplays.size)
    }

    @Test
    fun ambiguousSeparatorsCannotCrossScopesOrProfilePrefixes() {
        val s1 = Scope("a:b", "c", "r")
        val s2 = Scope("a", "b:c", "r")
        val s3 = Scope("a", "b", "c:r")
        assertNotEquals(DelayedTransferCodec.name(s1), DelayedTransferCodec.name(s2))
        assertNotEquals(DelayedTransferCodec.name(s2), DelayedTransferCodec.name(s3))
        assertFalse(DelayedTransferCodec.name(s1).startsWith(DelayedTransferCodec.prefix("a")))

        val pending = checkNotNull(DelayedTransfer.schedule(first, probe))
        val raw = DelayedTransferCodec.encode(pending.toRecord())
        for (other in listOf(
            Scope("a", "b:req:1", "rev:1"),
            scope.copy(profileId = "other"),
            scope.copy(requestId = "other"),
            scope.copy(revision = "other"),
        )) {
            assertNull(DelayedTransferCodec.decode(other, raw))
        }
    }

    @Test
    fun corruptTruncatedOrInvalidDueTimestampPayloadsAreRejected() {
        val pending = checkNotNull(DelayedTransfer.schedule(first, probe))
        val raw = DelayedTransferCodec.encode(pending.toRecord())
        for (end in raw.indices) {
            assertNull(DelayedTransferCodec.decode(scope, raw.take(end)))
        }
        assertNull(DelayedTransferCodec.decode(scope, raw + "!"))
        assertNull(DelayedTransferCodec.decode(scope, raw.replace("delayed_transfer_v1", "delayed_transfer_v2")))
        // Tampered dueAtEpochMs that mismatches initialQualifyingAtMs + SEVEN_DAYS_MS must fail.
        assertNull(DelayedTransferCodec.decode(scope, raw.replace(due.toString(), (due - 1).toString())))
    }
}
