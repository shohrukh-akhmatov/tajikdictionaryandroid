package com.shohlabs.langlearn.ui.reader

import com.shohlabs.langlearn.data.reader.GradedStory
import com.shohlabs.langlearn.data.reader.GradedStoryQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradedReaderLocalSessionTest {
    private fun story(questions: List<GradedStoryQuestion> = listOf(
        GradedStoryQuestion("q1", "Synthetic question", listOf("a", "b"), 0, "fixture"),
        GradedStoryQuestion("q2", "Another fixture", listOf("x", "y"), 1, "fixture"),
    )) = GradedStory("story", "A1", "Fixture", "test", "two tokens", 2,
        emptyList(), questions, emptyList(), emptyList())

    @Test
    fun originalVisitAndImmutableStoryRevisionRequiredForLocalActions() {
        val options = mutableListOf("a", "b")
        val source = story(listOf(GradedStoryQuestion("q", "Prompt", options, 0, "fixture")))
        val frozen = gradedStoryRevision(source)
        val original = Any()
        val successor = Any()
        assertTrue(gradedVisitMatches(original, original, frozen, source, true))
        assertFalse(gradedVisitMatches(original, successor, frozen, source, true))
        assertFalse(gradedVisitMatches(original, null, frozen, source, true))
        assertFalse(gradedVisitMatches(original, original, frozen, source, false))
        assertFalse(gradedVisitMatches(original, original, frozen, source.copy(text = "new revision"), true))
        options[0] = "changed"
        assertEquals("a", frozen.questions.single().options[0])
        assertFalse(gradedVisitMatches(original, original, frozen, source, true))
        assertTrue(gradedVisitMatches(successor, successor, gradedStoryRevision(source), source, true))
    }

    @Test
    fun scoreRequiresCompleteDistinctValidQuestionSetAndExactAnswers() {
        val fixture = story()
        assertTrue(gradedQuestionsValid(fixture))
        assertEquals(100, gradedLocalScore(fixture, mapOf("q1" to 0, "q2" to 1)))
        assertEquals(50, gradedLocalScore(fixture, mapOf("q1" to 0, "q2" to 0)))
        assertEquals(0, gradedLocalScore(fixture, mapOf("q1" to 1, "q2" to 0)))
        assertNull(gradedLocalScore(fixture, mapOf("q1" to 0)))
        assertNull(gradedLocalScore(fixture, mapOf("q1" to 0, "q2" to 1, "stale" to 0)))
        assertNull(gradedLocalScore(fixture, mapOf("q1" to -1, "q2" to 1)))
        assertNull(gradedLocalScore(fixture, mapOf("q1" to 2, "q2" to 1)))
        assertNull(gradedLocalScore(fixture.copy(questions = emptyList()), emptyMap()))
        val q = fixture.questions[0]
        assertFalse(gradedQuestionsValid(fixture.copy(questions = listOf(q, q))))
        assertFalse(gradedQuestionsValid(fixture.copy(questions = listOf(q.copy(answerIndex = 2)))))
        assertFalse(gradedQuestionsValid(fixture.copy(questions = listOf(q.copy(options = listOf("a", "a"))))))
        assertFalse(gradedQuestionsValid(fixture.copy(questions = listOf(q.copy(id = "")))))
        assertFalse(gradedQuestionsValid(fixture.copy(questions = listOf(q.copy(options = listOf("a", ""))))))
    }

    @Test
    fun gradedStoryCannotMountOrdinaryExplainerEvenIfOtherAdmissionLooksCurrent() {
        assertFalse(readerCanPresentSentenceExplainer(storyActive = true))
        assertTrue(readerCanPresentSentenceExplainer(storyActive = false))
    }
}
