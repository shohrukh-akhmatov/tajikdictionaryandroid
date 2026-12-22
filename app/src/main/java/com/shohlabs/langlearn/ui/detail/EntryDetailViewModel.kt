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
                    val generation = previewGeneration.value + 1L
                    previewGeneration.value = generation
                    canonicalReceipt.value = null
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
            val mode = settings.mode.first()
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

    fun toggleFavorite() {
        val state = uiState.value
        val detail = state.detail ?: return
        viewModelScope.launch {
            userData.setFavorite(
                entryId = detail.entry.id,
                language = detail.entry.language,
                headword = detail.entry.headword,
                preview = previewFor(detail, state.mode),
                favorite = !state.isFavorite,
            )
        }
    }

    fun queueForPractice() {
        val state = uiState.value
        val detail = state.detail ?: return
        viewModelScope.launch {
            val studyMode = settings.studyMode.first()
            userData.queueWordForPractice(
                entryId = detail.entry.id,
                language = detail.entry.language,
                headword = detail.entry.headword,
                preview = previewFor(detail, studyMode).ifBlank { previewFor(detail, state.mode) },
            )
        }
    }

    fun markAsKnown() {
        val state = uiState.value
        val detail = state.detail ?: return
        viewModelScope.launch {
            val studyMode = settings.studyMode.first()
            userData.markEntryKnown(
                entryId = detail.entry.id,
                language = detail.entry.language,
                headword = detail.entry.headword,
                preview = previewFor(detail, studyMode).ifBlank { previewFor(detail, state.mode) },
            )
        }
    }

    fun recordPronunciationPractice(knewIt: Boolean) {
        val state = uiState.value
        val detail = state.detail ?: return
        viewModelScope.launch {
            val studyMode = settings.studyMode.first()
            userData.recordAmbientReview(
                entryId = detail.entry.id,
                language = detail.entry.language,
                headword = detail.entry.headword,
                preview = previewFor(detail, studyMode).ifBlank { previewFor(detail, state.mode) },
                knewIt = knewIt,
                skill = com.shohlabs.langlearn.domain.model.LearningSkill.PRODUCTION,
            )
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
