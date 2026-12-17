package com.shohlabs.langlearn.ui.today

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayActionLayoutTest {
    @Test fun compactContentUsesTheWholeRow() {
        assertTrue(todayActionsUseFullWidth(320f, 1f))
        assertTrue(todayActionsUseFullWidth(359.5f, 1f))
        assertFalse(todayActionsUseFullWidth(360f, 1f))
    }

    @Test fun enlargedTextExpandsRowsRegardlessOfAvailableWidth() {
        assertTrue(todayActionsUseFullWidth(480f, 1.3f))
        assertTrue(todayActionsUseFullWidth(720f, 2f))
        assertFalse(todayActionsUseFullWidth(720f, 1.29f))
    }
}
