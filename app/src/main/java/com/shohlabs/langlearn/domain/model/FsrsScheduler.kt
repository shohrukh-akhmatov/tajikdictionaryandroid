package com.shohlabs.langlearn.domain.model

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

enum class FsrsRating(val grade: Int) {
    AGAIN(1),
    HARD(2),
    GOOD(3),
    EASY(4),
}

enum class VocabState(val code: String) {
    NEW("NEW"),
    LEARNING("LEARNING"),
    REVIEW("REVIEW"),
    RELEARNING("RELEARNING"),
    KNOWN("KNOWN"),
    SUSPENDED("SUSPENDED");

    companion object {
        fun fromCode(code: String?): VocabState =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: LEARNING
    }
}

enum class LearningSkill {
    RECOGNITION,
    MEANING_RECALL,
    CONTEXT,
    PRODUCTION,
    LISTENING,
}

enum class ConfidenceLevel { CERTAIN, UNSURE, GUESSED }

data class FsrsState(
    val stabilityDays: Double = 0.0,
    val difficulty: Double = 5.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val vocabState: VocabState = VocabState.NEW,
    val recognitionReps: Int = 0,
    val productionReps: Int = 0,
    val contextReps: Int = 0,
    val listeningReps: Int = 0,
    val formReps: Int = 0,
    val collocationReps: Int = 0,
    val calibratedGuesses: Int = 0,
    val overconfidentErrors: Int = 0,
)

data class FsrsReviewResult(
    val state: FsrsState,
    val intervalDays: Int,
    val nextReviewAtMs: Long,
)

/**
 * Deterministic FSRS v4.5 spaced-repetition scheduler shared in design across Android, iOS & Python.
 * Matches `shared/spec/fsrs_vectors.json`.
 */
object FsrsScheduler {
    const val VERSION = "fsrs-4.5"
    const val DAY_MS = 86_400_000L
    const val DEFAULT_REQUEST_RETENTION = 0.9
    private const val FACTOR = 19.0 / 81.0
    private const val DECAY = -0.5

    val WEIGHTS = doubleArrayOf(
        0.4872, 1.4003, 3.7145, 13.8206, 5.1618, 1.2298, 0.8975, 0.031,
        1.6474, 0.1367, 1.0461, 2.1072, 0.0793, 0.3246, 1.587, 0.2272, 2.8755,
    )

    private fun clamp(x: Double, lo: Double, hi: Double): Double = max(lo, minOf(hi, x))

    fun initStability(rating: FsrsRating): Double = max(0.1, WEIGHTS[rating.grade - 1])

    fun initDifficulty(rating: FsrsRating): Double =
        clamp(WEIGHTS[4] - exp(WEIGHTS[5] * (rating.grade - 1)) + 1.0, 1.0, 10.0)

    /**
     * Maps an interactive game outcome to an [FsrsRating] without inflating fast answers to [FsrsRating.EASY]
     * (PRODUCT_VISION_AND_FEATURE_SPEC.md §29.3: response time is never treated as mastery in isolation).
     */
    fun ratingForGameOutcome(
        isCorrect: Boolean,
        usedHintOrNearMiss: Boolean,
        wasRetriedInRound: Boolean,
        explicitOverride: FsrsRating? = null,
    ): FsrsRating = explicitOverride ?: when {
        !isCorrect -> FsrsRating.AGAIN
        usedHintOrNearMiss || wasRetriedInRound -> FsrsRating.HARD
        else -> FsrsRating.GOOD
    }

    fun retrievability(stabilityDays: Double, elapsedDays: Double): Double {
        if (stabilityDays <= 0.0) return 0.0
        if (elapsedDays <= 0.0) return 1.0
        return (1.0 + FACTOR * elapsedDays / stabilityDays).pow(DECAY)
    }

    fun nextInterval(stabilityDays: Double, requestRetention: Double = DEFAULT_REQUEST_RETENTION): Int {
        val ivl = (stabilityDays / FACTOR) * (requestRetention.pow(1.0 / DECAY) - 1.0)
        return max(1, ivl.roundToInt())
    }

    private fun nextDifficulty(d: Double, rating: FsrsRating): Double {
        val nextD = d - WEIGHTS[6] * (rating.grade - 3)
        val d4 = initDifficulty(FsrsRating.EASY)
        return clamp(WEIGHTS[7] * d4 + (1.0 - WEIGHTS[7]) * nextD, 1.0, 10.0)
    }

    private fun nextRecallStability(d: Double, s: Double, r: Double, rating: FsrsRating): Double {
        val hardPenalty = if (rating == FsrsRating.HARD) WEIGHTS[15] else 1.0
        val easyBonus = if (rating == FsrsRating.EASY) WEIGHTS[16] else 1.0
        return max(
            0.1,
            s * (
                exp(WEIGHTS[8]) *
                    (11.0 - d) *
                    s.pow(-WEIGHTS[9]) *
                    (exp((1.0 - r) * WEIGHTS[10]) - 1.0) *
                    hardPenalty *
                    easyBonus + 1.0
                ),
        )
    }

    private fun nextForgetStability(d: Double, s: Double, r: Double): Double =
        max(
            0.1,
            WEIGHTS[11] *
                d.pow(-WEIGHTS[12]) *
                ((s + 1.0).pow(WEIGHTS[13]) - 1.0) *
                exp((1.0 - r) * WEIGHTS[14]),
        )

    fun review(
        current: FsrsState,
        rating: FsrsRating,
        elapsedDays: Double,
        nowMs: Long,
        skill: LearningSkill = LearningSkill.RECOGNITION,
        requestRetention: Double = DEFAULT_REQUEST_RETENTION,
        isCollocation: Boolean = false,
        isFormPrompt: Boolean = false,
        confidence: ConfidenceLevel? = null
    ): FsrsReviewResult {
        val s: Double
        val d: Double
        val reps: Int
        val lapses: Int
        val intervalDays: Int

        // Handle confidence calibration modifiers per §29.5
        val finalRating = if (confidence != null) {
            when {
                rating != FsrsRating.AGAIN && confidence == ConfidenceLevel.GUESSED -> FsrsRating.HARD // Downgrade correct guesses
                else -> rating
            }
        } else {
            rating
        }

        if (current.reps == 0) {
            s = initStability(finalRating)
            d = initDifficulty(finalRating)
            reps = if (finalRating == FsrsRating.AGAIN) 0 else 1
            lapses = if (finalRating == FsrsRating.AGAIN) maxOf(1, current.lapses + 1) else 0
            intervalDays = if (finalRating == FsrsRating.AGAIN) 0 else nextInterval(s, requestRetention)
        } else {
            val r = retrievability(current.stabilityDays, elapsedDays)
            d = nextDifficulty(current.difficulty, finalRating)
            if (finalRating == FsrsRating.AGAIN) {
                s = nextForgetStability(current.difficulty, current.stabilityDays, r)
                reps = current.reps
                lapses = current.lapses + 1
                intervalDays = 0
            } else {
                s = nextRecallStability(current.difficulty, current.stabilityDays, r, finalRating)
                reps = current.reps + 1
                lapses = current.lapses
                intervalDays = nextInterval(s, requestRetention)
            }
        }

        val recReps = current.recognitionReps + if (rating != FsrsRating.AGAIN && (skill == LearningSkill.RECOGNITION || skill == LearningSkill.MEANING_RECALL)) 1 else 0
        val prodReps = current.productionReps + if (rating != FsrsRating.AGAIN && skill == LearningSkill.PRODUCTION) 1 else 0
        val ctxReps = current.contextReps + if (rating != FsrsRating.AGAIN && skill == LearningSkill.CONTEXT) 1 else 0
        val lstReps = current.listeningReps + if (rating != FsrsRating.AGAIN && skill == LearningSkill.LISTENING) 1 else 0
        
        val frmReps = current.formReps + if (rating != FsrsRating.AGAIN && (isFormPrompt || skill == LearningSkill.PRODUCTION)) 1 else 0
        val colReps = current.collocationReps + if (rating != FsrsRating.AGAIN && (isCollocation || skill == LearningSkill.CONTEXT)) 1 else 0
        val calGuesses = current.calibratedGuesses + if (rating != FsrsRating.AGAIN && confidence == ConfidenceLevel.GUESSED) 1 else 0
        val overErrors = current.overconfidentErrors + if (rating == FsrsRating.AGAIN && confidence == ConfidenceLevel.CERTAIN) 1 else 0

        // Recognition != Production: reaching KNOWN requires production or context demonstration + >= 21d stability.
        val nextVocabState = when {
            current.vocabState == VocabState.SUSPENDED -> VocabState.SUSPENDED
            finalRating == FsrsRating.AGAIN -> if (current.reps > 0) VocabState.RELEARNING else VocabState.LEARNING
            s >= 21.0 && (prodReps >= 1 || ctxReps >= 1) -> VocabState.KNOWN
            s >= 4.0 && reps >= 2 -> VocabState.REVIEW
            else -> VocabState.LEARNING
        }

        val nextMs = if (intervalDays == 0) nowMs + 10 * 60_000L else nowMs + intervalDays * DAY_MS
        return FsrsReviewResult(
            state = FsrsState(
                stabilityDays = s,
                difficulty = d,
                reps = reps,
                lapses = lapses,
                vocabState = nextVocabState,
                recognitionReps = recReps,
                productionReps = prodReps,
                contextReps = ctxReps,
                listeningReps = lstReps,
                formReps = frmReps,
                collocationReps = colReps,
                calibratedGuesses = calGuesses,
                overconfidentErrors = overErrors,
            ),
            intervalDays = intervalDays,
            nextReviewAtMs = nextMs,
        )
    }

    /** Converts legacy SM-2 state to initial FSRS v4.5 state without losing learned intervals. */
    fun fromLegacySm2(
        repetitions: Int,
        intervalDays: Int,
        easeFactor: Double,
        lapses: Int,
        stabilityDays: Double = 0.0,
    ): FsrsState {
        val effStability = when {
            stabilityDays > 0.0 -> stabilityDays
            intervalDays > 0 -> intervalDays.toDouble()
            repetitions > 0 -> 1.5
            else -> 0.0
        }
        val mappedDiff = clamp(10.0 - ((easeFactor - 1.3) / (2.8 - 1.3)) * 8.0, 1.0, 10.0)
        val vocabState = when {
            repetitions == 0 && lapses == 0 -> VocabState.NEW
            lapses > 0 && effStability < 4.0 -> VocabState.RELEARNING
            effStability >= 4.0 -> VocabState.REVIEW
            else -> VocabState.LEARNING
        }
        return FsrsState(
            stabilityDays = effStability,
            difficulty = mappedDiff,
            reps = repetitions,
            lapses = lapses,
            vocabState = vocabState,
            recognitionReps = repetitions,
        )
    }
}
