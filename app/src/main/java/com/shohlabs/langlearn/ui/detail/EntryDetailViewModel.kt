package com.shohlabs.langlearn.ui.detail

import android.database.sqlite.SQLiteException
import java.io.IOException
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

    private data class WitnessedSave(
        val origin: UserDataRepository.WitnessedFavoriteOrigin,
        val loaded: DictionaryRepository.WitnessedFavoriteDetail,
        val mode: DictionaryMode,
    )
    private var witnessedSave: WitnessedSave? = null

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
            if (dictionary.requiresWitnessedFavoriteSave) {
                val origin = userData.captureWitnessedFavoriteOrigin(settings)
                val proof = try {
                    dictionary.witnessedDetailForSaving(entryId, mode)
                } catch (_: SQLiteException) {
                    null
                }
                if (origin != null && proof != null) witnessedSave = WitnessedSave(origin, proof, mode)
                loaded.value = proof?.detail to false
                return@launch
            }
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
        if (dictionary.requiresWitnessedFavoriteSave) {
            val captured = witnessedSave ?: return
            viewModelScope.launch {
                try {
                    if (settings.mode.first() != captured.mode || witnessedSave !== captured) return@launch
                    userData.insertFreshWitnessedFavorite(
                        captured.origin, captured.loaded, previewFor(captured.loaded.detail, captured.mode),
                    )
                } catch (_: IOException) {
                    // A failed acknowledgement never falls through to ordinary toggle.
                } catch (_: SQLiteException) {
                    // No default mutation as a fallback.
                }
            }
            return
        }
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
        if (dictionary.requiresWitnessedFavoriteSave) return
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
        if (dictionary.requiresWitnessedFavoriteSave) return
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
        if (dictionary.requiresWitnessedFavoriteSave) return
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
