package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabularyDetailReadGateTest {
    @Test
    fun pendingLookupCannotBeReplacedWhileWaitingEvenWithAStaleVisit() {
        val gate = VocabularyDetailReadGate()
        val first = checkNotNull(gate.begin())
        assertNotNull(gate.pending)
        assertTrue(gate.owns(first))
        // Visit revocation affects the caller's publication authority, not
        // this physical slot. No new attempt until the actual read returns.
        assertNull(gate.begin())
        gate.finish(Any())
        assertTrue(gate.owns(first))
        assertNull(gate.begin())
        gate.finish(first)
        assertNull(gate.pending)
        val newer = checkNotNull(gate.begin())
        assertFalse(gate.owns(first))
        gate.finish(first)
        assertTrue(gate.owns(newer))
        gate.finish(newer)
        assertNull(gate.pending)
    }
}
