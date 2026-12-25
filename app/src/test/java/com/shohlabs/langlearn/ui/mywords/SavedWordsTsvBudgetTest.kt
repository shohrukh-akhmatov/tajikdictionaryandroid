package com.shohlabs.langlearn.ui.mywords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedWordsTsvBudgetTest {
    private val header = "headword\tmeaning\tlanguage\tstate\n"

    @Test fun staleRenderedSelectionAndAwayBackRevisionCannotExport() {
        val first = Any()
        val awayBack = Any()
        assertTrue(admitsSavedShareSelection(first, first) { true })
        assertFalse(admitsSavedShareSelection(first, first) { false })
        assertFalse(admitsSavedShareSelection(first, awayBack) { error("stale revision must not adopt the current selection") })
    }

    @Test fun keepsExactAcceptedEncodingAndRejectsWholeOverLimitSelection() {
        assertEquals(header + "word\tmeaning\ten\t\n",
            boundedSavedWordsTsv(sequenceOf(listOf("word", "meaning", "en", ""))))
        val payload = MAX_SAVED_WORD_SHARE_BYTES - header.length - 4
        val exact = boundedSavedWordsTsv(sequenceOf(listOf("a".repeat(payload), "", "", "")))
        assertEquals(MAX_SAVED_WORD_SHARE_BYTES, exact?.toByteArray(Charsets.UTF_8)?.size)
        assertNull(boundedSavedWordsTsv(sequenceOf(listOf("a".repeat(payload + 1), "", "", ""))))
        assertNull(boundedSavedWordsTsv(sequenceOf(listOf("é".repeat(payload / 2 + 1), "", "", ""))))
    }

    @Test fun rejectsWithoutVisitingLaterRowsOrReturningPartialOutput() {
        val rows = sequence {
            yield(listOf("valid", "", "", ""))
            yield(listOf("a".repeat(MAX_SAVED_WORD_SHARE_BYTES + 1), "", "", ""))
            error("rows past the budget must not be visited")
        }
        assertNull(boundedSavedWordsTsv(rows))
    }
}
