package com.shohlabs.langlearn.ui.study

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.ComebackPlan
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The live row observations are readiness/change signals only. Every launch payload and
 * personalized source calculation comes from the exact owner-bound snapshot itself.
 */
@Composable
internal fun rememberWordGameSourceSnapshot(
    userData: UserDataRepository,
    settings: SettingsRepository,
    includeSaved: Boolean = false,
): WordGameLaunchSnapshot? {
    val expected by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val launchInputs by settings.wordGameLaunchSettings.collectAsStateWithLifecycle(initialValue = null)
    val cardSignal by userData.flashcards.collectAsStateWithLifecycle(initialValue = null)
    val logSignal by userData.dailyStats.collectAsStateWithLifecycle(initialValue = null)
    val savedSignal = if (includeSaved) {
        userData.favorites.collectAsStateWithLifecycle(initialValue = null).value
    } else emptyList()
    val renderedOwner = expected
    val renderedFrame = frame
    val renderedInputs = launchInputs
    val renderedCards = cardSignal
    val renderedLogs = logSignal
    // A source may refresh inputs, but once it has a mounted activation it cannot
    // re-capture a replacement store for this same rendered Settings owner.
    val frozenReceipt = remember(userData, settings) { mutableStateOf<LearnOwnerReceipt?>(null) }
    val source by produceState<WordGameLaunchSnapshot?>(
        null, userData, settings, renderedOwner, renderedFrame, renderedInputs,
        renderedCards, renderedLogs, savedSignal,
    ) {
        value = null
        val owner = renderedOwner ?: return@produceState
        if (renderedInputs?.owner != owner || renderedCards == null || renderedLogs == null || savedSignal == null ||
            settings.practicePresentation.value !== renderedFrame || !renderedFrame.allows(owner)
        ) return@produceState
        val receipt = frozenReceipt.value?.takeIf { it.settingsOwner == owner }
            ?: (userData.captureLearnOwnerReceipt(owner) ?: return@produceState).also {
            frozenReceipt.value = it
        }
        value = userData.readWordGameLaunchSnapshot(receipt, includeSaved)?.takeIf {
            it.settings == renderedInputs
        }
    }
    return source?.takeIf {
        it.settings == renderedInputs && it.settings.owner == renderedOwner &&
            it.receipt === frozenReceipt.value && settings.practicePresentation.value === renderedFrame &&
            renderedFrame.allows(it.settings.owner)
    }
}

internal enum class WordGameCandidateRejection {
    INVALID_ID, WRONG_BASE_LANGUAGE, SUSPENDED, KNOWN_SKIPPED,
    LANG_MISMATCH, HEADWORD_MISMATCH, PREVIEW_MISMATCH,
}

internal fun wordGameCandidateRejection(
    candidate: WordCardCandidate,
    mode: DictionaryMode,
    storedById: Map<Long, FlashcardEntity>,
): WordGameCandidateRejection? {
    if (candidate.entryId <= 0L) return WordGameCandidateRejection.INVALID_ID
    if (candidate.language != mode.base) return WordGameCandidateRejection.WRONG_BASE_LANGUAGE
    val stored = storedById[candidate.entryId] ?: return null
    if (stored.isSuspended != 0 || stored.vocabState == "SUSPENDED") return WordGameCandidateRejection.SUSPENDED
    if (stored.isKnownSkipped) return WordGameCandidateRejection.KNOWN_SKIPPED
    if (stored.lang != candidate.language.code) return WordGameCandidateRejection.LANG_MISMATCH
    if (stored.headword != candidate.headword) return WordGameCandidateRejection.HEADWORD_MISMATCH
    if (stored.preview != candidate.preview) return WordGameCandidateRejection.PREVIEW_MISMATCH
    return null
}

internal fun wordGameStudiedOrSkippedIds(progressEntities: List<FlashcardEntity>): Set<Long> =
    progressEntities
        .filter { it.isKnownSkipped || it.isSuspended != 0 || it.vocabState == "SUSPENDED" || it.lastReviewedAt != null }
        .map { it.entryId }
        .toSet()

internal fun wordGameActiveIds(progressEntities: List<FlashcardEntity>, mode: DictionaryMode): List<Long> =
    progressEntities
        .filter {
            it.lang == mode.base.code && it.isSuspended == 0 && it.vocabState != "SUSPENDED" &&
                !it.isKnownSkipped && it.lastReviewedAt != null
        }
        .map { it.entryId }

internal fun wordGameDueOrWeakIds(progressEntities: List<FlashcardEntity>, mode: DictionaryMode): List<Long> =
    progressEntities
        .filter {
            it.lang == mode.base.code && it.isSuspended == 0 && it.vocabState != "SUSPENDED" &&
                !it.isKnownSkipped
        }
        .map { it.entryId }

/** Only a plan derived from the frozen source's reviewed and eligible persisted rows. */
internal fun sourceComebackPlan(snapshot: WordGameLaunchSnapshot, nowMs: Long): ComebackPlan? {
    val reviewed = snapshot.rows.flashcards.filter {
        it.entryId > 0L && it.lastReviewedAt != null && it.isSuspended == 0 && !it.isKnownSkipped
    }.map { it.toSnapshot() }
    val plan = ZeroWillpowerEngine.buildComebackPlan(
        reviewed, snapshot.rows.dailyStats.map { it.toSnapshot() }, nowMs,
    ) ?: return null
    if (plan.cardIds.isEmpty() || plan.cardIds.size > 7 ||
        !snapshot.rows.admitsPriorityIds(plan.cardIds)
    ) return null
    return plan
}

/** A transient dictionary launch may use only an already matching study direction. */
internal fun dictionaryLaunchRequiresNoMutation(
    origin: DictionaryStudyOrigin,
    owner: com.shohlabs.langlearn.data.settings.PracticeOwnership,
): Boolean = origin.owner == owner && origin.dictionaryMode == owner.mode

/** Revocable UI launch operation; safe to inspect inside a suspended Settings admission. */
internal class WordGameLaunchOperation {
    private val active = AtomicBoolean(true)
    fun isActive(): Boolean = active.get()
    fun revoke() { active.set(false) }
}

/** Process-local immutable offer. The navigation route contains only a random one-use key. */
internal class WordGameLaunchTicket(
    val snapshot: WordGameLaunchSnapshot,
    val source: GameDeckSource,
    val roundSize: Int?,
    val starter: Boolean,
    priorityCardIds: List<Long>,
    val dictionaryOrigin: DictionaryStudyOrigin? = null,
) {
    val priorityCardIds: List<Long> = priorityCardIds.toList()

    fun acceptsPriorityIn(fresh: WordGameLaunchSnapshot): Boolean =
        fresh.receipt === snapshot.receipt && fresh.settings.owner == snapshot.settings.owner &&
            (priorityCardIds.isEmpty() || (
            priorityCardIds.size <= 7 && snapshot.rows.admitsPriorityIds(priorityCardIds) &&
                fresh.rows.admitsPriorityIds(priorityCardIds) &&
                priorityCardIds.all { id ->
                    snapshot.rows.flashcards.any { it.entryId == id && it.lastReviewedAt != null } &&
                        fresh.rows.flashcards.any { it.entryId == id && it.lastReviewedAt != null }
                }
            ))
}

/** Never saved to Bundle/arguments or recreated from a route after process recreation. */
internal class WordGameLaunchTickets {
    private val pending = mutableMapOf<String, WordGameLaunchTicket>()

    fun issue(ticket: WordGameLaunchTicket): String = UUID.randomUUID().toString().also {
        pending.clear()
        pending[it] = ticket
    }

    fun take(key: String): WordGameLaunchTicket? = pending.remove(key)
    fun discard(key: String) { pending.remove(key) }
}
