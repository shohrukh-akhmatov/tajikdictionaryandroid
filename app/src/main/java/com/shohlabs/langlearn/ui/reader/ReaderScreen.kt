package com.shohlabs.langlearn.ui.reader

import android.content.ClipboardManager
import android.provider.OpenableColumns
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.UploadFile
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.reader.EpubTextExtractor
import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.reader.GradedReadersRepository
import com.shohlabs.langlearn.data.reader.GradedStory
import com.shohlabs.langlearn.data.reader.GradedStoryCoverage
import com.shohlabs.langlearn.data.reader.KnownCoverageCalculator
import com.shohlabs.langlearn.data.reader.ReadingAssistance
import com.shohlabs.langlearn.data.reader.ReadingTranslationResult
import com.shohlabs.langlearn.data.settings.FontScaleSetting
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.ReaderDocumentEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.SearchMatchType
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyAllowance
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.ModeSwitcher
import com.shohlabs.langlearn.ui.components.PosBadge
import com.shohlabs.langlearn.ui.components.StudyGateCard
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.ui.search.SentenceExplainerSheet
import com.shohlabs.langlearn.data.settings.ReaderSentenceVisit
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private val SAMPLE_PASSAGES = listOf(
    "A1 Café" to "Salom! Men bugun choy va non istayman. Rahmat, bu juda mazali. Good morning, can I have tea and fresh bread please?",
    "A2 Travel" to "Imrӯz man ba bozor va ba istgoh meravam. Kitob dar xona ast. Today I take the bus to the station and meet my friend.",
    "B1 Daily News" to "Сегодня утром в городе открылась новая библиотека и современный центр обучения языкам для всех возрастов.",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    onOpenEntry: (Long) -> Unit = {},
    onOpenGrammarTopic: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val savedDocs by userData.readerDocuments.collectAsStateWithLifecycle(initialValue = emptyList())
    val storyProgressList by userData.gradedStoryProgress.collectAsStateWithLifecycle(initialValue = emptyList())
    val chunkCards by userData.chunkCards.collectAsStateWithLifecycle(initialValue = emptyList())
    val mode by settings.mode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    var readerMode by rememberSaveable(mode) { mutableStateOf(mode) }
    val diagnosticReport by settings.diagnosticReport.collectAsStateWithLifecycle(initialValue = null)
    val wordSize by settings.fontScale.collectAsStateWithLifecycle(initialValue = FontScaleSetting.MEDIUM)
    val pasteTextLabel = stringResource(R.string.reader_paste_text)
    val clipboardEmptyLabel = stringResource(R.string.reader_clipboard_empty)
    val speaker = rememberTtsSpeaker()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val gradedRepo = remember(context) { GradedReadersRepository.fromAssets(context) }
    val allStories by produceState<List<GradedStory>>(initialValue = emptyList(), gradedRepo) {
        value = gradedRepo.loadStories()
    }
    var readerTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Graded Stories (i+1), 1 = My Docs & Paste
    var levelFilter by rememberSaveable { mutableStateOf("ALL") }
    var activeStory by remember { mutableStateOf<GradedStory?>(null) }

    var selectedPreset by remember { mutableIntStateOf(0) }
    var activeSavedDocId by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf(SAMPLE_PASSAGES.first().second) }
    var activeLookup by remember { mutableStateOf<ReadingTranslationResult?>(null) }
    var blockedLookup by remember { mutableStateOf<ReadingTranslationResult?>(null) }
    var sentenceVisit by remember(settings, dictionary) { mutableStateOf<ReaderSentenceVisit?>(null) }
    var sentenceRoute by remember(settings, dictionary) { mutableStateOf(Any()) }
    var sentenceMountedOwner by remember { mutableStateOf<PracticeOwnership?>(null) }
    var sentenceOwnerCaptureClosed by remember { mutableStateOf(false) }
    val sentenceOrigin by settings.dictionaryStudyOrigin.collectAsStateWithLifecycle(initialValue = null)
    val sentenceFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val renderedSentenceRoute = sentenceRoute
    val renderedSentenceOrigin = sentenceOrigin
    val renderedSentenceFrame = sentenceFrame
    val renderedSentenceStudyMode = studyMode
    val renderedSentenceReaderMode = readerMode
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Never save a picked URI or reconstruct its owner when the result arrives.
    var pendingImport by remember { mutableStateOf<((Uri?) -> Unit)?>(null) }
    var importGeneration by remember { mutableStateOf(Any()) }
    var importing by remember { mutableStateOf(false) }

    fun retireSentenceRoute(privateSourceChanged: Boolean = false, pickerPause: Boolean = false) {
        if (!pickerPause) importGeneration = Any()
        if (privateSourceChanged && sentenceMountedOwner == null) sentenceOwnerCaptureClosed = true
        sentenceVisit?.revoke()
        sentenceVisit = null
        sentenceRoute = Any()
    }

    fun openSentence(sentence: String, lookupMode: DictionaryMode) {
        val origin = renderedSentenceOrigin ?: return
        val mounted = sentenceMountedOwner ?: return
        // An old Reader document must not be relabeled for a replacement learner.
        // Mode changes within the same exact learner incarnation remain usable.
        if (mounted.learner != origin.owner.learner || mounted.createdAtMs != origin.owner.createdAtMs ||
            mounted.kind != origin.owner.kind || mounted.registered != origin.owner.registered ||
            mounted.settingsIdentity !== origin.owner.settingsIdentity
        ) return
        if (sentence.isBlank() || sentenceRoute !== renderedSentenceRoute ||
            lifecycle.currentState != Lifecycle.State.RESUMED ||
            sentenceOrigin != origin || settings.practicePresentation.value !== renderedSentenceFrame ||
            !renderedSentenceFrame.allows(origin.owner)
        ) return
        sentenceVisit?.revoke()
        sentenceVisit = ReaderSentenceVisit(origin, renderedSentenceFrame, sentence, lookupMode)
    }

    LaunchedEffect(sentenceOrigin, sentenceFrame) {
        val origin = sentenceOrigin
        if (!sentenceOwnerCaptureClosed && sentenceMountedOwner == null && origin != null && sentenceFrame.allows(origin.owner)) {
            sentenceMountedOwner = origin.owner
        }
        val visit = sentenceVisit
        if (visit != null && (visit.origin != sentenceOrigin || visit.frame !== sentenceFrame)) retireSentenceRoute()
    }
    DisposableEffect(lifecycle, settings, dictionary) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) retireSentenceRoute(pickerPause = pendingImport != null)
        }
        lifecycle.addObserver(observer)
        onDispose {
            sentenceVisit?.revoke()
            lifecycle.removeObserver(observer)
        }
    }

    fun openTranslatedWord(result: ReadingTranslationResult) {
        scope.launch {
            if (StudyAccessPolicy.isStudyUnlimited || settings.consumeAllowance(StudyAllowance.TRANSLATIONS)) {
                activeLookup = result
                blockedLookup = null
            } else {
                blockedLookup = result
                activeLookup = null
            }
        }
    }

    val knownKeys = remember(flashcards) {
        KnownCoverageCalculator.knownKeySet(flashcards)
    }
    val rankedStories = remember(allStories, flashcards, diagnosticReport) {
        KnownCoverageCalculator.rankStories(
            stories = allStories,
            flashcards = flashcards,
            vocabFloorRank = diagnosticReport?.vocabFloorRank ?: 0,
        )
    }
    val progressByStory = remember(storyProgressList) {
        storyProgressList.associateBy { it.storyId }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val callback = pendingImport
        pendingImport = null
        callback?.invoke(uri)
    }

    fun beginImport() {
        val origin = renderedSentenceOrigin ?: return
        val mounted = sentenceMountedOwner ?: return
        if (importing || sentenceRoute !== renderedSentenceRoute || mounted.learner != origin.owner.learner ||
            mounted.createdAtMs != origin.owner.createdAtMs || mounted.kind != origin.owner.kind ||
            mounted.registered != origin.owner.registered || mounted.settingsIdentity !== origin.owner.settingsIdentity
        ) return
        val generation = importGeneration
        fun current() = generation === importGeneration && readerTab == 1 && readerMode == renderedSentenceReaderMode &&
            sentenceOrigin == origin && settings.practicePresentation.value === renderedSentenceFrame &&
            renderedSentenceFrame.allows(origin.owner)
        if (!current() || lifecycle.currentState != Lifecycle.State.RESUMED) return
        importing = true
        scope.launch {
            try {
                val receipt = userData.captureLearnOwnerReceipt(origin.owner) ?: return@launch
                if (!current() || lifecycle.currentState != Lifecycle.State.RESUMED) return@launch
                pendingImport = { uri ->
                    if (uri == null) importing = false
                    else scope.launch importResult@{
                        try {
                            lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
                            if (!current()) return@importResult
                            val doc = withContext(Dispatchers.IO) {
                                val resolver = context.contentResolver
                                val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                                    if (it.moveToFirst()) it.getString(0) else null
                                }.orEmpty()
                                val epub = resolver.getType(uri) == "application/epub+zip" || name.endsWith(".epub", true)
                                val content = requireNotNull(resolver.openInputStream(uri)).use {
                                    if (epub) EpubTextExtractor.extract(it) else EpubTextExtractor.extractPlainText(it)
                                }
                                val words = Regex("\\S+").findAll(content)
                                var total = 0
                                val known = words.count {
                                    total++
                                    TextNormalizer.searchKey(it.value) in knownKeys
                                }
                                ReaderDocumentEntity(UUID.randomUUID().toString(),
                                    name.substringBeforeLast('.').take(40).ifBlank { if (epub) "EPUB" else "TXT" },
                                    if (epub) "epub" else "txt", content, totalTokens = total,
                                    knownTokens = known, updatedAtMs = System.currentTimeMillis())
                            }
                            if (current() && userData.insertReaderDocument(receipt, doc, ::current)) {
                                userData.withCurrentLearnOwnerReceipt(receipt) {
                                    if (current()) {
                                        retireSentenceRoute(privateSourceChanged = true)
                                        activeSavedDocId = doc.id
                                        text = doc.bodyText
                                    }
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            if (current()) Toast.makeText(context, R.string.reader_import_failed, Toast.LENGTH_LONG).show()
                        } finally {
                            importing = false
                        }
                    }
                }
                filePicker.launch(arrayOf("text/plain", "text/markdown", "application/epub+zip"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                pendingImport = null
                if (current()) Toast.makeText(context, R.string.reader_import_failed, Toast.LENGTH_LONG).show()
            } finally {
                if (pendingImport == null) importing = false
            }
        }
    }

    val tokens = remember(text) {
        text.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }.take(2500)
    }
    val knownPercent = remember(tokens, knownKeys) {
        if (tokens.isEmpty()) 0 else {
            val hits = tokens.count { tok ->
                val clean = TextNormalizer.searchKey(tok)
                clean in knownKeys
            }
            ((hits * 100f) / tokens.size).toInt().coerceIn(0, 100)
        }
    }
    val activeLeadSentence = remember(text) {
        text.split(Regex("(?<=[.!?])\\s+"))
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.take(220)
            ?: text.take(220)
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    title = {
                        Text(
                            text = activeStory?.title ?: stringResource(R.string.reader_mode_title),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            retireSentenceRoute()
                            if (activeStory != null) activeStory = null else onBack()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                    actions = {
                        ModeSwitcher(
                            mode = readerMode,
                            onModeChange = { if (readerMode != it) { retireSentenceRoute(); readerMode = it } },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    },
                )
                if (activeStory == null) {
                    SecondaryTabRow(selectedTabIndex = readerTab) {
                        Tab(
                            selected = readerTab == 0,
                            onClick = { if (readerTab != 0) { retireSentenceRoute(); readerTab = 0 } },
                            text = { Text("Graded Stories (i+1)") },
                        )
                        Tab(
                            selected = readerTab == 1,
                            onClick = { if (readerTab != 1) { retireSentenceRoute(); readerTab = 1 } },
                            text = { Text("My Docs & Paste") },
                        )
                    }
                }
            }
        },
    ) { padding ->
        val currentStory = activeStory
        if (currentStory != null) {
            GradedStoryDetailView(
                story = currentStory,
                savedChunkCount = chunkCards.size,
                mode = studyMode,
                dictionary = dictionary,
                userData = userData,
                settings = settings,
                speaker = speaker,
                alreadyCompleted = progressByStory[currentStory.id]?.completed == true,
                onOpenLookup = { openTranslatedWord(it) },
                onExplainSentence = { openSentence(it, renderedSentenceStudyMode) },
                padding = padding,
                fontScale = wordSize.scale,
            )
        } else if (readerTab == 0) {
            val filteredStories = remember(rankedStories, levelFilter) {
                if (levelFilter == "ALL") rankedStories
                else rankedStories.filter { it.story.level.equals(levelFilter, ignoreCase = true) }
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 16.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "level_filters") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("ALL", "A1", "A2", "B1", "B2", "C1").forEach { lvl ->
                            FilterChip(
                                selected = levelFilter == lvl,
                                onClick = { levelFilter = lvl },
                                label = { Text(if (lvl == "ALL") "All (${allStories.size})" else lvl) },
                            )
                        }
                    }
                }
                if (chunkCards.isNotEmpty()) {
                    item(key = "chunks_summary") {
                        AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Mined FSRS Phrase Chunks",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                PosBadge("${chunkCards.size} saved")
                            }
                        }
                    }
                }
                items(filteredStories.size, key = { idx -> filteredStories[idx].story.id }) { idx ->
                    val cov: GradedStoryCoverage = filteredStories[idx]
                    val prog = progressByStory[cov.story.id]
                    AppCard(
                        onClick = { retireSentenceRoute(); activeStory = cov.story },
                        borderColor = if (cov.isIdealMatch) LocalExtendedColors.current.success.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    PosBadge(cov.story.level)
                                    PosBadge(cov.story.genre)
                                    if (cov.isIdealMatch) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = LocalExtendedColors.current.successContainer,
                                        ) {
                                            Text(
                                                text = "Ideal i+1 Match",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = LocalExtendedColors.current.success,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${cov.knownPct}% known",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (cov.knownPct >= 95) LocalExtendedColors.current.success else MaterialTheme.colorScheme.primary,
                                )
                            }
                            Text(
                                text = cov.story.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = cov.story.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${cov.story.wordCount} words · ${cov.story.questions.size} Qs",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (prog?.completed == true) {
                                    Text(
                                        text = "✓ ${prog.comprehensionScore}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = LocalExtendedColors.current.success,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 16.dp,
                bottom = padding.calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "presets") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SAMPLE_PASSAGES.forEachIndexed { idx, (label, passage) ->
                        FilterChip(
                            selected = activeSavedDocId == null && selectedPreset == idx && text == passage,
                            onClick = {
                                retireSentenceRoute()
                                activeSavedDocId = null
                                selectedPreset = idx
                                text = passage
                            },
                            label = { Text(label) },
                        )
                    }
                    savedDocs.forEach { doc ->
                        FilterChip(
                            selected = activeSavedDocId == doc.id,
                            onClick = {
                                retireSentenceRoute(privateSourceChanged = true)
                                activeSavedDocId = doc.id
                                text = doc.bodyText
                            },
                            label = {
                                Text(
                                    text = doc.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            userData.deleteReaderDocument(doc.id)
                                            if (activeSavedDocId == doc.id) {
                                                retireSentenceRoute()
                                                activeSavedDocId = null
                                                text = SAMPLE_PASSAGES.first().second
                                            }
                                        }
                                    },
                                    modifier = Modifier.size(18.dp),
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Delete", modifier = Modifier.size(14.dp))
                                }
                            },
                        )
                    }
                    OutlinedButton(
                        onClick = ::beginImport,
                        enabled = !importing,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import TXT / EPUB")
                    }
                    OutlinedButton(
                        onClick = {
                            val pasted = context.getSystemService(ClipboardManager::class.java)
                                ?.primaryClip
                                ?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)
                                ?.coerceToText(context)
                                ?.toString()
                                ?.trim()
                                .orEmpty()
                            if (pasted.isNotEmpty()) {
                                retireSentenceRoute(privateSourceChanged = true)
                                activeSavedDocId = null
                                text = pasted.take(300_000)
                            } else {
                                Toast.makeText(context, clipboardEmptyLabel, Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(pasteTextLabel)
                    }
                }
            }

            item(key = "stats") {
                AppCard(cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Vocabulary Coverage",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "$knownPercent% known vocabulary (${tokens.size} words)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (knownPercent >= 80) Color(0xFF2E7D32) else MaterialTheme.colorScheme.primary,
                                )
                                ReaderAllowanceLabel(settings = settings)
                            }
                            IconButton(onClick = {
                                if (speaker.canSpeak(mode.partner)) {
                                    speaker.speak(text.take(300), mode.partner, 0.9f, "reader_full")
                                }
                            }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Read Aloud")
                            }
                        }
                        if (activeLeadSentence.isNotBlank()) {
                            TextButton(
                                onClick = { openSentence(activeLeadSentence, renderedSentenceReaderMode) },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Explain opening sentence grammar & words")
                            }
                        }
                    }
                }
            }

            item(key = "content") {
                AppCard(cornerRadius = 20.dp) {
                    BookProseReader(
                        rawText = text,
                        onTokenTap = { _, token ->
                            val clean = TextNormalizer.searchKey(token)
                            if (clean.isEmpty()) return@BookProseReader
                            scope.launch {
                                val result = ReadingAssistance.translate(dictionary, clean, readerMode)
                                if (result != null) {
                                    openTranslatedWord(result)
                                } else {
                                    Toast.makeText(context, "No entry found for '$clean'", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.padding(20.dp),
                        fontScale = wordSize.scale,
                    )
                }
            }
        }
        }
    }

    if (activeLookup != null || blockedLookup != null) {
        ModalBottomSheet(onDismissRequest = {
            activeLookup = null
            blockedLookup = null
        }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val blocked = blockedLookup
                val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
                val current = activeLookup ?: blocked
                if (blocked != null && !plusActive && !StudyAccessPolicy.isStudyUnlimited) {
                    StudyGateCard(
                        title = stringResource(R.string.reader_limit_title),
                        message = stringResource(R.string.reader_limit_body),
                        settings = settings,
                    )
                } else if (current != null) {
                    val detail = current.detail
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LanguageTag(detail.entry.language)
                        IconButton(onClick = {
                            if (speaker.canSpeak(detail.entry.language)) {
                                speaker.speak(detail.entry.headword, detail.entry.language)
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Pronounce")
                        }
                    }
                    Text(
                        text = detail.entry.headword,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "• ${current.summary}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    ReaderAllowanceLabel(settings = settings)
                    Button(
                        onClick = {
                            scope.launch {
                                val previewText = current.summary.substringBefore(',').trim().ifBlank { detail.entry.headword }
                                userData.queueWordForPractice(
                                    entryId = detail.entry.id,
                                    language = detail.entry.language,
                                    headword = detail.entry.headword,
                                    preview = previewText,
                                )
                                Toast.makeText(context, "Added '${detail.entry.headword}' to practice", Toast.LENGTH_SHORT).show()
                                activeLookup = null
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save to Flashcards")
                    }
                }
            }
        }
    }

    sentenceVisit?.takeIf { it.origin == sentenceOrigin && it.frame === sentenceFrame }?.let { visit ->
        key(visit) {
            SentenceExplainerSheet(
                sentence = visit.sentence,
                mode = visit.mode,
                dictionary = dictionary,
                onOpenEntry = onOpenEntry,
                onOpenGrammarTopic = onOpenGrammarTopic,
                onDismissRequest = {
                    visit.revoke()
                    if (sentenceVisit === visit) retireSentenceRoute()
                },
                settings = settings,
                enforceReaderAllowance = true,
                ownedVisit = visit,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GradedStoryDetailView(
    story: GradedStory,
    savedChunkCount: Int,
    mode: DictionaryMode,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    speaker: com.shohlabs.langlearn.ui.components.TtsSpeaker,
    alreadyCompleted: Boolean = false,
    onOpenLookup: (ReadingTranslationResult) -> Unit,
    onExplainSentence: (String) -> Unit,
    padding: PaddingValues = PaddingValues(0.dp),
    fontScale: Float = 1f,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storyTokens = remember(story.id) {
        story.text.split(Regex("\\s+")).filter { it.isNotBlank() }
    }
    var phraseMode by remember(story.id) { mutableStateOf(false) }
    var spanStart by remember(story.id) { mutableStateOf<Int?>(null) }
    var spanEnd by remember(story.id) { mutableStateOf<Int?>(null) }
    var showSpeechNotes by remember(story.id) { mutableStateOf(false) }
    val selectedAnswers = remember(story.id) { mutableStateMapOf<String, Int>() }
    var quizSubmitted by remember(story.id) { mutableStateOf(false) }
    var quizScore by remember(story.id) { mutableIntStateOf(0) }

    val selectedPhrase = remember(spanStart, spanEnd, storyTokens) {
        val s = spanStart
        val e = spanEnd
        if (s != null && e != null) {
            val lo = minOf(s, e)
            val hi = maxOf(s, e).coerceAtMost(storyTokens.lastIndex)
            storyTokens.subList(lo, hi + 1).joinToString(" ")
                .trim(',', '.', '!', '?', ';', ':', '"', '\'')
        } else ""
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 16.dp,
            bottom = padding.calculateBottomPadding() + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "story_header") {
            AppCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PosBadge(story.level)
                            PosBadge(story.genre)
                            PosBadge("${story.wordCount}w")
                        }
                        IconButton(onClick = {
                            if (speaker.canSpeak(Language.ENGLISH)) {
                                speaker.speak(story.text.take(400), Language.ENGLISH, 0.92f, "story_${story.id}")
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Listen")
                        }
                    }
                    if (!phraseMode) {
                        ReaderAllowanceLabel(settings = settings)
                    }
                    AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !phraseMode,
                            onClick = {
                                phraseMode = false
                                spanStart = null
                                spanEnd = null
                            },
                            label = { Text("Tap Word Lookup") },
                        )
                        FilterChip(
                            selected = phraseMode,
                            onClick = {
                                phraseMode = true
                                spanStart = null
                                spanEnd = null
                            },
                            label = { Text("Mine Phrase (2–5w)") },
                        )
                    }
                    if (phraseMode) {
                        Text(
                            text = if (spanStart == null) "Tap the first word of a phrase, then tap the last word."
                            else if (selectedPhrase.isNotBlank()) "Selected: \"$selectedPhrase\""
                            else "Now tap the end word (2–5 words).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (selectedPhrase.isNotBlank()) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        val detail = lookupReaderToken(dictionary, selectedPhrase, mode, preferEnglish = true)
                                        val translation = detail?.translations?.values?.flatten()?.firstOrNull()?.headword.orEmpty()
                                        val sentence = story.text.split(Regex("(?<=[.!?])\\s+"))
                                            .firstOrNull { it.contains(selectedPhrase, ignoreCase = true) }
                                            .orEmpty()
                                        userData.saveChunkCard(
                                            phrase = selectedPhrase,
                                            baseEntryId = detail?.entry?.id,
                                            contextSentence = sentence,
                                            translationL1 = translation,
                                            sourceType = "graded_reader",
                                            sourceId = story.id,
                                        )
                                        Toast.makeText(context, "Saved phrase '$selectedPhrase' to FSRS ($savedChunkCount+ chunks)", Toast.LENGTH_SHORT).show()
                                        spanStart = null
                                        spanEnd = null
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save Phrase to FSRS")
                            }
                        }
                    }
                }
            }
        }

        item(key = "story_body") {
            AppCard(cornerRadius = 20.dp) {
                BookProseReader(
                    rawText = story.text,
                    spanStart = spanStart,
                    spanEnd = spanEnd,
                    onTokenTap = { idx, tok ->
                        val clean = TextNormalizer.searchKey(tok)
                        if (phraseMode) {
                            val s = spanStart
                            if (s == null || spanEnd != null) {
                                spanStart = idx
                                spanEnd = null
                            } else {
                                val lo = minOf(s, idx)
                                val hi = minOf(maxOf(s, idx), lo + 4)
                                spanStart = lo
                                spanEnd = hi
                            }
                        } else if (clean.isNotEmpty()) {
                            scope.launch {
                                val result = ReadingAssistance.translate(dictionary, clean, mode)
                                if (result != null) {
                                    onOpenLookup(result)
                                } else {
                                    Toast.makeText(context, "No entry found for '$clean'", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    modifier = Modifier.padding(20.dp),
                    fontScale = fontScale,
                )
            }
        }

        if (story.connectedSpeechNotes.isNotEmpty()) {
            item(key = "speech_notes") {
                AppCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Why did it sound like that?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { showSpeechNotes = !showSpeechNotes }, modifier = Modifier.size(28.dp)) {
                                Icon(if (showSpeechNotes) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                            }
                        }
                        if (showSpeechNotes) {
                            story.connectedSpeechNotes.forEach { note ->
                                Text("• $note", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        val firstSentence = story.text.split(Regex("(?<=[.!?])\\s+")).firstOrNull().orEmpty()
                        if (firstSentence.isNotBlank()) {
                            TextButton(onClick = { onExplainSentence(firstSentence) }, contentPadding = PaddingValues(0.dp)) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Break down opening sentence")
                            }
                        }
                    }
                }
            }
        }

        if (story.questions.isNotEmpty()) {
            item(key = "quiz_header") {
                Text("Comprehension Check", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(story.questions.size, key = { idx -> story.questions[idx].id }) { idx ->
                val q = story.questions[idx]
                AppCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${idx + 1}. ${q.prompt}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        q.options.forEachIndexed { optIdx, opt ->
                            val picked = selectedAnswers[q.id] == optIdx
                            OutlinedButton(
                                onClick = { if (!quizSubmitted) selectedAnswers[q.id] = optIdx },
                                enabled = !quizSubmitted,
                                modifier = Modifier.fillMaxWidth().semantics { selected = picked },
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (picked) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = opt,
                                    modifier = Modifier.weight(1f),
                                    fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                        if (quizSubmitted) {
                            val ok = selectedAnswers[q.id] == q.answerIndex
                            Text(
                                text = if (ok) "✓ Correct — ${q.explanation}" else "Answer: ${q.options.getOrNull(q.answerIndex).orEmpty()} — ${q.explanation}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) LocalExtendedColors.current.success else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
            item(key = "quiz_submit") {
                if (quizSubmitted) {
                    AppCard(containerColor = LocalExtendedColors.current.successContainer) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Comprehension Score: $quizScore%", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = LocalExtendedColors.current.success)
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            val correct = story.questions.count { selectedAnswers[it.id] == it.answerIndex }
                            val pct = ((correct * 100f) / story.questions.size.coerceAtLeast(1)).toInt()
                            quizScore = pct
                            quizSubmitted = true
                            scope.launch {
                                userData.saveGradedStoryProgress(story.id, completed = true, comprehensionScore = pct)
                                if (!alreadyCompleted) {
                                    userData.recordRoundCompleted(bonusXp = 10)
                                }
                            }
                        },
                        enabled = selectedAnswers.size == story.questions.size,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Check Answers")
                    }
                }
            }
        }
    }
}

private suspend fun lookupReaderToken(
    dictionary: DictionaryRepository,
    query: String,
    currentMode: DictionaryMode,
    preferEnglish: Boolean,
): EntryDetail? {
    val clean = TextNormalizer.searchKey(query)
    if (clean.isEmpty()) return null
    val englishMode = when (currentMode) {
        DictionaryMode.UZ_RU -> DictionaryMode.UZ_EN
        DictionaryMode.RU_EN, DictionaryMode.UZ_EN, DictionaryMode.TJ_EN -> currentMode
        DictionaryMode.TJ_RU -> DictionaryMode.TJ_EN
    }
    if (preferEnglish) {
        val outcome = dictionary.search(clean, englishMode, limit = 5)
        val hit = outcome.results.firstOrNull { it.language == Language.ENGLISH }
            ?: outcome.results.firstOrNull()
            ?: return null
        return dictionary.detail(hit.id, englishMode)
    }
    if (Language.ENGLISH !in currentMode.languages && clean.any { it in 'a'..'z' }) {
        val enOutcome = dictionary.search(clean, englishMode, limit = 5)
        if (enOutcome.matchType == SearchMatchType.DIRECT || enOutcome.matchType == SearchMatchType.STEM) {
            val enHit = enOutcome.results.firstOrNull { it.language == Language.ENGLISH }
            if (enHit != null) {
                return dictionary.detail(enHit.id, englishMode)
            }
        }
    }
    val initial = dictionary.search(clean, currentMode, limit = 5)
    val effectiveMode = initial.suggestedMode ?: currentMode
    val outcome = if (effectiveMode != currentMode) {
        dictionary.search(clean, effectiveMode, limit = 5)
    } else {
        initial
    }
    val hit = outcome.results.firstOrNull {
        it.language == Language.ENGLISH && TextNormalizer.searchKey(it.headword) == clean
    } ?: outcome.results.firstOrNull() ?: return null
    return dictionary.detail(hit.id, effectiveMode)
}

@Composable
private fun BookProseReader(
    rawText: String,
    onTokenTap: (tokenIndex: Int, rawToken: String) -> Unit,
    modifier: Modifier = Modifier,
    spanStart: Int? = null,
    spanEnd: Int? = null,
    fontScale: Float = 1f,
) {
    val spanBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
    val tokenMatches = remember(rawText) { Regex("\\S+").findAll(rawText).toList() }

    val annotated = remember(rawText, tokenMatches, spanStart, spanEnd, spanBg) {
        buildAnnotatedString {
            var cursor = 0
            tokenMatches.forEachIndexed { idx, match ->
                if (match.range.first > cursor) {
                    append(rawText.substring(cursor, match.range.first))
                }
                val tok = match.value
                val inSpan = spanStart != null && (
                    (spanEnd == null && idx == spanStart) ||
                        (spanEnd != null && idx in minOf(spanStart, spanEnd)..maxOf(spanStart, spanEnd))
                    )
                pushStringAnnotation(tag = "TOKEN", annotation = idx.toString())
                if (inSpan) {
                    withStyle(SpanStyle(background = spanBg)) {
                        append(tok)
                    }
                } else {
                    append(tok)
                }
                pop()
                cursor = match.range.last + 1
            }
            if (cursor < rawText.length) {
                append(rawText.substring(cursor))
            }
        }
    }

    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }

    fun handleTapAt(pos: androidx.compose.ui.geometry.Offset) {
        val layout = textLayout ?: return
        val offset = layout.getOffsetForPosition(pos)
        val hit = annotated.getStringAnnotations(tag = "TOKEN", start = offset, end = offset).firstOrNull()
            ?: if (offset > 0) {
                annotated.getStringAnnotations(tag = "TOKEN", start = offset - 1, end = offset - 1).firstOrNull()
            } else {
                null
            }
        val idx = hit?.item?.toIntOrNull() ?: return
        val tok = tokenMatches.getOrNull(idx)?.value ?: return
        onTokenTap(idx, tok)
    }

    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyLarge.copy(
            fontFamily = FontFamily.Serif,
            fontSize = 18.sp * fontScale,
            lineHeight = 30.sp * fontScale,
            color = MaterialTheme.colorScheme.onSurface,
        ),
        onTextLayout = { textLayout = it },
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(annotated, tokenMatches) {
                detectTapGestures(
                    onTap = { pos -> handleTapAt(pos) },
                    onDoubleTap = { pos -> handleTapAt(pos) },
                )
            },
    )
}
