package com.shohlabs.langlearn.ui.search

import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.ui.today.PrivatePreviewMemoryOwner
import com.shohlabs.langlearn.core.SupportDiagnostics
import com.shohlabs.langlearn.core.SupportFeedbackDialog
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.outlined.AutoAwesome
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.text.TajikTransliterator
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.PartOfSpeech
import com.shohlabs.langlearn.domain.model.SearchMatchType
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.ModeSwitcher
import com.shohlabs.langlearn.ui.components.PosBadge
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.components.TajikLettersRow
import com.shohlabs.langlearn.ui.components.WordRow
import com.shohlabs.langlearn.ui.components.localizedLabel
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.ui.history.HistoryPane
import com.shohlabs.langlearn.ui.mywords.SavedWordsPane
import com.shohlabs.langlearn.ui.share.ShareCardIconButton
import com.shohlabs.langlearn.ui.share.ShareCardsContent
import com.shohlabs.langlearn.ui.share.WordSpotlight

enum class DictionarySegment {
    EXPLORE,
    SAVED,
    HISTORY,
}

private enum class SearchViewState {
    HOME,
    SUGGEST_MODE,
    EMPTY,
    RESULTS,
}

internal fun interface PrivateLookupFocus {
    fun requestIfCurrent(focus: () -> Unit): Boolean
}

@Composable
internal fun SearchScreen(
    viewModel: SearchViewModel,
    settings: SettingsRepository,
    userData: UserDataRepository,
    dictionary: DictionaryRepository,
    settings: SettingsRepository,
    onEntryClick: (Long) -> Unit,
    onPracticeSaved: () -> Unit,
    initialSegment: DictionarySegment? = null,
    onInitialSegmentConsumed: () -> Unit = {},
    headerActions: @Composable () -> Unit = {},
    todayDashboard: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    privateLookupLesson: (@Composable (String, DictionaryMode, (PrivateLookupFocus) -> Unit) -> Unit)? = null,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val outcome by viewModel.outcome.collectAsStateWithLifecycle()
    val wordOfTheDay by viewModel.wordOfTheDay.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val speechRate by viewModel.speechRate.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val speaker = rememberTtsSpeaker()
    val searchContext = LocalContext.current
    var fieldValue by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    var pendingMissingWord by remember { mutableStateOf<String?>(null) }
    var selectedPosFilter by remember(query, mode) { mutableStateOf<PartOfSpeech?>(null) }
    var activeSegment by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(DictionarySegment.EXPLORE)
    }
    var revealLocalToday by remember { mutableStateOf<PrivateLookupFocus?>(null) }
    androidx.compose.runtime.LaunchedEffect(initialSegment) {
        if (initialSegment != null) {
            activeSegment = initialSegment
            onInitialSegmentConsumed()
        }
    }

    val voiceSearchLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                fieldValue = TextFieldValue(spoken, TextRange(spoken.length))
                viewModel.onQueryChange(spoken)
            }
        }
    }
    if (fieldValue.text != query) {
        // Query changed from outside (share / "process text" intent): put the caret at the end.
        fieldValue = TextFieldValue(query, TextRange(query.length))
    }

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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.tab_dictionary),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModeSwitcher(mode = mode, onModeChange = viewModel::onModeChange)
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
                val voiceBcp = remember(mode) {
                    listOf(mode.partner, mode.base).firstNotNullOfOrNull { lang ->
                        when (lang) {
                            Language.ENGLISH -> "en-US"
                            Language.RUSSIAN -> "ru-RU"
                            Language.UZBEK -> "uz-UZ"
                            Language.TAJIK -> null
                        }
                    }
                }
                val speechAvailable = remember(searchContext, voiceBcp) {
                    voiceBcp != null && searchContext.packageManager
                        .queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0)
                        .isNotEmpty()
                }
                CompactSearchBar(
                    value = fieldValue,
                    placeholder = placeholder,
                    onValueChange = { v ->
                        fieldValue = v
                        if (v.text != query) viewModel.onQueryChange(v.text)
                    },
                    onVoiceSearch = if (speechAvailable) {
                        {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceBcp)
                            }
                            runCatching { voiceSearchLauncher.launch(intent) }.onFailure {
                                Toast.makeText(searchContext, "Voice search unavailable on this device.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else {
                        null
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
                        fieldValue = fieldValue.insertAtCaret(token)
                        viewModel.onQueryChange(fieldValue.text)
                    },
                )
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        )

        if (todayDashboard != null && query.isNotBlank()) {
            privateLookupLesson?.invoke(query, mode) { request ->
                // Only the variant-authorized explicit tap requests this transient focus.
                revealLocalToday = request
                activeSegment = DictionarySegment.EXPLORE
                fieldValue = TextFieldValue("")
                viewModel.onQueryChange("")
            }
        }

        val viewState = when {
            query.isBlank() -> SearchViewState.HOME
            outcome.suggestedMode != null -> SearchViewState.SUGGEST_MODE
            outcome.results.isEmpty() -> SearchViewState.EMPTY
            else -> SearchViewState.RESULTS
        }

        AnimatedContent(
            targetState = viewState,
            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
            label = "searchContent",
            modifier = Modifier.weight(1f),
        ) { state ->
            when (state) {
                SearchViewState.HOME -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        AdaptiveChipRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = activeSegment == DictionarySegment.EXPLORE,
                                onClick = { activeSegment = DictionarySegment.EXPLORE },
                                label = { Text(stringResource(R.string.dict_segment_explore)) },
                            )
                            FilterChip(
                                selected = activeSegment == DictionarySegment.SAVED,
                                onClick = { activeSegment = DictionarySegment.SAVED },
                                label = { Text(stringResource(R.string.dict_segment_saved)) },
                            )
                            FilterChip(
                                selected = activeSegment == DictionarySegment.HISTORY,
                                onClick = { activeSegment = DictionarySegment.HISTORY },
                                label = { Text(stringResource(R.string.dict_segment_history)) },
                            )
                        }

                        when (activeSegment) {
                            DictionarySegment.EXPLORE -> PrivatePreviewMemoryOwner(settings) {
                                val exploreState = rememberLazyListState()
                                androidx.compose.runtime.LaunchedEffect(revealLocalToday, todayDashboard != null) {
                                    val request = revealLocalToday
                                    if (request != null && todayDashboard != null) {
                                        val focused = request.requestIfCurrent {
                                            // Only the optional word-of-the-day item precedes Today.
                                            exploreState.requestScrollToItem(if (wordOfTheDay == null) 0 else 1)
                                        }
                                        if (focused) keyboard?.hide()
                                        revealLocalToday = null
                                    }
                                }
                                LazyColumn(
                                    state = exploreState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                                ) {
                                    wordOfTheDay?.let { wotd ->
                                        item(key = "wotd") {
                                            val canSpeakWotd = speaker.canSpeak(wotd.entry.language) ||
                                                (wotd.preview.isNotEmpty() && speaker.canSpeak(mode.partner))
                                            
                                            // Explicitly badge WOTD audio when tg TTS is unavailable per WS-2 Core Polish
                                            val tgTtsMissing = wotd.entry.language == com.shohlabs.langlearn.domain.model.Language.TAJIK && !speaker.canSpeak(wotd.entry.language)
                                            val badgeLabel = if (tgTtsMissing && wotd.preview.isNotEmpty() && speaker.canSpeak(mode.partner)) {
                                                if (mode.partner == com.shohlabs.langlearn.domain.model.Language.ENGLISH) "🔊 EN" else "🔊 RU"
                                            } else null

                                            WordOfTheDayCard(
                                                item = wotd,
                                                canSpeak = canSpeakWotd,
                                                badgeLabel = badgeLabel,
                                                onSpeak = {
                                                    if (speaker.canSpeak(wotd.entry.language)) {
                                                        speaker.speak(wotd.entry.headword, wotd.entry.language, speechRate, "wotd")
                                                    } else if (wotd.preview.isNotEmpty()) {
                                                        val firstMeaning = wotd.preview.substringBefore(',').trim()
                                                        speaker.speak(firstMeaning, mode.partner, speechRate, "wotd_tr")
                                                    }
                                                },
                                                onClick = { onEntryClick(wotd.entry.id) },
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                            )
                                            Spacer(Modifier.height(20.dp))
                                        }
                                    }

                                    todayDashboard?.let { dashboard ->
                                        item(key = "today_dashboard") {
                                            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                                dashboard()
                                            }
                                            Spacer(Modifier.height(20.dp))
                                        }
                                    }

                                    if (recent.isNotEmpty()) {
                                        val recentItems = recent.take(5)
                                        item(key = "recent_header") {
                                            SectionHeader(
                                                title = stringResource(R.string.recent_searches),
                                                actionLabel = stringResource(R.string.see_all),
                                                onAction = { activeSegment = DictionarySegment.HISTORY },
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                            )
                                            Spacer(Modifier.height(4.dp))
                                        }
                                        item(key = "recent_card") {
                                            AppCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                                                recentItems.forEachIndexed { idx, item ->
                                                    WordRow(
                                                        language = Language.fromCode(item.lang),
                                                        headword = item.headword,
                                                        preview = item.preview,
                                                        onClick = { onEntryClick(item.entryId) },
                                                    )
                                                    if (idx < recentItems.lastIndex) {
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
                            DictionarySegment.SAVED -> {
                                SavedWordsPane(
                                    userData = userData,
                                    dictionary = dictionary,
                                    settings = settings,
                                    onEntryClick = onEntryClick,
                                    onPracticeSaved = onPracticeSaved,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            DictionarySegment.HISTORY -> {
                                HistoryPane(
                                    userData = userData,
                                    onEntryClick = onEntryClick,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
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
                                onClick = { viewModel.onModeChange(suggested) },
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
                            onClick = { pendingMissingWord = query.trim() },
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
                    val presentPos = allowedPos.filter { p -> outcome.results.any { it.pos == p } }
                    val filteredResults = if (selectedPosFilter != null && selectedPosFilter in presentPos) {
                        outcome.results.filter { it.pos == selectedPosFilter }
                    } else {
                        outcome.results
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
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
                                        onClick = { selectedPosFilter = null },
                                        label = { Text(stringResource(R.string.vocab_filter_all)) },
                                    )
                                    presentPos.forEach { pos ->
                                        FilterChip(
                                            selected = selectedPosFilter == pos,
                                            onClick = { selectedPosFilter = if (selectedPosFilter == pos) null else pos },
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
                                                onClick = { pendingMissingWord = query.trim() },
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

                        item(key = "results_card") {
                            AppCard {
                                filteredResults.forEachIndexed { index, row ->
                                    WordRow(
                                        language = row.language,
                                        headword = row.headword,
                                        preview = row.preview,
                                        pos = row.pos,
                                        onClick = { onEntryClick(row.id) },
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
                                            onClick = { onEntryClick(row.id) },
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

    pendingMissingWord?.let { missingWord ->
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
            onDismiss = { pendingMissingWord = null },
        )
    }
}

@Composable
private fun CompactSearchBar(
    value: TextFieldValue,
    placeholder: String,
    onValueChange: (TextFieldValue) -> Unit,
    onVoiceSearch: (() -> Unit)?,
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
            if (onVoiceSearch != null) {
                IconButton(
                    onClick = onVoiceSearch,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = stringResource(R.string.search_voice_action),
                        tint = MaterialTheme.colorScheme.primary,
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
    AppCard(
        modifier = modifier,
        cornerRadius = 20.dp,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Text(
                        stringResource(R.string.word_of_the_day),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.entry.headword,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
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
                            modifier = Modifier.size(42.dp),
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
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
}
