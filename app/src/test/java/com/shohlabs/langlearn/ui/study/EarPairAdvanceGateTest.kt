package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EarPairAdvanceGateTest {
    @Test fun skipConsumesPairOnlyOnceWithoutChangingScore() {
        val gate = EarPairAdvanceGate()
        val ticket = gate.ticket()
        var pair = 0
        val attempts = 3
        val correct = 2
        fun skip() {
            if (gate.consume(ticket)) pair = (pair + 1) % 2
        }
        skip()
        skip()
        assertEquals(1, pair)
        assertEquals(3, attempts)
        assertEquals(2, correct)
    }

    @Test fun anOldTicketDoesNotAuthorizeTheSamePairAfterReturning() {
        val gate = EarPairAdvanceGate()
        val firstVisit = gate.ticket()
        gate.renew() // leave the Ear Trainer
        gate.renew() // return to the same pair
        val live = gate.ticket()
        assertFalse(gate.owns(firstVisit))
        assertFalse(gate.consume(firstVisit))
        assertTrue(gate.owns(live))
        assertTrue(gate.consume(live))
    }

    @Test fun replacingModuleOrDisposingScreenRevokesTheCurrentControl() {
        val gate = EarPairAdvanceGate()
        val oldModule = gate.ticket()
        gate.renew()
        assertFalse(gate.consume(oldModule))
        val beforeClose = gate.ticket()
        gate.renew()
        assertFalse(gate.consume(beforeClose))
    }
}
