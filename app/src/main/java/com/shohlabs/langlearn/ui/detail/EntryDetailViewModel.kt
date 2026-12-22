package com.shohlabs.langlearn.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.DictionaryIdentityEntry
import com.shohlabs.langlearn.data.dictionary.QualifiedDictionaryEntryProof
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.FontScaleSetting
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Entry
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ImmersionMode

class EntryCanonicalPreview(val detail: EntryDetail, val target: Language, val text: String, val mode: DictionaryMode)

internal fun canonicalPreviewTarget(entryLanguage: Language, mode: DictionaryMode): Language? =
    if (entryLanguage in mode.languages) mode.translationTarget(entryLanguage) else null

/** Raw row identity, not a normalized headword or a guessed numeric sense. */
internal fun matchesCanonicalPreviewEntry(entry: Entry, qualified: DictionaryIdentityEntry): Boolean =
    entry.id == qualified.id && entry.language.code == qualified.lang &&
        entry.headword == qualified.headword && entry.pos?.code == qualified.pos

/** One mounted learner; a new dictionary mode may begin a distinct request, never a new learner. */
internal fun sameEntryPreviewVisitOwner(mounted: PracticeOwnership, current: PracticeOwnership): Boolean =
    mounted.settingsIdentity === current.settingsIdentity && mounted.learner == current.learner &&
        mounted.kind == current.kind && mounted.createdAtMs == current.createdAtMs &&
        mounted.registered == current.registered

internal fun currentEntryPreviewRequest(
    expected: DictionaryStudyOrigin, observed: DictionaryStudyOrigin?,
    expectedFrame: PracticePresentation, observedFrame: PracticePresentation,
    expectedDetail: EntryDetail, observedDetail: EntryDetail?,
    expectedGeneration: Long, observedGeneration: Long,
): Boolean = expected == observed && expectedFrame === observedFrame &&
    expectedFrame.allows(expected.owner) && expectedDetail === observedDetail &&
    expectedGeneration == observedGeneration

private data class QualifiedEntryPreviewReceipt(
    val origin: DictionaryStudyOrigin,
    val frame: PracticePresentation,
    val detail: EntryDetail,
    val generation: Long,
    val proof: QualifiedDictionaryEntryProof,
)

/**
 * Immutable save/study action identity captured when the learner taps Save,
 * Add to Practice, or Mark as Known. Checked both at capture and before
 * publishing any UI state transition or navigation callback.
 */
internal data class EntryDetailActionCapture(
    val entryId: Long,
    val profileId: String,
    val storeIncarnation: String,
    val mode: DictionaryMode,
    val routeGeneration: Long,
    val owner: PracticeOwnership,
    val dictionaryOrigin: DictionaryStudyOrigin?,
) {
    fun matches(current: EntryDetailActionCapture?): Boolean =
        current != null &&
            entryId == current.entryId &&
            profileId == current.profileId &&
            storeIncarnation == current.storeIncarnation &&
            mode == current.mode &&
            routeGeneration == current.routeGeneration &&
            sameEntryPreviewVisitOwner(owner, current.owner) &&
            owner.mode == current.owner.mode &&
            owner.studyModeEpoch == current.owner.studyModeEpoch &&
            dictionaryOrigin == current.dictionaryOrigin
}

enum class EntryDetailSaveAction {
    NONE,
    FAVORITE,
    QUEUE_PRACTICE,
    MARK_KNOWN,
}

enum class EntryDetailSaveStatus {
    IDLE,
    PENDING,
    SAVED,
    FAILED,
    UNKNOWN,
}

data class EntryDetailSaveFeedback(
    val status: EntryDetailSaveStatus = EntryDetailSaveStatus.IDLE,
    val action: EntryDetailSaveAction = EntryDetailSaveAction.NONE,
    val isFavoriteCommitted: Boolean = false,
    val navigateToLearnAllowed: Boolean = false,
    val eventId: Long = 0L,
    val messageKey: String? = null,
)

/**
 * Pure reducer enforcing fail-closed UI ACK rules:
 * - Only a Committed outcome whose captured identity still matches the current
 *   (entryId, profileId, storeIncarnation, mode, routeGeneration) may transition
 *   to SAVED or authorize navigation to Today/Learn.
 * - Denied, Unknown, or stale outcomes never produce a green/saved state, never
 *   navigate, and never duplicate credit.
 */
internal fun reduceEntryDetailSaveOutcome(
    captured: EntryDetailActionCapture,
    current: EntryDetailActionCapture?,
    outcome: UserDataRepository.EntryDetailMutationOutcome,
    targetIsFavorite: Boolean,
    action: EntryDetailSaveAction = EntryDetailSaveAction.FAVORITE,
    allowLearnNavigation: Boolean = false,
    eventId: Long = 0L,
): EntryDetailSaveFeedback = when {
    !captured.matches(current) -> EntryDetailSaveFeedback(
        status = EntryDetailSaveStatus.FAILED,
        action = action,
        isFavoriteCommitted = false,
        navigateToLearnAllowed = false,
        eventId = eventId,
        messageKey = "entry_save_stale",
    )
    outcome is UserDataRepository.EntryDetailMutationOutcome.Committed -> EntryDetailSaveFeedback(
        status = EntryDetailSaveStatus.SAVED,
        action = action,
        isFavoriteCommitted = if (action == EntryDetailSaveAction.FAVORITE) targetIsFavorite else false,
        navigateToLearnAllowed = allowLearnNavigation,
        eventId = eventId,
        messageKey = null,
    )
    outcome is UserDataRepository.EntryDetailMutationOutcome.Unknown -> EntryDetailSaveFeedback(
        status = EntryDetailSaveStatus.UNKNOWN,
        action = action,
        isFavoriteCommitted = false,
        navigateToLearnAllowed = false,
        eventId = eventId,
        messageKey = "entry_save_unconfirmed",
    )
    else -> EntryDetailSaveFeedback(
        status = EntryDetailSaveStatus.FAILED,
        action = action,
        isFavoriteCommitted = false,
        navigateToLearnAllowed = false,
        eventId = eventId,
        messageKey = "entry_save_failed",
    )
}

/**
 * Pure Save & Learn → Today handoff helper. Produces a [com.shohlabs.langlearn.domain.model.LookupToUseSaveReceipt]
 * ONLY when a confirmed owned save matches the exact current owner and store incarnation.
 */
internal fun createLookupToUseSaveReceipt(
    capture: EntryDetailActionCapture,
    feedback: EntryDetailSaveFeedback,
    lessonKey: com.shohlabs.langlearn.domain.model.LookupToUseLessonKey,
    savedAtMs: Long,
): com.shohlabs.langlearn.domain.model.LookupToUseSaveReceipt? {
    if (feedback.status != EntryDetailSaveStatus.SAVED || !feedback.navigateToLearnAllowed || savedAtMs <= 0L) {
        return null
    }
    return com.shohlabs.langlearn.domain.model.LookupToUseSaveReceipt(
        ownerId = capture.profileId,
        storeIncarnation = capture.storeIncarnation,
        lessonKey = lessonKey,
        confirmed = true,
        savedAtMs = savedAtMs,
    )
}

data class EntryDetailUiState(
    val detail: EntryDetail? = null,
    val isLoading: Boolean = true,
    val isFavorite: Boolean = false,
    val cardProgress: FlashcardEntity? = null,
    val mode: DictionaryMode = DictionaryMode.TJ_RU,
    val speechRate: Float = 1.0f,
    val fontScale: FontScaleSetting = FontScaleSetting.MEDIUM,
    val appLanguage: String = "en",
    val learnerLevel: String = "A1",
    val learnerGoalTag: String = "",
    val installId: String = "",
    val aiMemoryEnabled: Boolean = true,
    val immersionMode: ImmersionMode = ImmersionMode.SUPPORT,
)

class EntryDetailViewModel(
    private val entryId: Long,
    private val dictionary: DictionaryRepository,
    private val userData: UserDataRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val loaded = MutableStateFlow<Pair<EntryDetail?, Boolean>>(null to true)
    private val canonicalReceipt = MutableStateFlow<QualifiedEntryPreviewReceipt?>(null)
    private val previewGeneration = MutableStateFlow(0L)
    private val routeGeneration = MutableStateFlow(0L)
    private val latestOwner = MutableStateFlow<PracticeOwnership?>(null)
    private val latestOrigin = MutableStateFlow<DictionaryStudyOrigin?>(null)
    private val latestMode = MutableStateFlow<DictionaryMode?>(null)
    private val saveFeedbackFlow = MutableStateFlow(EntryDetailSaveFeedback())
    private val saveEventSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private val actionInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    val saveFeedback: StateFlow<EntryDetailSaveFeedback> = saveFeedbackFlow

    // A result that was valid before an origin/detail/frame change must not be
    // projected by a stale combined UI state. No writer consumes this receipt.
    val canonicalPreview: StateFlow<EntryCanonicalPreview?> = combine(
        canonicalReceipt, loaded, settings.dictionaryStudyOrigin,
        settings.practicePresentation, previewGeneration,
    ) { receipt, load, origin, frame, generation ->
        receipt?.takeIf {
            it === canonicalReceipt.value && frame === settings.practicePresentation.value &&
                generation == previewGeneration.value && load.first === loaded.value.first &&
                currentEntryPreviewRequest(it.origin, origin, it.frame, frame, it.detail, load.first, it.generation, generation)
        }?.let {
            EntryCanonicalPreview(it.detail, it.proof.previewTarget, it.proof.preview, it.origin.dictionaryMode)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun observeCanonicalPreview() {
        viewModelScope.launch {
            var mounted = false
            var mountedOwner: PracticeOwnership? = null
            combine(loaded, settings.dictionaryStudyOrigin, settings.practicePresentation, ::Triple)
                .collectLatest { (load, origin, frame) ->
                    // Retire even a canceled/failed request, including A -> B -> A.
                    val generation = maxOf(previewGeneration.value, routeGeneration.value) + 1L
                    previewGeneration.value = generation
                    routeGeneration.value = generation
                    canonicalReceipt.value = null
                    latestOrigin.value = origin
                    if (!mounted) {
                        mounted = true
                        mountedOwner = origin?.owner?.takeIf {
                            frame === settings.practicePresentation.value && frame.allows(it)
                        }
                    }
                    val detail = load.first ?: return@collectLatest
                    val owner = mountedOwner ?: return@collectLatest
                    if (load.second || origin == null || !sameEntryPreviewVisitOwner(owner, origin.owner) ||
                        frame !== settings.practicePresentation.value || !frame.allows(origin.owner)
                    ) return@collectLatest
                    val target = canonicalPreviewTarget(detail.entry.language, origin.dictionaryMode)
                        ?: return@collectLatest
                    try {
                        val proof = dictionary.qualifyCurrentEntry(detail.entry.id, target) ?: return@collectLatest
                        if (!matchesCanonicalPreviewEntry(detail.entry, proof.entry) ||
                            proof.previewTarget != target || proof.partnerRelationCount <= 0 || proof.preview.isBlank()
                        ) return@collectLatest
                        if (!dictionary.isCurrentQualifiedEntry(proof)) return@collectLatest
                        currentCoroutineContext().ensureActive()
                        // The actual read-only Settings admission serializes with
                        // owner/restore transitions. No adopt/setMode or Room write.
                        settings.withCurrentDictionaryStudyOrigin(origin) {
                            if (currentEntryPreviewRequest(
                                    origin, origin, frame, settings.practicePresentation.value,
                                    detail, loaded.value.first, generation, previewGeneration.value,
                                )
                            ) {
                                canonicalReceipt.value = QualifiedEntryPreviewReceipt(origin, frame, detail, generation, proof)
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // No stale or guessed preview after an unavailable read.
                    }
                }
        }
    }

    val uiState: StateFlow<EntryDetailUiState> = combine(
        combine(loaded, userData.isFavorite(entryId), userData.flashcard(entryId), ::Triple),
        combine(settings.mode, settings.speechRate, settings.fontScale, ::Triple),
        combine(settings.appLanguage, settings.learnerGoalTag, settings.aiMemoryEnabled, ::Triple),
        combine(settings.placementLevel, settings.installId, settings.immersionLevel, ::Triple),
    ) { (loadPair, fav, card), (mode, rate, scale), (appLang, goalTag, aiMem), (lvl, instId, immRaw) ->
        val (detail, loading) = loadPair
        EntryDetailUiState(
            detail = detail,
            isLoading = loading,
            isFavorite = fav,
            cardProgress = card,
            mode = mode,
            speechRate = rate,
            fontScale = scale,
            appLanguage = appLang,
            learnerLevel = lvl?.code ?: "A1",
            learnerGoalTag = goalTag,
            installId = instId,
            aiMemoryEnabled = aiMem,
            immersionMode = ImmersionMode.fromCode(immRaw),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EntryDetailUiState())

    init {
        observeCanonicalPreview()
        viewModelScope.launch {
            settings.mode.collectLatest { mode ->
                val previous = latestMode.value
                latestMode.value = mode
                if (previous != null && previous != mode) {
                    routeGeneration.value = maxOf(routeGeneration.value, previewGeneration.value) + 1L
                }
            }
        }
        viewModelScope.launch {
            settings.generalLearningOwnership.collectLatest { owner ->
                val previous = latestOwner.value
                latestOwner.value = owner
                if (previous != null && previous != owner) {
                    routeGeneration.value = maxOf(routeGeneration.value, previewGeneration.value) + 1L
                }
            }
        }
        viewModelScope.launch {
            val mode = settings.mode.first()
            latestMode.value = mode
            val detail = dictionary.detail(entryId, mode)
            loaded.value = detail to false
            if (detail != null) {
                userData.recordView(
                    entryId = detail.entry.id,
                    language = detail.entry.language,
                    headword = detail.entry.headword,
                    preview = previewFor(detail, mode),
                )
            }
        }
    }

    private fun currentActionCapture(expectedEntryId: Long): EntryDetailActionCapture? {
        val loadedEntryId = loaded.value.first?.entry?.id ?: return null
        if (loadedEntryId != expectedEntryId) return null
        val owner = latestOwner.value ?: return null
        val mode = latestMode.value ?: return null
        val frame = settings.practicePresentation.value
        if (!frame.allows(owner)) return null
        val origin = latestOrigin.value?.takeIf { it.owner == owner && it.dictionaryMode == owner.mode }
        return EntryDetailActionCapture(
            entryId = loadedEntryId,
            profileId = owner.learner.profileId,
            storeIncarnation = owner.learner.epoch,
            mode = mode,
            routeGeneration = routeGeneration.value,
            owner = owner,
            dictionaryOrigin = origin,
        )
    }

    fun toggleFavorite() {
        val state = uiState.value
        val detail = state.detail ?: return
        val captured = currentActionCapture(detail.entry.id) ?: run {
            saveFeedbackFlow.value = EntryDetailSaveFeedback(
                status = EntryDetailSaveStatus.FAILED,
                action = EntryDetailSaveAction.FAVORITE,
                eventId = saveEventSeq.incrementAndGet(),
                messageKey = "entry_save_failed",
            )
            return
        }
        if (!actionInFlight.compareAndSet(false, true)) return
        val targetFavorite = !state.isFavorite
        val preview = previewFor(detail, captured.mode)
        saveFeedbackFlow.value = saveFeedbackFlow.value.copy(
            status = EntryDetailSaveStatus.PENDING,
            action = EntryDetailSaveAction.FAVORITE,
            navigateToLearnAllowed = false,
        )
        viewModelScope.launch {
            try {
                val receipt = userData.captureLearnOwnerReceipt(captured.owner)
                val outcome = if (receipt == null) {
                    UserDataRepository.EntryDetailMutationOutcome.Denied
                } else {
                    userData.setFavoriteOwned(
                        receipt = receipt,
                        origin = captured.dictionaryOrigin,
                        entryId = detail.entry.id,
                        language = detail.entry.language,
                        headword = detail.entry.headword,
                        preview = preview,
                        favorite = targetFavorite,
                    )
                }
                saveFeedbackFlow.value = reduceEntryDetailSaveOutcome(
                    captured = captured,
                    current = currentActionCapture(detail.entry.id),
                    outcome = outcome,
                    targetIsFavorite = targetFavorite,
                    action = EntryDetailSaveAction.FAVORITE,
                    allowLearnNavigation = false,
                    eventId = saveEventSeq.incrementAndGet(),
                )
            } catch (cancelled: CancellationException) {
                saveFeedbackFlow.value = EntryDetailSaveFeedback(
                    status = EntryDetailSaveStatus.UNKNOWN,
                    action = EntryDetailSaveAction.FAVORITE,
                    eventId = saveEventSeq.incrementAndGet(),
                    messageKey = "entry_save_unconfirmed",
                )
                throw cancelled
            } finally {
                actionInFlight.set(false)
            }
        }
    }

    fun queueForPractice() {
        val state = uiState.value
        val detail = state.detail ?: return
        val captured = currentActionCapture(detail.entry.id) ?: run {
            saveFeedbackFlow.value = EntryDetailSaveFeedback(
                status = EntryDetailSaveStatus.FAILED,
                action = EntryDetailSaveAction.QUEUE_PRACTICE,
                eventId = saveEventSeq.incrementAndGet(),
                messageKey = "entry_save_failed",
            )
            return
        }
        if (!actionInFlight.compareAndSet(false, true)) return
        val studyMode = captured.owner.mode
        val preview = previewFor(detail, studyMode).ifBlank { previewFor(detail, captured.mode) }
        saveFeedbackFlow.value = saveFeedbackFlow.value.copy(
            status = EntryDetailSaveStatus.PENDING,
            action = EntryDetailSaveAction.QUEUE_PRACTICE,
            navigateToLearnAllowed = false,
        )
        viewModelScope.launch {
            try {
                val receipt = userData.captureLearnOwnerReceipt(captured.owner)
                val outcome = if (receipt == null) {
                    UserDataRepository.EntryDetailMutationOutcome.Denied
                } else {
                    userData.queueWordForPracticeOwned(
                        receipt = receipt,
                        origin = captured.dictionaryOrigin,
                        entryId = detail.entry.id,
                        language = detail.entry.language,
                        headword = detail.entry.headword,
                        preview = preview,
                    )
                }
                saveFeedbackFlow.value = reduceEntryDetailSaveOutcome(
                    captured = captured,
                    current = currentActionCapture(detail.entry.id),
                    outcome = outcome,
                    targetIsFavorite = false,
                    action = EntryDetailSaveAction.QUEUE_PRACTICE,
                    allowLearnNavigation = true,
                    eventId = saveEventSeq.incrementAndGet(),
                )
            } catch (cancelled: CancellationException) {
                saveFeedbackFlow.value = EntryDetailSaveFeedback(
                    status = EntryDetailSaveStatus.UNKNOWN,
                    action = EntryDetailSaveAction.QUEUE_PRACTICE,
                    eventId = saveEventSeq.incrementAndGet(),
                    messageKey = "entry_save_unconfirmed",
                )
                throw cancelled
            } finally {
                actionInFlight.set(false)
            }
        }
    }

    fun markAsKnown() {
        val state = uiState.value
        val detail = state.detail ?: return
        val captured = currentActionCapture(detail.entry.id) ?: run {
            saveFeedbackFlow.value = EntryDetailSaveFeedback(
                status = EntryDetailSaveStatus.FAILED,
                action = EntryDetailSaveAction.MARK_KNOWN,
                eventId = saveEventSeq.incrementAndGet(),
                messageKey = "entry_save_failed",
            )
            return
        }
        if (!actionInFlight.compareAndSet(false, true)) return
        val studyMode = captured.owner.mode
        val preview = previewFor(detail, studyMode).ifBlank { previewFor(detail, captured.mode) }
        saveFeedbackFlow.value = saveFeedbackFlow.value.copy(
            status = EntryDetailSaveStatus.PENDING,
            action = EntryDetailSaveAction.MARK_KNOWN,
            navigateToLearnAllowed = false,
        )
        viewModelScope.launch {
            try {
                val receipt = userData.captureLearnOwnerReceipt(captured.owner)
                val outcome = if (receipt == null) {
                    UserDataRepository.EntryDetailMutationOutcome.Denied
                } else {
                    userData.markEntryKnownOwned(
                        receipt = receipt,
                        origin = captured.dictionaryOrigin,
                        entryId = detail.entry.id,
                        language = detail.entry.language,
                        headword = detail.entry.headword,
                        preview = preview,
                    )
                }
                saveFeedbackFlow.value = reduceEntryDetailSaveOutcome(
                    captured = captured,
                    current = currentActionCapture(detail.entry.id),
                    outcome = outcome,
                    targetIsFavorite = false,
                    action = EntryDetailSaveAction.MARK_KNOWN,
                    allowLearnNavigation = false,
                    eventId = saveEventSeq.incrementAndGet(),
                )
            } catch (cancelled: CancellationException) {
                saveFeedbackFlow.value = EntryDetailSaveFeedback(
                    status = EntryDetailSaveStatus.UNKNOWN,
                    action = EntryDetailSaveAction.MARK_KNOWN,
                    eventId = saveEventSeq.incrementAndGet(),
                    messageKey = "entry_save_unconfirmed",
                )
                throw cancelled
            } finally {
                actionInFlight.set(false)
            }
        }
    }

    fun recordPronunciationPractice(knewIt: Boolean) {
        val state = uiState.value
        val detail = state.detail ?: return
        val captured = currentActionCapture(detail.entry.id) ?: return
        if (!actionInFlight.compareAndSet(false, true)) return
        val studyMode = captured.owner.mode
        val preview = previewFor(detail, studyMode).ifBlank { previewFor(detail, captured.mode) }
        viewModelScope.launch {
            try {
                val receipt = userData.captureLearnOwnerReceipt(captured.owner) ?: return@launch
                if (!captured.matches(currentActionCapture(detail.entry.id))) return@launch
                if (!userData.withCurrentLearnOwnerReceipt(receipt) {}) return@launch
                userData.recordAmbientReview(
                    entryId = detail.entry.id,
                    language = detail.entry.language,
                    headword = detail.entry.headword,
                    preview = preview,
                    knewIt = knewIt,
                    skill = com.shohlabs.langlearn.domain.model.LearningSkill.PRODUCTION,
                )
            } finally {
                actionInFlight.set(false)
            }
        }
    }

    private fun previewFor(detail: EntryDetail, mode: DictionaryMode): String {
        val targetLang = mode.translationTarget(detail.entry.language)
        return detail.translations[targetLang].orEmpty()
            .take(4)
            .joinToString(", ") { it.headword }
    }

    class Factory(
        private val entryId: Long,
        private val dictionary: DictionaryRepository,
        private val userData: UserDataRepository,
        private val settings: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            EntryDetailViewModel(entryId, dictionary, userData, settings) as T
    }
}
