package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnLandingVisitTest {
    @Test
    fun startAndOptionsRequireCurrentResumedVisit() {
        val first = Any()
        val second = Any()
        assertTrue(admitsLearnLandingVisit(first, first, resumed = true))
        assertFalse(admitsLearnLandingVisit(first, first, resumed = false))
        assertFalse(admitsLearnLandingVisit(first, second, resumed = true))
        assertFalse(admitsLearnLandingVisit(first, null, resumed = true))
        assertFalse(admitsLearnLandingVisit(null, null, resumed = true))
        assertTrue(admitsLearnLandingVisit(second, second, resumed = true))
    }
}
