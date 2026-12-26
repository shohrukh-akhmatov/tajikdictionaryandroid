package com.shohlabs.langlearn.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineAccountDisplayTest {
    @Test fun storedAccountNeverImpliesConnectedAndPendingTakesPrecedence() {
        assertEquals(OnlineAccountDisplay.NO_ACCOUNT, onlineAccountDisplay(false, false))
        assertEquals(OnlineAccountDisplay.HELD, onlineAccountDisplay(true, false))
        assertEquals(OnlineAccountDisplay.PENDING, onlineAccountDisplay(true, true))
        assertEquals(OnlineAccountDisplay.PENDING, onlineAccountDisplay(false, true))
    }
}
