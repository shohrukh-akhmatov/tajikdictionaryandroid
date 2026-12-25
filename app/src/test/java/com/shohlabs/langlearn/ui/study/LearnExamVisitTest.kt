package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnExamVisitTest {
    @Test fun exactVisibleVisitAndPhysicalMountAreBothRequiredAfterUnlock() {
        val original = Any()
        assertTrue(admitsLearnExamAction(original, original, true, true))
        assertFalse(admitsLearnExamAction(original, null, false, true))
        assertFalse(admitsLearnExamAction(original, Any(), true, true)) // away-and-back
        assertFalse(admitsLearnExamAction(original, original, false, true))
        assertFalse(admitsLearnExamAction(original, original, true, false)) // replaced physical store
        assertFalse(admitsLearnExamAction(null, null, true, true))
    }
}
