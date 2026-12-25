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

    @Test fun freshReopenConsumesOnlyTheExactCurrentEscape() {
        val gate = GrammarRouteEscapeGate()
        val old = gate.mount()
        gate.retire()
        val current = gate.mount()
        var dispatched = 0
        assertFalse(gate.dispatchReopen(old) { dispatched++; true })
        assertTrue(dispatched == 0)
        assertFalse(gate.dispatchReopen(current) { dispatched++; false })
        assertTrue(gate.isCurrent(current))
        assertTrue(gate.dispatchReopen(current) { dispatched++; true })
        assertFalse(gate.isCurrent(current))
        assertFalse(gate.dispatchReopen(current) { dispatched++; true })
        assertTrue(dispatched == 2)
    }

    @Test fun reopeningCannotRetireASuccessorMountedDuringDispatch() {
        val gate = GrammarRouteEscapeGate()
        val old = gate.mount()
        var successor: Any? = null
        assertTrue(gate.dispatchReopen(old) {
            successor = gate.mount()
            true
        })
        assertTrue(gate.isCurrent(successor))
        assertFalse(gate.isCurrent(old))
    }
}
