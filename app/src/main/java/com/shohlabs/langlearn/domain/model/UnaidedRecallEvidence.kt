package com.shohlabs.langlearn.domain.model

/**
 * Input modality for a recall or recognition attempt.
 * Used by [RecallEvidenceClassifier] to separate unaided typed production from assisted
 * production and recognition-only exposure (CORE-09).
 */
enum class RecallAttemptMode {
    TYPED_FIRST_ATTEMPT_UNAIDED,
    TYPED_WITH_HINT,
    WORD_BUILDER,
    TYPED_RETRY,
    MULTIPLE_CHOICE,
    FLASHCARD_RECOGNITION,
}

/** Evidence tier derived from a non-blank recall or recognition attempt. */
enum class RecallEvidenceKind {
    UNAIDED_PRODUCTION,
    ASSISTED_PRODUCTION,
    RECOGNITION_ONLY,
}

/**
 * Normalized classification of a single attempt showing whether it qualifies as unaided
 * production or recognition-only evidence.
 */
data class RecallEvidenceClassification(
    val mode: RecallAttemptMode,
    val kind: RecallEvidenceKind,
    val countsTowardUnaidedProduction: Boolean,
    val countsTowardRecognition: Boolean,
)

/**
 * Pure Kotlin classifier that prevents recognition-only or scaffolded attempts (multiple choice,
 * flashcards, hints, word builder, retries) from counting as unaided productive recall.
 */
object RecallEvidenceClassifier {

    /**
     * Classifies an attempt into [RecallEvidenceKind], or returns `null` when [blankInput] is
     * `true` (blank submissions are not qualifying evidence).
     */
    fun classify(
        mode: RecallAttemptMode,
        usedHint: Boolean = false,
        isRetry: Boolean = false,
        blankInput: Boolean = false,
    ): RecallEvidenceClassification? {
        if (blankInput) return null
        val kind = when (mode) {
            RecallAttemptMode.MULTIPLE_CHOICE,
            RecallAttemptMode.FLASHCARD_RECOGNITION,
            -> RecallEvidenceKind.RECOGNITION_ONLY

            RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED ->
                if (!usedHint && !isRetry) {
                    RecallEvidenceKind.UNAIDED_PRODUCTION
                } else {
                    RecallEvidenceKind.ASSISTED_PRODUCTION
                }

            RecallAttemptMode.TYPED_WITH_HINT,
            RecallAttemptMode.WORD_BUILDER,
            RecallAttemptMode.TYPED_RETRY,
            -> RecallEvidenceKind.ASSISTED_PRODUCTION
        }
        return RecallEvidenceClassification(
            mode = mode,
            kind = kind,
            countsTowardUnaidedProduction = kind == RecallEvidenceKind.UNAIDED_PRODUCTION,
            countsTowardRecognition = kind == RecallEvidenceKind.RECOGNITION_ONLY,
        )
    }

    /**
     * Returns `true` if and only if [classifications] contains at least one
     * [RecallEvidenceKind.UNAIDED_PRODUCTION] item.
     */
    fun canSatisfyUnaidedMastery(classifications: Iterable<RecallEvidenceClassification?>): Boolean =
        classifications.any { it?.kind == RecallEvidenceKind.UNAIDED_PRODUCTION }
}

/**
 * Convenience top-level helper delegating to [RecallEvidenceClassifier.canSatisfyUnaidedMastery].
 */
fun canSatisfyUnaidedMastery(classifications: Iterable<RecallEvidenceClassification?>): Boolean =
    RecallEvidenceClassifier.canSatisfyUnaidedMastery(classifications)
