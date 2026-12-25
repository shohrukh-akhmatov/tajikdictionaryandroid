package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WritingStudioAnalysisBudgetTest {
    @Test fun exactUtf8BoundaryAndMultilingualInput() {
        val limit = WritingStudioAnalysisBudget.MAX_UTF8_BYTES
        assertEquals(4_000, limit)
        assertTrue(WritingStudioAnalysisBudget.admits("a".repeat(limit)))
        assertFalse(WritingStudioAnalysisBudget.admits("a".repeat(limit + 1)))
        assertTrue(WritingStudioAnalysisBudget.admits("ӣ".repeat(2_000)))
        assertFalse(WritingStudioAnalysisBudget.admits("ӣ".repeat(2_000) + "a"))
        assertTrue(WritingStudioAnalysisBudget.admits("😀".repeat(1_000)))
        assertFalse(WritingStudioAnalysisBudget.admits("😀".repeat(1_000) + "a"))
    }

    @Test fun shorteningAFullPasteReAdmitsWithoutTruncationOrMutation() {
        val fullPaste = "A".repeat(4_000) + "ӣ"
        assertFalse(WritingStudioAnalysisBudget.admits(fullPaste))
        assertEquals(4_001, fullPaste.length)
        assertEquals("ӣ", fullPaste.takeLast(1))
        val edited = fullPaste.dropLast(1)
        assertTrue(WritingStudioAnalysisBudget.admits(edited))
        assertEquals(4_001, fullPaste.length)
        assertTrue(WritingStudioAnalysisBudget.admits(""))
    }

    @Test fun longInputGuardAgreesWithExistingSentenceCheckByteRule() {
        val samples = listOf("", "a".repeat(4_000), "a".repeat(4_001),
            "你好".repeat(667), "😀".repeat(1_001), "a".repeat(3_998) + "ӣ",
            "a".repeat(3_999) + "ӣ", "abc".repeat(30_000))
        for (sample in samples) {
            assertEquals(sample.toByteArray(Charsets.UTF_8).size <= 4_000,
                WritingStudioAnalysisBudget.admits(sample))
        }
    }
}
