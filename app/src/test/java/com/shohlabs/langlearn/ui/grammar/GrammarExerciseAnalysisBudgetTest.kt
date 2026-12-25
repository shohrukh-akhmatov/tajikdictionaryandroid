package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.domain.model.GrammarItem
import com.shohlabs.langlearn.domain.model.GrammarItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarExerciseAnalysisBudgetTest {
    @Test fun exactUtf8BoundaryAndFullEditableDraft() {
        for (text in listOf("a".repeat(4_000), "ӣ".repeat(2_000), "🙂".repeat(1_000))) {
            assertEquals(4_000, text.toByteArray(Charsets.UTF_8).size)
            assertTrue(GrammarExerciseAnalysisBudget.fitsSubmitted(text))
            assertFalse(GrammarExerciseAnalysisBudget.fitsSubmitted(text + "x"))
        }
        val huge = " ".repeat(100_000)
        assertFalse(GrammarExerciseAnalysisBudget.fitsAnalysis(GrammarItemType.FREE_WRITE, huge, emptyList(), emptyMap()))
        assertEquals(100_000, huge.length)
        val corrected = "Dilnoza is an engineer in Tashkent."
        assertTrue(GrammarExerciseAnalysisBudget.fitsAnalysis(GrammarItemType.ERROR_CORRECTION,
            corrected, emptyList(), emptyMap()))
        assertTrue(GrammarExerciseAnalysisBudget.fitsAnalysis(GrammarItemType.FREE_WRITE,
            huge.take(4_000), emptyList(), emptyMap()))
    }

    @Test fun allGapBlanksShareBudgetIncludingSeparatorsAndRawWhitespace() {
        val left = "a".repeat(1_998)
        val right = "б".repeat(999) + "x"
        val item = GrammarItem("gap", GrammarItemType.GAP_FILL, "prompt")
        val blanks = listOf(left, right)
        val submitted = buildSubmittedAnswer(item, "", blanks, emptyMap())
        assertEquals(4_000, submitted.toByteArray(Charsets.UTF_8).size)
        assertTrue(GrammarExerciseAnalysisBudget.fitsAnalysis(item.type, "", blanks, emptyMap()))
        assertFalse(GrammarExerciseAnalysisBudget.fitsAnalysis(item.type, "", listOf(left, right + " "), emptyMap()))
        assertFalse(GrammarExerciseAnalysisBudget.fitsAnalysis(item.type, "", listOf("x".repeat(4_000), ""), emptyMap()))
        assertTrue(GrammarExerciseAnalysisBudget.fitsAnalysis(item.type, "", listOf("", "", "", ""), emptyMap()))
        // The rejected trailing space remains in the editable raw input even
        // though the existing submitted representation would trim it.
        assertEquals(submitted, buildSubmittedAnswer(item, "", listOf(left, right + " "), emptyMap()))
    }

    @Test fun matchingPairsUseActualPersistedSeparatorsAndAggregate() {
        val item = GrammarItem("match", GrammarItemType.MATCH, "prompt")
        val value = "x".repeat(1_994)
        val pairs = linkedMapOf("b" to value, "a" to value)
        assertEquals(4_000, buildSubmittedAnswer(item, "", emptyList(), pairs).toByteArray(Charsets.UTF_8).size)
        assertTrue(GrammarExerciseAnalysisBudget.fitsAnalysis(item.type, "", emptyList(), pairs))
        assertFalse(GrammarExerciseAnalysisBudget.fitsAnalysis(item.type, "", emptyList(), mapOf("a" to value + "x", "b" to value)))
    }

    @Test fun diagnosticsRetainExactSubmittedTextAndOnlyKnownConfidence() {
        val answer = "ӣ".repeat(2_000)
        assertEquals(answer, GrammarExerciseAnalysisBudget.diagnosticActualText(answer, null))
        for (confidence in listOf("certain", "unsure", "guessed")) {
            val actual = requireNotNull(GrammarExerciseAnalysisBudget.diagnosticActualText(answer, confidence))
            assertEquals("$answer [$confidence]", actual)
            assertTrue(GrammarExerciseAnalysisBudget.fitsDiagnostic(actual))
        }
        assertNull(GrammarExerciseAnalysisBudget.diagnosticActualText(answer + "x", null))
        assertNull(GrammarExerciseAnalysisBudget.diagnosticActualText(answer, "unknown"))
        assertFalse(GrammarExerciseAnalysisBudget.fitsDiagnostic("x".repeat(4_011)))
    }

    @Test fun currentAuthoredNinetyWordWritingPromptRemainsUsable() {
        val text = List(95) { "practical" }.joinToString(" ")
        assertTrue(text.split(" ").size >= 90)
        assertTrue(GrammarExerciseAnalysisBudget.fitsAnalysis(GrammarItemType.FREE_WRITE, text, emptyList(), emptyMap()))
        assertTrue(GrammarExerciseAnalysisBudget.fitsSubmitted(text))
    }
}
