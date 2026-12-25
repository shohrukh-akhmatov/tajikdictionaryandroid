package com.shohlabs.langlearn.domain.model

import org.junit.Assert.*
import org.junit.Test

class SentenceCheckParityTest {
    @Test fun retainsTerminatorRunsTitlesDecimalsAndIncompleteText() {
        assertEquals(listOf("Mr. Lee paid 3.14.", "Did you?", "Yes!", "Wait..."),
            SentenceCheck.sentences("Mr. Lee paid 3.14. Did you? Yes! Wait..."))
        assertEquals(listOf("Really?!", "No…", "Maybe"), SentenceCheck.sentences("Really?!\nNo…\r\nMaybe"))
        assertEquals(listOf("Dr. Smith waits.", "Ms. Jones asks?"), SentenceCheck.sentences("Dr. Smith waits. Ms. Jones asks?"))
        assertEquals(listOf("unfinished thought"), SentenceCheck.sentences("unfinished thought"))
        assertEquals(emptyList<String>(), SentenceCheck.sentences(" 123! \n ... "))
    }

    @Test fun utf8ByteBudgetIsExactWithoutTruncatingText() {
        assertTrue(SentenceCheck.withinBudget("a".repeat(4000)))
        assertFalse(SentenceCheck.withinBudget("a".repeat(4001)))
        assertTrue(SentenceCheck.withinBudget("я".repeat(2000)))
        assertFalse(SentenceCheck.withinBudget("я".repeat(2001)))
        assertTrue(SentenceCheck.withinBudget("😀".repeat(1000)))
        assertFalse(SentenceCheck.withinBudget("😀".repeat(1001)))
    }
}
