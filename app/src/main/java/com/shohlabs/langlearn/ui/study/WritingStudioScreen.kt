package com.shohlabs.langlearn.ui.study

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PaidWritingEntitlement
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.WritingAnalysisResult
import com.shohlabs.langlearn.domain.model.WritingAnalyzer
import com.shohlabs.langlearn.domain.model.WritingStudioAnalysisBudget
import com.shohlabs.langlearn.domain.model.WritingTrack
import com.shohlabs.langlearn.domain.model.WritingPrompt
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.bringIntoViewOnKeyboard
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.ui.components.StudyFeatureGateScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Main-thread visit and revision gate. An obsolete completion cannot finish a newer check. */
internal class WritingAdvisoryGate<T> {
    internal class Check<T>(val visit: Any, val revision: Any, val input: T)
    var visit: Any? = null
        private set
    private var revision = Any()
    private var pending: Check<T>? = null

    fun mount(): Any = visit ?: Any().also { visit = it }
    fun unmount() {
        invalidate()
        visit = null
    }

    fun invalidate() {
        revision = Any()
        pending = null
    }

    fun begin(input: T): Check<T>? {
        val mounted = visit ?: return null
        if (pending != null) return null
        revision = Any()
        return Check(mounted, revision, input).also { pending = it }
    }

    fun admits(check: Check<T>, input: T): Boolean =
        pending === check && isCurrent(check, input)

    fun isCurrent(check: Check<T>, input: T): Boolean =
        visit === check.visit && revision === check.revision && check.input == input

    fun mayRetireDenied(check: Check<T>, input: T, pending: Boolean): Boolean =
        if (pending) admits(check, input) else isCurrent(check, input)

    fun mayRetryUnavailable(renderedVisit: Any?, renderedRequest: Any, currentRequest: Any,
                            unavailable: Boolean, mountedCurrent: Boolean): Boolean =
        renderedVisit != null && visit === renderedVisit && renderedRequest === currentRequest &&
            unavailable && mountedCurrent

    fun finish(check: Check<T>): Boolean {
        if (pending !== check) return false
        pending = null
        return true
    }
}

/** Only already-reviewed stable English rows, without preview parsing or guessed sense. */
internal fun storedWritingTargets(rows: List<FlashcardEntity>, mode: DictionaryMode, now: Long): List<FlashcardEntity> {
    if (Language.ENGLISH !in mode.languages || now <= 0L || rows.map { it.entryId }.distinct().size != rows.size) return emptyList()
    val simpleWord = Regex("[A-Za-z]{2,40}")
    val english = rows.filter { it.lang == Language.ENGLISH.code && simpleWord.matches(it.headword) }
    // A same spelling elsewhere in the English store (even if not due) is
    // ambiguous; a malformed whitespace alias must not create a second target.
    val counts = rows.filter { it.lang == Language.ENGLISH.code && simpleWord.matches(it.headword.trim()) }
        .groupingBy { it.headword.trim().lowercase(java.util.Locale.ROOT) }.eachCount()
    val selected = english.filter { row ->
        val reviewed = row.lastReviewedAt
        row.entryId > 0L && counts[row.headword.lowercase(java.util.Locale.ROOT)] == 1 &&
            row.vocabState == VocabState.REVIEW.code && !row.isKnownSkipped && row.isSuspended == 0 &&
            row.repetitions > 0 && row.stabilityDays.isFinite() && row.stabilityDays >= 3.0 &&
            reviewed != null && reviewed > 0L && reviewed <= now && row.nextReviewAt >= reviewed && row.nextReviewAt <= now
    }.sortedWith(compareBy<FlashcardEntity> { it.nextReviewAt }.thenBy { it.stabilityDays }.thenBy { it.entryId }).take(3)
    return selected.takeIf { it.size >= 2 }.orEmpty()
}

internal enum class WritingDueTopic { WORK, TRAVEL, DAILY_LIFE }

/** Monotonic optional local clock. No forced evaluation, credit or storage. */
internal class WritingRoundTimer private constructor(
    val generation: Any, val remainingMs: Long, val deadlineMs: Long?, val observedMs: Long?,
) {
    val running: Boolean get() = deadlineMs != null
    val displaySeconds: Int get() = ((remainingMs + 999L) / 1000L).toInt()

    private fun admits(now: Long): Boolean = now in 0L..(Long.MAX_VALUE - DURATION_MS) &&
        (observedMs == null || now >= observedMs)

    fun start(now: Long): WritingRoundTimer? {
        if (running || !admits(now)) return null
        val remaining = if (remainingMs == 0L) DURATION_MS else remainingMs
        return WritingRoundTimer(Any(), remaining, now + remaining, now)
    }

    fun update(now: Long): WritingRoundTimer? {
        if (!admits(now)) return null
        val deadline = deadlineMs ?: return WritingRoundTimer(generation, remainingMs, null, now)
        val remaining = (deadline - now).coerceIn(0L, DURATION_MS)
        return if (remaining == 0L) WritingRoundTimer(Any(), 0L, null, now)
        else WritingRoundTimer(generation, remaining, deadline, now)
    }

    fun pause(now: Long): WritingRoundTimer? {
        val updated = update(now) ?: return null
        return WritingRoundTimer(Any(), updated.remainingMs, null, now)
    }

    companion object {
        const val DURATION_MS = 60_000L
        fun fresh(): WritingRoundTimer = WritingRoundTimer(Any(), DURATION_MS, null, null)
    }
}

private data class FrozenWritingRound(
    val visit: Any, val generation: Any, val snapshot: WordGameLaunchSnapshot,
    val track: WritingTrack, val offset: Int, val prompt: WritingPrompt, val dueRows: List<FlashcardEntity>,
) {
    val targetWords: List<String> get() = dueRows.map { it.headword }
}

private data class WritingAdvisoryInput(
    val owner: PracticeOwnership,
    val paid: PaidWritingEntitlement,
    val snapshot: WordGameLaunchSnapshot,
    val track: WritingTrack,
    val prompt: WritingPrompt,
    val draft: String,
    val dueCards: List<FlashcardEntity>,
    val targets: List<String>,
    val roundGeneration: Any,
    val topic: WritingDueTopic?,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WritingStudioScreen(
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenGrammarTopic: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val unlocked = StudyAccessPolicy.isStudyUnlimited || plusActive
    if (!unlocked) {
        StudyFeatureGateScreen(
            title = stringResource(R.string.writing_studio_title),
            message = stringResource(R.string.gate_writing_studio_msg),
            settings = settings,
            onBack = onBack,
            modifier = modifier,
        )
        return
    }
    val entitled by settings.writingEntitlement.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    @Suppress("StateFlowValueCalledInComposition")
    val liveWritingFrame = settings.practicePresentation.value
    val current = entitled
    if (current == null || liveWritingFrame !== frame || current.presentation !== frame || !frame.allows(current.owner)) {
        WritingAdvisoryUnavailable(onBack, modifier)
        return
    }
    if (Language.ENGLISH !in current.owner.mode.languages) {
        WritingAdvisoryUnavailable(onBack, modifier, message = R.string.writing_advisory_choose_english)
        return
    }
    // A superseding owner or paid epoch must not inherit the old private draft.
    key(current) {
        AdmittedWritingStudio(current, userData, settings, onOpenGrammarTopic, onBack, modifier)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WritingAdvisoryUnavailable(onBack: () -> Unit, modifier: Modifier, loading: Boolean = false,
                                       message: Int = R.string.writing_advisory_unavailable, refresh: (() -> Unit)? = null) {
    Scaffold(modifier = modifier, topBar = {
        TopAppBar(title = { Text(stringResource(R.string.writing_studio_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            })
    }) { padding ->
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.padding(padding).padding(16.dp).size(24.dp))
        } else {
            Column(modifier = Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(message))
                if (refresh != null) Button(onClick = refresh) { Text(stringResource(R.string.qualified_saved_retry)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AdmittedWritingStudio(
    paid: PaidWritingEntitlement,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenGrammarTopic: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val owner = paid.owner
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val gate = remember(paid) { WritingAdvisoryGate<WritingAdvisoryInput>() }
    val livePaid by settings.writingEntitlement.collectAsStateWithLifecycle(initialValue = null)
    val mountedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val observedRows by remember(userData) {
        userData.observeSavedRows().map { batch ->
            batch?.let { it.origin to it.flashcards.sortedBy(FlashcardEntity::entryId) }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    var visit by remember { mutableStateOf<Any?>(null) }
    var receipt by remember { mutableStateOf<LearnOwnerReceipt?>(null) }
    var originalWitness by remember { mutableStateOf<Any?>(null) }
    var captureAttempted by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<WordGameLaunchSnapshot?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    var selectedTrack by remember { mutableStateOf(WritingTrack.DUE_WORDS) }
    var promptOffset by remember { mutableIntStateOf(0) }
    var frozenRound by remember { mutableStateOf<FrozenWritingRound?>(null) }
    var roundGeneration by remember { mutableStateOf<Any>(Any()) }
    var refreshRequired by remember { mutableStateOf(false) }
    var snapshotRefresh by remember { mutableStateOf<Any>(Any()) }
    var selectedTopic by remember { mutableStateOf(WritingDueTopic.DAILY_LIFE) }
    var timer by remember { mutableStateOf(WritingRoundTimer.fresh()) }
    var timerJob by remember { mutableStateOf<Job?>(null) }
    var timerRequestJob by remember { mutableStateOf<Job?>(null) }
    var timerRequest by remember { mutableStateOf<Any?>(null) }
    // Private editable draft is not restored into a different learner/session.
    var draft by remember { mutableStateOf("") }
    val draftWithinAnalysisBudget = remember(draft) { WritingStudioAnalysisBudget.admits(draft) }
    var analysis by remember {
        mutableStateOf<Pair<WritingAdvisoryGate.Check<WritingAdvisoryInput>, WritingAnalysisResult>?>(null)
    }
    var isAnalyzing by remember { mutableStateOf(false) }
    var checkUnavailable by remember { mutableStateOf(false) }
    var analysisJob by remember { mutableStateOf<Job?>(null) }

    fun invalidateCheck() {
        gate.invalidate()
        analysisJob?.cancel()
        analysisJob = null
        isAnalyzing = false
        checkUnavailable = false
        analysis = null
    }
    fun resetTimer() {
        timerRequest = null
        timerRequestJob?.cancel()
        timerRequestJob = null
        timerJob?.cancel()
        timerJob = null
        timer = WritingRoundTimer.fresh()
    }
    fun retireRound(requireRefresh: Boolean) {
        invalidateCheck()
        resetTimer()
        frozenRound = null
        roundGeneration = Any()
        refreshRequired = requireRefresh
    }
    fun suspendVisit() {
        gate.unmount()
        retireRound(draft.isNotBlank())
        visit = null
        snapshot = null
    }
    fun leave() {
        suspendVisit()
        onBack()
    }
    BackHandler { leave() }
    DisposableEffect(lifecycle, gate) {
        fun mountCurrentVisit() {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                visit = gate.mount()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mountCurrentVisit()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> suspendVisit()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mountCurrentVisit()
        onDispose {
            suspendVisit()
            lifecycle.removeObserver(observer)
        }
    }
    // The first receipt is captured only for a mounted rendered owner. Once
    // captured, never replace it after a same-ID clear/restore/store switch.
    fun mountedPhysicalCurrent(): Boolean {
        val captured = receipt ?: return false
        val witness = originalWitness ?: return false
        return gate.visit === visit && visit != null && lifecycle.currentState == Lifecycle.State.RESUMED && livePaid == paid &&
            settings.practicePresentation.value === paid.presentation && paid.presentation.allows(owner) &&
            captured.settingsAttachment.isCurrent.value && userData.currentLearnStoreWitness() === witness &&
            userData.isCurrentReaderLibraryMount(captured, paid.presentation, witness)
    }
    val attachmentFlow = receipt?.settingsAttachment?.isCurrent
    val attachmentCurrent = if (attachmentFlow != null) attachmentFlow.collectAsStateWithLifecycle().value else false
    LaunchedEffect(receipt, mountedWitness, attachmentCurrent, livePaid) {
        if (receipt != null && !mountedPhysicalCurrent()) {
            if (visit != null && (mountedWitness == null || mountedWitness !== originalWitness || !attachmentCurrent || livePaid != paid)) {
                retireRound(draft.isNotBlank())
                snapshot = null
                unavailable = true
                // A positive replacement must not inherit an old private draft.
                if ((mountedWitness != null && mountedWitness !== originalWitness) ||
                    receipt?.settingsAttachment?.isCurrent?.value == false || (livePaid != null && livePaid != paid)) draft = ""
            }
        }
    }
    LaunchedEffect(visit, observedRows?.first, livePaid, mountedWitness) {
        val mounted = visit ?: return@LaunchedEffect
        val witness = mountedWitness ?: return@LaunchedEffect
        if (observedRows?.first != owner.learner || livePaid != paid ||
            settings.practicePresentation.value !== paid.presentation || userData.currentLearnStoreWitness() !== witness) return@LaunchedEffect
        if (captureAttempted) {
            if (receipt == null) unavailable = true
            return@LaunchedEffect
        }
        captureAttempted = true
        val captured = userData.captureLearnOwnerReceipt(owner)
        if (captured == null) {
            if (gate.visit === mounted) unavailable = true
            return@LaunchedEffect
        }
        val admitted = userData.withCurrentPaidWritingOwnerReceipt(captured, paid) {
            if (gate.visit === mounted && livePaid == paid && settings.practicePresentation.value === paid.presentation &&
                paid.presentation.allows(owner) && userData.currentLearnStoreWitness() === witness && captured.settingsAttachment.isCurrent.value) {
                receipt = captured
                originalWitness = witness
                unavailable = false
            }
        }
        if (!admitted && gate.visit === mounted) unavailable = true
    }
    LaunchedEffect(visit, receipt, observedRows, livePaid, snapshotRefresh, mountedWitness, attachmentCurrent) {
        val mounted = visit ?: return@LaunchedEffect
        val captured = receipt ?: return@LaunchedEffect
        if (observedRows?.first != owner.learner || livePaid != paid || !mountedPhysicalCurrent()) {
            retireRound(refreshRequired || frozenRound != null || draft.isNotBlank())
            snapshot = null
            return@LaunchedEffect
        }
        val published = userData.withCurrentPaidWritingLaunchSnapshot(captured, paid) { fresh ->
            if (gate.visit === mounted && mountedPhysicalCurrent() && fresh.settings.owner == owner &&
                observedRows?.second == fresh.rows.flashcards.sortedBy(FlashcardEntity::entryId)
            ) {
                if (snapshot != fresh) {
                    if (frozenRound != null) retireRound(true) else invalidateCheck()
                }
                snapshot = fresh
                unavailable = false
            } else if (gate.visit === mounted) {
                retireRound(refreshRequired || frozenRound != null || draft.isNotBlank())
                snapshot = null
            }
        }
        if (!published && gate.visit === mounted) {
            retireRound(refreshRequired || frozenRound != null || draft.isNotBlank())
            snapshot = null
            unavailable = true
        }
    }

    fun requestRound(track: WritingTrack = selectedTrack, offset: Int = promptOffset) {
        if (!mountedPhysicalCurrent()) return
        retireRound(false)
        selectedTrack = track
        promptOffset = offset
        snapshot = null
        snapshotRefresh = Any()
    }
    LaunchedEffect(visit, snapshot, selectedTrack, promptOffset, roundGeneration, refreshRequired) {
        val mounted = visit ?: return@LaunchedEffect
        val captured = snapshot ?: return@LaunchedEffect
        if (refreshRequired || frozenRound != null || !mountedPhysicalCurrent()) return@LaunchedEffect
        val generation = roundGeneration
        val track = selectedTrack
        val offset = promptOffset
        val candidates = WritingAnalyzer.PROMPTS.filter { it.track == track }
        val ordinary = candidates.getOrNull(Math.floorMod(offset, candidates.size.coerceAtLeast(1))) ?: return@LaunchedEffect
        val selectedAt = System.currentTimeMillis()
        val stored = if (track == WritingTrack.DUE_WORDS) storedWritingTargets(captured.rows.flashcards, owner.mode, selectedAt) else emptyList()
        val prompt = if (track == WritingTrack.DUE_WORDS && stored.isEmpty()) WritingAnalyzer.GENERAL_WRITING_PROMPT else ordinary
        val published = userData.withUnchangedPaidWritingSnapshot(captured, paid) {
            if (gate.visit === mounted && mountedPhysicalCurrent() && snapshot == captured && roundGeneration === generation &&
                selectedTrack == track && promptOffset == offset && !refreshRequired && System.currentTimeMillis() >= selectedAt) {
                frozenRound = FrozenWritingRound(mounted, generation, captured, track, offset, prompt, stored.toList())
            }
        }
        if ((!published || frozenRound?.generation !== generation) && gate.visit === mounted && roundGeneration === generation) refreshRequired = true
    }
    val admitted = snapshot
    if (visit == null || unavailable || admitted == null || livePaid != paid || !mountedPhysicalCurrent() ||
        observedRows?.first != owner.learner ||
        observedRows?.second != admitted.rows.flashcards.sortedBy(FlashcardEntity::entryId)
    ) {
        val renderedVisit = visit
        val renderedRequest = snapshotRefresh
        val retry = if (gate.mayRetryUnavailable(renderedVisit, renderedRequest, snapshotRefresh,
                unavailable, mountedPhysicalCurrent())) {
            {
                if (gate.mayRetryUnavailable(renderedVisit, renderedRequest, snapshotRefresh,
                        unavailable, mountedPhysicalCurrent())) {
                    // The same admitted owner may retry a failed fresh read;
                    // do not recapture a receipt or clear this owner's draft.
                    unavailable = false
                    requestRound()
                }
            }
        } else null
        WritingAdvisoryUnavailable(::leave, modifier, loading = !unavailable, refresh = retry)
        return
    }
    val round = frozenRound
    if (round == null || round.visit !== visit || round.generation !== roundGeneration || round.snapshot != admitted ||
        round.track != selectedTrack || round.offset != promptOffset || refreshRequired) {
        WritingAdvisoryUnavailable(::leave, modifier, loading = !refreshRequired,
            message = R.string.writing_advisory_refresh_round,
            refresh = if (refreshRequired) ({ requestRound() }) else null)
        return
    }
    val promptsForTrack = WritingAnalyzer.PROMPTS.filter { it.track == round.track }
    val activePrompt = round.prompt
    val dueCards = round.dueRows
    val targetWords = round.targetWords
    fun currentInput(): WritingAdvisoryInput? {
        val latest = snapshot ?: return null
        if (!mountedPhysicalCurrent() || livePaid != paid || gate.visit !== visit || latest.receipt !== receipt ||
            latest.settings.owner != owner ||
            observedRows?.first != owner.learner ||
            observedRows?.second != latest.rows.flashcards.sortedBy(FlashcardEntity::entryId)
        ) return null
        // Current prompt/targets from this rendered composition; the exact
        // mutable draft and track/offset are checked again before publication.
        if (frozenRound !== round || round.visit !== visit || round.generation !== roundGeneration || refreshRequired ||
            round.track != selectedTrack || round.offset != promptOffset || latest != admitted || round.snapshot != latest
        ) return null
        return WritingAdvisoryInput(owner, paid, latest, selectedTrack, activePrompt, draft, dueCards.toList(), targetWords.toList(),
            round.generation, selectedTopic.takeIf { round.track == WritingTrack.DUE_WORDS && round.dueRows.isNotEmpty() })
    }

    fun retireDeniedCheck(check: WritingAdvisoryGate.Check<WritingAdvisoryInput>, pending: Boolean) {
        val latest = currentInput() ?: return
        if (latest.roundGeneration === round.generation &&
            gate.mayRetireDenied(check, latest, pending)) {
            // Daily stats/launch settings may change without a flashcard signal.
            // Keep this same learner's draft, but require a new explicit snapshot
            // instead of repeating a permanently stale exact-round admission.
            retireRound(true)
        }
    }

    fun timerRoundCurrent(): Boolean = round.track == WritingTrack.DUE_WORDS && round.dueRows.size >= 2 &&
        frozenRound === round && currentInput()?.roundGeneration === round.generation

    fun pauseTimerForCheck(): Boolean {
        timerRequest = null
        timerRequestJob?.cancel()
        timerRequestJob = null
        timerJob?.cancel()
        timerJob = null
        if (!timer.running) return true
        val paused = timer.pause(SystemClock.elapsedRealtime()) ?: run { retireRound(true); return false }
        timer = paused
        return true
    }

    fun toggleTimer(rendered: WritingRoundTimer) {
        if (!timerRoundCurrent() || isAnalyzing || timerRequest != null || timer.generation !== rendered.generation ||
            timer.running != rendered.running) return
        if (timer.running) { pauseTimerForCheck(); return }
        val attempt = Any()
        val topicAtTap = selectedTopic
        timerRequest = attempt
        timerRequestJob = scope.launch {
            try {
                var started = false
                val confirmed = userData.withUnchangedPaidWritingSnapshot(round.snapshot, paid) {
                    if (timerRequest === attempt && timerRoundCurrent() && selectedTopic == topicAtTap &&
                        timer.generation === rendered.generation && !timer.running && !isAnalyzing) {
                        val active = timer.start(SystemClock.elapsedRealtime())
                        if (active != null) { timer = active; started = true }
                    }
                }
                if (!confirmed || !started) {
                    if (timerRequest === attempt && timerRoundCurrent() && selectedTopic == topicAtTap &&
                        timer.generation === rendered.generation) retireRound(true)
                    return@launch
                }
                val generation = timer.generation
                timerJob?.cancel()
                timerJob = scope.launch {
                    while (timerRoundCurrent() && selectedTopic == topicAtTap && timer.generation === generation && timer.running) {
                        delay(1_000L)
                        if (!timerRoundCurrent() || selectedTopic != topicAtTap || timer.generation !== generation || !timer.running) break
                        val updated = timer.update(SystemClock.elapsedRealtime())
                        if (updated == null) { retireRound(true); break }
                        timer = updated // elapsed deadline, not an assumed one-second decrement
                    }
                    // A normally retired source must not leave a running clock
                    // with no tick job if the same UI happens to reappear.
                    if (frozenRound === round && timer.generation === generation && timer.running) retireRound(true)
                }
            } catch (cancelled: CancellationException) {
                if (timerRequest === attempt && timerRoundCurrent()) retireRound(true)
                throw cancelled
            }
            catch (_: Exception) {
                if (timerRequest === attempt && timerRoundCurrent() && selectedTopic == topicAtTap) retireRound(true)
            } finally {
                if (timerRequest === attempt) { timerRequest = null; timerRequestJob = null }
            }
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        stringResource(R.string.writing_studio_title),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = ::leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .responsiveWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WritingTrack.entries.forEach { track ->
                    FilterChip(
                        selected = selectedTrack == track,
                        onClick = {
                            if (selectedTrack != track && currentInput() != null) requestRound(track, 0)
                        },
                        label = { Text(stringResource(when (track) {
                            WritingTrack.DUE_WORDS -> R.string.domain_writing_track_due
                            WritingTrack.DAILY_NOTES -> R.string.domain_writing_track_daily
                            WritingTrack.WORK_EMAILS -> R.string.domain_writing_track_work
                            WritingTrack.IELTS_WRITING -> R.string.domain_writing_track_ielts
                        })) },
                    )
                }
            }

            AppCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            when (activePrompt.id) {
                                "general_local_writing" -> stringResource(R.string.domain_writing_title_general)
                                "due_synthesis" -> stringResource(R.string.domain_writing_title_due)
                                "daily_routine_a2" -> stringResource(R.string.domain_writing_title_routine)
                                "daily_opinion_b1" -> stringResource(R.string.domain_writing_title_habit)
                                "work_email_schedule" -> stringResource(R.string.domain_writing_title_schedule)
                                "work_email_report" -> stringResource(R.string.domain_writing_title_report)
                                "ielts_task2_cities" -> stringResource(R.string.domain_writing_title_ielts2)
                                "ielts_task1_trend" -> stringResource(R.string.domain_writing_title_ielts1)
                                else -> activePrompt.title
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.writing_studio_level_meta,
                                    if (activePrompt.level == "All") stringResource(R.string.domain_writing_all_levels) else activePrompt.level,
                                    activePrompt.minWords, activePrompt.maxWords),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Text(activePrompt.prompt, style = MaterialTheme.typography.bodyMedium)

                    if (promptsForTrack.size > 1) {
                        TextButton(
                            onClick = {
                                if (currentInput() != null) requestRound(selectedTrack, promptOffset + 1)
                            },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text(stringResource(R.string.writing_studio_switch_prompt))
                        }
                    }

                    if (targetWords.isNotEmpty()) {
                        val renderedTimer = timer
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(enabled = timerRequest == null && !isAnalyzing && timerRoundCurrent(),
                                onClick = { toggleTimer(renderedTimer) }) {
                                Text(when {
                                    renderedTimer.running -> stringResource(R.string.writing_due_timer_pause, renderedTimer.displaySeconds)
                                    renderedTimer.remainingMs in 1L until WritingRoundTimer.DURATION_MS -> stringResource(R.string.writing_due_timer_resume, renderedTimer.displaySeconds)
                                    else -> stringResource(R.string.writing_due_timer_start)
                                })
                            }
                            if (renderedTimer.displaySeconds == 0) {
                                Text(stringResource(R.string.writing_due_timer_done), modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WritingDueTopic.entries.forEach { topic ->
                                FilterChip(selected = selectedTopic == topic, onClick = {
                                    if (timerRoundCurrent() && selectedTopic != topic) {
                                        invalidateCheck()
                                        resetTimer()
                                        selectedTopic = topic
                                    }
                                }, label = { Text(stringResource(when (topic) {
                                    WritingDueTopic.WORK -> R.string.topic_work
                                    WritingDueTopic.TRAVEL -> R.string.topic_travel
                                    WritingDueTopic.DAILY_LIFE -> R.string.writing_due_topic_daily
                                })) })
                            }
                        }
                        Text(
                            text = stringResource(R.string.writing_advisory_stored_targets),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            targetWords.forEach { word ->
                                // An oversized draft stays editable; do not scan it to mark targets.
                                val found = draftWithinAnalysisBudget && WritingAnalyzer.containsExactTargetToken(draft, word)
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (found) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                ) {
                                    Text(
                                        text = word,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (found) FontWeight.Bold else FontWeight.Medium,
                                        color = if (found) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (selectedTrack == WritingTrack.DUE_WORDS && targetWords.isEmpty()) {
                        Text(stringResource(R.string.writing_advisory_no_stored_targets), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    if (activePrompt.suggestedConnectors.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.writing_studio_connectors, activePrompt.suggestedConnectors.joinToString(" · ")),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft,
                onValueChange = {
                    if (currentInput() != null && draft != it) { invalidateCheck(); draft = it }
                },
                placeholder = {
                    Text(
                        text = stringResource(R.string.writing_studio_placeholder),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                minLines = 5,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 96.dp),
            )

            val liveWordCount = remember(draft, draftWithinAnalysisBudget) {
                if (draftWithinAnalysisBudget) draft.trim().split(Regex("\\s+")).count { it.isNotBlank() }
                else null
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (liveWordCount != null)
                        stringResource(R.string.writing_studio_word_count, liveWordCount, activePrompt.minWords)
                    else stringResource(R.string.sentence_check_too_long),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (liveWordCount != null) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error,
                )
                if (draft.isNotEmpty()) {
                    TextButton(onClick = { if (currentInput() != null) { invalidateCheck(); draft = "" } }) {
                        Text(stringResource(R.string.clear))
                    }
                }
            }

            Button(
                enabled = draftWithinAnalysisBudget && draft.isNotBlank() && !isAnalyzing && currentInput() != null,
                onClick = {
                    val input = currentInput()
                    val check = input?.takeIf {
                        WritingStudioAnalysisBudget.admits(it.draft) && it.draft.isNotBlank() && pauseTimerForCheck()
                    }?.let(gate::begin)
                    if (input != null && check != null) {
                        analysis = null
                        checkUnavailable = false
                        isAnalyzing = true
                        analysisJob = scope.launch {
                            var checkingAuthority = true
                            try {
                                // Admit this exact rendered learner and input before
                                // starting local analysis; do not remint a successor.
                                var admittedCheck = false
                                userData.withCurrentPaidWritingOwnerReceipt(input.snapshot.receipt, input.paid) {
                                    val latest = currentInput()
                                    admittedCheck = latest != null && gate.admits(check, latest)
                                }
                                if (!admittedCheck) {
                                    retireDeniedCheck(check, pending = true)
                                    return@launch
                                }
                                checkingAuthority = false
                                // Last defensive check of the immutable captured input,
                                // without altering the shared SentenceCheck analyzer contract.
                                if (!WritingStudioAnalysisBudget.admits(input.draft)) return@launch
                                val result = WritingAnalyzer.analyzeAsync(
                                    text = input.draft,
                                    targetWords = input.targets,
                                    minWords = input.prompt.minWords,
                                    maxWords = input.prompt.maxWords,
                                    exactTargetTokens = true,
                                )
                                // Re-read the actual same owner/store/rows/settings,
                                // then publish synchronously only the exact visit,
                                // draft revision, track, prompt and target set.
                                checkingAuthority = true
                                val confirmed = userData.withUnchangedPaidWritingSnapshot(input.snapshot, input.paid) {
                                    val latest = currentInput()
                                    if (latest != null && gate.admits(check, latest)) {
                                        analysis = check to result
                                    }
                                }
                                if (!confirmed) retireDeniedCheck(check, pending = true)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // An unconfirmed authority re-read must refresh this
                                // exact round. A failed local analyzer remains retryable.
                                if (checkingAuthority) retireDeniedCheck(check, pending = true)
                            } finally {
                                if (gate.finish(check)) {
                                    isAnalyzing = false
                                    checkUnavailable = analysis == null
                                    analysisJob = null
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (isAnalyzing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.writing_studio_check_offline))
            }

            if (checkUnavailable && !isAnalyzing) {
                Text(
                    stringResource(R.string.writing_advisory_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            analysis?.takeIf { (check, _) ->
                draftWithinAnalysisBudget && currentInput()?.let { gate.isCurrent(check, it) } == true
            }?.let { (check, res) ->
                AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.writing_advisory_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.writing_advisory_limits),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        val matches = res.usedTargetWords.size + res.missingTargetWords.size
                        if (matches > 0) {
                            Text(
                                stringResource(R.string.writing_advisory_matches, res.usedTargetWords.size, matches),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        if (res.cohesionMarkersFound.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.writing_advisory_connectors, res.cohesionMarkersFound.joinToString(", ")),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        if (res.issues.isEmpty()) {
                            Text(
                                stringResource(R.string.writing_advisory_no_patterns),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            Text(stringResource(R.string.writing_studio_suggestions), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            res.issues.forEach { issue ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = stringResource(R.string.writing_studio_suggestion_item, issue.original, issue.suggestion),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = issue.reason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                val latest = currentInput()
                                                if (latest != null && gate.isCurrent(check, latest)) {
                                                    scope.launch {
                                                        try {
                                                            val confirmed = userData.withUnchangedPaidWritingSnapshot(check.input.snapshot, check.input.paid) {
                                                                val current = currentInput()
                                                                if (current != null && gate.isCurrent(check, current)) {
                                                                    // Synchronous local navigation under this exact paid/owner
                                                                    // callback; no stale action after the fence is released.
                                                                    suspendVisit()
                                                                    onOpenGrammarTopic(issue.grammarTopicId)
                                                                }
                                                            }
                                                            if (!confirmed) retireDeniedCheck(check, pending = false)
                                                        } catch (cancelled: CancellationException) { throw cancelled }
                                                        catch (_: Exception) { retireDeniedCheck(check, pending = false) }
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(stringResource(R.string.writing_studio_review_topic, issue.grammarTopicId))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
