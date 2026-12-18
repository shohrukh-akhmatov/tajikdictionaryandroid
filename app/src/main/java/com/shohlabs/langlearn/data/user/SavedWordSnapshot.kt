package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.domain.model.FsrsRating
import com.shohlabs.langlearn.domain.model.FsrsScheduler
import com.shohlabs.langlearn.domain.model.FsrsState
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.ReviewRating
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordGameEngine
/** Profile/activation captured before querying its isolated Room file. */
internal data class SavedRowsOrigin(val profileId: String, val epoch: String)

internal data class SavedRowsBatch(
    val origin: SavedRowsOrigin,
    val favorites: List<FavoriteEntity>,
    val flashcards: List<FlashcardEntity>,
)

/** An unresolved save has no portable dictionary ID. Expose only the text owned by this row. */
internal data class SavedWordSnapshot(val languageCode: String, val headword: String, val preview: String)

internal data class ScopedSavedWord(val origin: SavedRowsOrigin, val snapshot: SavedWordSnapshot) {
    fun forOrigin(current: SavedRowsOrigin?): SavedWordSnapshot? = snapshot.takeIf { current == origin }
}

internal fun FavoriteEntity.toSavedWordSnapshot() = SavedWordSnapshot(lang, headword, preview)
internal fun FlashcardEntity.toSavedWordSnapshot() = SavedWordSnapshot(lang, headword, preview)

internal data class WitnessedSavedPracticeCandidate(
    val sourceEntryId: Long,
    val card: WordCardCandidate,
    val canonicalTargetReceipt: String,
    val expectedSource: FavoriteEntity,
    val expectedProgress: FlashcardEntity?,
)

internal data class WitnessedSavedPracticeResolution(
    val candidates: List<WitnessedSavedPracticeCandidate>,
    val relevantTargetIds: Set<Long>,
)

internal object SavedPracticeAdmission {
    fun provesSource(sha: String, row: FavoriteEntity): Boolean =
        row.entryId > 0 && row.savedSourceReceipt == "dictionary-entry:v1:$sha:${row.entryId}"

    fun targetReceipt(sha: String, targetId: Long): String = "dictionary-review:v1:$sha:$targetId"

    fun permitsTarget(sha: String, targetId: Long, progress: FlashcardEntity?): Boolean =
        targetId > 0 && (progress == null ||
            (progress.entryId == targetId && progress.canonicalReviewReceipt == targetReceipt(sha, targetId)))
}

/** Null means unavailable/stale, not a confirmed empty deck. */
internal suspend fun resolveSavedPracticeWhileOriginal(
    origin: SavedRowsOrigin,
    snapshot: suspend () -> SavedRowsBatch?,
    resolve: suspend (SavedRowsBatch) -> WitnessedSavedPracticeResolution?,
): WitnessedSavedPracticeResolution? {
    val before = snapshot()?.takeIf { it.origin == origin } ?: return null
    val resolution = resolve(before) ?: return null
    val after = snapshot()?.takeIf { it.origin == origin } ?: return null
    if (after.favorites != before.favorites) return null
    val old = before.flashcards.associateBy { it.entryId }
    val current = after.flashcards.associateBy { it.entryId }
    if (resolution.relevantTargetIds.any { old[it] != current[it] }) return null
    return resolution
}

/** A read-only grade plan. The transaction must compare these same rows before writing it. */
internal fun prepareWitnessedSavedPracticeGrade(
    offered: WitnessedSavedPracticeCandidate,
    reResolved: WitnessedSavedPracticeCandidate,
    liveSource: FavoriteEntity?,
    liveProgress: FlashcardEntity?,
    rating: ReviewRating,
    nowMs: Long,
): FlashcardEntity? {
    val card = offered.card
    if (reResolved != offered || offered.expectedSource.entryId != offered.sourceEntryId ||
        liveSource != offered.expectedSource || liveProgress != offered.expectedProgress ||
        card.entryId <= 0 || nowMs <= 0) return null
    if (liveProgress != null && (liveProgress.entryId != card.entryId ||
            liveProgress.canonicalReviewReceipt != offered.canonicalTargetReceipt ||
            liveProgress.lang != card.language.code || liveProgress.headword != card.headword ||
            liveProgress.isSuspended != 0 || liveProgress.isKnownSkipped ||
            (liveProgress.lastReviewedAt?.let { nowMs <= it } == true))) return null

    val fsrsRating = when (rating) {
        ReviewRating.AGAIN -> FsrsRating.AGAIN
        ReviewRating.GOOD -> FsrsRating.GOOD
        ReviewRating.EASY -> FsrsRating.EASY
    }
    val elapsedDays = liveProgress?.lastReviewedAt?.let {
        ((nowMs.toDouble() - it.toDouble()) / FsrsScheduler.DAY_MS).coerceAtLeast(0.0)
    } ?: 0.0
    val review = FsrsScheduler.review(
        current = liveProgress?.toFsrsState() ?: FsrsState(),
        rating = fsrsRating,
        elapsedDays = elapsedDays,
        nowMs = nowMs,
        skill = LearningSkill.RECOGNITION,
        isCollocation = ' ' in card.headword.trim(),
        isFormPrompt = false,
    )
    val days = review.intervalDays.coerceAtLeast(1)
    val mastery = WordGameEngine.evaluateClassicFlashcard(
        existing = liveProgress?.toSnapshot(),
        entryId = card.entryId,
        rating = rating,
        intervalDays = days,
        nextDueMs = review.nextReviewAtMs,
        nowMs = nowMs,
    ).first.updated.masteryStage
    val row = liveProgress ?: FlashcardEntity(
        entryId = card.entryId, lang = card.language.code, headword = card.headword, preview = card.preview,
        repetitions = 0, intervalDays = 0, easeFactor = 2.5, nextReviewAt = nowMs,
        canonicalReviewReceipt = offered.canonicalTargetReceipt,
    )
    // Preserve lexical fields of an existing canonical card; no XP or activity writes.
    return row.copy(
        repetitions = review.state.reps,
        intervalDays = days,
        nextReviewAt = review.nextReviewAtMs,
        masteryStage = mastery,
        stabilityDays = review.state.stabilityDays,
        lapses = review.state.lapses,
        lastReviewedAt = nowMs,
        difficulty = review.state.difficulty,
        vocabState = review.state.vocabState.code,
        recognitionReps = review.state.recognitionReps,
        productionReps = review.state.productionReps,
        contextReps = review.state.contextReps,
        listeningReps = review.state.listeningReps,
        formReps = review.state.formReps,
        collocationReps = review.state.collocationReps,
        calibratedGuesses = review.state.calibratedGuesses,
        overconfidentErrors = review.state.overconfidentErrors,
    )
}
