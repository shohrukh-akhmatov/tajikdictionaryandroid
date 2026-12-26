package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.ui.components.AssessmentKeyboard
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.EnglishPracticeRead
import com.shohlabs.langlearn.data.settings.EnglishPracticeDraftExpectation
import com.shohlabs.langlearn.data.settings.EnglishPracticeReportOutcome
import com.shohlabs.langlearn.data.settings.EnglishPracticeReportPlan
import com.shohlabs.langlearn.data.settings.EnglishPracticeReportState
import com.shohlabs.langlearn.data.settings.EnglishPracticeSave
import com.shohlabs.langlearn.data.settings.EnglishPracticeSnapshot
import com.shohlabs.langlearn.data.settings.EnglishPracticeVisit
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.DiagnosticAnchor
import com.shohlabs.langlearn.domain.model.DiagnosticRoutingPolicy
import com.shohlabs.langlearn.domain.model.DiagnosticAnswerGrader
import com.shohlabs.langlearn.domain.model.DiagnosticDualClozeItem
import com.shohlabs.langlearn.domain.model.DiagnosticFieldStatus
import com.shohlabs.langlearn.domain.model.DiagnosticItem
import com.shohlabs.langlearn.domain.model.DiagnosticListeningItem
import com.shohlabs.langlearn.domain.model.DiagnosticLoader
import com.shohlabs.langlearn.domain.model.DiagnosticMode
import com.shohlabs.langlearn.domain.model.DiagnosticMorphologyItem
import com.shohlabs.langlearn.domain.model.DiagnosticPayload
import com.shohlabs.langlearn.domain.model.DiagnosticPlacementEngine
import com.shohlabs.langlearn.domain.model.DiagnosticRecordedResponse
import com.shohlabs.langlearn.domain.model.DiagnosticReport
import com.shohlabs.langlearn.domain.model.DiagnosticVocabProbe
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.BundledSentenceAudioPlayerWithCompletion
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.components.bringIntoViewOnKeyboard
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun cefrTitle(level: CefrLevel): String = when (level) {
    CefrLevel.A0 -> stringResource(R.string.cefr_a0)
    CefrLevel.A1 -> stringResource(R.string.cefr_a1)
    CefrLevel.A2 -> stringResource(R.string.cefr_a2)
    CefrLevel.B1 -> stringResource(R.string.cefr_b1)
    CefrLevel.B2 -> stringResource(R.string.cefr_b2)
    CefrLevel.C1 -> stringResource(R.string.cefr_c1)
    CefrLevel.C2 -> stringResource(R.string.cefr_c2)
}

enum class DiagnosticTestPhase { LAUNCHER, INTERACTIVE, REPORT }
private enum class PracticeReportAction { SAVE, CHECK, RETRY }
private enum class PlacementInitialStart { READY, SAVING, DENIED, UNCONFIRMED }

/** A reserved stepper is not a usable round until its initial durable draft is acknowledged. */
internal fun admitsInitialPlacementPublication(
    save: EnglishPracticeSave, ownerAndVisitCurrent: Boolean, mutationCurrent: Boolean,
    stillLaunching: Boolean, exactFreshDraft: Boolean,
): Boolean = save == EnglishPracticeSave.SAVED && ownerAndVisitCurrent && mutationCurrent &&
    stillLaunching && exactFreshDraft

internal const val PLACEMENT_ANSWER_MAX_BYTES = 4_000

/** Bound a complete raw answer without allocating UTF-8 for an oversized paste.
 * Account for a separator between separate blanks; never trim or truncate. */
internal fun placementInputsWithinLimit(inputs: List<String>): Boolean {
    var remaining = PLACEMENT_ANSWER_MAX_BYTES
    for ((index, input) in inputs.withIndex()) {
        if (index != 0) {
            if (remaining == 0) return false
            remaining--
        }
        if (input.length > remaining) return false
        remaining -= input.toByteArray(Charsets.UTF_8).size
        if (remaining < 0) return false
    }
    return true
}

internal fun placementResponseWithinLimit(item: DiagnosticItem, response: DiagnosticRecordedResponse): Boolean {
    if (response.itemId != item.id) return false
    return if (item is DiagnosticDualClozeItem) {
        response.blankInputs.size == item.blanks.size &&
            placementInputsWithinLimit(response.blankInputs) &&
            response.singleInput == response.blankInputs.firstOrNull().orEmpty()
    } else {
        response.blankInputs.isEmpty() && placementInputsWithinLimit(listOf(response.singleInput))
    }
}

/** An ephemeral completion receipt for a single exact listening item and attempt. */
internal class PlacementListeningReceipt(
    private val attempt: Any,
    private val item: Any,
    private val playbackVisit: Any,
    private val audioFile: String,
) {
    fun matches(attempt: Any, item: Any, playbackVisit: Any, audioFile: String): Boolean =
        this.attempt === attempt && this.item === item && this.playbackVisit === playbackVisit &&
            this.audioFile == audioFile
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacementTestScreen(
    dictionary: DictionaryRepository,
    grammar: GrammarRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
) {
    val read by settings.englishPracticeRead.collectAsStateWithLifecycle(initialValue = null)
    fun observedSnapshot(): EnglishPracticeSnapshot? = (read as? EnglishPracticeRead.Ready)?.snapshot
    val observedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val learnerFrame = observedFrame
    val snapshot = observedSnapshot()?.takeIf {
        settings.practicePresentation.value === learnerFrame && learnerFrame.allows(it.identity)
    }
    val owner = snapshot?.identity
    val mode = owner?.mode
    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle(initialValue = "en")
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Revoke callbacks synchronously on departure or even a pause/resume ABA.
    var lifecycleVisit by remember(lifecycle) { mutableStateOf(Any()) }
    val visit = remember(settings, owner, learnerFrame, lifecycle, lifecycleVisit) { EnglishPracticeVisit() }
    DisposableEffect(visit, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                visit.close()
                lifecycleVisit = Any()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            visit.close()
        }
    }
    LaunchedEffect(settings, learnerFrame) {
        settings.refreshPracticePresentation()
    }
    var activeAttempt by remember(visit) { mutableStateOf(visit.initialAttempt) }
    var initialStart by remember(visit) { mutableStateOf(PlacementInitialStart.READY) }
    val renderedAttempt = activeAttempt
    var phase by remember(visit) { mutableStateOf(DiagnosticTestPhase.LAUNCHER) }
    var payload by remember(visit) { mutableStateOf<DiagnosticPayload?>(null) }
    var bankFingerprint by remember(visit) { mutableStateOf<String?>(null) }
    var activeAnchor by remember(visit) { mutableStateOf(DiagnosticAnchor.BASICS) }
    var stepper by remember(visit) { mutableStateOf<DiagnosticPlacementEngine.AdaptiveStepper?>(null) }
    var currentItem by remember(visit) { mutableStateOf<DiagnosticItem?>(null) }
    var itemsCompleted by remember(visit) { mutableIntStateOf(0) }
    var listeningSkipped by remember(visit) { mutableStateOf(false) }
    var completedListeningIds by remember(visit) { mutableStateOf(emptySet<String>()) }
    var listeningReceipt by remember(visit) { mutableStateOf<PlacementListeningReceipt?>(null) }
    var diagnosticReport by remember(visit) { mutableStateOf<ObservedPractice?>(null) }
    var confirmedQuickPlan by remember(visit) { mutableStateOf<EnglishPracticeReportPlan?>(null) }
    var pendingReport by remember(visit) { mutableStateOf<ObservedPractice?>(null) }
    var pendingReportPlan by remember(visit) { mutableStateOf<EnglishPracticeReportPlan?>(null) }
    var pendingReportState by remember(visit) { mutableStateOf(EnglishPracticeReportState.UNCONFIRMED) }
    var loadFailed by remember(visit) { mutableStateOf(false) }
    var saving by remember(visit) { mutableStateOf(false) }

    fun ownsAttempt(attempt: EnglishPracticeVisit.Attempt): Boolean =
        owner != null && observedSnapshot()?.identity == owner &&
            settings.practicePresentation.value === learnerFrame && learnerFrame.allows(owner) &&
            lifecycle.currentStateFlow.value.isAtLeast(Lifecycle.State.RESUMED) &&
            visit.owns(attempt)

    fun advanceAttempt(expected: EnglishPracticeVisit.Attempt): EnglishPracticeVisit.Attempt? {
        if (!ownsAttempt(expected)) return null
        return visit.advance(expected)?.also { activeAttempt = it }
    }

    fun closePractice() {
        visit.close()
        onBack()
    }
    BackHandler { closePractice() }

    fun saveDraft(
        attempt: EnglishPracticeVisit.Attempt,
        activeStepper: DiagnosticPlacementEngine.AdaptiveStepper,
    ) {
        val expected = owner ?: return
        val fingerprint = bankFingerprint ?: return
        // Initial attempts are saved and acknowledged separately before an
        // interactive stepper can be published. Only an owned active round can edit.
        if (!ownsAttempt(attempt) || phase != DiagnosticTestPhase.INTERACTIVE ||
            stepper !== activeStepper || initialStart != PlacementInitialStart.READY) return
        val mutation = visit.issue(attempt) ?: return
        val data = PracticeDraft(fingerprint, activeStepper.mode, activeAnchor,
            activeStepper.recordedResponses(), completedListeningIds, activeStepper.routingPolicy, activeStepper.quickPrefixCount).encode()
        scope.launch {
            val result = settings.saveOwnedEnglishPracticeDraft(expected, visit, mutation, data) {
                ownsAttempt(attempt) && phase == DiagnosticTestPhase.INTERACTIVE && stepper === activeStepper
            }
            if (result == EnglishPracticeSave.UNCONFIRMED) {
                settings.withOwnedEnglishPractice(expected) {
                    if (ownsAttempt(attempt) && visit.admits(mutation)) {
                        Toast.makeText(context, context.getString(R.string.loc_learning_check_save_unconfirmed), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    fun startPractice(
        attempted: EnglishPracticeVisit.Attempt,
        loaded: DiagnosticPayload,
        diagMode: DiagnosticMode,
        anchor: DiagnosticAnchor,
        renderedDraft: String?,
    ) {
        val expected = owner ?: return
        val fingerprint = bankFingerprint ?: return
        if (phase != DiagnosticTestPhase.LAUNCHER || initialStart != PlacementInitialStart.READY ||
            !ownsAttempt(attempted) || observedSnapshot()?.draft != renderedDraft) return
        val newStepper = DiagnosticPlacementEngine.AdaptiveStepper(loaded, diagMode, anchor,
            routingPolicy = if (diagMode == DiagnosticMode.FULL) DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING
            else DiagnosticRoutingPolicy.SECTIONED)
        val firstItem = newStepper.nextItem() ?: run {
            // No draft or learner result is written when the required bank
            // sections cannot be offered. The launcher remains available.
            Toast.makeText(context, context.getString(R.string.loc_learning_questions_unavailable), Toast.LENGTH_SHORT).show()
            return
        }
        val attempt = advanceAttempt(attempted) ?: return
        val mutation = visit.issue(attempt) ?: return
        val value = PracticeDraft(fingerprint, diagMode, anchor, newStepper.recordedResponses(),
            routingPolicy = newStepper.routingPolicy).encode()
        initialStart = PlacementInitialStart.SAVING
        fun stillLaunching(): Boolean = ownsAttempt(attempt) && visit.admits(mutation) &&
            phase == DiagnosticTestPhase.LAUNCHER && initialStart == PlacementInitialStart.SAVING
        scope.launch {
            var outcome = EnglishPracticeSave.UNCONFIRMED
            var published = false
            try {
                outcome = settings.saveOwnedEnglishPracticeDraft(
                    expected, visit, mutation, value, EnglishPracticeDraftExpectation.Exact(renderedDraft),
                ) { stillLaunching() }
                currentCoroutineContext().ensureActive()
                if (outcome == EnglishPracticeSave.SAVED && stillLaunching()) {
                    settings.withOwnedEnglishPractice(expected) { fresh ->
                        if (admitsInitialPlacementPublication(
                                outcome, ownsAttempt(attempt), visit.admits(mutation), stillLaunching(), fresh.draft == value,
                            )) {
                            activeAnchor = anchor
                            stepper = newStepper
                            itemsCompleted = 0
                            listeningSkipped = false
                            completedListeningIds = emptySet()
                            listeningReceipt = null
                            currentItem = firstItem
                            initialStart = PlacementInitialStart.READY
                            phase = DiagnosticTestPhase.INTERACTIVE
                            published = true
                        }
                    }
                }
            } finally {
                // An uncertain attempt cannot advance or retry a write merely
                // because an observer happens to show matching content.
                if (!published && stillLaunching()) {
                    initialStart = if (outcome == EnglishPracticeSave.DENIED) PlacementInitialStart.DENIED
                    else PlacementInitialStart.UNCONFIRMED
                }
            }
        }
    }

    fun resolveReport(attempt: EnglishPracticeVisit.Attempt, result: ObservedPractice, action: PracticeReportAction) {
        val expected = owner ?: return
        if (!ownsAttempt(attempt) || pendingReport !== result || saving) return
        val previous = pendingReportPlan
        if (action != PracticeReportAction.SAVE && previous == null) return
        if (action == PracticeReportAction.RETRY && pendingReportState != EnglishPracticeReportState.RETRYABLE) return
        val mutation = visit.issue(attempt) ?: return
        val resultText = result.encode()
        val isMounted = { ownsAttempt(attempt) }
        saving = true
        scope.launch {
            try {
                val outcome = when (action) {
                    PracticeReportAction.SAVE ->
                        settings.saveOwnedEnglishPracticeReport(expected, visit, mutation, resultText, isMounted)
                    PracticeReportAction.RETRY ->
                        settings.retryOwnedEnglishPracticeReport(checkNotNull(previous), visit, mutation, isMounted)
                    PracticeReportAction.CHECK ->
                        EnglishPracticeReportOutcome(EnglishPracticeReportState.UNCONFIRMED, previous)
                }
                currentCoroutineContext().ensureActive()
                val plan = outcome.plan
                var published = false
                val state = if (plan != null && outcome.state != EnglishPracticeReportState.BLOCKED) {
                    settings.inspectOwnedEnglishPracticeReport(plan, visit, mutation, isMounted) {
                        if (ownsAttempt(attempt) && visit.admits(mutation) && pendingReport === result) {
                            diagnosticReport = result
                            confirmedQuickPlan = plan.takeIf {
                                stepper?.let { current -> current.mode == DiagnosticMode.QUICK &&
                                    current.routingPolicy == DiagnosticRoutingPolicy.SECTIONED && current.canFinish() } == true
                            }
                            pendingReport = null
                            pendingReportPlan = null
                            phase = DiagnosticTestPhase.REPORT
                            published = true
                        }
                    }
                } else outcome.state
                if (!published && ownsAttempt(attempt) && visit.admits(mutation) && pendingReport === result) {
                    pendingReportPlan = plan
                    pendingReportState = if (state == EnglishPracticeReportState.CONFIRMED) {
                        EnglishPracticeReportState.UNCONFIRMED
                    } else state
                }
            } finally {
                if (visit.admits(mutation)) saving = false
            }
        }
    }

    fun continueQuick(
        attempted: EnglishPracticeVisit.Attempt,
        loaded: DiagnosticPayload,
        report: ObservedPractice,
        plan: EnglishPracticeReportPlan,
    ) {
        val expected = owner ?: return
        val fingerprint = bankFingerprint ?: return
        val initial = stepper ?: return
        val current = observedSnapshot() ?: return
        if (phase != DiagnosticTestPhase.REPORT || initialStart != PlacementInitialStart.READY ||
            !ownsAttempt(attempted) || diagnosticReport !== report || confirmedQuickPlan !== plan ||
            current.draft != null || current.report != plan.value || current.storageScope != plan.before.storageScope ||
            report.encode() != plan.value || initial.mode != DiagnosticMode.QUICK ||
            initial.routingPolicy != DiagnosticRoutingPolicy.SECTIONED || !initial.canFinish()) return
        val prior = initial.recordedResponses()
        if (prior.size != 9) return
        val draft = PracticeDraft(fingerprint, DiagnosticMode.FULL, activeAnchor, prior,
            routingPolicy = DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING, quickPrefixCount = prior.size)
        val continued = draft.restore(loaded) ?: run {
            Toast.makeText(context, context.getString(R.string.loc_learning_questions_unavailable), Toast.LENGTH_SHORT).show()
            return
        }
        val first = continued.nextItem() ?: return
        val value = draft.encode()
        val attempt = advanceAttempt(attempted) ?: return
        val mutation = visit.issue(attempt) ?: return
        initialStart = PlacementInitialStart.SAVING
        confirmedQuickPlan = null
        fun stillStarting(): Boolean = ownsAttempt(attempt) && visit.admits(mutation) &&
            phase == DiagnosticTestPhase.REPORT && diagnosticReport === report && stepper === initial &&
            initialStart == PlacementInitialStart.SAVING
        scope.launch {
            var outcome = EnglishPracticeSave.UNCONFIRMED
            var published = false
            try {
                outcome = settings.saveOwnedEnglishPracticeDraft(expected, visit, mutation, value,
                    EnglishPracticeDraftExpectation.Continuation(plan, attempted)) { stillStarting() }
                currentCoroutineContext().ensureActive()
                if (outcome == EnglishPracticeSave.SAVED && stillStarting()) {
                    settings.withOwnedEnglishPractice(expected) { fresh ->
                        if (admitsInitialPlacementPublication(outcome, ownsAttempt(attempt), visit.admits(mutation),
                                stillStarting(), fresh.draft == value) &&
                            fresh.report == plan.value && fresh.storageScope == plan.before.storageScope) {
                            stepper = continued
                            itemsCompleted = prior.size
                            listeningSkipped = false
                            completedListeningIds = emptySet()
                            listeningReceipt = null
                            currentItem = first
                            diagnosticReport = null
                            initialStart = PlacementInitialStart.READY
                            phase = DiagnosticTestPhase.INTERACTIVE
                            published = true
                        }
                    }
                }
            } finally {
                if (!published && stillStarting()) {
                    initialStart = if (outcome == EnglishPracticeSave.DENIED) PlacementInitialStart.DENIED
                    else PlacementInitialStart.UNCONFIRMED
                }
            }
        }
    }

    fun finishPractice(attempt: EnglishPracticeVisit.Attempt, result: ObservedPractice) {
        if (!ownsAttempt(attempt) || pendingReport != null) return
        currentItem = null
        pendingReport = result
        pendingReportPlan = null
        pendingReportState = EnglishPracticeReportState.UNCONFIRMED
        resolveReport(attempt, result, PracticeReportAction.SAVE)
    }

    fun openRetained(expectedAttempt: EnglishPracticeVisit.Attempt, action: (EnglishPracticeSnapshot) -> Unit) {
        val expected = owner ?: return
        if (!ownsAttempt(expectedAttempt)) return
        scope.launch {
            settings.withOwnedEnglishPractice(expected) { fresh ->
                if (phase == DiagnosticTestPhase.LAUNCHER && ownsAttempt(expectedAttempt)) action(fresh)
            }
        }
    }

    LaunchedEffect(visit, mode) {
        if (mode?.partner != Language.ENGLISH) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            try {
                val bytes = context.assets.open("placement_diagnostic.json").use { it.readBytes() }
                val parsed = DiagnosticLoader.parse(bytes.inputStream())
                    .takeIf { it.dualClozeItems.size >= 8 && it.morphologyItems.size >= 4 &&
                              it.examVocabProbes.size >= 8 && it.listeningItems.size >= 3 }
                parsed?.let {
                    it to java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { b -> "%02x".format(b) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        currentCoroutineContext().ensureActive()
        if (!visit.owns(renderedAttempt) || settings.practicePresentation.value !== learnerFrame) return@LaunchedEffect
        payload = loaded?.first
        bankFingerprint = loaded?.second
        loadFailed = loaded == null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.learn_progress_english_practice_check),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = ::closePractice) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        if (mode != null && mode.partner != Language.ENGLISH) {
            Text(stringResource(R.string.loc_learning_ru_check_unavailable), Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        if (loadFailed) {
            Text(stringResource(R.string.loc_learning_questions_unavailable), Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        if (read == EnglishPracticeRead.Failed || (read != null && snapshot == null)) {
            Text(stringResource(R.string.loc_learning_learner_practice_unavailable), Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        val loadedPayload = payload
        if (loadedPayload == null || mode == null || snapshot == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        val storedDraft = snapshot.draft
        // A live round already owns its stepper. Do not decode/replay every
        // newly saved draft merely because its DataStore observer emits.
        val draftAdmission = remember(loadedPayload, storedDraft, bankFingerprint, phase, initialStart) {
            if (phase == DiagnosticTestPhase.INTERACTIVE || initialStart == PlacementInitialStart.SAVING) PlacementDraftAdmission.Absent
            else admitPlacementDraft(storedDraft, bankFingerprint, loadedPayload)
        }
        val draftUnavailable = draftAdmission is PlacementDraftAdmission.Unavailable
        val restored = draftAdmission as? PlacementDraftAdmission.Ready
        val startEnabled = !draftUnavailable && initialStart == PlacementInitialStart.READY
        val startStatus = when {
            initialStart == PlacementInitialStart.SAVING -> null
            initialStart == PlacementInitialStart.UNCONFIRMED -> stringResource(R.string.loc_learning_save_close_restart)
            draftUnavailable -> stringResource(R.string.placement_draft_unavailable_preserved)
            initialStart == PlacementInitialStart.DENIED -> stringResource(R.string.loc_learning_learner_practice_unavailable)
            else -> null
        }
        when (phase) {
            DiagnosticTestPhase.LAUNCHER -> {
                DiagnosticLauncher(
                    modifier = Modifier.padding(padding),
                    legacyDataWithheld = snapshot.hasLegacyData && snapshot.draft == null && snapshot.report == null,
                    startEnabled = startEnabled,
                    startStatus = startStatus,
                    startPending = initialStart == PlacementInitialStart.SAVING,
                    onStart = start@{ diagMode, anchor ->
                        if (!startEnabled || phase != DiagnosticTestPhase.LAUNCHER) return@start
                        startPractice(renderedAttempt, loadedPayload, diagMode, anchor, storedDraft)
                    },
                    onSkip = ::closePractice,
                    onResume = restored?.takeIf { startEnabled }?.let { (draft, restoredStepper) -> {
                        openRetained(renderedAttempt) retained@{ fresh ->
                            if (initialStart != PlacementInitialStart.READY || fresh.draft != storedDraft ||
                                advanceAttempt(renderedAttempt) == null) return@retained
                            activeAnchor = draft.anchor
                            stepper = restoredStepper
                            itemsCompleted = draft.responses.size
                            listeningSkipped = false
                            completedListeningIds = draft.completedListeningIds.intersect(loadedPayload.listeningById.keys)
                            listeningReceipt = null
                            currentItem = restoredStepper.nextItem()
                            phase = DiagnosticTestPhase.INTERACTIVE
                        }
                    } },
                    onViewLast = snapshot.report?.takeIf { initialStart != PlacementInitialStart.SAVING }?.let { renderedReport -> {
                        openRetained(renderedAttempt) retained@{ fresh ->
                            if (initialStart == PlacementInitialStart.SAVING || fresh.report != renderedReport) return@retained
                            val result = runCatching { ObservedPractice.decode(renderedReport) }.getOrNull() ?: return@retained
                            if (advanceAttempt(renderedAttempt) == null) return@retained
                            diagnosticReport = result
                            confirmedQuickPlan = null
                            phase = DiagnosticTestPhase.REPORT
                        }
                    } },
                )
            }

            DiagnosticTestPhase.INTERACTIVE -> {
                val activeStepper = stepper
                val item = currentItem
                val awaitingResult = pendingReport
                if (awaitingResult != null) {
                    Column(
                        Modifier.padding(padding).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (saving) Text(stringResource(R.string.loc_learning_checking_results)) else when (pendingReportState) {
                            EnglishPracticeReportState.RETRYABLE -> {
                                Text(stringResource(R.string.loc_learning_results_not_saved))
                                Button(onClick = { resolveReport(renderedAttempt, awaitingResult, PracticeReportAction.RETRY) }) {
                                    Text(stringResource(R.string.loc_learning_retry_save))
                                }
                            }
                            EnglishPracticeReportState.BLOCKED ->
                                Text(stringResource(R.string.loc_learning_save_close_restart))
                            else -> {
                                Text(stringResource(R.string.loc_learning_results_unconfirmed))
                                if (pendingReportPlan != null) {
                                    Button(onClick = { resolveReport(renderedAttempt, awaitingResult, PracticeReportAction.CHECK) }) {
                                        Text(stringResource(R.string.loc_learning_check_save))
                                    }
                                }
                            }
                        }
                    }
                } else if (activeStepper != null && item != null) {
                    val playbackVisit = remember(visit, renderedAttempt, item) { Any() }
                    fun currentListening(): Boolean = item is DiagnosticListeningItem &&
                        ownsAttempt(renderedAttempt) && stepper === activeStepper && currentItem === item &&
                        pendingReport == null && phase == DiagnosticTestPhase.INTERACTIVE
                    fun admittedListeningReceipt(): Boolean = item is DiagnosticListeningItem && currentListening() &&
                        listeningReceipt?.matches(renderedAttempt, item, playbackVisit, item.audioFile) == true
                    DiagnosticInteractiveItem(
                        item = item,
                        stepNumber = itemsCompleted + 1,
                        totalSteps = activeStepper.totalTargetItems,
                        appLanguage = appLanguage,
                        targetLanguage = mode.partner,
                        modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                        listeningPlaybackVisit = playbackVisit,
                        admitListeningPlayback = ::currentListening,
                        listeningCompleted = admittedListeningReceipt(),
                        onListeningPlaybackComplete = {
                            if (item is DiagnosticListeningItem && currentListening()) {
                                listeningReceipt = PlacementListeningReceipt(renderedAttempt, item, playbackVisit, item.audioFile)
                            }
                        },
                        onSkipListening = skip@{
                            if (!currentListening() || !activeStepper.skipListening() ||
                                !activeStepper.canFinish()) return@skip
                            listeningSkipped = true
                            finishPractice(renderedAttempt, observePractice(loadedPayload, activeStepper.recordedResponses(), true,
                                completedListeningIds, activeStepper.routingPolicy))
                        },
                        showReportingUnavailable = owner?.kind == ProfileKind.ADULT,
                        onSubmit = submit@{ response ->
                            if (!ownsAttempt(renderedAttempt) || stepper !== activeStepper || currentItem !== item ||
                                pendingReport != null || phase != DiagnosticTestPhase.INTERACTIVE
                            ) return@submit
                            if (!placementResponseWithinLimit(item, response)) return@submit
                            val playbackAdmitted = admittedListeningReceipt()
                            if (item is DiagnosticListeningItem && !playbackAdmitted) return@submit
                            val before = activeStepper.recordedResponses().size
                            activeStepper.submitResponse(item, response, listeningPlaybackAdmitted = playbackAdmitted)
                            if (activeStepper.recordedResponses().size != before + 1) return@submit
                            if (item is DiagnosticListeningItem) {
                                completedListeningIds = completedListeningIds + item.id
                                listeningReceipt = null
                            }
                            itemsCompleted += 1
                            val next = activeStepper.nextItem()
                            if (next != null) {
                                currentItem = next
                                saveDraft(renderedAttempt, activeStepper)
                            } else if (activeStepper.canFinish()) {
                                finishPractice(renderedAttempt, observePractice(loadedPayload, activeStepper.recordedResponses(), listeningSkipped,
                                    completedListeningIds, activeStepper.routingPolicy))
                            } else {
                                // Preserve the real answers in an incomplete draft;
                                // a missing pool item is not a completed diagnostic.
                                currentItem = null
                                saveDraft(renderedAttempt, activeStepper)
                            }
                        },
                    )
                } else {
                    Column(
                        Modifier.padding(padding).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(stringResource(R.string.loc_learning_questions_unavailable))
                        Button(onClick = ::closePractice) { Text(stringResource(R.string.back)) }
                    }
                }
            }

            DiagnosticTestPhase.REPORT -> {
                diagnosticReport?.let { report ->
                    Column(
                        Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(stringResource(R.string.loc_learning_practice_results_title), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.loc_learning_grammar_guidance, report.grammar.guidance()))
                        Text(stringResource(R.string.loc_learning_vocab_guidance, report.vocabulary.guidance()))
                        Text(stringResource(R.string.loc_learning_listen_guidance, report.listeningGuidance()))
                        val continuation = confirmedQuickPlan
                        if (continuation != null && initialStart == PlacementInitialStart.READY &&
                            snapshot.draft == null && snapshot.report == continuation.value &&
                            snapshot.storageScope == continuation.before.storageScope) {
                            Button(onClick = { continueQuick(renderedAttempt, loadedPayload, report, continuation) }) {
                                Text(stringResource(R.string.placement_continue_full))
                            }
                        }
                        Button(onClick = ::closePractice) { Text(stringResource(R.string.game_done)) }
                        if (initialStart == PlacementInitialStart.SAVING) {
                            CircularProgressIndicator()
                        } else if (!startEnabled) {
                            Text(startStatus ?: stringResource(R.string.loc_learning_learner_practice_unavailable),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            TextButton(onClick = restart@{
                                if (initialStart != PlacementInitialStart.READY || observedSnapshot()?.draft != storedDraft ||
                                    advanceAttempt(renderedAttempt) == null) return@restart
                                diagnosticReport = null
                                confirmedQuickPlan = null
                                pendingReport = null
                                pendingReportPlan = null
                                stepper = null
                                currentItem = null
                                itemsCompleted = 0
                                listeningSkipped = false
                                completedListeningIds = emptySet()
                                listeningReceipt = null
                                phase = DiagnosticTestPhase.LAUNCHER
                            }) { Text(stringResource(R.string.loc_learning_practice_new)) }
                        }
                    }
                }
            }
        }
    }
}


internal sealed interface PlacementDraftAdmission {
    data object Absent : PlacementDraftAdmission
    data object Unavailable : PlacementDraftAdmission
    data class Ready(val draft: PracticeDraft, val stepper: DiagnosticPlacementEngine.AdaptiveStepper) : PlacementDraftAdmission
}

internal fun admitPlacementDraft(
    stored: String?, fingerprint: String?, payload: DiagnosticPayload,
): PlacementDraftAdmission {
    if (stored == null) return PlacementDraftAdmission.Absent
    // A stored but unreadable, mismatched or unsafe draft is not permission
    // to replace its existing bytes with an empty new attempt.
    if (fingerprint.isNullOrBlank()) return PlacementDraftAdmission.Unavailable
    return runCatching<PlacementDraftAdmission> {
        val draft = PracticeDraft.decode(stored)
        if (draft.fingerprint != fingerprint) return@runCatching PlacementDraftAdmission.Unavailable
        val stepper = draft.restore(payload) ?: return@runCatching PlacementDraftAdmission.Unavailable
        PlacementDraftAdmission.Ready(draft, stepper)
    }.getOrDefault(PlacementDraftAdmission.Unavailable)
}

internal data class PracticeDraft(
    val fingerprint: String,
    val mode: DiagnosticMode,
    val anchor: DiagnosticAnchor,
    val responses: List<DiagnosticRecordedResponse>,
    val completedListeningIds: Set<String> = emptySet(),
    val routingPolicy: DiagnosticRoutingPolicy = DiagnosticRoutingPolicy.SECTIONED,
    val quickPrefixCount: Int = 0,
) {
    init {
        require(routingPolicy != DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING || mode == DiagnosticMode.FULL)
        require(quickPrefixCount == 0 || (quickPrefixCount == 9 && mode == DiagnosticMode.FULL &&
            routingPolicy.isSectioned && responses.size >= quickPrefixCount))
    }
    fun encode(): String = JSONObject().put("bank", fingerprint)
        .put("mode", mode.name).put("anchor", anchor.name)
        .put("routingVersion", routingPolicy.version)
        .also { if (quickPrefixCount != 0) it.put("quickPrefixCount", quickPrefixCount) }
        .put("answers", org.json.JSONArray().also { array ->
            responses.forEach { response ->
                array.put(JSONObject().put("id", response.itemId).put("text", response.singleInput)
                    .put("blanks", org.json.JSONArray(response.blankInputs)))
            }
        }).put("completedListeningIds", org.json.JSONArray(completedListeningIds.sorted())).toString()

    fun restore(payload: DiagnosticPayload): DiagnosticPlacementEngine.AdaptiveStepper? {
        val stepper = DiagnosticPlacementEngine.AdaptiveStepper(payload, mode, anchor, routingPolicy = routingPolicy,
            quickPrefixCount = quickPrefixCount)
        if (completedListeningIds.any { id -> id !in payload.listeningById || responses.none { it.itemId == id } }) return null
        for ((index, response) in responses.withIndex()) {
            val item = stepper.nextItem() ?: return null
            // The old draft stays intact if a historical response cannot be safely replayed.
            if (item.id != response.itemId || !placementResponseWithinLimit(item, response)) return null
            stepper.submitResponse(item, response,
                listeningPlaybackAdmitted = item is DiagnosticListeningItem && item.id in completedListeningIds)
            if (stepper.recordedResponses().size != index + 1) return null
        }
        return stepper.takeIf { it.nextItem() != null }
    }

    companion object {
        fun decode(encoded: String): PracticeDraft = JSONObject(encoded).let { value ->
            val routingPolicy = if (!value.has("routingVersion")) DiagnosticRoutingPolicy.LEGACY else {
                val version = value.get("routingVersion")
                require(version is Int)
                DiagnosticRoutingPolicy.fromVersion(version)
            }
            val items = value.getJSONArray("answers")
            require(items.length() <= (if (routingPolicy.isSectioned) 28 else 26))
            val responses = List(items.length()) { index ->
                val response = items.getJSONObject(index)
                val blanks = response.getJSONArray("blanks")
                DiagnosticRecordedResponse(response.getString("id"), response.getString("text"),
                    List(blanks.length()) { blank -> blanks.getString(blank) })
            }
            // Legacy drafts lack a playback receipt: retain answers, but never
            // turn an old text-only listening response into measured evidence.
            val completed = value.optJSONArray("completedListeningIds")?.let { array ->
                require(array.length() <= responses.size)
                List(array.length()) { index -> array.getString(index) }.also { ids ->
                    require(ids.distinct().size == ids.size && ids.all { id -> responses.any { it.itemId == id } })
                }.toSet()
            }.orEmpty()
            val prefix = if (!value.has("quickPrefixCount")) 0 else {
                val raw = value.get("quickPrefixCount")
                require(raw is Int && raw == 9)
                raw
            }
            PracticeDraft(value.getString("bank"), DiagnosticMode.valueOf(value.getString("mode")),
                DiagnosticAnchor.valueOf(value.getString("anchor")), responses, completed, routingPolicy, prefix)
        }
    }
}

internal data class ObservedEvidence(var answered: Int = 0, var correct: Int = 0, var offered: Int = 0) {
    fun add(input: String, accepted: List<String>) {
        offered++
        if (input.isBlank()) return
        answered++
        if (DiagnosticAnswerGrader.gradeBlank(input, accepted, false)) correct++
    }

    @Composable
    fun guidance(): String = if (answered < 3) stringResource(R.string.loc_learning_measure_unanswered, answered)
    else stringResource(if (correct == answered) R.string.loc_learning_measure_harder else R.string.loc_learning_measure_review, correct, answered)
}

internal data class ObservedPractice(
    val grammar: ObservedEvidence = ObservedEvidence(),
    val vocabulary: ObservedEvidence = ObservedEvidence(),
    val listening: ObservedEvidence = ObservedEvidence(),
    val skippedListening: Boolean,
    val unverifiedListening: Boolean = false,
) {
    fun encode(): String = JSONObject()
        .put("g", encodeEvidence(grammar)).put("v", encodeEvidence(vocabulary))
        .put("l", encodeEvidence(listening)).put("skipped", skippedListening)
        .put("listeningEvidenceVersion", 1).put("unverifiedListening", unverifiedListening).toString()

    companion object {
        private fun encodeEvidence(value: ObservedEvidence) = JSONObject()
            .put("offered", value.offered).put("answered", value.answered).put("correct", value.correct)

        private fun decodeEvidence(value: JSONObject) =
            ObservedEvidence(value.getInt("answered"), value.getInt("correct"), value.getInt("offered"))

        fun decode(value: String): ObservedPractice = JSONObject(value).let {
            val storedListening = decodeEvidence(it.getJSONObject("l"))
            val verified = it.opt("listeningEvidenceVersion") == 1
            ObservedPractice(decodeEvidence(it.getJSONObject("g")), decodeEvidence(it.getJSONObject("v")),
                if (verified) storedListening else ObservedEvidence(), it.getBoolean("skipped"),
                if (verified) it.optBoolean("unverifiedListening", false)
                else storedListening.offered > 0 || storedListening.answered > 0 || storedListening.correct > 0)
        }
    }

    @Composable
    fun listeningGuidance(): String = when {
        skippedListening -> stringResource(R.string.loc_learning_measure_listening_skipped)
        listening.offered == 0 && unverifiedListening -> stringResource(R.string.placement_listening_unverified)
        listening.offered == 0 -> stringResource(R.string.loc_learning_measure_listening_not_offered)
        else -> listening.guidance()
    }
}

internal fun observePractice(
    payload: DiagnosticPayload,
    responses: List<DiagnosticRecordedResponse>,
    skipped: Boolean,
    completedListeningIds: Set<String>,
    routingPolicy: DiagnosticRoutingPolicy = DiagnosticRoutingPolicy.SECTIONED,
): ObservedPractice {
    val result = ObservedPractice(skippedListening = skipped,
        unverifiedListening = responses.any { it.itemId in payload.listeningById && it.itemId !in completedListeningIds })
    responses.distinctBy { it.itemId }.forEach { response ->
        payload.dualById[response.itemId]?.blanks?.forEachIndexed { index, blank ->
            val evidence = if (blank.role == "grammar") result.grammar else result.vocabulary
            evidence.add(response.blankInputs.getOrElse(index) { "" }, blank.accepted)
        }
        payload.morphologyItems.firstOrNull { it.id == response.itemId }?.let {
            result.grammar.add(response.singleInput, it.accepted)
        }
        payload.vocabById[response.itemId]?.let { result.vocabulary.add(response.singleInput, it.accepted) }
        if (response.itemId in completedListeningIds) {
            payload.listeningById[response.itemId]?.let {
                // In V4 a punctuation-only input normalizes to unanswered,
                // consistently with route admission. Historical reports retain
                // their previous raw-answer semantics.
                val listeningInput = if (routingPolicy == DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING &&
                    DiagnosticAnswerGrader.normalize(response.singleInput).isEmpty()) "" else response.singleInput
                result.listening.add(listeningInput, it.accepted)
            }
        }
    }
    return result
}

@Composable
fun DiagnosticLauncher(
    onStart: (DiagnosticMode, DiagnosticAnchor) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    onViewLast: (() -> Unit)? = null,
    onResume: (() -> Unit)? = null,
    legacyDataWithheld: Boolean = false,
    startEnabled: Boolean = true,
    startStatus: String? = null,
    startPending: Boolean = false,
) {
    var selectedAnchor by remember { mutableStateOf(DiagnosticAnchor.BASICS) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .responsiveWidth(maxWidth = 520.dp)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.learn_progress_english_practice_check),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.loc_learning_practice_choose),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onResume != null) Button(onClick = onResume, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.loc_learning_practice_resume))
            }
            if (onViewLast != null) OutlinedButton(onClick = onViewLast, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.loc_learning_practice_previous))
            }
            if (startPending) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            } else if (!startEnabled) {
                Text(
                    startStatus ?: stringResource(R.string.loc_learning_learner_practice_unavailable),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (legacyDataWithheld) {
                Text(
                    stringResource(R.string.loc_learning_practice_previous_unverified),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AdaptiveChipRow(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DiagnosticAnchor.entries.forEach { anchor ->
                    FilterChip(
                        selected = selectedAnchor == anchor,
                        onClick = { selectedAnchor = anchor },
                        enabled = startEnabled,
                        modifier = Modifier.heightIn(min = 48.dp),
                        label = {
                            Text(
                                stringResource(
                                    when (anchor) {
                                        DiagnosticAnchor.STARTER -> R.string.loc_learning_anchor_starter
                                        DiagnosticAnchor.BASICS -> R.string.loc_learning_anchor_basics
                                        DiagnosticAnchor.INTERMEDIATE -> R.string.loc_learning_anchor_intermediate
                                        DiagnosticAnchor.ADVANCED -> R.string.loc_learning_anchor_advanced
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            Button(
                onClick = { onStart(DiagnosticMode.QUICK, selectedAnchor) },
                enabled = startEnabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.loc_learning_practice_quick))
            }
            OutlinedButton(
                onClick = { onStart(DiagnosticMode.FULL, selectedAnchor) },
                enabled = startEnabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.loc_learning_practice_full))
            }
            TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.lu_action_skip))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticInteractiveItem(
    item: DiagnosticItem,
    stepNumber: Int,
    totalSteps: Int,
    appLanguage: String,
    targetLanguage: Language,
    onSkipListening: () -> Unit,
    showReportingUnavailable: Boolean,
    onSubmit: (DiagnosticRecordedResponse) -> Unit,
    modifier: Modifier = Modifier,
    listeningPlaybackVisit: Any? = null,
    admitListeningPlayback: () -> Boolean = { false },
    listeningCompleted: Boolean = false,
    onListeningPlaybackComplete: () -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val dualBlankCount = (item as? DiagnosticDualClozeItem)?.blanks?.size?.coerceAtLeast(1) ?: 1
    val blankInputs = remember(item.id) {
        mutableStateListOf<String>().apply { repeat(dualBlankCount) { add("") } }
    }
    val blankRequesters = remember(item.id) {
        List(dualBlankCount) { FocusRequester() }
    }
    var activeBlankIndex by remember(item.id) { mutableIntStateOf(0) }
    var singleInput by remember(item.id) { mutableStateOf("") }
    var hintRevealed by remember(item.id) { mutableStateOf(false) }

    val hintText: String? = remember(item) {
        when (item) {
            is DiagnosticDualClozeItem -> item.blanks.mapIndexed { idx, blank ->
                val hint = blank.firstLetterHint.ifBlank {
                    blank.accepted.firstOrNull()?.let { "${it.first()}·· (${it.length})" }.orEmpty()
                }
                if (item.blanks.size > 1) "${idx + 1}: $hint" else hint
            }.filter { it.isNotBlank() }.joinToString("  ·  ").takeIf { it.isNotBlank() }

            is DiagnosticVocabProbe -> item.firstLetterHint.takeIf { it.isNotBlank() }
                ?: item.accepted.firstOrNull()?.let { "${it.first()}·· (${it.length})" }

            is DiagnosticListeningItem -> item.firstLetterHint.takeIf { it.isNotBlank() }
                ?: item.accepted.firstOrNull()?.let { "${it.first()}·· (${it.length})" }

            is DiagnosticMorphologyItem -> item.accepted.firstOrNull()
                ?.let { "${it.first()}·· (${it.length})" }
        }
    }

    fun currentAnswerWithinLimit(): Boolean = placementInputsWithinLimit(
        if (item is DiagnosticDualClozeItem) blankInputs else listOf(singleInput),
    )
    val answerWithinLimit = currentAnswerWithinLimit()
    fun submitCurrent() {
        if (!currentAnswerWithinLimit()) return
        if (item is DiagnosticListeningItem && (!listeningCompleted || !admitListeningPlayback())) return
        keyboard?.hide()
        val response = when (item) {
            is DiagnosticDualClozeItem -> DiagnosticRecordedResponse(
                itemId = item.id,
                singleInput = blankInputs.firstOrNull().orEmpty(),
                blankInputs = blankInputs.toList(),
            )
            else -> DiagnosticRecordedResponse(
                itemId = item.id,
                singleInput = singleInput,
                blankInputs = emptyList(),
            )
        }
        onSubmit(response)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .responsiveWidth()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.loc_learning_question_fmt, stepNumber, totalSteps),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            val domainLabel = when (item) {
                is DiagnosticDualClozeItem, is DiagnosticMorphologyItem -> stringResource(R.string.learn_segment_grammar)
                is DiagnosticVocabProbe -> stringResource(R.string.learn_segment_vocab)
                is DiagnosticListeningItem -> stringResource(R.string.you_evidence_listening)
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = domainLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        LinearProgressIndicator(
            progress = { (stepNumber.toFloat() / totalSteps.coerceAtLeast(1)).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(8.dp))

        when (item) {
            is DiagnosticDualClozeItem -> {
                val numberedPrompt = remember(item.id) {
                    var n = 0
                    item.prompt.replace(Regex("___")) {
                        n += 1
                        "($n) ____"
                    }
                }
                Text(
                    text = numberedPrompt,
                    style = MaterialTheme.typography.titleLarge,
                )
                item.blanks.forEachIndexed { index, blank ->
                    val cue = diagnosticBlankCue(blank, appLanguage)
                    val isLastBlank = index >= dualBlankCount - 1
                    AssessmentKeyboard {
                        OutlinedTextField(
                            value = blankInputs.getOrElse(index) { "" },
                            onValueChange = { value ->
                                if (index < blankInputs.size) blankInputs[index] = value
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(blankRequesters[index])
                                .bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = item.id)
                                .onFocusChanged { if (it.isFocused) activeBlankIndex = index },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false,
                                imeAction = if (isLastBlank) ImeAction.Done else ImeAction.Next,
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = {
                                    if (index + 1 < blankRequesters.size) {
                                        blankRequesters[index + 1].requestFocus()
                                    }
                                },
                                onDone = { submitCurrent() },
                            ),
                            label = { Text(stringResource(R.string.diagnostic_blank_number, index + 1)) },
                            supportingText = if (cue == null) null else {
                                { Text(cue) }
                            },
                        )
                    }
                }
            }

            is DiagnosticMorphologyItem -> {
                Text(item.prompt, style = MaterialTheme.typography.titleLarge)
                if (item.cueEn.isNotBlank()) {
                    Text(
                        text = item.cueEn,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                AssessmentKeyboard {
                    OutlinedTextField(
                        value = singleInput,
                        onValueChange = { singleInput = it },
                        modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = item.id),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitCurrent() }),
                        label = { Text(stringResource(R.string.loc_learning_answer)) },
                    )
                }
            }

            is DiagnosticVocabProbe -> {
                Text(item.prompt, style = MaterialTheme.typography.titleLarge)
                val cue = item.localizedCue(appLanguage)
                if (cue.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.loc_learning_meaning_fmt, cue),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                AssessmentKeyboard {
                    OutlinedTextField(
                        value = singleInput,
                        onValueChange = { singleInput = it },
                        modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = item.id),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitCurrent() }),
                        label = { Text(stringResource(R.string.learn_segment_vocab)) },
                    )
                }
            }

            is DiagnosticListeningItem -> {
                Text(item.promptWithBlank, style = MaterialTheme.typography.titleLarge)
                val cue = item.localizedCue(appLanguage)
                if (cue.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.loc_learning_meaning_fmt, cue),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                BundledSentenceAudioPlayerWithCompletion(audioFileName = item.audioFile, autoPlay = false,
                    playbackVisit = listeningPlaybackVisit, admitPlayback = admitListeningPlayback,
                    onPlaybackCompleted = onListeningPlaybackComplete)
                if (!listeningCompleted) Text(stringResource(R.string.placement_listening_complete_first),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AssessmentKeyboard {
                    OutlinedTextField(
                        value = singleInput,
                        onValueChange = { singleInput = it },
                        modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = item.id),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitCurrent() }),
                        label = { Text(stringResource(R.string.game_type_missing_word)) },
                    )
                }
                TextButton(
                    onClick = {
                        onSkipListening()
                    },
                ) {
                    Text(stringResource(R.string.loc_learning_skip_listening))
                }
            }
        }

        SpecialCharKeyboardBar(
            targetLanguage = targetLanguage,
            onInsert = { token ->
                if (item is DiagnosticDualClozeItem) {
                    val idx = activeBlankIndex.coerceIn(0, blankInputs.lastIndex)
                    blankInputs[idx] = blankInputs[idx] + token
                } else {
                    singleInput += token
                }
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hintText != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    onClick = { hintRevealed = true },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(
                            text = if (hintRevealed) stringResource(R.string.loc_learning_hint_fmt, hintText) else stringResource(R.string.loc_learning_tap_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            } else {
                Spacer(Modifier.size(1.dp))
            }

        }
        // Reporting stays unavailable until profile-bound, confirmed delivery is implemented.
        if (showReportingUnavailable) {
            Text(
                text = stringResource(R.string.diagnostic_reporting_unavailable),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!answerWithinLimit) {
            Text(stringResource(R.string.placement_answer_too_long),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { submitCurrent() },
            enabled = answerWithinLimit && (item !is DiagnosticListeningItem || listeningCompleted),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (stepNumber >= totalSteps) R.string.loc_learning_finish_practice else R.string.grammar_next_btn))
        }
    }
}
