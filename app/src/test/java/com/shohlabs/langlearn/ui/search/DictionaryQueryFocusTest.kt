package com.shohlabs.langlearn.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryQueryFocusTest {
    @Test
    fun privateTodayAcceptsItsOwnClearButNeverAnInterveningLookup() {
        val queries = DictionaryQueryState("I would like to")
        val allowed = PrivateLookupFocus { focus -> focus(); true }
        var scrolls = 0

        val stale = queries.clearForPrivateToday(allowed)
        assertEquals("", queries.query.value)
        queries.replace("water")
        assertFalse(stale.requestIfCurrent { scrolls++ })
        queries.replace("")
        assertFalse(stale.requestIfCurrent { scrolls++ })
        assertEquals(0, scrolls)

        queries.replace("I would like to")
        val fresh = queries.clearForPrivateToday(allowed)
        queries.replace("")
        assertTrue(fresh.requestIfCurrent { scrolls++ })
        assertEquals(1, scrolls)

        queries.replace("I would like to")
        val changedWithinGuard = queries.clearForPrivateToday(PrivateLookupFocus { focus ->
            queries.append('w')
            focus()
            true
        })
        assertFalse(changedWithinGuard.requestIfCurrent { scrolls++ })
        assertEquals("w", queries.query.value)
        assertEquals(1, scrolls)
    }
}
