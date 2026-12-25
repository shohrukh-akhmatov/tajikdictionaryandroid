package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.AnswerCheckResult
import com.shohlabs.langlearn.domain.model.GameRoundItem
import com.shohlabs.langlearn.domain.model.WordGameEngine

/** Check the raw answer before normalization; separately cap per-character rendering. */
internal object WordGameTypingAdmission {
    const val MAX_UTF8_BYTES = 4_000
    private const val DIFF_UTF8_BYTES = 256

    private fun fits(text: String, limit: Int): Boolean =
        text.length <= limit && text.toByteArray(Charsets.UTF_8).size <= limit

    fun fits(text: String): Boolean = fits(text, MAX_UTF8_BYTES)

    fun submittedText(text: String): String? =
        if (fits(text)) text.trim().takeIf { it.isNotEmpty() } else null

    fun clozeEcho(text: String): String = if (fits(text) && text.isNotEmpty()) text else "_____"

    fun shouldRenderDetailedDiff(typed: String, correct: String): Boolean =
        fits(typed, DIFF_UTF8_BYTES) && fits(correct, DIFF_UTF8_BYTES)
}

/** A rejected edit preserves the last valid value and requires a real edit or explicit Clear. */
internal data class WordGameTypingDraft<T>(val value: T, val rejected: Boolean = false) {
    fun replace(proposed: T, textOf: (T) -> String): WordGameTypingDraft<T> {
        if (!WordGameTypingAdmission.fits(textOf(proposed))) return copy(rejected = true)
        return WordGameTypingDraft(proposed, rejected && textOf(proposed) == textOf(value))
    }

    fun submittedText(textOf: (T) -> String): String? =
        if (rejected) null else WordGameTypingAdmission.submittedText(textOf(value))
}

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
        if (canAdvance) return this
        val submitted = WordGameTypingAdmission.submittedText(input) ?: return this
        val correct = WordGameEngine.checkTypedAnswer(submitted, item.buildTarget, item.acceptedAnswers) == AnswerCheckResult.Exact
        return copy(feedback = if (correct) Feedback.CORRECT else Feedback.INCORRECT)
    }

    fun reveal(): LocalWordPractice = if (current != null && !canAdvance) copy(feedback = Feedback.REVEALED) else this

    fun advance(): LocalWordPractice = if (current != null && canAdvance) copy(index = index + 1, feedback = null) else this
}
