package com.shohlabs.langlearn.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.FontScaleSetting
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.ImmersionMode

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
