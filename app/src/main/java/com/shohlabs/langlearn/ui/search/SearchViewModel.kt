package com.shohlabs.langlearn.ui.search

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.DictionarySearchBudget
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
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

/** One immutable request ticket. Identity defeats A→B→A within the debounce window. */
internal data class SearchRequestTicket(
    val query: String, val mode: DictionaryMode, val generation: Any, val modeEpoch: String?,
) {
    fun matches(currentQuery: String, currentMode: DictionaryMode, currentGeneration: Any, currentModeEpoch: String?): Boolean =
        query == currentQuery && mode == currentMode && generation === currentGeneration && modeEpoch == currentModeEpoch
}

/** Input callbacks may run before recomposition; compare the current store value. */
internal fun shouldDispatchSearchText(liveQuery: String, nextText: String): Boolean =
    liveQuery !== nextText && (!DictionarySearchBudget.admits(liveQuery) ||
        !DictionarySearchBudget.admits(nextText) || liveQuery != nextText)

/** Each pending selection has unique identity, even for A → B → A. */
internal class PendingSearchMode(val mode: DictionaryMode)

internal fun newPendingSearchMode(
    persisted: DictionaryMode, pending: PendingSearchMode?, selected: DictionaryMode,
): PendingSearchMode? =
    if ((pending?.mode ?: persisted) == selected) null else PendingSearchMode(selected)

internal fun ownsPendingModeCompletion(pending: PendingSearchMode?, completed: PendingSearchMode): Boolean =
    pending === completed

internal fun confirmsPendingMode(
    pending: PendingSearchMode?, selection: PendingSearchMode, persisted: DictionaryMode, originMode: DictionaryMode?,
): Boolean = ownsPendingModeCompletion(pending, selection) &&
    persisted == selection.mode && (originMode == null || originMode == selection.mode)

/** A completed result, or a recoverable failure (null outcome), for exactly one request. */
internal data class CompletedSearchFrame(val request: SearchRequestTicket, val outcome: SearchOutcome?)

@OptIn(ExperimentalCoroutinesApi::class)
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
            DictionarySearchBudget.admits(_query.value) && _query.value == frame.query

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

    private val persistedMode = settings.mode
        .stateIn(viewModelScope, SharingStarted.Eagerly, DictionaryMode.TJ_RU)
    private val optimisticMode = MutableStateFlow<PendingSearchMode?>(null)
    private val _unconfirmedMode = MutableStateFlow<PendingSearchMode?>(null)
    internal val unconfirmedMode: StateFlow<PendingSearchMode?> = _unconfirmedMode
    private val modeWrites = Mutex()
    val mode: StateFlow<DictionaryMode> = combine(persistedMode, optimisticMode) { persisted, pending ->
        pending?.mode ?: persisted
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DictionaryMode.TJ_RU)

    val speechRate: StateFlow<Float> = settings.speechRate
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1.0f)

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

    // Separate from voice invalidation, which can also happen when opening a result.
    private val _searchRevision = MutableStateFlow<Any>(Any())
    internal val searchRevision: StateFlow<Any> = _searchRevision

    private fun SearchRequestTicket.isCurrent(): Boolean {
        val origin = voiceDictionaryOrigin.value
        return DictionarySearchBudget.admits(_query.value) && optimisticMode.value == null &&
            (origin == null || origin.dictionaryMode == this.mode) &&
            matches(_query.value, persistedMode.value, _searchRevision.value, origin?.dictionaryModeEpoch)
    }

    internal val searchFrame: StateFlow<CompletedSearchFrame?> =
        combine(_query, persistedMode, _searchRevision, voiceDictionaryOrigin, optimisticMode) { q, m, revision, origin, pending ->
            SearchRequestTicket(q, m, revision, origin?.dictionaryModeEpoch) to pending
        }
            .flatMapLatest { (request, pending) ->
                flow<CompletedSearchFrame?> {
                    emit(null)
                    if (pending != null || !DictionarySearchBudget.admits(request.query) || request.query.isBlank()) return@flow
                    delay(150)
                    if (!request.isCurrent()) return@flow
                    val result = try {
                        dictionary.search(request.query, request.mode)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A database error is distinct from a successful empty search.
                        null
                    }
                    if (request.isCurrent()) emit(CompletedSearchFrame(request, result))
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    internal fun isCurrentSearchFrame(frame: CompletedSearchFrame?): Boolean =
        frame != null && frame.request.isCurrent() && searchFrame.value === frame

    internal fun retrySearch(frame: CompletedSearchFrame?) {
        if (isCurrentSearchFrame(frame) && frame?.outcome == null) _searchRevision.value = Any()
    }

    internal fun invalidateVoiceSearch() { _voiceRevision.value = Any() }

    fun onQueryChange(value: String) {
        invalidateVoiceSearch()
        if (shouldDispatchSearchText(_query.value, value)) {
            _searchRevision.value = Any()
            _query.value = value
        }
    }

    fun appendLetter(ch: Char) {
        onQueryChange(_query.value + ch)
    }

    fun onModeChange(newMode: DictionaryMode) {
        val selection = newPendingSearchMode(persistedMode.value, optimisticMode.value, newMode) ?: return
        startModeSelection(selection)
    }

    internal fun retryUnconfirmedMode(selection: PendingSearchMode) {
        if (_unconfirmedMode.value === selection && ownsPendingModeCompletion(optimisticMode.value, selection)) {
            // An explicit new attempt; the old write/observer cannot retire it.
            startModeSelection(PendingSearchMode(selection.mode))
        }
    }

    private fun startModeSelection(selection: PendingSearchMode) {
        _voiceRevision.value = Any()
        _searchRevision.value = Any()
        _unconfirmedMode.value = null
        optimisticMode.value = selection
        viewModelScope.launch {
            val written = modeWrites.withLock {
                // Older queued selections never overwrite a newer selection. If an
                // older write has already started, the new one runs after it.
                if (!ownsPendingModeCompletion(optimisticMode.value, selection)) return@withLock false
                try {
                    settings.setMode(selection.mode)
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (ownsPendingModeCompletion(optimisticMode.value, selection)) _unconfirmedMode.value = selection
                    false
                }
            }
            if (!written) return@launch
            // Observe after releasing the write mutex so new selections can proceed.
            // Never clear pending on timeout: an old-mode result could otherwise
            // appear after the new mode has durably committed but not reached this flow.
            val observation = combine(persistedMode, voiceDictionaryOrigin, optimisticMode) { persisted, origin, pending ->
                pending !== selection || confirmsPendingMode(pending, selection, persisted, origin?.dictionaryMode)
            }
            if (withTimeoutOrNull(2_000) { observation.first { it } } == null) {
                if (ownsPendingModeCompletion(optimisticMode.value, selection)) _unconfirmedMode.value = selection
                // The error is actionable, but the observer may still recover on a late acknowledgment.
                observation.first { it }
            }
            if (confirmsPendingMode(optimisticMode.value, selection, persistedMode.value,
                    voiceDictionaryOrigin.value?.dictionaryMode)) {
                _searchRevision.value = Any()
                _unconfirmedMode.value = null
                optimisticMode.value = null
            } else if (ownsPendingModeCompletion(optimisticMode.value, selection)) {
                // An intervening external change invalidated the observation at publication.
                // Keep fail-closed and offer an explicit retry instead of reviving the old mode.
                _unconfirmedMode.value = selection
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
