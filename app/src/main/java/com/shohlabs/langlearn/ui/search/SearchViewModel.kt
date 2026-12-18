package com.shohlabs.langlearn.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.HistoryEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Entry
import com.shohlabs.langlearn.domain.model.SearchOutcome

data class WordOfTheDayUi(val entry: Entry, val preview: String)

private data class CachedWordOfTheDay(
    val entry: Entry,
    val previews: Map<DictionaryMode, String>,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val dictionary: DictionaryRepository,
    private val userData: UserDataRepository,
    private val settings: SettingsRepository,
    initialQuery: String = "",
) : ViewModel() {

    private val queryState = DictionaryQueryState(initialQuery)
    val query: StateFlow<String> = queryState.query

    private val optimisticMode = MutableStateFlow<DictionaryMode?>(null)
    val mode: StateFlow<DictionaryMode> = combine(settings.mode, optimisticMode) { persisted, pending ->
        pending ?: persisted
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DictionaryMode.TJ_RU)

    val speechRate: StateFlow<Float> = settings.speechRate
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1.0f)

    val recent: StateFlow<List<HistoryEntity>> = userData.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val cachedWordOfTheDay: StateFlow<CachedWordOfTheDay?> = flow {
        val entry = dictionary.wordOfTheDay()
        if (entry == null) {
            emit(null)
        } else {
            val previews = DictionaryMode.entries.associateWith { dictionary.preview(entry.id, it) }
            emit(CachedWordOfTheDay(entry, previews))
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val wordOfTheDay: StateFlow<WordOfTheDayUi?> = combine(cachedWordOfTheDay, mode) { cached, currentMode ->
        cached?.let { WordOfTheDayUi(it.entry, it.previews[currentMode].orEmpty()) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val outcome: StateFlow<SearchOutcome> = combine(
        query.debounce { if (it.isBlank()) 0L else 150L },
        mode,
    ) { q, m -> q to m }
        .flatMapLatest { (q, m) ->
            flow {
                if (q.isBlank()) emit(SearchOutcome.Empty)
                else emit(dictionary.search(q, m))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchOutcome.Empty)

    fun onQueryChange(value: String) {
        queryState.replace(value)
    }

    fun appendLetter(ch: Char) {
        queryState.append(ch)
    }

    internal fun clearQueryForPrivateToday(request: PrivateLookupFocus): PrivateLookupFocus =
        queryState.clearForPrivateToday(request)

    fun onModeChange(newMode: DictionaryMode) {
        if (mode.value == newMode) return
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
