package com.shohlabs.langlearn.ui.study

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.data.user.WordGameSourceInvalidation
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.ComebackPlan
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.collect

private class ObservedLaunchInvalidation(
    val repository: UserDataRepository,
    val visit: Any,
    val includeSaved: Boolean,
    val token: WordGameSourceInvalidation,
)

private class PublishedWordGameSource(
    val invalidation: ObservedLaunchInvalidation,
    val frame: PracticePresentation,
    val snapshot: WordGameLaunchSnapshot,
)

/**
 * Table-change signals are readiness/change hints only. Every launch payload and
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
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var visit by remember(lifecycle, userData, settings) { mutableStateOf<Any?>(null) }
    DisposableEffect(lifecycle, userData, settings) {
        fun startVisit() {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && visit == null) visit = Any()
        }
        fun stopVisit() { visit = null }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> startVisit()
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> stopVisit()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        startVisit()
        onDispose { stopVisit(); lifecycle.removeObserver(observer) }
    }
    val renderedVisit = visit
    val observedInvalidation by produceState<ObservedLaunchInvalidation?>(
        null, userData, settings, includeSaved, renderedVisit,
    ) {
        value = null
        val currentVisit = renderedVisit ?: return@produceState
        userData.observeWordGameSourceInvalidations(includeSaved).collect { token ->
            value = token?.let { ObservedLaunchInvalidation(userData, currentVisit, includeSaved, it) }
        }
    }
    fun isCurrentSignal(signal: ObservedLaunchInvalidation): Boolean =
        signal.repository === userData && signal.visit === visit && signal.includeSaved == includeSaved &&
            observedInvalidation === signal && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            userData.currentLearnStoreWitness() === signal.token.storeWitness

    val renderedOwner = expected
    val renderedFrame = frame
    val renderedInputs = launchInputs
    val renderedSignal = observedInvalidation?.takeIf(::isCurrentSignal)
    // A source may refresh inputs, but once it has a mounted activation it cannot
    // re-capture a replacement store for this same rendered Settings owner.
    val frozenReceipt = remember(userData, settings) { mutableStateOf<LearnOwnerReceipt?>(null) }
    val published by produceState<PublishedWordGameSource?>(
        null, userData, settings, renderedOwner, renderedFrame, renderedInputs, renderedSignal, includeSaved,
    ) {
        value = null
        val owner = renderedOwner ?: return@produceState
        val signal = renderedSignal ?: return@produceState
        fun requestCurrent(): Boolean = isCurrentSignal(signal) && expected == owner &&
            launchInputs == renderedInputs && settings.practicePresentation.value === renderedFrame &&
            renderedFrame.allows(owner)
        if (renderedInputs?.owner != owner || !requestCurrent()) return@produceState
        val receipt = frozenReceipt.value?.takeIf { it.settingsOwner == owner }
            ?: (userData.captureLearnOwnerReceipt(owner) ?: return@produceState).also {
                if (!requestCurrent() || it.mountedStore.witness !== signal.token.storeWitness) return@produceState
                frozenReceipt.value = it
            }
        if (!requestCurrent() || !userData.isCurrentReaderLibraryMount(receipt, renderedFrame, signal.token.storeWitness))
            return@produceState
        val snapshot = userData.readWordGameLaunchSnapshot(receipt, includeSaved) ?: return@produceState
        if (snapshot.settings == renderedInputs && requestCurrent() &&
            userData.isCurrentReaderLibraryMount(receipt, renderedFrame, signal.token.storeWitness)) {
            value = PublishedWordGameSource(signal, renderedFrame, snapshot)
        }
    }
    val attachment = published?.snapshot?.receipt?.settingsAttachment?.isCurrent
    val attachmentCurrent = if (attachment == null) false else attachment.collectAsStateWithLifecycle().value
    val activeSignal = renderedSignal ?: return null
    return published?.takeIf { it.invalidation === activeSignal && it.frame === renderedFrame &&
        attachmentCurrent && isCurrentSignal(it.invalidation) }?.snapshot?.takeIf {
        it.settings == renderedInputs && it.settings.owner == renderedOwner &&
            it.receipt === frozenReceipt.value && settings.practicePresentation.value === renderedFrame &&
            renderedFrame.allows(it.settings.owner) &&
            userData.isCurrentReaderLibraryMount(it.receipt, renderedFrame, activeSignal.token.storeWitness)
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
