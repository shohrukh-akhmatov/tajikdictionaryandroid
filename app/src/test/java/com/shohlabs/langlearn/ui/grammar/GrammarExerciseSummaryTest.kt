package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.domain.model.GrammarItem
import com.shohlabs.langlearn.domain.model.GrammarItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarExerciseSummaryTest {

    private fun pinnedP4Item(): GrammarItem = GrammarItem(
        id = "A0-U01-T01-P4-01",
        type = GrammarItemType.FREE_WRITE,
        prompt = "Write 3 sentences using I am / I'm and He is / She is to say your name, your city, and introduce one friend.",
        minWords = 12,
        modelAnswers = listOf("I am Farrukh. I'm from Dushanbe. Malika is my friend and she is a student."),
        rubric = listOf(
            "Uses I am or I'm correctly",
            "Uses He is or She is correctly",
            "Includes name, city, and a friend",
        ),
        focus = listOf("I am", "he is", "she is"),
    )

    private fun autoItem(id: String, type: GrammarItemType = GrammarItemType.MCQ): GrammarItem =
        GrammarItem(id = id, type = type, prompt = "Prompt $id")

    @Test
    fun pinnedP4ManualPracticeReturnsUnscoredManualPractice() {
        val item = pinnedP4Item()
        val state = evaluateGrammarExerciseSummary(
            finished = true,
            isTest = false,
            testScope = "practice",
            passMark = 0.8,
            items = listOf(item),
            gradedItems = emptyMap(),
            priorConsecutiveFails = 0,
        )

        assertTrue(state is GrammarExerciseSummaryState.UnscoredManualPractice)
        val unscored = state as GrammarExerciseSummaryState.UnscoredManualPractice
        assertEquals(listOf(item), unscored.items)
        assertEquals(3, unscored.items.first().rubric.size)
        assertEquals(
            "I am Farrukh. I'm from Dushanbe. Malika is my friend and she is a student.",
            unscored.items.first().modelAnswers.first(),
        )
    }

    @Test
    fun p1GradedPracticeReturnsScoredSummary() {
        val items = listOf(
            autoItem("A0-U01-T01-P1-01", GrammarItemType.MCQ),
            autoItem("A0-U01-T01-P1-02", GrammarItemType.MCQ),
            autoItem("A0-U01-T01-P1-03", GrammarItemType.TRUE_FALSE),
            autoItem("A0-U01-T01-P1-04", GrammarItemType.MATCH),
        )
        val state = evaluateGrammarExerciseSummary(
            finished = true,
            isTest = false,
            testScope = "practice",
            passMark = 0.8,
            items = items,
            gradedItems = mapOf(0 to true, 1 to true, 2 to true, 3 to false),
            priorConsecutiveFails = 0,
        )

        assertEquals(
            GrammarExerciseSummaryState.Scored(
                scorePct = 75,
                correctAuto = 3,
                totalAuto = 4,
                passThresholdPct = 80,
                passed = false,
                isTest = false,
                testScope = "practice",
                showContinueAnyway = false,
            ),
            state,
        )
    }

    @Test
    fun scoredTestEvaluatesPassThresholdAndTopicContinueAnyway() {
        val items = (1..5).map { autoItem("A0-U01-T01-TEST-0$it") }

        val firstFail = evaluateGrammarExerciseSummary(
            finished = true,
            isTest = true,
            testScope = "topic",
            passMark = 0.8,
            items = items,
            gradedItems = mapOf(0 to true, 1 to true, 2 to true, 3 to false, 4 to false),
            priorConsecutiveFails = 0,
        ) as GrammarExerciseSummaryState.Scored
        assertFalse(firstFail.passed)
        assertEquals(60, firstFail.scorePct)
        assertEquals(80, firstFail.passThresholdPct)
        assertFalse(firstFail.showContinueAnyway)

        val secondFail = evaluateGrammarExerciseSummary(
            finished = true,
            isTest = true,
            testScope = "topic",
            passMark = 0.8,
            items = items,
            gradedItems = mapOf(0 to true, 1 to true, 2 to true, 3 to false, 4 to false),
            priorConsecutiveFails = 1,
        ) as GrammarExerciseSummaryState.Scored
        assertFalse(secondFail.passed)
        assertTrue(secondFail.showContinueAnyway)

        val exactPass = evaluateGrammarExerciseSummary(
            finished = true,
            isTest = true,
            testScope = "topic",
            passMark = 0.8,
            items = items,
            gradedItems = mapOf(0 to true, 1 to true, 2 to true, 3 to true, 4 to false),
            priorConsecutiveFails = 2,
        ) as GrammarExerciseSummaryState.Scored
        assertTrue(exactPass.passed)
        assertEquals(80, exactPass.scorePct)
        assertFalse(exactPass.showContinueAnyway)

        val unitFail = evaluateGrammarExerciseSummary(
            finished = true,
            isTest = true,
            testScope = "unit",
            passMark = 0.8,
            items = items,
            gradedItems = mapOf(0 to true, 1 to false, 2 to false, 3 to false, 4 to false),
            priorConsecutiveFails = 2,
        ) as GrammarExerciseSummaryState.Scored
        assertFalse(unitFail.passed)
        assertFalse(unitFail.showContinueAnyway)
    }

    @Test
    fun mixedAutoAndFreeWriteSessionScoresOnlyAutoGradedItems() {
        val items = listOf(
            autoItem("M-01", GrammarItemType.GAP_FILL),
            pinnedP4Item(),
            autoItem("M-02", GrammarItemType.ORDER_WORDS),
        )
        val state = evaluateGrammarExerciseSummary(
            finished = true,
            isTest = false,
            testScope = "practice",
            passMark = 0.8,
            items = items,
            gradedItems = mapOf(0 to true, 1 to true, 2 to true),
            priorConsecutiveFails = 0,
        )

        assertEquals(
            GrammarExerciseSummaryState.Scored(
                scorePct = 100,
                correctAuto = 2,
                totalAuto = 2,
                passThresholdPct = 80,
                passed = true,
                isTest = false,
                testScope = "practice",
                showContinueAnyway = false,
            ),
            state,
        )
    }

    @Test
    fun unfinishedAndEmptySessionsFailClosed() {
        val item = pinnedP4Item()
        assertEquals(
            GrammarExerciseSummaryState.NotFinished,
            evaluateGrammarExerciseSummary(
                finished = false,
                isTest = false,
                testScope = "practice",
                passMark = 0.8,
                items = listOf(item),
                gradedItems = emptyMap(),
                priorConsecutiveFails = 0,
            ),
        )
        assertEquals(
            GrammarExerciseSummaryState.Invalid,
            evaluateGrammarExerciseSummary(
                finished = true,
                isTest = false,
                testScope = "practice",
                passMark = 0.8,
                items = emptyList(),
                gradedItems = emptyMap(),
                priorConsecutiveFails = 0,
            ),
        )
    }

    @Test
    fun malformedManualAndDisallowedUngradedScopesFailClosed() {
        val blankId = pinnedP4Item().copy(id = "   ")
        val blankPrompt = pinnedP4Item().copy(prompt = "")

        assertEquals(
            GrammarExerciseSummaryState.Invalid,
            evaluateGrammarExerciseSummary(
                finished = true,
                isTest = false,
                testScope = "practice",
                passMark = 0.8,
                items = listOf(blankId),
                gradedItems = emptyMap(),
                priorConsecutiveFails = 0,
            ),
        )
        assertEquals(
            GrammarExerciseSummaryState.Invalid,
            evaluateGrammarExerciseSummary(
                finished = true,
                isTest = false,
                testScope = "practice",
                passMark = 0.8,
                items = listOf(blankPrompt),
                gradedItems = emptyMap(),
                priorConsecutiveFails = 0,
            ),
        )
        assertEquals(
            GrammarExerciseSummaryState.Invalid,
            evaluateGrammarExerciseSummary(
                finished = true,
                isTest = false,
                testScope = "unit_review",
                passMark = 0.8,
                items = listOf(pinnedP4Item()),
                gradedItems = emptyMap(),
                priorConsecutiveFails = 0,
            ),
        )
        assertEquals(
            GrammarExerciseSummaryState.Invalid,
            evaluateGrammarExerciseSummary(
                finished = true,
                isTest = true,
                testScope = "practice",
                passMark = 0.8,
                items = listOf(pinnedP4Item()),
                gradedItems = emptyMap(),
                priorConsecutiveFails = 0,
            ),
        )
    }
}
