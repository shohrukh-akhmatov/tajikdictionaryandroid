package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.ProgressiveHintTier
import org.junit.Assert.*
import org.junit.Test

class WordGameProgressiveHintProgressTest {
    private val category = ProgressiveHintTier.CATEGORY
    private val collocation = ProgressiveHintTier.COLLOCATION
    private val form = ProgressiveHintTier.FORM

    @Test
    fun stagesAreSequentialUniqueAndResetPerExercise() {
        val initial = WordGameProgressiveHintProgress()
        assertNull(initial.reveal(collocation, "context", true))
        assertNull(initial.reveal(form, "first letter", true))
        val one = requireNotNull(initial.reveal(category, "noun", true))
        assertEquals(1, one.revealedTier)
        assertNull(one.reveal(category, "noun", true))
        assertNull(one.reveal(form, "first letter", true))
        val two = requireNotNull(one.reveal(collocation, "context", true))
        assertNull(two.reveal(collocation, "context", true))
        val three = requireNotNull(two.reveal(form, "first letter", true))
        assertEquals(3, three.revealedTier)
        assertNull(three.reveal(form, "first letter", true))
        assertFalse(three.canReveal(category))
        assertTrue(WordGameProgressiveHintProgress().canReveal(category))
    }

    @Test
    fun blankClueOrUnadmittedRenderedExerciseNeverAdvances() {
        val initial = WordGameProgressiveHintProgress()
        assertNull(initial.reveal(category, "", true))
        assertNull(initial.reveal(category, "   ", true))
        assertNull(initial.reveal(category, "noun", false))
        assertFalse(initial.assistanceForGrade(false))
        val one = requireNotNull(initial.reveal(category, "noun", true))
        assertNull(one.reveal(collocation, "context", false))
        assertNull(one.reveal(collocation, "", true))
        assertEquals(1, one.revealedTier)
        assertTrue(one.assistanceForGrade(false))
        assertTrue(one.canReveal(collocation))
    }

    @Test
    fun hintAssistanceSurvivesGentlerMultipleChoiceClassification() {
        val initial = WordGameProgressiveHintProgress()
        assertFalse(initial.assistanceForGrade(false))
        assertTrue(initial.assistanceForGrade(true))
        val one = requireNotNull(initial.reveal(category, "noun", true))
        val two = requireNotNull(one.reveal(collocation, "context", true))
        val three = requireNotNull(two.reveal(form, "first letter", true))
        for (progress in listOf(one, two, three)) {
            // Some multiple-choice call sites pass false after a gentler challenge switch.
            assertTrue(progress.assistanceForGrade(false))
            assertTrue(progress.assistanceForGrade(true))
        }
        assertFalse(WordGameProgressiveHintProgress().assistanceForGrade(false))
    }
}
