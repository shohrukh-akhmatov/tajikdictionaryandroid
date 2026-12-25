package com.shohlabs.langlearn.ui.search

import com.shohlabs.langlearn.data.dictionary.DictionarySearchBudget
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionarySearchBudgetTest {
    @Test fun acceptsExactUtf8LimitAndRejectsOversizedUnicode() {
        assertTrue(DictionarySearchBudget.admits("x".repeat(4000)))
        assertFalse(DictionarySearchBudget.admits("x".repeat(4001)))
        assertTrue(DictionarySearchBudget.admits("é".repeat(2000)))
        assertFalse(DictionarySearchBudget.admits("é".repeat(2001)))
        assertFalse(DictionarySearchBudget.admits(" ".repeat(5000)))
    }
    @Test fun oversizedEditorRetainsItsValueAndShorterEditDispatches() {
        val oversized = "é".repeat(2001)
        assertFalse(shouldDispatchSearchText(oversized, oversized))
        assertTrue(shouldDispatchSearchText(oversized, oversized.dropLast(1)))
        assertTrue(DictionarySearchBudget.admits(oversized.dropLast(1)))
    }
}
