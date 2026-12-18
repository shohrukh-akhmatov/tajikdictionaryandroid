package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.domain.model.WordCardCandidate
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
