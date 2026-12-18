package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.domain.model.GrammarItem
import com.shohlabs.langlearn.domain.model.GrammarItemType

/**
 * Pure presentation model for the end-of-session grammar exercise summary.
 */
internal sealed interface GrammarExerciseSummaryState {
    data object NotFinished : GrammarExerciseSummaryState
    data object Invalid : GrammarExerciseSummaryState
    data class UnscoredManualPractice(val items: List<GrammarItem>) : GrammarExerciseSummaryState
    data class Scored(
        val scorePct: Int,
        val correctAuto: Int,
        val totalAuto: Int,
        val passThresholdPct: Int,
        val passed: Boolean,
        val isTest: Boolean,
        val testScope: String,
        val showContinueAnyway: Boolean,
    ) : GrammarExerciseSummaryState
}

/**
 * Evaluates the finished grammar exercise state into either an unscored manual practice summary,
 * a scored auto-graded summary, or a fail-closed invalid/not-finished state.
 */
internal fun evaluateGrammarExerciseSummary(
    finished: Boolean,
    isTest: Boolean,
    testScope: String,
    passMark: Double,
    items: List<GrammarItem>,
    gradedItems: Map<Int, Boolean>,
    priorConsecutiveFails: Int,
): GrammarExerciseSummaryState {
    if (!finished) return GrammarExerciseSummaryState.NotFinished
    if (items.isEmpty()) return GrammarExerciseSummaryState.Invalid

    val autoIndices = items.indices.filter { items[it].type.isAutoGraded }
    if (autoIndices.isEmpty()) {
        val validManualPractice = !isTest &&
            testScope == "practice" &&
            items.all {
                it.type == GrammarItemType.FREE_WRITE &&
                    it.id.isNotBlank() &&
                    it.prompt.isNotBlank()
            }
        return if (validManualPractice) {
            GrammarExerciseSummaryState.UnscoredManualPractice(items)
        } else {
            GrammarExerciseSummaryState.Invalid
        }
    }

    val totalAuto = autoIndices.size
    val correctAuto = autoIndices.count { gradedItems[it] == true }
    val scorePct = (correctAuto * 100) / totalAuto
    val passed = (correctAuto.toDouble() / totalAuto) >= passMark
    val passThresholdPct = (passMark * 100).toInt()
    val showContinueAnyway = testScope == "topic" && !passed && (priorConsecutiveFails + 1) >= 2
    return GrammarExerciseSummaryState.Scored(
        scorePct = scorePct,
        correctAuto = correctAuto,
        totalAuto = totalAuto,
        passThresholdPct = passThresholdPct,
        passed = passed,
        isTest = isTest,
        testScope = testScope,
        showContinueAnyway = showContinueAnyway,
    )
}
