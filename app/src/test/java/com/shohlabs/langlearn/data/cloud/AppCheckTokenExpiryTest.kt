package com.shohlabs.langlearn.data.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppCheckTokenExpiryTest {
    @Test
    fun onlyTokenWithRequiredMarginIsUsable() {
        val now = 1_000_000L
        assertEquals("token", usableAppCheckToken("token", now + 120_001L, now, 120_000L))
        assertNull(usableAppCheckToken("token", now + 120_000L, now, 120_000L))
        assertEquals("token", usableAppCheckToken("token", now + 60_001L, now, 60_000L))
        assertNull(usableAppCheckToken("token", now + 60_000L, now, 60_000L))
        assertNull(usableAppCheckToken("token", now - 1L, now, 60_000L))
        assertNull(usableAppCheckToken("token", 0L, now, 60_000L))
        assertNull(usableAppCheckToken("token", Long.MIN_VALUE, now, 60_000L))
        assertNull(usableAppCheckToken(" ", now + 180_000L, now, 60_000L))
        assertNull(usableAppCheckToken(null, now + 180_000L, now, 60_000L))
        assertNull(usableAppCheckToken("token", Long.MAX_VALUE, Long.MAX_VALUE - 1L, 60_000L))
    }
}
