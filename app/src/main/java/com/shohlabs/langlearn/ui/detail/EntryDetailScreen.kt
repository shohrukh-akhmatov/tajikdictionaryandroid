package com.shohlabs.langlearn.ui.detail

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.ResponsiveContentBox
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.text.TajikTransliterator
import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.data.user.FlashcardEntity
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.ui.ai.AiExplainSheet
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.ImmersionMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerDetail
import com.shohlabs.langlearn.domain.model.SearchResult
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.Translation
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.PosBadge
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.components.WordRow
import com.shohlabs.langlearn.ui.components.TtsSpeaker
import com.shohlabs.langlearn.ui.components.localizedLabel
import com.shohlabs.langlearn.ui.components.localizedTopicName
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.ui.share.ShareCardContent
import com.shohlabs.langlearn.ui.share.Preview
import com.shohlabs.langlearn.ui.share.rememberShareCardGate
import com.shohlabs.langlearn.ui.share.ShareCardsContent
import com.shohlabs.langlearn.ui.share.WordSpotlight


/** This is a public dictionary-word prefill, not a feedback submission. */
internal object ContributionLink {
    private const val baseUrl = "https://jahon.web.app/contributions/"
    private val languages = setOf("en", "ru", "tg", "uz")
    fun blankUrl(uiLanguage: String): String = "$baseUrl?lang=${uiLanguage.takeIf { it in languages } ?: "ru"}"
    fun admitsPublicRoute(renderedVisit: Any?, currentVisit: Any?, renderedFrame: Any,
                         currentFrame: Any, sameDetailAndMode: Boolean, resumed: Boolean): Boolean =
        renderedVisit != null && renderedVisit === currentVisit && renderedFrame === currentFrame &&
            sameDetailAndMode && resumed

    private fun isIgnorable(cp: Int): Boolean =
        cp == 0xAD || cp == 0x034F || cp == 0x061C || cp in 0x115F..0x1160 ||
            cp in 0x17B4..0x17B5 || cp in 0x180B..0x180F || cp in 0x200B..0x200F ||
            cp in 0x202A..0x202E || cp in 0x2060..0x206F || cp == 0x3164 ||
            cp in 0xFE00..0xFE0F || cp == 0xFEFF || cp == 0xFFA0 || cp in 0xFFF0..0xFFF8 ||
            cp in 0x1BCA0..0x1BCA3 || cp in 0x1D173..0x1D17A || cp in 0xE0000..0xE0FFF

    fun url(word: String, source: String, target: String, uiLanguage: String): String? {
        if (source !in languages || target !in languages || source == target ||
            word.isBlank() || word.length > 240 ||
            !java.text.Normalizer.isNormalized(word, java.text.Normalizer.Form.NFC)) return null
        var count = 0
        var index = 0
        var needsLetter = true
        while (index < word.length) {
            val cp = word.codePointAt(index)
            if (isIgnorable(cp) || cp in 0xD800..0xDFFF) return null
            val separator = cp in listOf(32, 39, 45, 0x2018, 0x2019, 0x02BB, 0x02BC)
            val letter = Character.isLetter(cp) && !separator
            val mark = Character.getType(cp) in listOf(Character.NON_SPACING_MARK.toInt(),
                Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt())
            if (needsLetter) {
                if (!letter) return null
                needsLetter = false
            } else if (separator) needsLetter = true
            else if (!letter && !mark) return null
            count++
            index += Character.charCount(cp)
        }
        val bytes = word.toByteArray(Charsets.UTF_8)
        if (needsLetter || count > 120 || bytes.size > 480) return null
        val hex = "0123456789ABCDEF"
        val encoded = buildString {
            for (byte in bytes) {
                val b = byte.toInt() and 255
                if (b in 65..90 || b in 97..122 || b in 48..57 || b in listOf(45, 46, 95, 126)) append(b.toChar())
                else { append('%'); append(hex[b shr 4]); append(hex[b and 15]) }
            }
        }
        return "${blankUrl(uiLanguage)}#word=$encoded&source=$source&target=$target"
    }
}

/** An unavailable suggestion is only an informational action; no draft or provider authority. */
internal fun admitsEntrySuggestionNotice(
    originalOwner: PracticeOwnership?, origin: DictionaryStudyOrigin?, renderedFrame: PracticePresentation,
    currentFrame: PracticePresentation, mode: DictionaryMode, sameDetail: Boolean, resumed: Boolean,
): Boolean = originalOwner != null && origin != null && origin.owner == originalOwner &&
    originalOwner.admitsAdultFeature &&
    renderedFrame === currentFrame && currentFrame.allows(originalOwner) &&
    origin.dictionaryMode == mode && sameDetail && resumed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryDetailScreen(
    viewModel: EntryDetailViewModel,
    settings: SettingsRepository,
    onBack: () -> Unit,
    onEntryClick: (Long) -> Unit,
    onTopicClick: (String) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canonicalPreview by viewModel.canonicalPreview.collectAsStateWithLifecycle()
    val saveFeedback by viewModel.saveFeedback.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(saveFeedback.eventId) {
        if (saveFeedback.eventId == 0L) return@LaunchedEffect
        when (saveFeedback.status) {
            EntryDetailSaveStatus.SAVED -> when (saveFeedback.action) {
                EntryDetailSaveAction.QUEUE_PRACTICE ->
                    Toast.makeText(context, context.getString(R.string.detail_queued_toast), Toast.LENGTH_SHORT).show()
                EntryDetailSaveAction.MARK_KNOWN ->
                    Toast.makeText(context, context.getString(R.string.detail_known_toast), Toast.LENGTH_SHORT).show()
                else -> Unit
            }
            EntryDetailSaveStatus.UNKNOWN ->
                Toast.makeText(context, context.getString(R.string.entry_save_unconfirmed), Toast.LENGTH_SHORT).show()
            EntryDetailSaveStatus.FAILED ->
                Toast.makeText(context, context.getString(R.string.entry_save_failed), Toast.LENGTH_SHORT).show()
            else -> Unit
        }
    }
    val speaker = rememberTtsSpeaker()
    val scope = rememberCoroutineScope()
    val shareGate = rememberShareCardGate()
    var showAiSheet by remember { mutableStateOf(false) }
    val suggestionOrigin by settings.dictionaryStudyOrigin.collectAsStateWithLifecycle(initialValue = null)
    val suggestionFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val suggestionLifecycle = LocalLifecycleOwner.current.lifecycle
    val suggestionLifecycleState by suggestionLifecycle.currentStateFlow.collectAsStateWithLifecycle()
    // Public read routes need no learner write receipt. Retire the presentation
    // and foreground visit independently of optional practice authority.
    var contributionVisit by remember(viewModel, suggestionLifecycle) { mutableStateOf<Any?>(null) }
    DisposableEffect(viewModel, suggestionLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> contributionVisit = Any()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> contributionVisit = null
                else -> Unit
            }
        }
        suggestionLifecycle.addObserver(observer)
        onDispose {
            contributionVisit = null
            suggestionLifecycle.removeObserver(observer)
        }
    }
    val renderedContributionVisit = contributionVisit
    val renderedSuggestionOrigin = suggestionOrigin
    val renderedSuggestionFrame = suggestionFrame
    var suggestionOwner by remember(viewModel, settings) { mutableStateOf<PracticeOwnership?>(null) }
    LaunchedEffect(suggestionOwner, suggestionOrigin, suggestionFrame) {
        if (suggestionOwner == null && suggestionFrame === settings.practicePresentation.value) {
            suggestionOrigin?.owner?.takeIf { suggestionFrame.allows(it) }?.let { suggestionOwner = it }
        }
    }

    fun showSuggestionUnavailable(detail: EntryDetail, origin: DictionaryStudyOrigin?, frame: PracticePresentation) {
        val expected = origin ?: return
        fun current(): Boolean = suggestionOrigin == expected &&
            admitsEntrySuggestionNotice(suggestionOwner, expected, frame, settings.practicePresentation.value,
                viewModel.uiState.value.mode, viewModel.uiState.value.detail === detail,
                suggestionLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        if (!current()) return
        scope.launch {
            var admitted = false
            val observed = settings.withCurrentDictionaryStudyOrigin(expected) {
                admitted = current()
            }
            if (observed && admitted && current()) {
                // The approved feature awaits a trusted provider and a physical
                // owner receipt. Do not solicit text, send it, or claim delivery.
                Toast.makeText(context, R.string.diagnostic_reporting_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val buildSpotlight: (EntryDetail) -> ShareCardContent = { d ->
        val preferred = state.mode.translationTarget(d.entry.language)
        val translations = (d.translations[preferred] ?: d.translations.values.flatten())
            .map { it.headword }.distinct().take(3)
        val ex = d.examples.firstOrNull()
        val examplePartner = ex?.let {
            if (preferred == Language.RUSSIAN) it.ru?.takeIf { t -> t.isNotBlank() } ?: it.en
            else it.en?.takeIf { t -> t.isNotBlank() } ?: it.ru
        }?.takeIf { t -> t.isNotBlank() }
        ShareCardsContent.wordSpotlight(
            context,
            WordSpotlight(
                headword = d.entry.headword,
                transliteration = if (d.entry.language == Language.TAJIK) TajikTransliterator.toLatin(d.entry.headword).takeIf { it.isNotBlank() } else null,
                translations = translations,
                exampleTg = ex?.tg?.takeIf { it.isNotBlank() },
                examplePartner = examplePartner,
            ),
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Text(
                        text = state.detail?.entry?.headword.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    if (state.detail != null) {
                        IconButton(onClick = viewModel::toggleFavorite) {
                            Icon(
                                imageVector = if (state.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = stringResource(
                                    if (state.isFavorite) R.string.entry_remove_saved_word_action
                                    else R.string.entry_save_word_action,
                                ),
                                tint = if (state.isFavorite) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            state.detail?.let { d ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    tonalElevation = 2.dp,
                ) {
                    Column {
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        // Only the existing supported translation mode exposes
                        // this compact read-side preview. Immersion still hides
                        // translations; the ordinary detail list is unchanged.
                        if (state.immersionMode == ImmersionMode.SUPPORT && d.entry.language in state.mode.languages) {
                            val preview = canonicalPreview?.takeIf { it.detail === d && it.mode == state.mode }
                            Text(
                                text = preview?.let { "${it.target.tag} · ${it.text}" }
                                    ?: stringResource(R.string.entry_canonical_preview_unavailable),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                        ResponsiveContentBox {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (speaker.canSpeak(d.entry.language, d.entry.headword)) {
                                            speaker.speak(d.entry.headword, d.entry.language, state.speechRate, "bar_${d.entry.id}")
                                        }
                                    },
                                    enabled = speaker.canSpeak(d.entry.language, d.entry.headword),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.listen), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                                }
                                val quickSaveAction = stringResource(
                                    if (state.isFavorite) R.string.entry_remove_saved_word_action
                                    else R.string.entry_save_word_action,
                                )
                                OutlinedButton(
                                    onClick = viewModel::toggleFavorite,
                                    modifier = Modifier.weight(1f).semantics { contentDescription = quickSaveAction },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                ) {
                                    Icon(
                                        if (state.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        stringResource(if (state.isFavorite) R.string.entry_word_saved_status else R.string.save),
                                        modifier = Modifier.clearAndSetSemantics {},
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                Button(
                                    onClick = { viewModel.queueForPractice() },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                ) {
                                    Icon(Icons.Filled.School, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.study_action), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = { shareGate.present { buildSpotlight(d) } },
                                    enabled = shareGate.canPresent,
                                    modifier = Modifier.size(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.share), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        val detail = state.detail
        when {
            state.isLoading -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            state.loadFailed -> {
                Column(
                    Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.entry_load_failed))
                    if (state.canRetryLoad) OutlinedButton(onClick = viewModel::retryLoad) {
                        Text(stringResource(R.string.search_retry))
                    }
                }
            }

            detail == null -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.entry_not_found))
                }
            }

            else -> {
                val renderedContributionMode = state.mode
                DetailContent(
                    detail = detail,
                    preferredLanguage = state.mode.translationTarget(detail.entry.language),
                    leadWithUzbek = detail.entry.language == Language.UZBEK || state.mode.base == Language.UZBEK,
                    immersionMode = state.immersionMode,
                    speaker = speaker,
                    speechRate = state.speechRate,
                    fontScale = state.fontScale.scale,
                    cardProgress = state.cardProgress,
                    onCopy = { shareGate.performAction { copyEntry(context, detail) } },
                    onShare = { shareGate.present { buildSpotlight(detail) } },
                    onOpenAi = { showAiSheet = true },
                    onSuggestExample = if (admitsEntrySuggestionNotice(
                        suggestionOwner, renderedSuggestionOrigin, renderedSuggestionFrame,
                        @Suppress("StateFlowValueCalledInComposition") settings.practicePresentation.value,
                        state.mode,
                        @Suppress("StateFlowValueCalledInComposition") (viewModel.uiState.value.detail === detail),
                        suggestionLifecycleState.isAtLeast(Lifecycle.State.RESUMED),
                    )) {
                        { showSuggestionUnavailable(detail, renderedSuggestionOrigin, renderedSuggestionFrame) }
                    } else null,
                    contributionAvailable = renderedContributionVisit != null &&
                        @Suppress("StateFlowValueCalledInComposition") viewModel.admitsPublicContribution(detail, renderedContributionMode) &&
                        suggestionLifecycleState.isAtLeast(Lifecycle.State.RESUMED),
                    onSuggestContribution = {
                        val target = renderedContributionMode.translationTarget(detail.entry.language)
                        // No async owner acquisition and no learning-store access.
                        // Only a currently rendered public detail may launch a link.
                        if (ContributionLink.admitsPublicRoute(
                                renderedContributionVisit, contributionVisit,
                                renderedSuggestionFrame, settings.practicePresentation.value,
                                viewModel.admitsPublicContribution(detail, renderedContributionMode),
                                suggestionLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
                            )) {
                            val uiLanguage = context.resources.configuration.locales[0]?.language.orEmpty()
                            val url = ContributionLink.url(detail.entry.headword, detail.entry.language.code, target.code, uiLanguage)
                                ?: ContributionLink.blankUrl(uiLanguage)
                            try {
                                // Resolve a browser, not one of our own verified app links.
                                // The actual VIEW retains the public prefill fragment. Never
                                // retry with an unrestricted VIEW if no browser is available.
                                val browser = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
                                    addCategory(Intent.CATEGORY_BROWSABLE)
                                    selector = browser
                                })
                            } catch (_: android.content.ActivityNotFoundException) {
                                Toast.makeText(context, R.string.contribution_open_failed, Toast.LENGTH_SHORT).show()
                            } catch (_: SecurityException) {
                                Toast.makeText(context, R.string.contribution_open_failed, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onQueueForPractice = { viewModel.queueForPractice() },
                    onMarkKnown = { viewModel.markAsKnown() },
                    onEntryClick = onEntryClick,
                    onTopicClick = onTopicClick,
                    modifier = Modifier.padding(padding),
                    admitsBanner = { !showAiSheet && shareGate.presentation == null && suggestionLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        viewModel.uiState.value.detail === detail },
                )
            }
        }
    }
    shareGate.Preview()
    if (showAiSheet && state.detail != null) {
        AiExplainSheet(
            detail = state.detail!!,
            settings = settings,
            preferredLanguage = state.mode.translationTarget(state.detail!!.entry.language),
            appLanguage = state.appLanguage,
            learnerLevel = state.learnerLevel,
            learnerGoal = state.learnerGoalTag,
            installId = state.installId,
            aiMemoryEnabled = state.aiMemoryEnabled,
            onDismiss = { showAiSheet = false },
        )
    }

}

private data class SenseGroup(
    val language: Language,
    val translations: List<Translation>,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    detail: EntryDetail,
    preferredLanguage: Language,
    leadWithUzbek: Boolean,
    immersionMode: ImmersionMode,
    speaker: TtsSpeaker,
    speechRate: Float,
    fontScale: Float,
    cardProgress: FlashcardEntity?,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onOpenAi: () -> Unit,
    onSuggestExample: (() -> Unit)?,
    contributionAvailable: Boolean,
    onSuggestContribution: () -> Unit,
    onQueueForPractice: () -> Unit,
    onMarkKnown: () -> Unit,
    onEntryClick: (Long) -> Unit,
    onTopicClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    admitsBanner: () -> Boolean = { false },
) {
    val senseGroups = remember(detail, preferredLanguage) {
        val excludedLanguage = when (detail.entry.language) {
            Language.TAJIK -> Language.UZBEK
            Language.UZBEK -> Language.TAJIK
            else -> null
        }
        val allTranslations = detail.translations.values.flatten()
            .filter { excludedLanguage == null || it.language != excludedLanguage }
        val byLanguage = allTranslations.groupBy { it.language }.entries.sortedWith(
            compareBy<Map.Entry<Language, List<Translation>>> { 
                if (it.key == preferredLanguage) 0 else 1 
            }.thenBy { it.key.ordinal }
        )
        byLanguage.map { (lang, list) ->
            SenseGroup(language = lang, translations = list.sortedBy { it.position })
        }
    }

    // Imported sense glosses lack sense-specific provenance. Keep actual
    // entry-level translation rows authoritative; if the target group is absent, offer
    // the selected target-language glosses once as explicitly unaligned hints.
    val generalGlossHints = remember(detail, preferredLanguage, senseGroups) {
        generalLearnerGlossHints(
            detail.learnerDetail?.senses?.map { it.glosses }.orEmpty(),
            preferredLanguage,
            senseGroups.any { it.language == preferredLanguage },
        )
    }
    var translationsRevealed by remember(detail.entry.id, immersionMode) {
        mutableStateOf(immersionMode == ImmersionMode.SUPPORT)
    }

    val layout = LocalResponsiveLayout.current
    LazyColumn(
        modifier = modifier.fillMaxSize().responsiveWidth(),
        contentPadding = PaddingValues(layout.screenHorizontalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Hero Word Header Card
        item(key = "hero_header") {
            AppCard(cornerRadius = 20.dp) {
                Column(
                    modifier = Modifier.padding(layout.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        LanguageTag(detail.entry.language)
                        detail.entry.pos?.let { PosBadge(it.localizedLabel()) }
                        detail.entry.cefrLevel?.takeIf { it.isNotBlank() }?.let { PosBadge(it) }
                        detail.entry.examTag?.takeIf { it.isNotBlank() }?.let { tag ->
                            val label = when (tag) {
                                "ielts" -> "IELTS"
                                "toefl" -> "TOEFL"
                                "torfl_patent" -> "TORFL"
                                else -> tag.uppercase()
                            }
                            PosBadge(label)
                        }
                        detail.entry.topic?.let { topic ->
                            Surface(
                                onClick = { onTopicClick(topic) },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            ) {
                                Text(
                                    text = localizedTopicName(topic),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }

                    val baseHeadline = MaterialTheme.typography.displaySmall
                    Text(
                        text = detail.entry.stressedHeadword ?: detail.entry.headword,
                        style = baseHeadline.copy(fontSize = baseHeadline.fontSize * fontScale),
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    if (detail.entry.language == Language.TAJIK) {
                        val latin = TajikTransliterator.toLatin(detail.entry.headword)
                        if (latin.isNotEmpty()) {
                            Text(
                                text = "/$latin/",
                                style = MaterialTheme.typography.titleMedium,
                                fontStyle = FontStyle.Italic,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else if (!detail.entry.ipa.isNullOrBlank()) {
                        Text(
                            text = detail.entry.ipa,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (speaker.canSpeak(detail.entry.language, detail.entry.headword)) {
                            CompactActionPill(
                                icon = Icons.AutoMirrored.Filled.VolumeUp,
                                label = stringResource(R.string.listen),
                                highlighted = true,
                                onClick = {
                                    speaker.speak(
                                        detail.entry.headword,
                                        detail.entry.language,
                                        speechRate,
                                        "entry_${detail.entry.id}",
                                    )
                                },
                            )
                            CompactActionPill(
                                icon = Icons.Filled.SlowMotionVideo,
                                label = stringResource(R.string.detail_slow_audio),
                                onClick = {
                                    speaker.speak(
                                        detail.entry.headword,
                                        detail.entry.language,
                                        0.65f,
                                        "entry_slow_${detail.entry.id}",
                                    )
                                },
                            )
                        }
                        CompactActionPill(
                            icon = Icons.Filled.AutoAwesome,
                            label = stringResource(R.string.detail_explain_ai),
                            highlighted = true,
                            onClick = onOpenAi,
                        )
                        CompactActionPill(
                            icon = Icons.Filled.ContentCopy,
                            label = stringResource(R.string.copy),
                            onClick = onCopy,
                        )
                    }
                    // This label describes synthetic language capability only;
                    // bundled-only audio must not be labelled synthetic speech.
                    if (speaker.canSpeak(detail.entry.language)) {
                        Text(
                            text = stringResource(R.string.detail_synthetic_tts),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "ad_word_detail_card") {
            InlineBanner(AdPlacement.WORD_DETAIL_CARD, admits = admitsBanner)
        }

        // Other meanings / parts of speech (Homographs, e.g. соҳибӣ n. vs adj.)
        if (detail.homographs.isNotEmpty()) {
            item(key = "homographs_header") {
                SectionHeader(title = stringResource(R.string.detail_other_pos))
            }
            item(key = "homographs_card") {
                AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    detail.homographs.forEachIndexed { idx, h ->
                        HomographRow(item = h, onClick = { onEntryClick(h.id) })
                        if (idx < detail.homographs.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }

        // Schema v5 Learner Senses (distinct English definitions and grammar patterns)
        val learner = detail.learnerDetail
        if (learner != null && learner.warnings.isNotEmpty()) {
            item(key = "v5_warnings_header") {
                SectionHeader(title = stringResource(R.string.nav_usage_warnings))
            }
            items(learner.warnings, key = { "warn_${it.id}" }) { w ->
                AppCard(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                    borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = w.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        Text(
                            text = w.explanation,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (learner != null && learner.senses.isNotEmpty()) {
            item(key = "v5_senses_header") {
                SectionHeader(title = stringResource(R.string.nav_learner_senses))
            }
            item(key = "v5_senses_card") {
                AppCard {
                    learner.senses.forEachIndexed { idx, s ->
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text = "${s.order}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                                s.grammarPattern?.takeIf { it.isNotBlank() }?.let { pat ->
                                    PosBadge(pat)
                                }
                                s.cefrLevel?.takeIf { it.isNotBlank() }?.let { lvl ->
                                    PosBadge(lvl)
                                }
                            }
                            s.defEn?.takeIf { it.isNotBlank() }?.let { defText ->
                                Text(
                                    text = defText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        if (idx < learner.senses.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }

        // Language-grouped Translations (1-tap reveal in Bridge / Immersion modes)
        val translationCardState = entryTranslationCardState(
            senseGroups.isNotEmpty(), generalGlossHints.isNotEmpty(), translationsRevealed,
            hasRelatedPreviews = detail.synonyms.any { it.preview.isNotBlank() } ||
                detail.relatedWords.any { it.preview.isNotBlank() },
        )
        if (translationCardState != EntryTranslationCardState.HIDDEN) {
            item(key = "senses_card") {
                AppCard {
                    if (translationCardState == EntryTranslationCardState.REVEAL) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.nav_immersion_hide),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = { translationsRevealed = true }) {
                                Text(stringResource(R.string.nav_show_l1))
                            }
                        }
                    } else if (translationCardState == EntryTranslationCardState.GENERAL_HINTS) {
                        GeneralTranslationHints(generalGlossHints, preferredLanguage)
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.detail_entry_translations),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (learner?.senses?.isNotEmpty() == true) {
                                Text(
                                    text = stringResource(R.string.detail_translation_alignment_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        senseGroups.forEachIndexed { groupIdx, group ->
                        Column {
                            if (senseGroups.size > 1) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f))
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    LanguageTag(language = group.language)
                                }
                            }

                            group.translations.forEachIndexed { idx, translation ->
                                TranslationSenseRow(
                                    translation = translation,
                                    canSpeak = speaker.canSpeak(translation.language, translation.headword),
                                    onSpeak = {
                                        speaker.speak(
                                            translation.headword,
                                            translation.language,
                                            speechRate,
                                            "tr_${translation.entryId}",
                                        )
                                    },
                                    onClick = { onEntryClick(translation.entryId) },
                                )
                                if (idx < group.translations.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                            }
                        }

                        if (groupIdx < senseGroups.lastIndex) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                            )
                        }
                    }
                        if (generalGlossHints.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            GeneralTranslationHints(generalGlossHints, preferredLanguage)
                        }
                    }
                }
            }
        }

        item(key = "suggest_contribution") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onSuggestContribution,
                    enabled = contributionAvailable,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.contribution_suggest)) }
                if (!contributionAvailable) Text(stringResource(R.string.contribution_unavailable))
            }
        }

        // Examples
        if (detail.examples.isNotEmpty()) {
            item(key = "examples_header") {
                SectionHeader(title = stringResource(R.string.examples))
            }
            items(detail.examples) { ex ->
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val useUzbekLead = leadWithUzbek && !ex.uz.isNullOrBlank()
                        val leadText = if (useUzbekLead) ex.uz else ex.tg
                        val leadLang = if (useUzbekLead) Language.UZBEK else Language.TAJIK
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = leadText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (leadLang == Language.TAJIK) {
                                    val exLatin = TajikTransliterator.toLatin(leadText)
                                    if (exLatin.isNotEmpty()) {
                                        Text(
                                            text = "/$exLatin/",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontStyle = FontStyle.Italic,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                            if (speaker.canSpeak(leadLang, leadText)) {
                                IconButton(
                                    onClick = { speaker.speak(leadText, leadLang, speechRate, "ex_lead") },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = stringResource(R.string.listen),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }

                        ex.ru?.let { ruText ->
                            ExampleTranslationLine(
                                language = Language.RUSSIAN,
                                text = ruText,
                                canSpeak = speaker.canSpeak(Language.RUSSIAN, ruText),
                                onSpeak = { speaker.speak(ruText, Language.RUSSIAN, speechRate, "ex_ru") },
                            )
                        }
                        ex.en?.let { enText ->
                            ExampleTranslationLine(
                                language = Language.ENGLISH,
                                text = enText,
                                canSpeak = speaker.canSpeak(Language.ENGLISH, enText),
                                onSpeak = { speaker.speak(enText, Language.ENGLISH, speechRate, "ex_en") },
                            )
                        }
                        if (!useUzbekLead && detail.entry.language != Language.TAJIK && leadWithUzbek) {
                            ex.uz?.let { uzText ->
                                ExampleTranslationLine(
                                    language = Language.UZBEK,
                                    text = uzText,
                                    canSpeak = speaker.canSpeak(Language.UZBEK, uzText),
                                    onSpeak = { speaker.speak(uzText, Language.UZBEK, speechRate, "ex_uz") },
                                )
                            }
                        }
                    }
                }
            }
        } else if (onSuggestExample != null) {
            item(key = "suggest_example") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onSuggestExample,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.detail_suggest_example))
                    }
                    Text(
                        stringResource(R.string.diagnostic_reporting_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (detail.examples.isNotEmpty() || onSuggestExample != null) {
            item(key = "ad_word_detail_examples") {
                InlineBanner(AdPlacement.WORD_DETAIL_EXAMPLES, admits = admitsBanner)
            }
        }

        // Common phrases
        if (detail.phrases.isNotEmpty()) {
            item(key = "phrases_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = stringResource(R.string.detail_common_phrases))
                    AppCard {
                        detail.phrases.forEachIndexed { idx, item ->
                            WordRow(
                                language = item.language,
                                headword = item.headword,
                                preview = item.preview,
                                pos = item.pos,
                                onClick = { onEntryClick(item.id) },
                            )
                            if (idx < detail.phrases.lastIndex) {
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

        // Synonyms
        if (detail.synonyms.isNotEmpty()) {
            item(key = "synonyms_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = stringResource(R.string.detail_shared_translations))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        detail.synonyms.forEach { item ->
                            RelatedChip(item = item, showPreview = translationsRevealed, onClick = { onEntryClick(item.id) })
                        }
                    }
                }
            }
        }

        // Related Words
        if (detail.relatedWords.isNotEmpty()) {
            item(key = "related_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = stringResource(R.string.detail_similar_spelling))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        detail.relatedWords.forEach { item ->
                            RelatedChip(item = item, showPreview = translationsRevealed, onClick = { onEntryClick(item.id) })
                        }
                    }
                }
            }
        }

        // Schema v5 Collocations, Phrasal Verbs & Word Family
        if (learner != null && learner.collocations.isNotEmpty()) {
            item(key = "v5_collocations") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = stringResource(R.string.nav_collocations))
                    AppCard {
                        learner.collocations.forEachIndexed { idx, col ->
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = col.phrase,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    PosBadge(col.patternType)
                                }
                                col.exampleEn?.takeIf { it.isNotBlank() }?.let { ex ->
                                    Text(
                                        text = ex,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (idx < learner.collocations.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (learner != null && learner.phrasalExpressions.isNotEmpty()) {
            item(key = "v5_phrasals") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = stringResource(R.string.nav_phrasal_idioms))
                    AppCard {
                        learner.phrasalExpressions.forEachIndexed { idx, phr ->
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = phr.phrase,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                phr.defEn?.takeIf { it.isNotBlank() }?.let { d ->
                                    Text(
                                        text = d,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (idx < learner.phrasalExpressions.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (learner != null && learner.wordFamily.isNotEmpty()) {
            item(key = "v5_word_family") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = stringResource(R.string.detail_possible_word_family))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        learner.wordFamily.forEach { link ->
                            Surface(
                                onClick = { link.entryId?.let(onEntryClick) },
                                enabled = link.entryId != null && link.entryId != detail.entry.id,
                                shape = RoundedCornerShape(12.dp),
                                color = if (link.entryId == detail.entry.id) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLowest
                                },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = link.headword,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (link.entryId == detail.entry.id) FontWeight.Bold else FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = link.pos,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Integrated Learning Card (Word Trainer)
        if (detail.entry.language in setOf(Language.TAJIK, Language.UZBEK, Language.RUSSIAN)) {
            item(key = "learning_progress") {
                val isMastered = cardProgress != null && (cardProgress.isKnownSkipped || cardProgress.masteryStage >= 4)
                val statusLabel = when {
                    cardProgress == null -> stringResource(R.string.detail_learning_unstudied)
                    isMastered -> stringResource(R.string.detail_learning_mastered)
                    else -> stringResource(R.string.detail_learning_stage, cardProgress.masteryStage)
                }
                val stage = when {
                    cardProgress == null -> 0
                    isMastered -> 4
                    else -> cardProgress.masteryStage.coerceIn(0, 4)
                }

                AppCard(
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.School,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    stringResource(R.string.detail_learning_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isMastered) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isMastered) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        // 4-step mastery indicator
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (i in 1..4) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (i <= stage) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onQueueForPractice,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (cardProgress == null) {
                                        stringResource(R.string.detail_add_to_practice)
                                    } else {
                                        stringResource(R.string.detail_learning_practice_again)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!isMastered) {
                                OutlinedButton(
                                    onClick = onMarkKnown,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.detail_mark_known),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

/** Only the selected target language can be used for the unaligned fallback.
 * A real selected-target group takes precedence; exact repeats are shown once.
 */
internal fun generalLearnerGlossHints(
    senseGlosses: List<Map<String, String>>,
    targetLanguage: Language,
    hasTargetGroup: Boolean,
): List<String> = if (hasTargetGroup) emptyList() else senseGlosses.asSequence().mapNotNull {
    it[targetLanguage.code]?.trim()?.takeIf { gloss -> gloss.isNotEmpty() }
}.distinct().take(6).toList()

internal enum class EntryTranslationCardState { HIDDEN, REVEAL, ENTRY_GROUPS, GENERAL_HINTS }

internal fun entryTranslationCardState(
    hasOrdinaryGroups: Boolean, hasGeneralHints: Boolean, revealed: Boolean,
    hasRelatedPreviews: Boolean = false,
): EntryTranslationCardState = when {
    !hasOrdinaryGroups && !hasGeneralHints -> if (hasRelatedPreviews && !revealed) {
        EntryTranslationCardState.REVEAL
    } else EntryTranslationCardState.HIDDEN
    !revealed -> EntryTranslationCardState.REVEAL
    hasOrdinaryGroups -> EntryTranslationCardState.ENTRY_GROUPS
    else -> EntryTranslationCardState.GENERAL_HINTS
}

@Composable
private fun GeneralTranslationHints(hints: List<String>, targetLanguage: Language) {
    if (hints.isEmpty()) return
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LanguageTag(language = targetLanguage)
        Text(
            text = stringResource(R.string.detail_general_translation_hints),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        hints.forEach { hint ->
            Text(text = hint, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun CompactActionPill(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            },
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun HomographRow(
    item: SearchResult,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item.pos?.let { PosBadge(it.localizedLabel()) }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.headword,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (item.preview.isNotEmpty()) {
                Text(
                    text = item.preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TranslationSenseRow(
    translation: Translation,
    canSpeak: Boolean,
    onSpeak: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LanguageTag(translation.language)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = translation.headword,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
                translation.pos?.let { PosBadge(it.localizedLabel()) }
            }
            if (translation.language == Language.TAJIK) {
                val latin = TajikTransliterator.toLatin(translation.headword)
                if (latin.isNotEmpty()) {
                    Text(
                        text = "/$latin/",
                        style = MaterialTheme.typography.labelMedium,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            translation.note?.let { note ->
                Text(
                    text = "($note)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (canSpeak) {
            IconButton(
                onClick = onSpeak,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = stringResource(R.string.listen),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExampleTranslationLine(
    language: Language,
    text: String,
    canSpeak: Boolean,
    onSpeak: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LanguageTag(language)
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (canSpeak) {
            IconButton(
                onClick = onSpeak,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = stringResource(R.string.listen),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun RelatedChip(
    item: SearchResult,
    showPreview: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.headword,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                item.pos?.let {
                    Text(
                        text = it.localizedLabel(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (showPreview && item.preview.isNotBlank()) {
                Text(
                    text = item.preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun formatForShare(detail: EntryDetail): String = buildString {
    append("${detail.entry.headword} [${detail.entry.language.tag}]")
    detail.entry.pos?.let { append(" (${it.label})") }
    detail.translations.forEach { (lang, list) ->
        append("\n${lang.tag}: ${list.joinToString(", ") { it.headword }}")
    }
}

private fun copyEntry(context: Context, detail: EntryDetail) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(detail.entry.headword, formatForShare(detail)))
    Toast.makeText(context, context.getString(R.string.copied), Toast.LENGTH_SHORT).show()
}

private fun shareEntry(context: Context, detail: EntryDetail) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, formatForShare(detail))
    }
    context.startActivity(Intent.createChooser(intent, detail.entry.headword))
}
