package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.AnswerCheckResult
import com.shohlabs.langlearn.domain.model.GameRoundItem
import com.shohlabs.langlearn.domain.model.WordGameEngine

/** Ephemeral remaining validated deck. No writer, repository, XP or persisted result. */
internal data class LocalWordPractice(
    private val items: List<GameRoundItem>,
    val index: Int = 0,
    val feedback: Feedback? = null,
) {
    enum class Feedback { CORRECT, INCORRECT, REVEALED }
    val current: GameRoundItem? get() = items.getOrNull(index)
    val canAdvance: Boolean get() = feedback == Feedback.CORRECT || feedback == Feedback.REVEALED

    fun check(input: String): LocalWordPractice {
        val item = current ?: return this
        if (canAdvance || input.isBlank()) return this
        val correct = WordGameEngine.checkTypedAnswer(input.trim(), item.buildTarget, item.acceptedAnswers) == AnswerCheckResult.Exact
        return copy(feedback = if (correct) Feedback.CORRECT else Feedback.INCORRECT)
    }

    fun reveal(): LocalWordPractice = if (current != null && !canAdvance) copy(feedback = Feedback.REVEALED) else this

    fun advance(): LocalWordPractice = if (current != null && canAdvance) copy(index = index + 1, feedback = null) else this
}
