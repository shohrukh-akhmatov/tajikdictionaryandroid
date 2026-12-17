package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.text.TextNormalizer

/**
 * Authoritative token identifying a specific active learner profile activation in a [SettingsRepository]
 * store instance. Switching `A -> B -> A` keeps [profileId] identical while incrementing [generation],
 * allowing delayed taps and async callbacks to fail closed.
 */
data class ProfileActivationToken(
    val storeInstanceId: String,
    val profileId: String,
    val generation: Long,
    val previewToken: Any? = null,
) {
    val activationGeneration: Long get() = generation
}

/**
 * Preserved spaced-repetition progress associated with a saved word so an unresolved snapshot can
 * render the learner's state read-only without mutating or migrating it.
 */
data class SavedReviewProgress(
    val repetitions: Int = 0,
    val intervalDays: Int = 0,
    val nextReviewAtMs: Long = 0L,
    val masteryStage: Int = 0,
    val stabilityDays: Double = 0.0,
    val lapses: Int = 0,
    val vocabState: String = VocabState.LEARNING.code,
    val isKnownSkipped: Boolean = false,
    val isSuspended: Boolean = false,
    val lastReviewedAtMs: Long? = null,
)

/**
 * Persisted saved-word or flashcard record to verify against live dictionary candidates.
 */
data class SavedWordRecord(
    val savedEntryId: Long,
    val language: Language,
    val headword: String,
    val savedMeaning: String,
    val mode: DictionaryMode? = null,
    val stableId: String? = null,
    val savedDictionaryRevision: String? = null,
    val reviewProgress: SavedReviewProgress? = null,
)

/**
 * Candidate entry returned by the currently loaded dictionary for identity verification.
 */
data class DictionarySenseCandidate(
    val entryId: Long,
    val language: Language,
    val headword: String,
    val meaning: String,
    val allMeanings: List<String> = emptyList(),
    val stableId: String? = null,
)

enum class UnresolvedSavedWordReason {
    ENTRY_MISSING,
    ENTRY_ID_REUSED,
    AMBIGUOUS_HOMOGRAPH,
    UNVERIFIED_DICTIONARY_REVISION,
    PROVENANCE_MISMATCH,
}

sealed interface SavedWordResolution {
    data class Verified(
        val entryId: Long,
        val candidate: DictionarySenseCandidate,
    ) : SavedWordResolution

    data class UnresolvedSnapshot(
        val savedEntryId: Long,
        val headword: String,
        val savedMeaning: String,
        val mode: DictionaryMode?,
        val reviewProgress: SavedReviewProgress?,
        val reason: UnresolvedSavedWordReason,
    ) : SavedWordResolution
}

sealed interface GuardedSavedWordAction {
    data class OpenVerified(
        val entryId: Long,
        val candidate: DictionarySenseCandidate,
    ) : GuardedSavedWordAction

    data class ShowUnresolvedSnapshot(
        val snapshot: SavedWordResolution.UnresolvedSnapshot,
    ) : GuardedSavedWordAction

    data object RejectedStaleProfile : GuardedSavedWordAction
}

/**
 * Verifies whether a persisted saved-word record still proves the exact same dictionary sense
 * before opening a live dictionary entry, and fences delayed actions against profile switches.
 */
object SavedWordIdentityGuard {

    fun isRevisionVerified(savedRevision: String?, currentRevision: String?): Boolean {
        if (savedRevision.isNullOrBlank()) return true
        if (currentRevision.isNullOrBlank()) return false
        return savedRevision == currentRevision
    }

    /**
     * Resolves [record] against [candidates] from the live dictionary.
     *
     * Never silently re-links across missing IDs, reused IDs, or ambiguous homographs without
     * unique provenance. Returns [SavedWordResolution.UnresolvedSnapshot] whenever identity
     * cannot be proved unambiguously.
     */
    fun resolve(
        record: SavedWordRecord,
        candidates: List<DictionarySenseCandidate>,
        currentDictionaryRevision: String? = null,
        dictionaryRevisionVerified: Boolean = isRevisionVerified(
            savedRevision = record.savedDictionaryRevision,
            currentRevision = currentDictionaryRevision,
        ),
    ): SavedWordResolution {
        fun unresolved(reason: UnresolvedSavedWordReason) = SavedWordResolution.UnresolvedSnapshot(
            savedEntryId = record.savedEntryId,
            headword = record.headword,
            savedMeaning = record.savedMeaning,
            mode = record.mode,
            reviewProgress = record.reviewProgress,
            reason = reason,
        )

        // 1. Explicit opaque provenance path (when both record and dictionary carry stable_id).
        val savedStableId = record.stableId?.takeIf { it.isNotBlank() }
        if (savedStableId != null) {
            val stableMatches = candidates.filter { it.stableId == savedStableId }
            if (stableMatches.size > 1) {
                return unresolved(UnresolvedSavedWordReason.AMBIGUOUS_HOMOGRAPH)
            }
            val match = stableMatches.singleOrNull()
                ?: return unresolved(
                    if (candidates.isEmpty()) UnresolvedSavedWordReason.ENTRY_MISSING
                    else UnresolvedSavedWordReason.PROVENANCE_MISMATCH,
                )
            if (!directionMatches(record, match)) {
                return unresolved(UnresolvedSavedWordReason.PROVENANCE_MISMATCH)
            }
            return SavedWordResolution.Verified(entryId = match.entryId, candidate = match)
        }

        // 2. Legacy state (stableId == null): requires verified dictionary revision and exact ID match.
        if (!dictionaryRevisionVerified) {
            return unresolved(UnresolvedSavedWordReason.UNVERIFIED_DICTIONARY_REVISION)
        }

        val savedKey = canonicalHeadword(record.headword)
        val headwordCandidates = if (savedKey.isNotEmpty()) {
            candidates.filter {
                it.language == record.language && canonicalHeadword(it.headword) == savedKey
            }
        } else {
            emptyList()
        }

        val idMatches = candidates.filter { it.entryId == record.savedEntryId }
        if (idMatches.isEmpty()) {
            val reason = if (headwordCandidates.size > 1) {
                UnresolvedSavedWordReason.AMBIGUOUS_HOMOGRAPH
            } else {
                UnresolvedSavedWordReason.ENTRY_MISSING
            }
            return unresolved(reason)
        }
        if (idMatches.size > 1) {
            return unresolved(UnresolvedSavedWordReason.AMBIGUOUS_HOMOGRAPH)
        }

        val idMatch = idMatches.single()
        if (!directionMatches(record, idMatch)) {
            return unresolved(UnresolvedSavedWordReason.ENTRY_ID_REUSED)
        }
        if (savedKey.isEmpty() || canonicalHeadword(idMatch.headword) != savedKey) {
            return unresolved(UnresolvedSavedWordReason.ENTRY_ID_REUSED)
        }
        if (!meaningMatches(record.savedMeaning, idMatch)) {
            return unresolved(UnresolvedSavedWordReason.ENTRY_ID_REUSED)
        }

        // Reject ambiguous homograph collisions sharing the spelling and meaning without unique provenance.
        val ambiguousOtherMatches = headwordCandidates.any { other ->
            other.entryId != idMatch.entryId && meaningMatches(record.savedMeaning, other)
        }
        if (ambiguousOtherMatches) {
            return unresolved(UnresolvedSavedWordReason.AMBIGUOUS_HOMOGRAPH)
        }

        return SavedWordResolution.Verified(entryId = idMatch.entryId, candidate = idMatch)
    }

    /**
     * Fences a resolved action against the currently active [ProfileActivationToken].
     * Fails closed with [GuardedSavedWordAction.RejectedStaleProfile] whenever [capturedToken]
     * does not exactly match [currentToken] (including across `A -> B -> A` switches).
     */
    fun guardAction(
        capturedToken: ProfileActivationToken,
        currentToken: ProfileActivationToken,
        resolution: SavedWordResolution,
    ): GuardedSavedWordAction {
        if (capturedToken != currentToken) {
            return GuardedSavedWordAction.RejectedStaleProfile
        }
        return when (resolution) {
            is SavedWordResolution.Verified ->
                GuardedSavedWordAction.OpenVerified(resolution.entryId, resolution.candidate)
            is SavedWordResolution.UnresolvedSnapshot ->
                GuardedSavedWordAction.ShowUnresolvedSnapshot(resolution)
        }
    }

    private fun directionMatches(record: SavedWordRecord, candidate: DictionarySenseCandidate): Boolean {
        if (candidate.language != record.language) return false
        val mode = record.mode
        return mode == null || candidate.language in mode.languages
    }

    internal fun canonicalHeadword(text: String): String {
        val key = TextNormalizer.searchKey(text)
        return if (key.isNotEmpty()) key else text.trim().lowercase()
    }

    internal fun meaningMatches(savedMeaning: String, candidate: DictionarySenseCandidate): Boolean {
        val savedFull = TextNormalizer.normalize(savedMeaning)
        if (savedFull.isEmpty()) return false
        val savedGlosses = splitNormalizedGlosses(savedMeaning)
        if (savedGlosses.isEmpty()) return false

        val candidateTexts = buildList {
            if (candidate.meaning.isNotBlank()) add(candidate.meaning)
            candidate.allMeanings.forEach { if (it.isNotBlank()) add(it) }
        }
        for (rawCandidate in candidateTexts) {
            val candidateFull = TextNormalizer.normalize(rawCandidate)
            if (candidateFull.isEmpty()) continue
            if (savedFull == candidateFull) return true
            val candidateGlosses = splitNormalizedGlosses(rawCandidate)
            if (candidateGlosses.isNotEmpty() &&
                (savedGlosses.all { it in candidateGlosses } || candidateGlosses.all { it in savedGlosses })
            ) {
                return true
            }
        }
        return false
    }

    private fun splitNormalizedGlosses(raw: String): Set<String> =
        raw.split(',', ';')
            .asSequence()
            .map { TextNormalizer.searchKey(it) }
            .filter { it.isNotEmpty() }
            .toSet()
}
