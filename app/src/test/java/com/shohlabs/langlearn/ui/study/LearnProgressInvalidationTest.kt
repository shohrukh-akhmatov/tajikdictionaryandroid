package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.user.WordGameSourceInvalidation
import org.junit.Assert.*
import org.junit.Test

class LearnProgressInvalidationTest {
    @Test fun signalMustNameExactMountedWitness() {
        val witness = Any()
        val replacement = Any()
        val signal = WordGameSourceInvalidation(witness)
        assertTrue(admitsProgressInvalidation(signal, witness))
        assertFalse(admitsProgressInvalidation(signal, replacement))
        assertFalse(admitsProgressInvalidation(signal, null))
        assertFalse(admitsProgressInvalidation(null, witness))
        assertFalse(admitsProgressInvalidation(null, null))
    }

    @Test fun freshSameMountSignalInvalidatesPreviousReadAndCannotRemintVisit() {
        val gate = ProgressReadGate<WordGameSourceInvalidation?>()
        val visit = gate.mount()
        val witness = Any()
        val first = WordGameSourceInvalidation(witness)
        val changed = WordGameSourceInvalidation(witness)
        val request = requireNotNull(gate.begin(visit, first))
        assertTrue(gate.admits(request, first))
        assertFalse(gate.admits(request, changed))
        val next = requireNotNull(gate.begin(visit, changed))
        assertFalse(gate.admits(request, first))
        assertTrue(gate.admits(next, changed))
        gate.retire()
        assertFalse(gate.admits(next, changed))
        assertNull(gate.begin(visit, changed))
    }
}
