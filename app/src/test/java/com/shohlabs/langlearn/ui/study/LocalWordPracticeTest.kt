package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.ChallengeKind
import com.shohlabs.langlearn.domain.model.GameRoundItem
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import org.junit.Assert.*
import org.junit.Test

class LocalWordPracticeTest {
    private fun item(id: Long, headword: String, answer: String) = GameRoundItem(
        card = WordCardCandidate(id, Language.TAJIK, headword, answer, null, 100, null, null, null),
        challengeKind = ChallengeKind.TYPING, choices = emptyList(), tiles = emptyList(),
        clozeSentence = null, isNewWord = true, targetAnswer = answer, buildTarget = answer,
        acceptedAnswers = listOf(answer),
    )

    @Test fun localDeckChecksRevealsAndAdvancesOnlyAfterFeedback() {
        val book = item(1L, "китоб", "book")
        val home = item(2L, "хона", "home")
        val initial = LocalWordPractice(listOf(book, home))
        assertSame(book, initial.current)
        assertSame(initial, initial.advance())
        assertSame(initial, initial.check(" "))
        val wrong = initial.check("house")
        assertEquals(LocalWordPractice.Feedback.INCORRECT, wrong.feedback)
        assertSame(wrong, wrong.advance())
        val correct = wrong.check(" Book ")
        assertEquals(LocalWordPractice.Feedback.CORRECT, correct.feedback)
        assertSame(correct, correct.check("wrong"))
        val second = correct.advance()
        assertSame(home, second.current)
        assertNull(second.feedback)
        val revealed = second.reveal()
        assertEquals(LocalWordPractice.Feedback.REVEALED, revealed.feedback)
        val completed = revealed.advance()
        assertNull(completed.current)
        assertSame(completed, completed.advance())
        assertSame(completed, completed.reveal())
        assertSame(book, initial.current)
        assertNull(initial.feedback)
    }
}
