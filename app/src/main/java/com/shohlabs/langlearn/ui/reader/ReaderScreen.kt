package com.shohlabs.langlearn.ui.reader

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner

import android.content.ClipboardManager
import android.provider.OpenableColumns
import android.net.Uri
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.UploadFile
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.shohlabs.langlearn.data.reader.ReadingAssistance
import com.shohlabs.langlearn.data.reader.ReadingTranslationResult
import com.shohlabs.langlearn.data.settings.FontScaleSetting
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.ReaderDocumentEntity
import com.shohlabs.langlearn.data.user.ReaderDocumentPage
import com.shohlabs.langlearn.data.user.ReaderDocumentInvalidation
import com.shohlabs.langlearn.data.user.READER_LIBRARY_PAGE_SIZE
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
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
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Private text follows the physical store and learner incarnation, not a numeric profile ID. */
internal fun readerPrivateSourceMatches(
    captured: PracticeOwnership, observed: PracticeOwnership, witness: Any, actualWitness: Any?
): Boolean = witness === actualWitness && captured.learner == observed.learner &&
    captured.createdAtMs == observed.createdAtMs && captured.kind == observed.kind &&
    captured.registered == observed.registered && captured.settingsIdentity === observed.settingsIdentity

/** Unknown evidence masks private text; only a positively different store/owner clears it. */
internal fun readerPrivateSourceReplaced(
    captured: PracticeOwnership, observed: PracticeOwnership?, witness: Any, actualWitness: Any?,
): Boolean = (actualWitness != null && witness !== actualWitness) ||
    (observed != null && !readerPrivateSourceMatches(captured, observed, witness, witness))

/** A translated word is only a read result, not a permission to save it.
 * Keep source identity through lookup and the explicit full-entry navigation. */
internal class ReaderLookupVisit(
    val route: Any,
    val origin: DictionaryStudyOrigin?,
    val frame: PracticePresentation,
    val witness: Any?,
    val mountedOwner: PracticeOwnership?,
    val text: String,
    val readerMode: DictionaryMode,
    val studyMode: DictionaryMode,
    val storyId: String?,
) {
    fun freshTap() = ReaderLookupVisit(route, origin, frame, witness, mountedOwner, text, readerMode, studyMode, storyId)

    fun matches(
        route: Any, origin: DictionaryStudyOrigin?, frame: PracticePresentation,
        witness: Any?, mountedOwner: PracticeOwnership?,
        text: String, readerMode: DictionaryMode, studyMode: DictionaryMode, storyId: String?,
    ): Boolean {
        val owner = origin?.owner ?: return false
        val mounted = this.mountedOwner ?: return false
        return this.route === route && this.origin == origin && this.frame === frame &&
            this.witness != null && this.witness === witness && mounted == mountedOwner &&
            mounted.learner == owner.learner && mounted.createdAtMs == owner.createdAtMs &&
            mounted.kind == owner.kind && mounted.registered == owner.registered &&
            mounted.settingsIdentity === owner.settingsIdentity &&
            this.text == text && this.readerMode == readerMode && this.studyMode == studyMode &&
            this.storyId == storyId && frame.allows(owner)
    }
}

/** Detached exact revision; no numeric dictionary remap or learner data. */
internal fun gradedStoryRevision(story: GradedStory): GradedStory = story.copy(
    targetWords = story.targetWords.toList(),
    questions = story.questions.map { it.copy(options = it.options.toList()) },
    connectedSpeechNotes = story.connectedSpeechNotes.toList(),
    tokens = story.tokens.toList(),
)

internal fun gradedVisitMatches(
    expectedVisit: Any, currentVisit: Any?, expectedStory: GradedStory, currentStory: GradedStory?,
    currentOwner: Boolean,
): Boolean = currentOwner && expectedVisit === currentVisit && expectedStory == currentStory

// Ordinary explainer has no graded physical learner/story receipt.
internal fun readerCanPresentSentenceExplainer(storyActive: Boolean): Boolean = !storyActive

internal fun gradedQuestionsValid(story: GradedStory): Boolean =
    story.questions.isNotEmpty() && story.questions.map { it.id }.distinct().size == story.questions.size &&
        story.questions.all { q ->
            q.id.isNotBlank() && q.prompt.isNotBlank() && q.options.size >= 2 &&
                q.options.all { it.isNotBlank() } && q.options.distinct().size == q.options.size &&
                q.answerIndex in q.options.indices
        }

/** Local comprehension only: all distinct questions have one valid exact choice. */
internal fun gradedLocalScore(story: GradedStory, answers: Map<String, Int>): Int? {
    if (!gradedQuestionsValid(story) || answers.keys != story.questions.map { it.id }.toSet() ||
        story.questions.any { q -> answers[q.id]?.let { it in q.options.indices } != true }) return null
    val correct = story.questions.count { answers[it.id] == it.answerIndex }
    return ((correct.toLong() * 100L) / story.questions.size.toLong()).toInt()
}

private class ReaderGradedVisit(
    val receipt: LearnOwnerReceipt,
    val route: Any,
    val frame: PracticePresentation,
    val witness: Any,
    val origin: DictionaryStudyOrigin,
    val readerMode: DictionaryMode,
    val studyMode: DictionaryMode,
    val story: GradedStory,
)

// Object identity fences Previous/Next/Retry even when the offset returns to
// the same numeric page. Automatic invalidation may restart browsing at page 1.
private class ReaderLibraryPageRequest(val offset: Long)

private class ReaderLibrarySnapshot(
    val receipt: LearnOwnerReceipt,
    val origin: DictionaryStudyOrigin,
    val frame: PracticePresentation,
    val witness: Any,
    val request: ReaderLibraryPageRequest,
    val page: ReaderDocumentPage,
) {
    val rows: List<ReaderDocumentEntity> get() = page.rows.orEmpty()
}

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
    tabRoot: Boolean = false,
    launchSource: ReaderLaunchSource = ReaderLaunchSource.STUDY,
    headerActions: @Composable () -> Unit = {},
) {
    val dictionaryMode by settings.mode.collectAsStateWithLifecycle(initialValue = null)
    val observedStudyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = null)
    val launchPair = readerLaunchPair(launchSource, dictionaryMode, observedStudyMode)
    val studyMode = observedStudyMode
    if (launchPair == null || studyMode == null || dictionaryMode == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    var savedReaderSelection by rememberSaveable(launchPair, launchSource) { mutableStateOf<String?>(null) }
    val readerMode = readerSelectedPair(launchSource, launchPair, savedReaderSelection)
    val presets = remember(readerMode) { readerSamplePassages(readerMode) }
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
    var activeStory by remember(readerMode) { mutableStateOf<GradedStory?>(null) }
    BackHandler(enabled = activeStory != null) { activeStory = null }

    var selectedPreset by remember(readerMode) { mutableIntStateOf(0) }
    var activeSavedDocId by remember { mutableStateOf<String?>(null) }
    var sourceText by remember { mutableStateOf("") } // private pasted/imported body only
    var privateTextOwner by remember { mutableStateOf<PracticeOwnership?>(null) }
    var privateTextWitness by remember { mutableStateOf<Any?>(null) }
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
    val libraryWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    var sentenceMountedWitness by remember(userData, settings, dictionary) { mutableStateOf<Any?>(null) }

    fun privateTextCurrent(): Boolean {
        val held = privateTextOwner ?: return privateTextWitness == null
        val observed = sentenceOrigin?.owner ?: return false
        val witness = privateTextWitness ?: return false
        return settings.practicePresentation.value.allows(observed) &&
            readerPrivateSourceMatches(held, observed, witness, userData.currentLearnStoreWitness()) &&
            witness === libraryWitness && witness === sentenceMountedWitness
    }
    // Mask the prior body in this render, not just after an asynchronous cleanup.
    val preset = presets.getOrNull(selectedPreset) ?: presets.firstOrNull()
    val privateSource = privateTextOwner != null
    val privateBodyCurrent = privateSource && privateTextCurrent()
    val text = if (privateBodyCurrent) sourceText else preset?.text.orEmpty()
    val contextualSourceLanguage = if (privateBodyCurrent) null else preset?.language

    // The text can remain identical while its route/owner proof settles or
    // changes. A pointer-input generation must follow that exact proof.
    val renderedLookupVisit = remember(renderedSentenceRoute, renderedSentenceOrigin,
        renderedSentenceFrame, libraryWitness, sentenceMountedOwner, text, readerMode, studyMode, activeStory?.id) {
        ReaderLookupVisit(renderedSentenceRoute, renderedSentenceOrigin, renderedSentenceFrame,
            libraryWitness, sentenceMountedOwner, text, readerMode, studyMode, activeStory?.id)
    }
    var lookupVisit by remember { mutableStateOf<ReaderLookupVisit?>(null) }
    var pendingLookupVisit by remember { mutableStateOf<ReaderLookupVisit?>(null) }
    var lookupOwnerReceipt by remember { mutableStateOf<LearnOwnerReceipt?>(null) }
    var library by remember(userData, settings) { mutableStateOf<ReaderLibrarySnapshot?>(null) }
    var originalLibraryWitness by remember(userData, settings) { mutableStateOf<Any?>(null) }
    var libraryMutation by remember { mutableStateOf<Any?>(null) }
    var libraryForeground by remember(lifecycle) { mutableStateOf(lifecycle.currentState == Lifecycle.State.RESUMED) }
    var libraryRequest by remember(userData, settings) { mutableStateOf(ReaderLibraryPageRequest(0L)) }
    var libraryFailure by remember(userData, settings) { mutableStateOf<ReaderLibraryPageRequest?>(null) }
    var libraryNavigation by remember(userData, settings) { mutableStateOf(Any()) }
    var libraryRetry by remember(userData, settings) { mutableStateOf(Any()) }
    var libraryScope by remember(userData, settings) { mutableStateOf<Any?>(null) }
    val renderedLibraryScope = remember(userData, sentenceOrigin, sentenceFrame, sentenceMountedOwner,
        readerTab, libraryWitness, libraryForeground) { Any() }
    val renderedLibraryRequest = libraryRequest
    val renderedLibraryRetry = libraryRetry

    fun resetLibraryNavigation() {
        libraryNavigation = Any()
        libraryRequest = ReaderLibraryPageRequest(0L)
        library = null
        libraryFailure = null
    }
    // A route may browse public stories without a learner. Local quiz/lookup
    // requires a previously captured physical store receipt, never reminted
    // after a parent owner/attachment replacement.
    var gradedEntryReceipt by remember(userData, settings, dictionary) { mutableStateOf<LearnOwnerReceipt?>(null) }
    var gradedEntryCaptureClosed by remember(userData, settings, dictionary) { mutableStateOf(false) }
    var gradedVisit by remember(userData, settings, dictionary) { mutableStateOf<ReaderGradedVisit?>(null) }
    val renderedGradedEntry = gradedEntryReceipt
    val gradedAttachmentCurrent = if (renderedGradedEntry == null) false else
        renderedGradedEntry.settingsAttachment.isCurrent.collectAsStateWithLifecycle().value

    fun gradedMountCurrent(receipt: LearnOwnerReceipt, origin: DictionaryStudyOrigin, frame: PracticePresentation, witness: Any): Boolean =
        gradedEntryReceipt === receipt && receipt.settingsOwner == origin.owner &&
            sentenceOrigin == origin && settings.practicePresentation.value === frame &&
            frame.allows(origin.owner) && libraryWitness === witness && sentenceMountedWitness === witness &&
            userData.currentLearnStoreWitness() === witness &&
            receipt.settingsAttachment.isCurrent.value &&
            userData.isCurrentReaderLibraryMount(receipt, frame, witness)

    fun gradedCurrent(visit: ReaderGradedVisit): Boolean =
        gradedVisitMatches(visit, gradedVisit, visit.story, activeStory,
            lifecycle.currentState == Lifecycle.State.RESUMED && readerTab == 0 &&
                sentenceRoute === visit.route && readerMode == visit.readerMode && studyMode == visit.studyMode &&
                gradedMountCurrent(visit.receipt, visit.origin, visit.frame, visit.witness) &&
                allStories.singleOrNull { it.id == visit.story.id } == visit.story)

    LaunchedEffect(sentenceMountedOwner, sentenceMountedWitness, sentenceOrigin, sentenceFrame, libraryWitness) {
        if (gradedEntryCaptureClosed || gradedEntryReceipt != null) return@LaunchedEffect
        val owner = sentenceMountedOwner ?: return@LaunchedEffect
        val origin = sentenceOrigin ?: return@LaunchedEffect
        val frame = sentenceFrame
        val witness = sentenceMountedWitness ?: return@LaunchedEffect
        if (!readerPrivateSourceMatches(owner, origin.owner, witness, libraryWitness) ||
            witness !== userData.currentLearnStoreWitness() || !frame.allows(origin.owner)) return@LaunchedEffect
        gradedEntryCaptureClosed = true
        val receipt = userData.captureLearnOwnerReceipt(origin.owner) ?: return@LaunchedEffect
        if (sentenceOrigin == origin && settings.practicePresentation.value === frame &&
            sentenceMountedWitness === witness && libraryWitness === witness &&
            userData.isCurrentReaderLibraryMount(receipt, frame, witness)) gradedEntryReceipt = receipt
    }

    fun libraryOwnerCurrent(snapshot: ReaderLibrarySnapshot): Boolean =
        readerTab == 1 && activeStory == null && sentenceOrigin == snapshot.origin &&
            settings.practicePresentation.value === snapshot.frame &&
            snapshot.frame.allows(snapshot.receipt.settingsOwner) &&
            snapshot.origin.owner == snapshot.receipt.settingsOwner &&
            libraryWitness === snapshot.witness && originalLibraryWitness === snapshot.witness &&
            userData.isCurrentReaderLibraryMount(snapshot.receipt, snapshot.frame, snapshot.witness)

    fun libraryPageCurrent(snapshot: ReaderLibrarySnapshot): Boolean =
        library === snapshot && libraryRequest === snapshot.request &&
            libraryScope === renderedLibraryScope && libraryForeground &&
            lifecycle.currentState == Lifecycle.State.RESUMED && libraryOwnerCurrent(snapshot)

    val renderedSavedLibrary = library?.takeIf(::libraryPageCurrent)
    val savedDocs = renderedSavedLibrary?.rows.orEmpty()
    val renderedPageFailure = libraryFailure === renderedLibraryRequest ||
        renderedSavedLibrary?.page?.rows == null && renderedSavedLibrary != null

    fun navigateLibrary(request: ReaderLibraryPageRequest, offset: Long, retry: Boolean) {
        val witness = libraryWitness ?: return
        val origin = renderedSentenceOrigin ?: return
        if (readerTab != 1 || activeStory != null || libraryMutation != null ||
            libraryScope !== renderedLibraryScope || libraryRequest !== request ||
            !libraryForeground || lifecycle.currentState != Lifecycle.State.RESUMED ||
            sentenceRoute !== renderedSentenceRoute || sentenceOrigin != origin ||
            settings.practicePresentation.value !== renderedSentenceFrame ||
            !renderedSentenceFrame.allows(origin.owner) ||
            witness !== originalLibraryWitness || witness !== userData.currentLearnStoreWitness()) return
        // Only move from the exact visible page (including an admitted failed
        // page). With no count proof, Previous and Retry remain safe.
        val rendered = renderedSavedLibrary
        val failed = libraryFailure === request
        if (rendered != null) {
            if (!libraryPageCurrent(rendered)) return
        } else if (!failed) return
        val previous = request.offset - READER_LIBRARY_PAGE_SIZE
        val next = if (request.offset <= Long.MAX_VALUE - 2L * READER_LIBRARY_PAGE_SIZE)
            request.offset + READER_LIBRARY_PAGE_SIZE else null
        if (retry) {
            if (offset != request.offset || !renderedPageFailure) return
        } else if (!(offset >= 0L && (offset == previous ||
                offset == next && rendered?.page?.hasNext == true))) return
        libraryNavigation = Any()
        library = null
        libraryFailure = null
        libraryRequest = ReaderLibraryPageRequest(offset)
        if (retry) libraryRetry = Any() // reattach after a failed invalidation stream
    }

    fun lookupCurrent(visit: ReaderLookupVisit): Boolean =
        lifecycle.currentState == Lifecycle.State.RESUMED &&
            privateTextCurrent() &&
            readerLaunchPair(launchSource, sentenceOrigin?.dictionaryMode, sentenceOrigin?.owner?.mode) == launchPair &&
            sentenceMountedWitness != null && sentenceMountedWitness === libraryWitness &&
            sentenceMountedWitness === userData.currentLearnStoreWitness() &&
            visit.matches(sentenceRoute, sentenceOrigin, settings.practicePresentation.value,
                libraryWitness, sentenceMountedOwner, text, readerMode, studyMode, activeStory?.id)

    fun lookupSheetCurrent(visit: ReaderLookupVisit?, receipt: LearnOwnerReceipt?, result: ReadingTranslationResult?): Boolean {
        val expected = visit ?: return false
        val owner = receipt ?: return false
        val witness = expected.witness ?: return false
        val gradedSourceCurrent = expected.storyId == null ||
            gradedVisit?.let { it.story.id == expected.storyId && gradedCurrent(it) } == true
        return result != null && gradedSourceCurrent && lookupVisit === expected && lookupOwnerReceipt === owner &&
            (activeLookup ?: blockedLookup) === result && lookupCurrent(expected) &&
            userData.isCurrentReaderLibraryMount(owner, expected.frame, witness)
    }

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
        lookupVisit = null
        pendingLookupVisit = null
        lookupOwnerReceipt = null
        activeLookup = null
        blockedLookup = null
        gradedVisit = null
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
        if (!privateTextCurrent() || sentence.isBlank() || sentenceRoute !== renderedSentenceRoute ||
            lifecycle.currentState != Lifecycle.State.RESUMED ||
            sentenceOrigin != origin || settings.practicePresentation.value !== renderedSentenceFrame ||
            !renderedSentenceFrame.allows(origin.owner)
        ) return
        sentenceVisit?.revoke()
        sentenceVisit = ReaderSentenceVisit(origin, renderedSentenceFrame, sentence, lookupMode)
    }

    LaunchedEffect(sentenceOrigin, sentenceFrame, libraryWitness) {
        val origin = sentenceOrigin
        if (!sentenceOwnerCaptureClosed && sentenceMountedOwner == null && origin != null &&
            sentenceFrame.allows(origin.owner) && libraryWitness != null) {
            sentenceMountedOwner = origin.owner
            sentenceMountedWitness = libraryWitness
        }
        val visit = sentenceVisit
        val lookup = lookupVisit
        if ((visit != null && (visit.origin != sentenceOrigin || visit.frame !== sentenceFrame)) ||
            (lookup != null && !lookupCurrent(lookup))) retireSentenceRoute()
    }
    // The exact mounted table signal and the current page request drive an
    // independently admitted bounded read. User navigation never restarts the
    // invalidation subscription; explicit Retry may reattach a failed stream.
    LaunchedEffect(renderedLibraryScope, renderedLibraryRetry) {
        if (libraryScope !== renderedLibraryScope) {
            libraryScope = renderedLibraryScope
            resetLibraryNavigation()
        }
        library = null
        libraryFailure = null
        // A previously opened private document must not survive a different
        // physical learner store or owner incarnation on this mounted Reader.
        val heldPrivateOwner = privateTextOwner
        val heldPrivateWitness = privateTextWitness
        val observedPrivateOwner = sentenceOrigin?.owner
        // A transient mode/presentation transition masks the text without
        // deleting it; an actual replaced physical witness or learner clears it.
        if (heldPrivateOwner != null && heldPrivateWitness != null &&
            readerPrivateSourceReplaced(heldPrivateOwner, observedPrivateOwner,
                heldPrivateWitness, userData.currentLearnStoreWitness())) {
            retireSentenceRoute(privateSourceChanged = true)
            activeSavedDocId = null
            privateTextOwner = null
            privateTextWitness = null
            selectedPreset = 0
            sourceText = ""
        }
        if (readerTab != 1 || !libraryForeground) return@LaunchedEffect
        val expected = sentenceOrigin ?: return@LaunchedEffect
        val mounted = sentenceMountedOwner ?: return@LaunchedEffect
        val frame = sentenceFrame
        val witness = libraryWitness ?: return@LaunchedEffect
        if (originalLibraryWitness == null) originalLibraryWitness = witness
        if (originalLibraryWitness !== witness) return@LaunchedEffect // reopen after physical replacement
        if (mounted.learner != expected.owner.learner || mounted.createdAtMs != expected.owner.createdAtMs ||
            mounted.kind != expected.owner.kind || mounted.registered != expected.owner.registered ||
            mounted.settingsIdentity !== expected.owner.settingsIdentity) return@LaunchedEffect
        fun current() = readerTab == 1 && activeStory == null && sentenceOrigin == expected &&
            settings.practicePresentation.value === frame && frame.allows(expected.owner) &&
            libraryWitness === witness && originalLibraryWitness === witness &&
            libraryScope === renderedLibraryScope && libraryRetry === renderedLibraryRetry &&
            libraryForeground && lifecycle.currentState == Lifecycle.State.RESUMED
        var receipt: LearnOwnerReceipt? = null
        var lastSignal: ReaderDocumentInvalidation? = null
        userData.observeReaderDocumentInvalidations()
            .combine(snapshotFlow { libraryRequest }) { signal, request -> signal to request }
            .collectLatest { (signal, request) ->
                fun currentRead() = current() && libraryRequest === request
                if (!currentRead()) return@collectLatest
                library = null
                libraryFailure = null
                if (signal?.storeWitness !== witness) {
                    lastSignal = null
                    libraryFailure = request
                    return@collectLatest
                }
                val invalidated = lastSignal != null && lastSignal !== signal
                lastSignal = signal
                if (invalidated && request.offset != 0L) {
                    // A changed ordering invalidates old offsets; restart the
                    // list, without cancelling an already admitted row mutation.
                    libraryRequest = ReaderLibraryPageRequest(0L)
                    return@collectLatest
                }
                // Only the first genuine receipt for this rendered owner.
                val held = receipt ?: userData.captureLearnOwnerReceipt(expected.owner)?.also { receipt = it }
                if (held == null || !userData.isCurrentReaderLibraryMount(held, frame, witness)) {
                    if (currentRead()) libraryFailure = request
                    return@collectLatest
                }
                val page = userData.readerDocumentPageOwned(held, request.offset, ::currentRead)
                if (!currentRead() || !userData.isCurrentReaderLibraryMount(held, frame, witness)) return@collectLatest
                if (page == null) {
                    libraryFailure = request
                } else if (page.rows?.isEmpty() == true && request.offset != 0L) {
                    // A retry may follow a deletion while the stream was absent.
                    libraryRequest = ReaderLibraryPageRequest(0L)
                } else {
                    library = ReaderLibrarySnapshot(held, expected, frame, witness, request, page)
                }
            }
    }

    fun libraryAction(snapshot: ReaderLibrarySnapshot, doc: ReaderDocumentEntity, deleting: Boolean) {
        if (!libraryPageCurrent(snapshot) || doc !in snapshot.rows || libraryMutation != null) return
        val route = sentenceRoute
        val navigation = libraryNavigation
        val token = Any()
        libraryMutation = token
        fun current() = libraryMutation === token && sentenceRoute === route &&
            libraryNavigation === navigation && libraryOwnerCurrent(snapshot) &&
            libraryForeground && lifecycle.currentState == Lifecycle.State.RESUMED
        scope.launch {
            try {
                val admitted = if (deleting) {
                    userData.deleteReaderDocumentOwned(snapshot.receipt, doc, ::current) ==
                        UserDataRepository.EntryDetailMutationOutcome.Committed
                } else {
                    userData.readerDocumentMatchesOwned(snapshot.receipt, doc, ::current)
                }
                if (!current()) return@launch
                if (!admitted) {
                    Toast.makeText(context, R.string.reader_library_unconfirmed, Toast.LENGTH_LONG).show()
                    return@launch
                }
                var published = false
                userData.withCurrentLearnOwnerReceipt(snapshot.receipt) {
                    if (current()) {
                        // No recency write and no optimistic deletion. The
                        // library signal supplies a separately admitted row list.
                        if (!deleting || activeSavedDocId == doc.id) {
                            retireSentenceRoute(privateSourceChanged = true)
                            activeSavedDocId = if (deleting) null else doc.id
                            privateTextOwner = if (deleting) null else snapshot.receipt.settingsOwner
                            privateTextWitness = if (deleting) null else snapshot.witness
                            sourceText = if (deleting) "" else doc.bodyText
                            if (deleting) selectedPreset = 0
                        }
                        published = true
                    }
                }
                if (!published && current()) {
                    Toast.makeText(context, R.string.reader_library_unconfirmed, Toast.LENGTH_LONG).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current()) Toast.makeText(context, R.string.reader_library_unconfirmed, Toast.LENGTH_LONG).show()
            } finally {
                if (libraryMutation === token) libraryMutation = null
            }
        }
    }

    DisposableEffect(lifecycle, settings, dictionary) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                libraryForeground = false
                resetLibraryNavigation()
                retireSentenceRoute(pickerPause = pendingImport != null)
            } else if (event == Lifecycle.Event.ON_RESUME) {
                libraryForeground = true
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            sentenceVisit?.revoke()
            gradedVisit = null
            lifecycle.removeObserver(observer)
        }
    }

    fun beginLookup(clean: String, lookupMode: DictionaryMode, rendered: ReaderLookupVisit,
                    sourceLanguage: Language?, gradedSourceCurrent: () -> Boolean = { true }) {
        if (clean.isEmpty() || !lookupCurrent(rendered) || !gradedSourceCurrent()) return
        val visit = rendered.freshTap()
        pendingLookupVisit = visit
        lookupVisit = null
        lookupOwnerReceipt = null
        activeLookup = null
        blockedLookup = null
        scope.launch {
            val source = visit.origin ?: return@launch
            val witness = visit.witness ?: return@launch
            val receipt = userData.captureLearnOwnerReceipt(source.owner) ?: return@launch
            fun current() = pendingLookupVisit === visit && lookupCurrent(visit) && gradedSourceCurrent() &&
                userData.isCurrentReaderLibraryMount(receipt, visit.frame, witness)
            if (!current()) return@launch
            val result = try {
                ReadingAssistance.translateInPair(dictionary, clean, lookupMode, sourceLanguage)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current()) {
                    Toast.makeText(context, R.string.search_failed, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            if (!current()) return@launch
            if (result == null) {
                Toast.makeText(context, context.getString(R.string.loc_learning_reader_no_entry, clean), Toast.LENGTH_SHORT).show()
                return@launch
            }
            val allowed = StudyAccessPolicy.isStudyUnlimited || settings.consumeAllowance(StudyAllowance.TRANSLATIONS)
            if (!current()) return@launch
            lookupOwnerReceipt = receipt
            lookupVisit = visit
            if (allowed) activeLookup = result else blockedLookup = result
        }
    }

    // Public offline catalogue only. Unqualified progress/chunk/placement
    // streams may belong to an earlier learner; no badges or ranking from them.
    val publicStories = remember(allStories, readerMode) {
        if (!readerAllowsGradedStories(readerMode)) emptyList() else allStories.groupBy { it.id }.values.mapNotNull { it.singleOrNull() }
            .filter { it.id.isNotBlank() && it.title.isNotBlank() && it.text.isNotBlank() }
            .sortedWith(compareBy<GradedStory> { it.level.uppercase(java.util.Locale.ROOT) }.thenBy { it.id })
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
        val mountedWitness = sentenceMountedWitness ?: return
        if (mountedWitness !== libraryWitness || mountedWitness !== userData.currentLearnStoreWitness()) return
        val generation = importGeneration
        fun current() = generation === importGeneration && readerTab == 1 && readerMode == renderedSentenceReaderMode &&
            sentenceOrigin == origin && settings.practicePresentation.value === renderedSentenceFrame &&
            renderedSentenceFrame.allows(origin.owner) && sentenceMountedWitness === mountedWitness &&
            userData.currentLearnStoreWitness() === mountedWitness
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
                                val total = Regex("\\S+").findAll(content).count()
                                // No exact learner/direction/sense coverage evidence. Retain the
                                // schema's neutral default; it is not a measured known-word count.
                                ReaderDocumentEntity(UUID.randomUUID().toString(),
                                    name.substringBeforeLast('.').take(40).ifBlank { if (epub) "EPUB" else "TXT" },
                                    if (epub) "epub" else "txt", content, totalTokens = total,
                                    updatedAtMs = System.currentTimeMillis())
                            }
                            if (current() && userData.insertReaderDocument(receipt, doc, ::current)) {
                                userData.withCurrentLearnOwnerReceipt(receipt) {
                                    if (current()) {
                                        retireSentenceRoute(privateSourceChanged = true)
                                        activeSavedDocId = doc.id
                                        privateTextOwner = receipt.settingsOwner
                                        privateTextWitness = mountedWitness
                                        sourceText = doc.bodyText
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
                        if (!tabRoot || activeStory != null) {
                            IconButton(onClick = {
                                retireSentenceRoute()
                                if (activeStory != null) activeStory = null else onBack()
                            }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        }
                    },
                    actions = {
                        ModeSwitcher(
                            mode = readerMode,
                            onModeChange = {
                                if (readerMode != it) {
                                    retireSentenceRoute()
                                    savedReaderSelection = readerSelectionKey(launchSource, launchPair, it)
                                }
                            },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        if (activeStory == null && tabRoot) headerActions()
                    },
                )
                if (activeStory == null) {
                    SecondaryTabRow(selectedTabIndex = readerTab) {
                        Tab(
                            selected = readerTab == 0,
                            onClick = { if (readerTab != 0) { retireSentenceRoute(); resetLibraryNavigation(); readerTab = 0 } },
                            text = { Text(stringResource(R.string.reader_graded_stories), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                        Tab(
                            selected = readerTab == 1,
                            onClick = { if (readerTab != 1) { retireSentenceRoute(); resetLibraryNavigation(); readerTab = 1 } },
                            text = { Text(stringResource(R.string.loc_learning_reader_docs), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        val currentStory = activeStory
        if (currentStory != null) {
            val visit = gradedVisit?.takeIf { gradedAttachmentCurrent && gradedCurrent(it) }
            key(currentStory, visit) {
                GradedStoryDetailView(
                    story = currentStory,
                    visit = visit,
                    lookupGeneration = renderedLookupVisit,
                    current = { visit != null && gradedCurrent(visit) },
                    onLookupToken = { token ->
                        if (visit != null && gradedCurrent(visit))
                            beginLookup(token, renderedSentenceReaderMode, renderedLookupVisit, Language.ENGLISH) { gradedCurrent(visit) }
                    },
                    padding = padding,
                    fontScale = wordSize.scale,
                )
            }
        } else if (readerTab == 0) {
            val filteredStories = remember(publicStories, levelFilter) {
                if (levelFilter == "ALL") publicStories
                else publicStories.filter { it.level.equals(levelFilter, ignoreCase = true) }
            }
            val layout = LocalResponsiveLayout.current
            LazyColumn(
                modifier = Modifier.fillMaxSize().responsiveWidth(),
                contentPadding = PaddingValues(
                    start = layout.screenHorizontalPadding,
                    end = layout.screenHorizontalPadding,
                    top = padding.calculateTopPadding() + 12.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
            ) {
                item(key = "level_filters") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("ALL", "A1", "A2", "B1", "B2", "C1", "C2").forEach { lvl ->
                            FilterChip(
                                selected = levelFilter == lvl,
                                onClick = { levelFilter = lvl },
                                label = { Text(if (lvl == "ALL") stringResource(R.string.loc_learning_all_count, publicStories.size) else lvl) },
                            )
                        }
                    }
                }
                if (!readerAllowsGradedStories(readerMode)) {
                    item(key = "graded_pair_unavailable") {
                        AppCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.reader_graded_english_only))
                                TextButton(onClick = { retireSentenceRoute(); resetLibraryNavigation(); readerTab = 1 }) {
                                    Text(stringResource(R.string.loc_learning_reader_docs))
                                }
                            }
                        }
                    }
                }
                items(filteredStories.size, key = { idx -> filteredStories[idx].id }) { idx ->
                    val story = filteredStories[idx]
                    val revision = remember(story) { gradedStoryRevision(story) }
                    AppCard(
                        onClick = {
                            // A public story can open read-only even without an
                            // admitted learner, but never from a stale route.
                            if (activeStory == null && readerTab == 0 &&
                                sentenceRoute === renderedSentenceRoute &&
                                lifecycle.currentState == Lifecycle.State.RESUMED &&
                                readerAllowsGradedStories(readerMode) &&
                                allStories.singleOrNull { it.id == revision.id } == revision) {
                                val origin = renderedSentenceOrigin
                                val witness = libraryWitness
                                val receipt = renderedGradedEntry
                                val admitted = receipt != null && origin != null && witness != null &&
                                    lookupCurrent(renderedLookupVisit) &&
                                    gradedMountCurrent(receipt, origin, renderedSentenceFrame, witness)
                                retireSentenceRoute()
                                activeStory = story
                                if (admitted && receipt != null && origin != null && witness != null) {
                                    gradedVisit = ReaderGradedVisit(receipt, sentenceRoute, renderedSentenceFrame,
                                        witness, origin, renderedSentenceReaderMode, renderedSentenceStudyMode, revision)
                                }
                            }
                        },
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                PosBadge(story.level)
                                PosBadge(story.genre)
                            }
                            Text(
                                text = story.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = story.text,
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
                                    text = stringResource(R.string.loc_learning_reader_story_meta, story.wordCount, story.questions.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                            }
                        }
                    }
                }
                // Only the public graded-story catalog; never active text, lookup sheets,
                // private documents/pasted text or any story assessment.
                if (filteredStories.isNotEmpty() && activeLookup == null && blockedLookup == null) {
                    item(key = "ad_read_library") {
                        InlineBanner(AdPlacement.READ_LIBRARY, admits = {
                            activeStory == null && readerTab == 0 && activeLookup == null &&
                                blockedLookup == null && lifecycle.currentState == Lifecycle.State.RESUMED
                        })
                    }
                }
            }
        } else {
        val layout = LocalResponsiveLayout.current
        LazyColumn(
            modifier = Modifier.fillMaxSize().responsiveWidth(),
            contentPadding = PaddingValues(
                start = layout.screenHorizontalPadding,
                end = layout.screenHorizontalPadding,
                top = padding.calculateTopPadding() + 12.dp,
                bottom = padding.calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
        ) {
            item(key = "presets") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdaptiveChipRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presets.forEachIndexed { idx, sample ->
                            FilterChip(
                                selected = !privateSource && selectedPreset == idx && text == sample.text,
                                onClick = {
                                    retireSentenceRoute()
                                    activeSavedDocId = null
                                    selectedPreset = idx
                                    privateTextOwner = null
                                    privateTextWitness = null
                                    sourceText = ""
                                },
                                label = { Text(stringResource(when (sample.topic) {
                                    ReaderPresetTopic.CAFE -> R.string.reader_preset_cafe
                                    ReaderPresetTopic.TRAVEL -> R.string.reader_preset_travel
                                    ReaderPresetTopic.NEWS -> R.string.reader_preset_news
                                })) },
                            )
                        }
                        val renderedLibrary = renderedSavedLibrary
                        savedDocs.forEach { doc ->
                            FilterChip(
                                selected = activeSavedDocId == doc.id,
                                onClick = {
                                    renderedLibrary?.let { libraryAction(it, doc, deleting = false) }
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
                                            renderedLibrary?.let { libraryAction(it, doc, deleting = true) }
                                        },
                                        enabled = libraryMutation == null,
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.loc_learning_delete), modifier = Modifier.size(16.dp))
                                    }
                                },
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = ::beginImport,
                            enabled = !importing,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.loc_learning_reader_import))
                        }
                        OutlinedButton(
                            onClick = {
                                val origin = renderedSentenceOrigin ?: return@OutlinedButton
                                val mounted = sentenceMountedOwner ?: return@OutlinedButton
                                val witness = sentenceMountedWitness ?: return@OutlinedButton
                                if (!lookupCurrent(renderedLookupVisit) ||
                                    !readerPrivateSourceMatches(mounted, origin.owner, witness,
                                        userData.currentLearnStoreWitness())) return@OutlinedButton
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
                                    privateTextOwner = origin.owner
                                    privateTextWitness = witness
                                    sourceText = pasted.take(300_000)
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
                    val renderedLibrary = renderedSavedLibrary
                    if (renderedLibrary != null || renderedPageFailure) {
                        val pageOffset = renderedLibraryRequest.offset
                        val hasPrevious = pageOffset > 0L
                        val hasNext = renderedLibrary?.page?.hasNext == true &&
                            pageOffset <= Long.MAX_VALUE - 2L * READER_LIBRARY_PAGE_SIZE
                        if (hasPrevious || hasNext || renderedPageFailure) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.reader_library_page_number,
                                        pageOffset / READER_LIBRARY_PAGE_SIZE + 1L),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (hasPrevious) {
                                    TextButton(
                                        enabled = libraryMutation == null,
                                        onClick = { navigateLibrary(renderedLibraryRequest,
                                            pageOffset - READER_LIBRARY_PAGE_SIZE, retry = false) },
                                    ) { Text(stringResource(R.string.reader_library_previous_page)) }
                                }
                                if (hasNext) {
                                    TextButton(
                                        enabled = libraryMutation == null,
                                        onClick = { navigateLibrary(renderedLibraryRequest,
                                            pageOffset + READER_LIBRARY_PAGE_SIZE, retry = false) },
                                    ) { Text(stringResource(R.string.reader_library_next_page)) }
                                }
                                if (renderedPageFailure) {
                                    Text(
                                        stringResource(R.string.reader_library_page_failed),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    TextButton(
                                        enabled = libraryMutation == null,
                                        onClick = { navigateLibrary(renderedLibraryRequest, pageOffset, retry = true) },
                                    ) { Text(stringResource(R.string.search_retry)) }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "stats") {
                AppCard(cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(layout.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            ReaderAllowanceLabel(settings = settings)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                val readAloudText = text.take(300)
                                readerVoiceChoices(readerMode, contextualSourceLanguage).forEach { voice ->
                                    TextButton(
                                        onClick = {
                                            if (lookupCurrent(renderedLookupVisit) && readAloudText.isNotBlank() &&
                                                speaker.canSpeak(voice, readAloudText)) {
                                                speaker.speak(readAloudText, voice, 0.9f, "reader_full")
                                            }
                                        },
                                        enabled = readAloudText.isNotBlank() && speaker.canSpeak(voice, readAloudText) &&
                                            (!privateSource || privateBodyCurrent),
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = stringResource(R.string.loc_learning_read_aloud) + ": " + voice.tag)
                                        if (contextualSourceLanguage == null) Text(voice.tag)
                                    }
                                }
                            }
                        }
                        if (activeLeadSentence.isNotBlank()) {
                            TextButton(
                                onClick = { openSentence(activeLeadSentence, renderedSentenceReaderMode) },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.loc_learning_reader_explain))
                            }
                        }
                    }
                }
            }

            item(key = "content") {
                AppCard(cornerRadius = 20.dp) {
                    BookProseReader(
                        rawText = text,
                        tapGeneration = renderedLookupVisit,
                        onTokenTap = { _, token ->
                            val clean = TextNormalizer.searchKey(token)
                            beginLookup(clean, renderedSentenceReaderMode, renderedLookupVisit, contextualSourceLanguage)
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
            lookupVisit = null
            pendingLookupVisit = null
            lookupOwnerReceipt = null
            activeLookup = null
            blockedLookup = null
        }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val blocked = blockedLookup
                val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
                val current = activeLookup ?: blocked
                val visit = lookupVisit
                val readReceipt = lookupOwnerReceipt
                // The sheet may remain mounted while an owner/frame observer
                // retires. Mask the previous lookup before showing anything.
                if (!lookupSheetCurrent(visit, readReceipt, current)) {
                    TextButton(onClick = { retireSentenceRoute() }) { Text(stringResource(R.string.cancel)) }
                } else if (blocked != null && !plusActive && !StudyAccessPolicy.isStudyUnlimited) {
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
                        IconButton(
                            enabled = speaker.canSpeak(detail.entry.language, detail.entry.headword),
                            onClick = {
                                if (lookupSheetCurrent(visit, readReceipt, current) &&
                                    speaker.canSpeak(detail.entry.language, detail.entry.headword)) {
                                    speaker.speak(detail.entry.headword, detail.entry.language)
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = stringResource(R.string.loc_learning_pronounce))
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
                    // Do not infer a save from a Reader hit (it may be a stem,
                    // partner-language or ambiguous result). The explicit full
                    // dictionary entry lets the learner decide again on the
                    // current visible sense. No Reader writer or success Toast.
                    if (readerCanOpenFullEntry(readerMode, visit?.origin?.dictionaryMode)) Button(
                        onClick = {
                            val expected = visit ?: return@Button
                            val receipt = readReceipt ?: return@Button
                            fun stillHere() = lookupSheetCurrent(expected, receipt, current) &&
                                readerCanOpenFullEntry(expected.readerMode, sentenceOrigin?.dictionaryMode)
                            if (!stillHere()) return@Button
                            scope.launch {
                                var admitted = false
                                userData.withCurrentLearnOwnerReceipt(receipt) { admitted = stillHere() }
                                if (admitted && stillHere()) {
                                    retireSentenceRoute()
                                    onOpenEntry(detail.entry.id)
                                }
                            }
                        },
                        enabled = lookupSheetCurrent(visit, readReceipt, current),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.MenuBook, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.quick_lookup_open_full))
                    } else Text(stringResource(R.string.reader_full_entry_pair_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    sentenceVisit?.takeIf { it.origin == sentenceOrigin && it.frame === sentenceFrame && it.mode == readerMode &&
        readerCanPresentSentenceExplainer(activeStory != null) }?.let { visit ->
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
                readerSourceLanguage = contextualSourceLanguage,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GradedStoryDetailView(
    story: GradedStory,
    visit: ReaderGradedVisit?,
    lookupGeneration: ReaderLookupVisit,
    current: () -> Boolean,
    onLookupToken: (String) -> Unit,
    padding: PaddingValues = PaddingValues(0.dp),
    fontScale: Float = 1f,
) {
    val admitted = visit != null && current()
    var inputGeneration by remember(visit, story) { mutableStateOf(Any()) }
    val renderedGeneration = inputGeneration
    val proseTapGeneration = remember(renderedGeneration, lookupGeneration, visit) { Any() }
    fun inputCurrent() = visit != null && current() && inputGeneration === renderedGeneration
    val storyTokens = remember(story) {
        story.text.split(Regex("\\s+")).filter { it.isNotBlank() }
    }
    var phraseMode by remember(visit, story) { mutableStateOf(false) }
    var spanStart by remember(visit, story) { mutableStateOf<Int?>(null) }
    var spanEnd by remember(visit, story) { mutableStateOf<Int?>(null) }
    var showSpeechNotes by remember(visit, story) { mutableStateOf(false) }
    val selectedAnswers = remember(visit, story) { mutableStateMapOf<String, Int>() }
    var quizSubmitted by remember(visit, story) { mutableStateOf(false) }
    var quizScore by remember(visit, story) { mutableIntStateOf(0) }

    val selectedPhrase = remember(spanStart, spanEnd, storyTokens) {
        val s = spanStart
        val e = spanEnd
        if (s != null && e != null && s in storyTokens.indices && e in storyTokens.indices &&
            maxOf(s, e) - minOf(s, e) in 1..4) {
            val lo = minOf(s, e)
            val hi = maxOf(s, e)
            storyTokens.subList(lo, hi + 1).joinToString(" ")
                .trim(',', '.', '!', '?', ';', ':', '"', '\'')
        } else ""
    }

    val layout = LocalResponsiveLayout.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().responsiveWidth(maxWidth = 680.dp),
        contentPadding = PaddingValues(
            start = layout.screenHorizontalPadding,
            end = layout.screenHorizontalPadding,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
    ) {
        item(key = "story_header") {
            AppCard {
                Column(modifier = Modifier.padding(layout.cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PosBadge(story.level)
                        PosBadge(story.genre)
                        PosBadge("${story.wordCount}w")
                    }
                    // The shared TTS helper cannot prove a local voice or
                    // exact story playback. Do not silently start it here.
                    Text(stringResource(R.string.reader_graded_audio_unavailable),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!admitted) {
                        Text(stringResource(R.string.reader_graded_read_only),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !phraseMode,
                            onClick = {
                                if (inputCurrent() && phraseMode) {
                                    inputGeneration = Any()
                                    phraseMode = false
                                    spanStart = null
                                    spanEnd = null
                                }
                            },
                            enabled = admitted,
                            label = { Text(stringResource(R.string.loc_learning_reader_lookup)) },
                        )
                        FilterChip(
                            selected = phraseMode,
                            onClick = {
                                if (inputCurrent() && !phraseMode) {
                                    inputGeneration = Any()
                                    phraseMode = true
                                    spanStart = null
                                    spanEnd = null
                                }
                            },
                            enabled = admitted,
                            label = { Text(stringResource(R.string.reader_graded_select_phrase)) },
                        )
                    }
                    if (phraseMode) {
                        Text(
                            text = if (spanStart == null) stringResource(R.string.loc_learning_phrase_first)
                            else if (selectedPhrase.isNotBlank()) stringResource(R.string.loc_learning_phrase_selected, selectedPhrase)
                            else stringResource(R.string.loc_learning_phrase_last),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (selectedPhrase.isNotBlank()) {
                            Text(stringResource(R.string.reader_graded_phrase_unsaved),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        item(key = "story_body") {
            AppCard(cornerRadius = 20.dp) {
                key(renderedGeneration) {
                    BookProseReader(
                        rawText = story.text,
                        tapGeneration = proseTapGeneration,
                        spanStart = spanStart,
                        spanEnd = spanEnd,
                        onTokenTap = { idx, tok ->
                            if (inputCurrent() && idx in storyTokens.indices && storyTokens[idx] == tok) {
                                val clean = TextNormalizer.searchKey(tok)
                                if (phraseMode) {
                                    val s = spanStart
                                    if (s == null || spanEnd != null) {
                                        spanStart = idx
                                        spanEnd = null
                                    } else {
                                        val lo = minOf(s, idx)
                                        val hi = maxOf(s, idx)
                                        if (hi - lo in 1..4) {
                                            spanStart = lo
                                            spanEnd = hi
                                        } else {
                                            spanStart = idx
                                            spanEnd = null
                                        }
                                    }
                                } else if (clean.isNotEmpty()) {
                                    onLookupToken(clean)
                                }
                            }
                        },
                        modifier = Modifier.padding(20.dp),
                        fontScale = fontScale,
                    )
                }
            }
        }

        if (story.connectedSpeechNotes.isNotEmpty()) {
            item(key = "speech_notes") {
                AppCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.loc_learning_why_sound),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { if (inputCurrent()) showSpeechNotes = !showSpeechNotes },
                                enabled = admitted,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    if (showSpeechNotes) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                )
                            }
                        }
                        if (showSpeechNotes || !admitted) {
                            story.connectedSpeechNotes.forEach { note ->
                                Text("• $note", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        // Public notes remain available. Sentence explanation is
                        // held until its child has a graded physical receipt.
                    }
                }
            }
        }

        if (admitted && gradedQuestionsValid(story)) {
            item(key = "quiz_header") {
                Text(stringResource(R.string.loc_learning_comprehension), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(story.questions.size, key = { idx -> story.questions[idx].id }) { idx ->
                val q = story.questions[idx]
                AppCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${idx + 1}. ${q.prompt}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        q.options.forEachIndexed { optIdx, opt ->
                            val picked = selectedAnswers[q.id] == optIdx
                            OutlinedButton(
                                onClick = {
                                    if (inputCurrent() && !quizSubmitted && optIdx in q.options.indices)
                                        selectedAnswers[q.id] = optIdx
                                },
                                enabled = admitted && !quizSubmitted,
                                modifier = Modifier.fillMaxWidth().semantics { selected = picked },
                                shape = RoundedCornerShape(10.dp),
                                maxLines = Int.MAX_VALUE,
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
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.reader_graded_local_score, quizScore),
                                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(stringResource(R.string.reader_graded_local_unsaved),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                } else {
                    val renderedAnswers = selectedAnswers.toMap()
                    Button(
                        onClick = {
                            if (inputCurrent() && !quizSubmitted && selectedAnswers.toMap() == renderedAnswers) {
                                val score = gradedLocalScore(story, renderedAnswers)
                                if (score != null) {
                                    quizScore = score
                                    quizSubmitted = true
                                }
                            }
                        },
                        enabled = admitted && gradedLocalScore(story, renderedAnswers) != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.loc_learning_check_answers))
                    }
                }
            }
        } else if (admitted && story.questions.isNotEmpty()) {
            item(key = "quiz_unavailable") {
                Text(stringResource(R.string.reader_graded_quiz_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Resolve a tap against the exact displayed UTF-16 text and current owner/route
 * generation. A cursor at the end of a word may be reported as end-exclusive. */
internal fun readerProseTapTokenIndex(
    renderedGeneration: Any,
    currentGeneration: Any,
    renderedText: String,
    currentText: String,
    layoutText: String,
    offset: Int,
    tokenRanges: List<IntRange>,
): Int? {
    if (renderedGeneration !== currentGeneration || renderedText != currentText ||
        renderedText != layoutText || offset !in 0..renderedText.length) return null
    val direct = tokenRanges.indexOfFirst { offset in it }
    if (direct >= 0) return direct
    return if (offset > 0) tokenRanges.indexOfFirst { it.last == offset - 1 }.takeIf { it >= 0 } else null
}

@Composable
private fun BookProseReader(
    rawText: String,
    tapGeneration: Any,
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
    val latestTap = rememberUpdatedState(onTokenTap)
    val latestGeneration = rememberUpdatedState(tapGeneration)
    val latestText = rememberUpdatedState(rawText)
    val tokenRanges = remember(tokenMatches) { tokenMatches.map { it.range } }

    fun handleTapAt(pos: androidx.compose.ui.geometry.Offset) {
        val layout = textLayout ?: return
        val offset = layout.getOffsetForPosition(pos)
        val idx = readerProseTapTokenIndex(
            tapGeneration, latestGeneration.value, rawText, latestText.value,
            layout.layoutInput.text.text, offset, tokenRanges,
        ) ?: return
        val tok = tokenMatches.getOrNull(idx)?.value ?: return
        // Compose keeps pointerInput coroutines alive for unchanged prose.
        // Use the latest callback only within the same exact tap generation.
        latestTap.value(idx, tok)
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
            .pointerInput(annotated, tokenMatches, tapGeneration) {
                detectTapGestures(
                    onTap = { pos -> handleTapAt(pos) },
                    onDoubleTap = { pos -> handleTapAt(pos) },
                )
            },
    )
}
