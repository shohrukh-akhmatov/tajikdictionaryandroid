package com.shohlabs.langlearn.ui.study

import org.junit.Assert.*
import org.junit.Test

class WordGameTransientCardActionTest {
    private val phase = Any()
    private val frame = Any()

    private fun admit(
        currentPhase: Any = phase,
        currentFrame: Any = frame,
        gradeCurrent: Boolean = true,
        mountedCurrent: Boolean = true,
        pending: Boolean = false,
        permittedPhase: Boolean = true,
    ): Boolean = admitsWordGameTransientCardAction(
        phase, currentPhase, frame, currentFrame, gradeCurrent, mountedCurrent, pending, permittedPhase,
    )

    @Test fun onlyCurrentExactMountedCardPhaseAdmitsInteraction() {
        assertTrue(admit())
        assertFalse(admit(currentPhase = Any()))
        assertFalse(admit(currentFrame = Any()))
        assertFalse(admit(gradeCurrent = false))
        assertFalse(admit(mountedCurrent = false))
        assertFalse(admit(pending = true))
        assertFalse(admit(permittedPhase = false))
    }

    @Test fun identicalValuesOnNewPresentationStillCannotAdmitOldCallback() {
        val old = String(charArrayOf('a'))
        val replacement = String(charArrayOf('a'))
        assertEquals(old, replacement)
        assertNotSame(old, replacement)
        assertFalse(admitsWordGameTransientCardAction(old, replacement, frame, frame, true, true, false, true))
        assertFalse(admitsWordGameTransientCardAction(phase, phase, old, replacement, true, true, false, true))
    }
}
