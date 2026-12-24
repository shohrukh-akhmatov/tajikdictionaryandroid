package com.shohlabs.langlearn.ui.duels

import com.shohlabs.langlearn.ui.duels.RankedQueueLeaseBook.Phase
import org.junit.Assert.*
import org.junit.Test

class RankedQueueLeaseBookTest {
    private fun key(id: String = "gen1", timer: String = "per_turn_30s", championship: Boolean = false) =
        RankedQueueKey(id, "en", timer, "classic", "", championship)

    @Test fun exactGenerationAndMonotonicCap() {
        val book = RankedQueueLeaseBook<String>()
        val first = key()
        assertTrue(book.begin(first, "owner", 1000))
        val search = book.current(first)!!.attempt
        assertFalse(book.begin(key("other"), "owner", 1001))
        assertFalse(book.waiting(first, search, key(timer = "per_turn_60s"), 1001))
        assertTrue(book.waiting(first, search, first, 1001))
        assertSame(search, book.current(first)!!.attempt)
        assertTrue(book.canObserve(first, 60999))
        assertFalse(book.canObserve(first, 61000))
        assertFalse(book.canObserve(first, 999))
        assertFalse(book.matched(first, search, first, 61000))
        val cancel = book.beginCancel(first, search)!!
        assertNotSame(search, cancel)
        assertNull(book.beginCancel(first, search))
        assertFalse(book.matched(first, search, first, 2000))
        assertFalse(book.cleared(first, cancel, key("other")))
        assertTrue(book.cleared(first, cancel, first))
        assertTrue(book.begin(key("other"), "owner", 61001))
    }

    @Test fun uncertainExitRetainsExactLeaseUntilExplicitSameOwnerRecovery() {
        val book = RankedQueueLeaseBook<String>()
        val first = key(championship = true)
        assertTrue(book.begin(first, "A", 1000))
        val search = book.current(first)!!.attempt
        assertTrue(book.unknown(first, search, Phase.STARTING, Phase.WAITING))
        assertFalse(book.canObserve(first, 2000))
        assertNull(book.beginCancel(first, search))
        assertFalse(book.begin(key("B"), "B", 100000))
        assertNull(book.beginRecovery("B"))
        assertEquals(first, book.beginRecovery("A"))
        val recovery = book.current(first)!!.attempt
        assertNotSame(search, recovery)
        assertNull(book.beginRecovery("A"))
        assertFalse(book.cleared(first, recovery, key(championship = false)))
        assertTrue(book.unknown(first, recovery, Phase.RECOVERING))
        assertEquals(first, book.beginRecovery("A"))
        val nextRecovery = book.current(first)!!.attempt
        assertNotSame(recovery, nextRecovery)
        assertTrue(book.cleared(first, nextRecovery, first))
        assertTrue(book.begin(key("new"), "B", 100001))
        assertFalse(book.cleared(first, nextRecovery, first))
    }

    @Test fun exactMatchWinsOnlyBeforeCancel() {
        val book = RankedQueueLeaseBook<String>()
        val first = key()
        assertTrue(book.begin(first, "A", 0))
        val search = book.current(first)!!.attempt
        assertFalse(book.matched(first, search, key(timer = "per_turn_60s"), 1))
        assertTrue(book.matched(first, search, first, 1))
        assertNull(book.beginCancel(first, search))
        assertTrue(book.begin(key("next"), "A", 2))
        assertFalse(book.matched(first, search, first, 3))
    }

    @Test fun eventTimeCancelReservationWinsAndUnknownTimeoutNeverClearsLateReply() {
        val book = RankedQueueLeaseBook<String>()
        val first = key()
        assertTrue(book.begin(first, "A", 1000))
        val search = book.current(first)!!.attempt
        assertTrue(book.waiting(first, search, first, 1001))
        // Stop tap reserves cancelling before any asynchronous reply.
        val cancel = book.beginCancel(first, search)!!
        assertFalse(book.matched(first, search, first, 1002))
        assertFalse(book.canObserve(first, 1002))
        // Local reply timeout is not remote clearance.
        assertTrue(book.unknown(first, cancel, Phase.CANCELLING))
        assertFalse(book.cleared(first, cancel, first))
        assertFalse(book.begin(key("new"), "A", 1003))
        assertEquals(first, book.beginRecovery("A"))
        assertTrue(book.cleared(first, book.current(first)!!.attempt, first))
    }

    @Test fun lateSearchCatchAndDisposeCannotRetireParallelCancelOrSameKeyRecovery() {
        val book = RankedQueueLeaseBook<String>()
        val first = key()
        assertTrue(book.begin(first, "A", 0))
        val search = book.current(first)!!.attempt
        assertTrue(book.waiting(first, search, first, 1))
        val cancel = book.beginCancel(first, search)!!
        // A late enqueue/observe catch or disposal still carries search owner token.
        assertFalse(book.unknown(first, search, Phase.STARTING, Phase.WAITING, Phase.CANCELLING))
        assertFalse(book.cleared(first, search, first))
        assertTrue(book.owns(first, cancel, Phase.CANCELLING))
        assertTrue(book.unknown(first, cancel, Phase.CANCELLING))
        assertEquals(first, book.beginRecovery("A"))
        val recovery = book.current(first)!!.attempt
        assertFalse(book.unknown(first, search, Phase.STARTING, Phase.WAITING))
        assertFalse(book.unknown(first, cancel, Phase.CANCELLING))
        assertFalse(book.cleared(first, cancel, first))
        assertFalse(book.matched(first, search, first, 2))
        assertTrue(book.owns(first, recovery, Phase.RECOVERING))
        assertTrue(book.cleared(first, recovery, first))
    }

    @Test fun lateRecoveryTimeoutAndReceiptCannotRetireNewAttemptOnSameKey() {
        val book = RankedQueueLeaseBook<String>()
        val first = key()
        assertTrue(book.begin(first, "A", 1))
        val search = book.current(first)!!.attempt
        assertTrue(book.unknown(first, search, Phase.STARTING, Phase.WAITING))
        assertEquals(first, book.beginRecovery("A"))
        val oldRecovery = book.current(first)!!.attempt
        assertTrue(book.unknown(first, oldRecovery, Phase.RECOVERING))
        assertEquals(first, book.beginRecovery("A"))
        val newRecovery = book.current(first)!!.attempt
        assertFalse(book.unknown(first, oldRecovery, Phase.RECOVERING))
        assertFalse(book.cleared(first, oldRecovery, first))
        assertTrue(book.owns(first, newRecovery, Phase.RECOVERING))
        assertTrue(book.cleared(first, newRecovery, first))
    }
}
