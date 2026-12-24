package com.shohlabs.langlearn.ui.search

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.HistoryEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Entry
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.SearchOutcome
import com.shohlabs.langlearn.ui.components.loadWordIllustration
import java.time.LocalDate

internal data class WordOfTheDayUi(
    val entry: Entry,
    val preview: String,
    val previewLanguage: Language,
    val picture: ImageBitmap,
)

internal data class PreparedPicturedDailyWord(
    val entry: Entry,
    val picture: ImageBitmap,
    val previews: Map<DictionaryMode, String>,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val dictionary: DictionaryRepository,
    private val userData: UserDataRepository,
    private val settings: SettingsRepository,
    initialQuery: String = "",
) : ViewModel() {

    private val _query = MutableStateFlow(initialQuery)
    val query: StateFlow<String> = _query

    private val _voiceRevision = MutableStateFlow(Any())
    internal val voiceRevision: StateFlow<Any> = _voiceRevision
    internal val voiceDictionaryOrigin = settings.dictionaryStudyOrigin
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    internal val voicePracticeFrame = settings.practicePresentation

    internal fun voiceFrameCurrent(frame: LocalVoiceSearchFrame): Boolean =
        (frame.origin.owner.registered || frame.origin.owner.admitsAdultFeature) && frame.origin == voiceDictionaryOrigin.value &&
            frame.practiceFrame === voicePracticeFrame.value && frame.practiceFrame.allows(frame.origin.owner) &&
            frame.revision === _voiceRevision.value && optimisticMode.value == null &&
            mode.value == frame.origin.dictionaryMode && localVoiceLanguage(mode.value) == frame.locale &&
            _query.value == frame.query

    /** Run the actual short, non-suspending OS dispatch inside the same Settings
     * admission that checks the rendered dictionary/learner origin. The callback
     * must not reenter Settings; recognizer results are posted separately. */
    internal suspend fun withCurrentVoiceSearchAction(
        frame: LocalVoiceSearchFrame, isCurrentVisit: () -> Boolean, action: () -> Unit,
    ): Boolean {
        var dispatched = false
        if (!voiceFrameCurrent(frame) || !isCurrentVisit()) return false
        val current = settings.withCurrentDictionaryStudyOrigin(frame.origin) {
            dispatched = dispatchCurrentVoiceAction(
                isCurrent = { voiceFrameCurrent(frame) && isCurrentVisit() },
                action = action,
            )
        }
        return current && dispatched
    }

    internal suspend fun acceptVoiceSearch(frame: LocalVoiceSearchFrame, spoken: String, isCurrentVisit: () -> Boolean): Boolean {
        if (spoken.isBlank() || spoken.length > 1000 || !voiceFrameCurrent(frame) || !isCurrentVisit()) return false
        var accepted = false
        val current = settings.withCurrentDictionaryStudyOrigin(frame.origin) {
            if (voiceFrameCurrent(frame) && isCurrentVisit()) {
                onQueryChange(spoken)
                accepted = true
            }
        }
        return current && accepted
    }

    private val optimisticMode = MutableStateFlow<DictionaryMode?>(null)
    val mode: StateFlow<DictionaryMode> = combine(settings.mode, optimisticMode) { persisted, pending ->
        pending ?: persisted
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DictionaryMode.TJ_RU)

    val speechRate: StateFlow<Float> = settings.speechRate
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1.0f)

    val recent: StateFlow<List<HistoryEntity>> = userData.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    internal val immersionLevel = settings.immersionLevel

    internal suspend fun loadPicturedDailyWord(context: Context, date: LocalDate): PreparedPicturedDailyWord? =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val catalog = WordImageCatalog.fromAssets(appContext)
            val featured = optionalHomeRead {
                dictionary.picturedHomeWordOfTheDay(catalog, date) { key ->
                    loadWordIllustration(appContext, key)
                }
            } ?: return@withContext null
            val previews = DictionaryMode.entries.associateWith { mode ->
                optionalHomeRead { dictionary.preview(featured.word.id, mode) }.orEmpty()
            }
            PreparedPicturedDailyWord(featured.word, featured.picture, previews)
        }

    private suspend fun <T> optionalHomeRead(read: suspend () -> T): T? =
        try {
            read()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A failed optional offline read must not hide the rest of Explore.
            null
        }

    val outcome: StateFlow<SearchOutcome> = combine(
        _query.debounce { if (it.isBlank()) 0L else 150L },
        mode,
    ) { q, m -> q to m }
        .flatMapLatest { (q, m) ->
            flow {
                if (q.isBlank()) emit(SearchOutcome.Empty)
                else emit(dictionary.search(q, m))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchOutcome.Empty)

    internal fun invalidateVoiceSearch() { _voiceRevision.value = Any() }

    fun onQueryChange(value: String) {
        invalidateVoiceSearch()
        _query.value = value
    }

    fun appendLetter(ch: Char) {
        onQueryChange(_query.value + ch)
    }

    fun onModeChange(newMode: DictionaryMode) {
        if (mode.value == newMode) return
        _voiceRevision.value = Any()
        optimisticMode.value = newMode
        viewModelScope.launch {
            settings.setMode(newMode)
            if (optimisticMode.value == newMode) {
                optimisticMode.value = null
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch { userData.clearHistory() }
    }

    class Factory(
        private val dictionary: DictionaryRepository,
        private val userData: UserDataRepository,
        private val settings: SettingsRepository,
        private val initialQuery: String = "",
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SearchViewModel(dictionary, userData, settings, initialQuery) as T
    }
}
