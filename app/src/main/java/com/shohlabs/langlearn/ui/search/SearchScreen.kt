package com.shohlabs.langlearn.ui.search

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner
import com.shohlabs.langlearn.ads.LocalInlineAdAdmission
import androidx.compose.runtime.CompositionLocalProvider

import com.shohlabs.langlearn.core.SupportDiagnostics
import com.shohlabs.langlearn.core.SupportFeedbackDialog
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.outlined.AutoAwesome
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.ResponsiveContentBox
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.shohlabs.langlearn.ui.components.insertAtCaret
import com.shohlabs.langlearn.ui.components.keyboardDismissExempt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.text.TajikTransliterator
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.PartOfSpeech
import com.shohlabs.langlearn.domain.model.SearchMatchType
import com.shohlabs.langlearn.domain.model.SearchOutcome
import com.shohlabs.langlearn.domain.model.SearchPhraseHit
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.ModeSwitcher
import com.shohlabs.langlearn.ui.components.PicturedDailyWordHero
import com.shohlabs.langlearn.ui.components.PosBadge
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.components.TajikLettersRow
import com.shohlabs.langlearn.ui.components.WordRow
import com.shohlabs.langlearn.ui.components.localizedLabel
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.data.dictionary.DictionarySearchBudget
import com.shohlabs.langlearn.data.dictionary.allowsPicturedDailyPreview
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.ui.history.HistoryPane
import com.shohlabs.langlearn.ui.mywords.SavedWordsPane
import com.shohlabs.langlearn.ui.share.ShareCardIconButton
import com.shohlabs.langlearn.ui.share.ShareCardsContent
import com.shohlabs.langlearn.ui.share.WordSpotlight
import java.time.LocalDate
import java.util.Locale

/** Availability must be checked for the exact text we will speak, so a
 * bundled pronunciation remains usable even without a synthetic voice. */
internal data class PicturedDailyWordSpeech(
    val language: Language,
    val text: String,
    val isPreview: Boolean,
)

internal fun picturedDailyWordSpeech(
    headword: String, language: Language, preview: String, previewLanguage: Language,
    available: (Language, String) -> Boolean,
): PicturedDailyWordSpeech? {
    if (headword.isNotBlank() && available(language, headword)) {
        return PicturedDailyWordSpeech(language, headword, false)
    }
    val firstMeaning = preview.substringBefore(',').trim()
    return if (firstMeaning.isNotEmpty() && available(previewLanguage, firstMeaning)) {
        PicturedDailyWordSpeech(previewLanguage, firstMeaning, true)
    } else null
}

enum class DictionarySegment {
    EXPLORE,
    SAVED,
    HISTORY,
}

/** Read-only shortcut: no cached history count, row, or entry ID is needed.
 * A stale Explore action cannot change the active search/segment. */
internal fun canOpenExploreHistoryShortcut(
    renderedSegment: DictionarySegment,
    currentSegment: DictionarySegment,
    renderedQuery: String,
    currentQuery: String,
    editorText: String,
): Boolean = renderedSegment == DictionarySegment.EXPLORE &&
    currentSegment == renderedSegment && renderedQuery.isBlank() &&
    currentQuery == renderedQuery && editorText == renderedQuery

/** Explicit route/foreground visit identity in addition to the search ticket.
 * Retirement never revives a token, even when segment/mode/route returns to
 * the same displayed value. This object is scoped to the mounted composition. */
internal class SearchPhraseVisit {
    var generation by mutableStateOf<Any>(Any())
        private set
    private var foregroundActive by mutableStateOf(false)

    fun retire() { generation = Any() }

    fun setForeground(active: Boolean) {
        foregroundActive = active
        retire()
    }

    fun admits(captured: Any): Boolean = foregroundActive && generation === captured
}

/** Admit only the exact phrase object from the current immutable search visit.
 * An equal-valued row reconstructed after A→B→A is not the old visit's row. */
internal fun admitsSearchPhraseSelection(
    rendered: CompletedSearchFrame?, hit: SearchPhraseHit, currentVisit: Boolean,
): Boolean = currentVisit && rendered?.outcome?.phraseHits?.any { it === hit } == true

private enum class SearchViewState {
    TOO_LONG,
    HOME,
    LOADING,
    ERROR,
    SUGGEST_MODE,
    EMPTY,
    RESULTS,
}

@Composable
internal fun SearchScreen(
    viewModel: SearchViewModel,
    userData: UserDataRepository,
    onEntryClick: (Long) -> Unit,
    practiceSnapshot: WordGameLaunchSnapshot?,
    onPracticeSaved: (WordGameLaunchSnapshot) -> Unit,
    initialSegment: DictionarySegment? = null,
    onInitialSegmentConsumed: () -> Unit = {},
    headerActions: @Composable () -> Unit = {},
    todayDashboard: (@Composable (Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val completedSearch by viewModel.searchFrame.collectAsStateWithLifecycle()
    val searchRevision by viewModel.searchRevision.collectAsStateWithLifecycle()
    val unconfirmedMode by viewModel.unconfirmedMode.collectAsStateWithLifecycle()
    val searchOrigin by viewModel.voiceDictionaryOrigin.collectAsStateWithLifecycle()
    val queryWithinBudget = DictionarySearchBudget.admits(query)
    val searchResult = completedSearch?.takeIf { queryWithinBudget && it.request.matches(query, mode, searchRevision, searchOrigin?.dictionaryModeEpoch) }
    val outcome = searchResult?.outcome ?: SearchOutcome.Empty
    val speechRate by viewModel.speechRate.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val speaker = rememberTtsSpeaker()
    val searchContext = LocalContext.current
    var fieldValue by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    var pendingMissingWord by remember { mutableStateOf<String?>(null) }
    var selectedPosFilter by remember(searchRevision, mode) { mutableStateOf<PartOfSpeech?>(null) }
    var activeSegment by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(DictionarySegment.EXPLORE)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val phraseVisit = remember(lifecycleOwner) { SearchPhraseVisit() }
    DisposableEffect(lifecycleOwner, phraseVisit) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> phraseVisit.setForeground(true)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY ->
                    phraseVisit.setForeground(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        phraseVisit.setForeground(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose {
            lifecycle.removeObserver(observer)
            phraseVisit.setForeground(false)
        }
    }
    androidx.compose.runtime.LaunchedEffect(initialSegment) {
        if (initialSegment != null) {
            if (activeSegment != initialSegment) {
                viewModel.invalidateVoiceSearch()
                phraseVisit.retire()
            }
            activeSegment = initialSegment
            onInitialSegmentConsumed()
        }
    }

    fun retireVoiceSearch() {
        viewModel.invalidateVoiceSearch()
    }
    fun openMissingWordSupport() {
        retireVoiceSearch()
        if (DictionarySearchBudget.admits(viewModel.query.value) && viewModel.query.value == query) {
            phraseVisit.retire()
            pendingMissingWord = query.trim()
        }
    }
    fun changeSegment(segment: DictionarySegment) {
        if (activeSegment != segment) {
            retireVoiceSearch()
            phraseVisit.retire()
        }
        activeSegment = segment
    }
    BackHandler(enabled = pendingMissingWord == null && (query.isNotEmpty() || activeSegment != DictionarySegment.EXPLORE)) {
        if (query.isNotEmpty()) {
            retireVoiceSearch()
            phraseVisit.retire()
            fieldValue = TextFieldValue("")
            viewModel.onQueryChange("")
            selectedPosFilter = null
        } else if (activeSegment != DictionarySegment.EXPLORE) {
            changeSegment(DictionarySegment.EXPLORE)
        }
    }
    val navigateToEntry: (Long) -> Unit = { id ->
        retireVoiceSearch()
        phraseVisit.retire()
        onEntryClick(id)
    }
    if (shouldDispatchSearchText(fieldValue.text, query)) {
        // Query changed from outside (share / "process text" intent): put the caret at the end.
        fieldValue = TextFieldValue(query, TextRange(query.length))
    }

    val layout = LocalResponsiveLayout.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
    ) {
        // Integrated search & mode header
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = 0.5.dp,
            modifier = Modifier.keyboardDismissExempt(),
        ) {
            ResponsiveContentBox {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = layout.screenHorizontalPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.tab_dictionary),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModeSwitcher(mode = mode, onModeChange = { next ->
                            if (next != mode) {
                                retireVoiceSearch()
                                phraseVisit.retire()
                            }
                            viewModel.onModeChange(next)
                        })
                        headerActions()
                    }
                }

                val placeholder = when (mode) {
                    DictionaryMode.TJ_RU -> stringResource(R.string.search_hint_tj_ru)
                    DictionaryMode.TJ_EN -> stringResource(R.string.search_hint_tj_en)
                    DictionaryMode.RU_EN -> "${stringResource(R.string.lang_russian)} ⇄ ${stringResource(R.string.lang_english)}"
                    DictionaryMode.UZ_EN -> "${stringResource(R.string.lang_uzbek)} ⇄ ${stringResource(R.string.lang_english)}"
                    DictionaryMode.UZ_RU -> "${stringResource(R.string.lang_uzbek)} ⇄ ${stringResource(R.string.lang_russian)}"
                }
                CompactSearchBar(
                    value = fieldValue,
                    placeholder = placeholder,
                    onValueChange = { v ->
                        fieldValue = v
                        if (shouldDispatchSearchText(viewModel.query.value, v.text)) {
                            retireVoiceSearch()
                            phraseVisit.retire()
                            viewModel.onQueryChange(v.text)
                        }
                    },
                    onSearchAction = { keyboard?.hide() },
                )

                val keybarLanguage = when {
                    Language.TAJIK in mode.languages -> Language.TAJIK
                    Language.UZBEK in mode.languages -> Language.UZBEK
                    else -> Language.RUSSIAN
                }
                SpecialCharKeyboardBar(
                    targetLanguage = keybarLanguage,
                    onInsert = { token ->
                        retireVoiceSearch()
                        phraseVisit.retire()
                        fieldValue = fieldValue.insertAtCaret(token)
                        viewModel.onQueryChange(fieldValue.text)
                    },
                )
                }
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        )

        val viewState = when {
            !queryWithinBudget -> SearchViewState.TOO_LONG
            unconfirmedMode != null -> SearchViewState.ERROR
            query.isBlank() -> SearchViewState.HOME
            searchResult == null -> SearchViewState.LOADING
            searchResult.outcome == null -> SearchViewState.ERROR
            outcome.suggestedMode != null -> SearchViewState.SUGGEST_MODE
            outcome.results.isEmpty() && outcome.phraseHits.isEmpty() -> SearchViewState.EMPTY
            else -> SearchViewState.RESULTS
        }

        AnimatedContent(
            targetState = viewState,
            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
            label = "searchContent",
            modifier = Modifier.weight(1f),
        ) { state ->
            val parentAdmission = LocalInlineAdAdmission.current
            val renderedQuery = query
            val renderedMode = mode
            val renderedFrame = searchResult
            val renderedUnconfirmedMode = unconfirmedMode
            val renderedOutcome = outcome
            fun currentSearch(): Boolean = DictionarySearchBudget.admits(fieldValue.text) &&
                DictionarySearchBudget.admits(viewModel.query.value) && fieldValue.text == renderedQuery &&
                viewModel.isCurrentSearchFrame(renderedFrame)
            fun openSearchEntry(id: Long) {
                if (currentSearch()) navigateToEntry(id)
            }
            val renderedSegment = activeSegment
            // Home panes and results share a route and briefly coexist during transitions.
            // Their exact rendered source must still match live query/mode/segment before
            // a provider request or callback; a support dialog also retires the slot.
            val searchAdmission: (AdPlacement) -> Boolean = remember(
                parentAdmission, state, searchRevision, renderedMode, renderedFrame, renderedOutcome, renderedSegment,
            ) {
                { slot ->
                    parentAdmission(slot) && pendingMissingWord == null &&
                        DictionarySearchBudget.admits(fieldValue.text) && DictionarySearchBudget.admits(viewModel.query.value) &&
                        fieldValue.text == renderedQuery && viewModel.query.value == renderedQuery &&
                        viewModel.mode.value == renderedMode && when (slot) {
                            AdPlacement.DICTIONARY_HOME_WORD, AdPlacement.DICTIONARY_HOME_WEEKLY_GOAL ->
                                state == SearchViewState.HOME && renderedQuery.isBlank() &&
                                    renderedSegment == DictionarySegment.EXPLORE && activeSegment == renderedSegment
                            AdPlacement.HISTORY_LIST ->
                                state == SearchViewState.HOME && renderedQuery.isBlank() &&
                                    renderedSegment == DictionarySegment.HISTORY && activeSegment == renderedSegment
                            AdPlacement.SAVED_LIST ->
                                state == SearchViewState.HOME && renderedQuery.isBlank() &&
                                    renderedSegment == DictionarySegment.SAVED && activeSegment == renderedSegment
                            AdPlacement.SEARCH_RESULTS ->
                                state == SearchViewState.RESULTS && renderedQuery.isNotBlank() &&
                                    currentSearch() && renderedOutcome.query == renderedQuery &&
                                    renderedOutcome.suggestedMode == null && (renderedOutcome.results.isNotEmpty() || renderedOutcome.phraseHits.isNotEmpty())
                            else -> false
                        }
                }
            }
            CompositionLocalProvider(LocalInlineAdAdmission provides searchAdmission) {
            when (state) {
                SearchViewState.HOME -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        ResponsiveContentBox {
                            AdaptiveChipRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = layout.screenHorizontalPadding, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FilterChip(
                                    selected = activeSegment == DictionarySegment.EXPLORE,
                                    onClick = { changeSegment(DictionarySegment.EXPLORE) },
                                    label = { Text(stringResource(R.string.dict_segment_explore)) },
                                )
                                FilterChip(
                                    selected = activeSegment == DictionarySegment.SAVED,
                                    onClick = { changeSegment(DictionarySegment.SAVED) },
                                    label = { Text(stringResource(R.string.dict_segment_saved)) },
                                )
                                FilterChip(
                                    selected = activeSegment == DictionarySegment.HISTORY,
                                    onClick = { changeSegment(DictionarySegment.HISTORY) },
                                    label = { Text(stringResource(R.string.dict_segment_history)) },
                                )
                            }
                        }

                        when (activeSegment) {
                            DictionarySegment.EXPLORE -> {
                                val appContext = searchContext.applicationContext
                                var day by remember { mutableStateOf(LocalDate.now()) }
                                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                                    day = LocalDate.now()
                                }
                                val prepared = key(viewModel, appContext, day) {
                                    produceState<PreparedPicturedDailyWord?>(null) {
                                        value = viewModel.loadPicturedDailyWord(appContext, day)
                                    }.value
                                }
                                val immersionLevel by viewModel.immersionLevel.collectAsStateWithLifecycle(initialValue = "")
                                val wordOfTheDay = prepared?.let { featured ->
                                    // Mirror the repository's preview language for reverse lookup modes.
                                    val previewLanguage = if (featured.entry.language == mode.base) mode.partner else mode.base
                                    WordOfTheDayUi(
                                        entry = featured.entry,
                                        preview = if (allowsPicturedDailyPreview(immersionLevel, previewLanguage.code)) {
                                            featured.previews[mode].orEmpty()
                                        } else "",
                                        previewLanguage = previewLanguage,
                                        picture = featured.picture,
                                    )
                                }
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize().responsiveWidth(),
                                    contentPadding = PaddingValues(
                                        horizontal = layout.screenHorizontalPadding,
                                        vertical = 4.dp,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
                                ) {
                                    wordOfTheDay?.let { wotd ->
                                        item(key = "wotd") {
                                            fun availableSpeech() = picturedDailyWordSpeech(
                                                wotd.entry.headword, wotd.entry.language,
                                                wotd.preview, wotd.previewLanguage, speaker::canSpeak,
                                            )
                                            val speech = availableSpeech()
                                            // Make the fallback language explicit if the headword voice is unavailable.
                                            val badgeLabel = if (speech != null && speech.isPreview) {
                                                "🔊 ${speech.language.code.uppercase(Locale.ROOT)}"
                                            } else null

                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                WordOfTheDayCard(
                                                    item = wotd,
                                                    canSpeak = speech != null,
                                                    badgeLabel = badgeLabel,
                                                    onSpeak = {
                                                        val current = availableSpeech()
                                                        // Do not silently switch to a different language after
                                                        // the icon and fallback badge were rendered.
                                                        if (current != null && current == speech) {
                                                            speaker.speak(current.text, current.language, speechRate,
                                                                if (current.isPreview) "wotd_tr" else "wotd")
                                                        }
                                                    },
                                                    onClick = { navigateToEntry(wotd.entry.id) },
                                                )
                                                InlineBanner(AdPlacement.DICTIONARY_HOME_WORD)
                                            }
                                        }
                                    }

                                    todayDashboard?.let { dashboard ->
                                        item(key = "today_dashboard") {
                                            dashboard(wordOfTheDay == null)
                                        }
                                    }

                                    // Never expose cached, unqualified learner history here.
                                    // The History pane owns row admission, exact receipt, and
                                    // fresh text search rather than legacy numeric entry IDs.
                                    item(key = "recent_header") {
                                        SectionHeader(
                                            title = stringResource(R.string.recent_searches),
                                            actionLabel = stringResource(R.string.see_all),
                                            onAction = {
                                                if (canOpenExploreHistoryShortcut(
                                                        renderedSegment, activeSegment, renderedQuery,
                                                        viewModel.query.value, fieldValue.text,
                                                    )) changeSegment(DictionarySegment.HISTORY)
                                            },
                                        )
                                    }
                                    item(key = "bottom_spacer") {
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }
                            }
                            DictionarySegment.SAVED -> {
                                SavedWordsPane(
                                    userData = userData,
                                    onEntryClick = navigateToEntry,
                                    practiceSnapshot = practiceSnapshot,
                                    onPracticeSaved = onPracticeSaved,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            DictionarySegment.HISTORY -> {
                                val historyOriginState = viewModel.voiceDictionaryOrigin.collectAsStateWithLifecycle(initialValue = null)
                                val historyFrameState = viewModel.voicePracticeFrame.collectAsStateWithLifecycle()
                                HistoryPane(
                                    userData = userData,
                                    modifier = Modifier.fillMaxSize(),
                                    origin = historyOriginState.value,
                                    frame = historyFrameState.value,
                                    ownerCurrent = { expected, frame ->
                                        viewModel.voiceDictionaryOrigin.value?.owner == expected &&
                                            viewModel.voicePracticeFrame.value === frame && frame.allows(expected)
                                    },
                                    onSearchCurrentWord = { word ->
                                        // Explicitly search today's dictionary; do not reopen a historic numeric ID.
                                        changeSegment(DictionarySegment.EXPLORE)
                                        viewModel.onQueryChange(word)
                                    },
                                )
                            }
                        }
                    }
                }

                SearchViewState.TOO_LONG -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.search_query_too_long))
                    }
                }

                SearchViewState.LOADING -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                SearchViewState.ERROR -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(stringResource(R.string.search_failed))
                        OutlinedButton(onClick = {
                            if (renderedUnconfirmedMode != null) {
                                viewModel.retryUnconfirmedMode(renderedUnconfirmedMode)
                            } else if (currentSearch()) viewModel.retrySearch(renderedFrame)
                        }) { Text(stringResource(R.string.search_retry)) }
                    }
                }

                SearchViewState.SUGGEST_MODE -> {
                    val suggested = outcome.suggestedMode
                    if (suggested != null) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.Translate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.wrong_mode_hint, suggested.title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    if (currentSearch()) {
                                        if (suggested != mode) retireVoiceSearch()
                                        viewModel.onModeChange(suggested)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(stringResource(R.string.switch_to_mode, suggested.title))
                            }
                        }
                    }
                }

                SearchViewState.EMPTY -> {
                    val context = LocalContext.current
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        EmptyState(
                            icon = Icons.Filled.SearchOff,
                            title = stringResource(R.string.no_results_title),
                            message = stringResource(R.string.no_results_message, query.trim()),
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { if (currentSearch() && renderedFrame?.outcome != null) openMissingWordSupport() },
                        ) {
                            Text(stringResource(R.string.report_missing_word))
                        }
                    }
                }

                SearchViewState.RESULTS -> {
                    val context = LocalContext.current
                    val allowedPos = listOf(
                        PartOfSpeech.NOUN,
                        PartOfSpeech.VERB,
                        PartOfSpeech.ADJECTIVE,
                        PartOfSpeech.ADVERB,
                        PartOfSpeech.PHRASE,
                    )
                    val presentPos = allowedPos.filter { p -> outcome.results.any { it.pos == p } ||
                        (p == PartOfSpeech.PHRASE && outcome.phraseHits.isNotEmpty()) }
                    val filteredResults = if (selectedPosFilter != null && selectedPosFilter in presentPos) {
                        outcome.results.filter { it.pos == selectedPosFilter }
                    } else {
                        outcome.results
                    }
                    val filteredPhraseHits = if (selectedPosFilter == null || selectedPosFilter !in presentPos ||
                        selectedPosFilter == PartOfSpeech.PHRASE) outcome.phraseHits else emptyList()
                    val capturedPhraseVisit = phraseVisit.generation
                    val capturedPhraseOrigin = searchOrigin
                    var selectedPhrase by remember(renderedFrame, renderedSegment, selectedPosFilter, capturedPhraseVisit) {
                        mutableStateOf<SearchPhraseHit?>(null)
                    }
                    fun phraseVisitCurrent(hit: SearchPhraseHit): Boolean =
                        admitsSearchPhraseSelection(renderedFrame, hit, currentSearch() && activeSegment == renderedSegment &&
                            pendingMissingWord == null && phraseVisit.admits(capturedPhraseVisit) &&
                            viewModel.voiceDictionaryOrigin.value == capturedPhraseOrigin)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().responsiveWidth().imePadding(),
                        contentPadding = PaddingValues(layout.screenHorizontalPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (presentPos.size > 1) {
                            item(key = "pos_filters") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilterChip(
                                        selected = selectedPosFilter == null || selectedPosFilter !in presentPos,
                                        onClick = { if (selectedPosFilter != null) phraseVisit.retire(); selectedPosFilter = null },
                                        label = { Text(stringResource(R.string.vocab_filter_all)) },
                                    )
                                    presentPos.forEach { pos ->
                                        FilterChip(
                                            selected = selectedPosFilter == pos,
                                            onClick = { phraseVisit.retire(); selectedPosFilter = if (selectedPosFilter == pos) null else pos },
                                            label = { Text(pos.localizedLabel()) },
                                        )
                                    }
                                }
                            }
                        }
                        val translit = outcome.transliteratedQuery
                        if (outcome.matchType != SearchMatchType.DIRECT || translit != null) {
                            item(key = "fallback_banner") {
                                val bannerText = when {
                                    outcome.matchType == SearchMatchType.WORDS -> stringResource(R.string.match_words_hint)
                                    translit != null && outcome.matchType == SearchMatchType.FUZZY ->
                                        stringResource(R.string.match_translit_hint, translit) + " · " +
                                            stringResource(R.string.match_fuzzy_hint)
                                    translit != null -> stringResource(R.string.match_translit_hint, translit)
                                    outcome.matchType == SearchMatchType.STEM -> stringResource(R.string.match_stem_hint, query.trim())
                                    outcome.matchType == SearchMatchType.FUZZY -> stringResource(R.string.match_fuzzy_hint)
                                    else -> ""
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        Text(
                                            text = bannerText,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        if (outcome.matchType == SearchMatchType.WORDS) {
                                            TextButton(
                                                onClick = { if (currentSearch() && renderedFrame?.outcome != null) openMissingWordSupport() },
                                                contentPadding = PaddingValues(0.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.report_missing_word),
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (filteredPhraseHits.isNotEmpty()) {
                            item(key = "phrasal_hits_header") {
                                SectionHeader(title = stringResource(R.string.nav_phrasal_idioms))
                            }
                            items(filteredPhraseHits, key = { "phrasal:" + it.phraseId }) { hit ->
                                AppCard {
                                    WordRow(
                                        language = Language.ENGLISH,
                                        headword = hit.phrase,
                                        preview = "",
                                        pos = PartOfSpeech.PHRASE,
                                        onClick = {
                                            if (phraseVisitCurrent(hit)) {
                                                retireVoiceSearch()
                                                selectedPhrase = if (selectedPhrase === hit) null else hit
                                            }
                                        },
                                    )
                                    // This is the phrase's own English definition,
                                    // not a copied base-word gloss or entry action.
                                    // No Save, Learn, history ID, or base-entry navigation.
                                    if (selectedPhrase === hit && phraseVisitCurrent(hit)) {
                                        Text(
                                            text = hit.definitionEn,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }

                        if (filteredResults.isNotEmpty()) item(key = "results_card") {
                            AppCard {
                                filteredResults.forEachIndexed { index, row ->
                                    WordRow(
                                        language = row.language,
                                        headword = row.headword,
                                        preview = row.preview,
                                        pos = row.pos,
                                        onClick = { openSearchEntry(row.id) },
                                    )
                                    if (index < filteredResults.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    }
                                }
                            }
                        }

                        if (filteredResults.isNotEmpty() || filteredPhraseHits.isNotEmpty()) {
                            item(key = "ad_search_results") {
                                InlineBanner(AdPlacement.SEARCH_RESULTS)
                            }
                        }

                        if (outcome.phrases.isNotEmpty()) {
                            item(key = "phrases_header") {
                                Spacer(Modifier.height(4.dp))
                                SectionHeader(title = stringResource(R.string.search_phrases_with, query.trim()))
                            }
                            item(key = "phrases_card") {
                                AppCard {
                                    outcome.phrases.forEachIndexed { index, row ->
                                        WordRow(
                                            language = row.language,
                                            headword = row.headword,
                                            preview = row.preview,
                                            pos = row.pos,
                                            onClick = { openSearchEntry(row.id) },
                                        )
                                        if (index < outcome.phrases.lastIndex) {
                                            HorizontalDivider(
                                                thickness = 0.5.dp,
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(queryWithinBudget) {
        if (!queryWithinBudget && pendingMissingWord != null) {
            phraseVisit.retire()
            pendingMissingWord = null
        }
    }
    pendingMissingWord?.takeIf { queryWithinBudget }?.let { missingWord ->
        val context = LocalContext.current
        val diagnostics = remember(missingWord, mode) {
            SupportDiagnostics.buildSummary(
                context = context,
                extraContext = linkedMapOf("Dictionary mode" to mode.title),
            )
        }
        SupportFeedbackDialog(
            subject = context.getString(R.string.missing_word_subject, missingWord),
            initialNote = context.getString(R.string.missing_word_body, missingWord, mode.title),
            diagnostics = diagnostics,
            onDismiss = {
                retireVoiceSearch()
                phraseVisit.retire()
                pendingMissingWord = null
            },
        )
    }
}

@Composable
private fun CompactSearchBar(
    value: TextFieldValue,
    placeholder: String,
    onValueChange: (TextFieldValue) -> Unit,
    onSearchAction: () -> Unit,
) {
    val query = value.text
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (query.isNotEmpty()) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onValueChange(TextFieldValue("")) },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Clear,
                        contentDescription = stringResource(R.string.clear),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }

}

@Composable
private fun WordOfTheDayCard(
    item: WordOfTheDayUi,
    canSpeak: Boolean,
    badgeLabel: String? = null,
    onSpeak: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val layout = LocalResponsiveLayout.current
    AppCard(
        modifier = modifier,
        cornerRadius = 18.dp,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.padding(layout.cardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Text(
                        stringResource(R.string.word_of_the_day),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (badgeLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    LanguageTag(item.entry.language)
                    // The share dialog remembers its content; discard it when this word or disclosure changes.
                    key(item.entry.id, item.previewLanguage, item.preview) {
                        ShareCardIconButton(
                            content = { ctx ->
                                val meanings = item.preview
                                    .split(",", ";")
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .distinct()
                                    .take(3)
                                val spotlight = WordSpotlight(
                                    headword = item.entry.headword,
                                    transliteration = if (item.entry.language == Language.TAJIK) {
                                        TajikTransliterator.toLatin(item.entry.headword).takeIf { it.isNotBlank() }
                                    } else {
                                        null
                                    },
                                    translations = meanings,
                                    exampleTg = null,
                                    examplePartner = null,
                                )
                                ShareCardsContent.wordSpotlight(
                                    ctx,
                                    spotlight,
                                    badgeLabel = ctx.getString(R.string.word_of_the_day),
                                )
                            },
                        )
                    }
                }
            }

            PicturedDailyWordHero(item.picture)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.entry.headword,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        item.entry.pos?.let { PosBadge(it.localizedLabel()) }
                    }
                    if (item.entry.language == Language.TAJIK) {
                        val latin = TajikTransliterator.toLatin(item.entry.headword)
                        if (latin.isNotEmpty()) {
                            Text(
                                text = "/$latin/",
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                if (canSpeak) {
                    Surface(
                        onClick = onSpeak,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = stringResource(R.string.listen),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            if (item.preview.isNotEmpty()) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
                Text(
                    text = item.preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
