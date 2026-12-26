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
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.matchesLegacyEntrySnapshot
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Entry
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ImmersionMode

class EntryCanonicalPreview(val detail: EntryDetail, val target: Language, val text: String, val mode: DictionaryMode)

/** Exact public load identity; no optional learner owner participates. */
internal fun publicContributionReadMatches(
    readFrame: Any, currentFrame: Any, renderedDetail: Any, loadedDetail: Any?,
    modeMatches: Boolean, loadingOrFailed: Boolean, visibleRouteMatches: Boolean,
): Boolean = readFrame === currentFrame && renderedDetail === loadedDetail &&
    modeMatches && !loadingOrFailed && visibleRouteMatches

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

/** The physical learner store and dictionary visit captured before the visible detail load. */
private class MountedEntryActionOwner(
    val receipt: LearnOwnerReceipt,
    val origin: DictionaryStudyOrigin,
    val frame: PracticePresentation,
    val detail: EntryDetail,
)

private class EntryDetailMutationRequest(
    val capture: EntryDetailActionCapture,
    val mounted: MountedEntryActionOwner,
    val source: QualifiedEntryPreviewReceipt,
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
    val loadFailed: Boolean = false,
    val canRetryLoad: Boolean = false,
)

private data class EntryDetailLoadState(
    val detail: EntryDetail? = null,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val canRetry: Boolean = false,
)

internal fun sameEntryDetailRetryContext(
    expectedMode: DictionaryMode, observedMode: DictionaryMode?,
    expectedOrigin: DictionaryStudyOrigin?, observedOrigin: DictionaryStudyOrigin?,
    expectedFrame: PracticePresentation, observedFrame: PracticePresentation,
): Boolean = expectedMode == observedMode && expectedOrigin == observedOrigin && expectedFrame === observedFrame

/** Retry never captures a different learner, dictionary mode or mounted store. */
private class OriginalEntryDetailLoad(
    val mode: DictionaryMode,
    val origin: DictionaryStudyOrigin?,
    val frame: PracticePresentation,
    val receipt: LearnOwnerReceipt?,
)

class EntryDetailViewModel(
    private val entryId: Long,
    private val dictionary: DictionaryRepository,
    private val userData: UserDataRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val loaded = MutableStateFlow(EntryDetailLoadState())
    private var originalLoad: OriginalEntryDetailLoad? = null
    private val canonicalReceipt = MutableStateFlow<QualifiedEntryPreviewReceipt?>(null)
    private val mountedActionOwner = MutableStateFlow<MountedEntryActionOwner?>(null)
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
    // projected by a stale combined UI state. The guarded legacy writer may use
    // this exact read proof, never as cross-package identity or migration authority.
    val canonicalPreview: StateFlow<EntryCanonicalPreview?> = combine(
        canonicalReceipt, loaded, settings.dictionaryStudyOrigin,
        settings.practicePresentation, previewGeneration,
    ) { receipt, load, origin, frame, generation ->
        receipt?.takeIf {
            it === canonicalReceipt.value && frame === settings.practicePresentation.value &&
                generation == previewGeneration.value && load.detail === loaded.value.detail &&
                currentEntryPreviewRequest(it.origin, origin, it.frame, frame, it.detail, load.detail, it.generation, generation)
        }?.let {
            EntryCanonicalPreview(it.detail, it.proof.previewTarget, it.proof.preview, it.origin.dictionaryMode)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun observeCanonicalPreview() {
        viewModelScope.launch {
            combine(loaded, settings.dictionaryStudyOrigin, settings.practicePresentation, mountedActionOwner) { load, origin, frame, mounted ->
                Triple(load, origin, frame) to mounted
            }.collectLatest { (context, mounted) ->
                    val (load, origin, frame) = context
                    // Retire even a canceled/failed request, including A -> B -> A.
                    val generation = maxOf(previewGeneration.value, routeGeneration.value) + 1L
                    previewGeneration.value = generation
                    routeGeneration.value = generation
                    canonicalReceipt.value = null
                    latestOrigin.value = origin
                    val detail = load.detail ?: return@collectLatest
                    val bound = mounted ?: return@collectLatest
                    val owner = bound.receipt.settingsOwner
                    if (load.loading || origin == null || detail !== bound.detail || origin != bound.origin ||
                        owner != origin.owner || frame !== bound.frame ||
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
                                    detail, loaded.value.detail, generation, previewGeneration.value,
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

    private val retryEligibility = combine(
        loaded, settings.mode, settings.dictionaryStudyOrigin, settings.practicePresentation,
        userData.mountedLearnStoreWitness,
    ) { state, mode, origin, frame, witness ->
        val request = originalLoad
        state.failed && state.canRetry && request != null &&
            sameEntryDetailRetryContext(request.mode, mode, request.origin, origin, request.frame, frame) &&
            frame === settings.practicePresentation.value && (request.receipt == null ||
                (witness != null && witness === userData.currentLearnStoreWitness() &&
                    userData.isCurrentReaderLibraryMount(request.receipt, frame, witness)))
    }

    val uiState: StateFlow<EntryDetailUiState> = combine(
        combine(loaded, userData.favorites, userData.flashcard(entryId), canonicalReceipt, retryEligibility) { load, favorites, card, proof, retry ->
            Triple(load, favorites.firstOrNull { it.entryId == entryId }, card) to (proof to retry)
        },
        combine(settings.mode, settings.speechRate, settings.fontScale, ::Triple),
        combine(settings.appLanguage, settings.learnerGoalTag, settings.aiMemoryEnabled, ::Triple),
        combine(settings.placementLevel, settings.installId, settings.immersionLevel, ::Triple),
    ) { (rows, canonicalAndRetry), (mode, rate, scale), (appLang, goalTag, aiMem), (lvl, instId, immRaw) ->
        val (canonical, retryAllowed) = canonicalAndRetry
        val (loadPair, fav, card) = rows
        val (detail, loading) = loadPair
        val displayed = canonical?.takeIf {
            detail != null && it.detail === detail && it.origin.dictionaryMode == mode &&
                it.frame === settings.practicePresentation.value && it === canonicalReceipt.value
        }
        fun matchesSnapshot(id: Long, lang: String, headword: String, preview: String): Boolean =
            detail != null && displayed != null && matchesLegacyEntrySnapshot(
                id, lang, headword, preview, detail.entry.id, detail.entry.language, detail.entry.headword, displayed.proof.preview,
            )
        EntryDetailUiState(
            detail = detail,
            isLoading = loading,
            loadFailed = loadPair.failed,
            canRetryLoad = loadPair.canRetry && retryAllowed,
            isFavorite = fav?.let { matchesSnapshot(it.entryId, it.lang, it.headword, it.preview) } == true,
            cardProgress = card?.takeIf { matchesSnapshot(it.entryId, it.lang, it.headword, it.preview) },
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
            try {
                val mode = settings.mode.first()
                latestMode.value = mode
                val original = settings.dictionaryStudyOrigin.first()
                val frame = settings.practicePresentation.value
                val receipt = original?.takeIf {
                    it.dictionaryMode == mode && frame.allows(it.owner)
                }?.let { userData.captureLearnOwnerReceipt(it.owner) }
                val request = OriginalEntryDetailLoad(mode, original, frame, receipt)
                originalLoad = request
                loadDetail(request, retry = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // If the original context could not even be captured, reopen
                // instead of acquiring a new owner on a stale route.
                loaded.value = EntryDetailLoadState(loading = false, failed = true)
            }
        }
    }

    private fun retryContextCurrent(request: OriginalEntryDetailLoad): Boolean {
        if (request !== originalLoad || !sameEntryDetailRetryContext(
                request.mode, latestMode.value, request.origin, latestOrigin.value,
                request.frame, settings.practicePresentation.value,
            )
        ) return false
        val receipt = request.receipt ?: return true // Public read only; never reacquire a receipt.
        val witness = userData.currentLearnStoreWitness() ?: return false
        return userData.isCurrentReaderLibraryMount(receipt, request.frame, witness)
    }

    private suspend fun retryContextCommitted(request: OriginalEntryDetailLoad): Boolean {
        if (!retryContextCurrent(request)) return false
        val origin = request.origin ?: return true // No owner or history authority.
        return settings.withCurrentDictionaryStudyOrigin(origin) {} && retryContextCurrent(request)
    }

    /** Public display authority only; no learner receipt acquisition or write.
     * The exact original read frame retires permanently on an owner/mode change.
     */
    internal fun admitsPublicContribution(renderedDetail: EntryDetail, renderedMode: DictionaryMode): Boolean {
        val request = originalLoad ?: return false
        val current = loaded.value
        return publicContributionReadMatches(
            request.frame, settings.practicePresentation.value,
            renderedDetail, current.detail,
            request.mode == renderedMode && latestMode.value == renderedMode && uiState.value.mode == renderedMode,
            current.loading || current.failed || uiState.value.isLoading,
            uiState.value.detail === renderedDetail && renderedDetail.entry.id == entryId,
        )
    }

    fun retryLoad() {
        if (!loaded.value.failed || loaded.value.loading || !loaded.value.canRetry) return
        val request = originalLoad ?: return
        if (!retryContextCurrent(request)) {
            loaded.value = EntryDetailLoadState(loading = false, failed = true)
            return
        }
        // Retire the old error before dispatch so duplicate taps cannot race.
        loaded.value = EntryDetailLoadState()
        viewModelScope.launch {
            loadDetail(request, retry = true)
        }
    }

    private suspend fun loadDetail(request: OriginalEntryDetailLoad, retry: Boolean) {
        val mode = request.mode
        val original = request.origin
        val frame = request.frame
        val receipt = request.receipt
        try {
            if (retry && !retryContextCommitted(request)) {
                loaded.value = EntryDetailLoadState(loading = false, failed = true)
                return
            }
            val detail = dictionary.detail(entryId, mode)
            currentCoroutineContext().ensureActive()
            if (retry && !retryContextCommitted(request)) {
                loaded.value = EntryDetailLoadState(loading = false, failed = true)
                return
            }
            val mounted = if (detail != null && receipt != null && original != null &&
                detail.entry.id == entryId && detail.entry.language in mode.languages
            ) MountedEntryActionOwner(receipt, original, frame, detail) else null
            if (mounted != null) {
                userData.withCurrentLearnOwnerReceipt(mounted.receipt, mounted.origin) {
                    if (settings.practicePresentation.value === frame && frame.allows(mounted.origin.owner)) {
                        mountedActionOwner.value = mounted
                    }
                }
            }
            if (retry && !retryContextCurrent(request)) {
                mountedActionOwner.value = null
                canonicalReceipt.value = null
                loaded.value = EntryDetailLoadState(loading = false, failed = true)
                return
            }
            // Public dictionary display remains usable if the learner/history write is held.
            loaded.value = EntryDetailLoadState(detail, loading = false)
            if (mounted != null && mountedActionOwner.value === mounted) {
                // Optional owned history writes must not turn a successful public read into a failed load.
                try {
                    userData.recordViewOwned(
                        receipt = mounted.receipt,
                        origin = mounted.origin,
                        frame = mounted.frame,
                        dictionary = dictionary,
                        entryId = mounted.detail.entry.id,
                        language = mounted.detail.entry.language,
                        headword = mounted.detail.entry.headword,
                        preview = previewFor(mounted.detail, mode),
                        admit = {
                            mountedActionOwner.value === mounted && loaded.value.detail === mounted.detail &&
                                !loaded.value.loading && latestMode.value == mode &&
                                settings.practicePresentation.value === mounted.frame &&
                                mounted.frame.allows(mounted.origin.owner)
                        },
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // No history success is reported; the public dictionary result stays.
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mountedActionOwner.value = null
            canonicalReceipt.value = null
            // The live UI/actual tap independently checks this frozen context.
            loaded.value = EntryDetailLoadState(loading = false, failed = true, canRetry = true)
        }
    }

    private fun captureMutation(expectedEntryId: Long): EntryDetailMutationRequest? {
        val detail = loaded.value.detail ?: return null
        val mounted = mountedActionOwner.value ?: return null
        val source = canonicalReceipt.value ?: return null
        val owner = latestOwner.value ?: return null
        val mode = latestMode.value ?: return null
        val origin = latestOrigin.value ?: return null
        val frame = settings.practicePresentation.value
        if (detail.entry.id != expectedEntryId || detail !== mounted.detail || detail !== source.detail ||
            owner != mounted.receipt.settingsOwner || origin != mounted.origin || origin != source.origin ||
            origin.owner != owner || origin.dictionaryMode != mode ||
            frame !== mounted.frame || frame !== source.frame || !frame.allows(owner) ||
            source.generation != previewGeneration.value || source.generation != routeGeneration.value ||
            !matchesCanonicalPreviewEntry(detail.entry, source.proof.entry) || source.proof.preview.isBlank()
        ) return null
        val capture = EntryDetailActionCapture(
            entryId = expectedEntryId,
            profileId = owner.learner.profileId,
            storeIncarnation = owner.learner.epoch,
            mode = mode,
            routeGeneration = routeGeneration.value,
            owner = owner,
            dictionaryOrigin = origin,
        )
        return EntryDetailMutationRequest(capture, mounted, source)
    }

    private fun currentActionCapture(expectedEntryId: Long): EntryDetailActionCapture? =
        captureMutation(expectedEntryId)?.capture

    private fun admitsMutation(expected: EntryDetailMutationRequest): Boolean {
        val current = captureMutation(expected.capture.entryId) ?: return false
        return current.mounted === expected.mounted && current.source === expected.source &&
            expected.capture.matches(current.capture)
    }

    /** Re-admit the exact physical learner at the UI publication boundary as well. */
    private suspend fun publishOwnedSaveFeedback(
        request: EntryDetailMutationRequest,
        outcome: UserDataRepository.EntryDetailMutationOutcome,
        targetIsFavorite: Boolean,
        action: EntryDetailSaveAction,
        allowLearnNavigation: Boolean,
    ) {
        val captured = request.capture
        fun publish(current: EntryDetailActionCapture?, result: UserDataRepository.EntryDetailMutationOutcome) {
            saveFeedbackFlow.value = reduceEntryDetailSaveOutcome(
                captured, current, result, targetIsFavorite, action, allowLearnNavigation,
                saveEventSeq.incrementAndGet(),
            )
        }
        if (outcome == UserDataRepository.EntryDetailMutationOutcome.Committed) {
            var published = false
            userData.withCurrentLearnOwnerReceipt(request.mounted.receipt, request.mounted.origin) {
                if (admitsMutation(request)) {
                    publish(captured, outcome)
                    published = true
                }
            }
            if (!published) publish(
                currentActionCapture(captured.entryId),
                UserDataRepository.EntryDetailMutationOutcome.Unknown,
            )
        } else {
            publish(currentActionCapture(captured.entryId), outcome)
        }
    }

    fun toggleFavorite() {
        val state = uiState.value
        val detail = state.detail ?: return
        val request = captureMutation(detail.entry.id) ?: run {
            saveFeedbackFlow.value = EntryDetailSaveFeedback(
                status = EntryDetailSaveStatus.FAILED,
                action = EntryDetailSaveAction.FAVORITE,
                eventId = saveEventSeq.incrementAndGet(),
                messageKey = "entry_save_failed",
            )
            return
        }
        if (!actionInFlight.compareAndSet(false, true)) return
        val captured = request.capture
        val targetFavorite = !state.isFavorite
        val preview = request.source.proof.preview
        saveFeedbackFlow.value = saveFeedbackFlow.value.copy(
            status = EntryDetailSaveStatus.PENDING,
            action = EntryDetailSaveAction.FAVORITE,
            navigateToLearnAllowed = false,
        )
        viewModelScope.launch {
            try {
                val outcome = if (!admitsMutation(request)) {
                    UserDataRepository.EntryDetailMutationOutcome.Denied
                } else {
                    userData.setFavoriteOwned(
                        receipt = request.mounted.receipt,
                        origin = captured.dictionaryOrigin,
                        entryId = detail.entry.id,
                        language = detail.entry.language,
                        headword = detail.entry.headword,
                        preview = preview,
                        favorite = targetFavorite,
                        proof = request.source.proof,
                        admit = { admitsMutation(request) },
                    )
                }
                publishOwnedSaveFeedback(
                    request, outcome, targetFavorite, EntryDetailSaveAction.FAVORITE, false,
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
        val request = captureMutation(detail.entry.id) ?: run {
            saveFeedbackFlow.value = EntryDetailSaveFeedback(
                status = EntryDetailSaveStatus.FAILED,
                action = EntryDetailSaveAction.QUEUE_PRACTICE,
                eventId = saveEventSeq.incrementAndGet(),
                messageKey = "entry_save_failed",
            )
            return
        }
        if (!actionInFlight.compareAndSet(false, true)) return
        val captured = request.capture
        val preview = request.source.proof.preview
        saveFeedbackFlow.value = saveFeedbackFlow.value.copy(
            status = EntryDetailSaveStatus.PENDING,
            action = EntryDetailSaveAction.QUEUE_PRACTICE,
            navigateToLearnAllowed = false,
        )
        viewModelScope.launch {
            try {
                val outcome = if (!admitsMutation(request) || captured.mode != captured.owner.mode) {
                    UserDataRepository.EntryDetailMutationOutcome.Denied
                } else {
                    userData.queueWordForPracticeOwned(
                        receipt = request.mounted.receipt,
                        origin = captured.dictionaryOrigin,
                        entryId = detail.entry.id,
                        language = detail.entry.language,
                        headword = detail.entry.headword,
                        preview = preview,
                        proof = request.source.proof,
                        admit = { admitsMutation(request) },
                    )
                }
                publishOwnedSaveFeedback(
                    request, outcome, false, EntryDetailSaveAction.QUEUE_PRACTICE, true,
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
        val request = captureMutation(detail.entry.id) ?: run {
            saveFeedbackFlow.value = EntryDetailSaveFeedback(
                status = EntryDetailSaveStatus.FAILED,
                action = EntryDetailSaveAction.MARK_KNOWN,
                eventId = saveEventSeq.incrementAndGet(),
                messageKey = "entry_save_failed",
            )
            return
        }
        if (!actionInFlight.compareAndSet(false, true)) return
        val captured = request.capture
        val preview = request.source.proof.preview
        saveFeedbackFlow.value = saveFeedbackFlow.value.copy(
            status = EntryDetailSaveStatus.PENDING,
            action = EntryDetailSaveAction.MARK_KNOWN,
            navigateToLearnAllowed = false,
        )
        viewModelScope.launch {
            try {
                val outcome = if (!admitsMutation(request) || captured.mode != captured.owner.mode) {
                    UserDataRepository.EntryDetailMutationOutcome.Denied
                } else {
                    userData.markEntryKnownOwned(
                        receipt = request.mounted.receipt,
                        origin = captured.dictionaryOrigin,
                        entryId = detail.entry.id,
                        language = detail.entry.language,
                        headword = detail.entry.headword,
                        preview = preview,
                        proof = request.source.proof,
                        admit = { admitsMutation(request) },
                    )
                }
                publishOwnedSaveFeedback(
                    request, outcome, false, EntryDetailSaveAction.MARK_KNOWN, false,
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
