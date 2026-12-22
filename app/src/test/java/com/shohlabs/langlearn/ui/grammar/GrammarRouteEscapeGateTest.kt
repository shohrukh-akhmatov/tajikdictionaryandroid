package com.shohlabs.langlearn.ui.grammar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarRouteEscapeGateTest {
    @Test fun oldBackCannotPopSuccessorAfterDepartureAndReturn() {
        val gate = GrammarRouteEscapeGate()
        val first = gate.mount()
        assertTrue(gate.isCurrent(first))
        gate.retire()
        assertFalse(gate.consume(first))
        val successor = gate.mount()
        assertFalse(gate.consume(first))
        assertTrue(gate.isCurrent(successor))
        assertTrue(gate.consume(successor))
        assertFalse(gate.consume(successor))
        assertFalse(gate.consume(null))
    }
}
