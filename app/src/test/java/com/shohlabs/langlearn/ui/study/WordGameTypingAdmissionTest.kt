package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.ChallengeKind
import com.shohlabs.langlearn.domain.model.GameRoundItem
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import org.junit.Assert.*
import org.junit.Test

class WordGameTypingAdmissionTest {
    @Test fun rawUtf8BudgetAppliesBeforeTrimmingOrNormalization() {
        val ascii = "a".repeat(4_000)
        val cyrillic = "ғ".repeat(2_000)
        val emoji = "🙂".repeat(1_000)
        for (text in listOf(ascii, cyrillic, emoji)) {
            assertTrue(WordGameTypingAdmission.fits(text))
            assertEquals(text, WordGameTypingAdmission.submittedText(text))
            assertFalse(WordGameTypingAdmission.fits(text + "a"))
            assertNull(WordGameTypingAdmission.submittedText(text + "a"))
        }
        assertNull(WordGameTypingAdmission.submittedText(" ".repeat(4_001) + "answer"))
        assertNull(WordGameTypingAdmission.submittedText(" ".repeat(1_000)))
        assertEquals("answer", WordGameTypingAdmission.submittedText(" answer "))
    }

    @Test fun rejectedEditDoesNotReplaceOrSubmitPriorDraftAndSelectionOnlyCannotClearRejection() {
        data class Field(val text: String, val caret: Int)
        val first = WordGameTypingDraft(Field("prior", 5))
        val rejected = first.replace(Field("Ҳ".repeat(2_001), 2_001)) { it.text }
        assertEquals(first.value, rejected.value)
        assertTrue(rejected.rejected)
        assertNull(rejected.submittedText { it.text })
        val selection = rejected.replace(Field("prior", 2)) { it.text }
        assertTrue(selection.rejected)
        assertNull(selection.submittedText { it.text })
        val edited = selection.replace(Field("new", 3)) { it.text }
        assertFalse(edited.rejected)
        assertEquals("new", edited.submittedText { it.text })
        val cleared = WordGameTypingDraft(Field("", 0))
        assertFalse(cleared.rejected)
        assertNull(cleared.submittedText { it.text })
    }

    @Test fun clozeProjectionAndDetailedDiffHaveIndependentBudgets() {
        assertEquals("answer", WordGameTypingAdmission.clozeEcho("answer"))
        assertEquals("_____", WordGameTypingAdmission.clozeEcho(""))
        assertEquals("_____", WordGameTypingAdmission.clozeEcho("字".repeat(1_334)))
        assertTrue(WordGameTypingAdmission.shouldRenderDetailedDiff("a".repeat(256), "ғ".repeat(128)))
        assertFalse(WordGameTypingAdmission.shouldRenderDetailedDiff("a".repeat(257), "ok"))
        assertFalse(WordGameTypingAdmission.shouldRenderDetailedDiff("ok", "🙂".repeat(65)))
    }

    @Test fun actualLocalPracticeNeverEvaluatesOversizedAnswerButAcceptsNormalRetry() {
        val item = GameRoundItem(
            card = WordCardCandidate(1L, Language.TAJIK, "fixture", "answer", null, 100, null, null, null),
            challengeKind = ChallengeKind.TYPING, choices = emptyList(), tiles = emptyList(),
            clozeSentence = null, isNewWord = true, targetAnswer = "answer", buildTarget = "answer",
            acceptedAnswers = listOf("answer"),
        )
        val initial = LocalWordPractice(listOf(item))
        assertSame(initial, initial.check(" ".repeat(4_001) + "answer"))
        assertSame(initial, initial.check("ғ".repeat(2_001)))
        assertNull(initial.feedback)
        assertEquals(LocalWordPractice.Feedback.CORRECT, initial.check(" answer ").feedback)
    }
}
