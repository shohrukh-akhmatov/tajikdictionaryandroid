package com.shohlabs.langlearn.ui.study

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text as MaterialText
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
import com.shohlabs.langlearn.ui.components.BundledSentenceAudioPlayer
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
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
    val renderedAttempt = activeAttempt
    var phase by remember(visit) { mutableStateOf(DiagnosticTestPhase.LAUNCHER) }
    var payload by remember(visit) { mutableStateOf<DiagnosticPayload?>(null) }
    var bankFingerprint by remember(visit) { mutableStateOf<String?>(null) }
    var activeAnchor by remember(visit) { mutableStateOf(DiagnosticAnchor.BASICS) }
    var stepper by remember(visit) { mutableStateOf<DiagnosticPlacementEngine.AdaptiveStepper?>(null) }
    var currentItem by remember(visit) { mutableStateOf<DiagnosticItem?>(null) }
    var itemsCompleted by remember(visit) { mutableIntStateOf(0) }
    var listeningSkipped by remember(visit) { mutableStateOf(false) }
    var diagnosticReport by remember(visit) { mutableStateOf<ObservedPractice?>(null) }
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

    fun saveDraft(attempt: EnglishPracticeVisit.Attempt, activeStepper: DiagnosticPlacementEngine.AdaptiveStepper) {
        val expected = owner ?: return
        val fingerprint = bankFingerprint ?: return
        if (!ownsAttempt(attempt)) return
        val mutation = visit.issue(attempt) ?: return
        val data = PracticeDraft(fingerprint, activeStepper.mode, activeAnchor, activeStepper.recordedResponses()).encode()
        scope.launch {
            val result = settings.saveOwnedEnglishPracticeDraft(expected, visit, mutation, data) {
                ownsAttempt(attempt)
            }
            if (result == EnglishPracticeSave.UNCONFIRMED) {
                settings.withOwnedEnglishPractice(expected) {
                    if (ownsAttempt(attempt) && visit.admits(mutation)) {
                        Toast.makeText(context, "Could not confirm this practice attempt was saved.", Toast.LENGTH_SHORT).show()
                    }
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
                title = { Text("English practice check") },
                navigationIcon = {
                    IconButton(onClick = ::closePractice) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        if (mode != null && mode.partner != Language.ENGLISH) {
            Text("Russian practice checks are not available yet.", Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        if (loadFailed) {
            Text("Practice questions unavailable. Close this screen and try again.", Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        if (read == EnglishPracticeRead.Failed || (read != null && snapshot == null)) {
            Text("Practice is unavailable for this learner right now.", Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        val loadedPayload = payload
        if (loadedPayload == null || mode == null || snapshot == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        when (phase) {
            DiagnosticTestPhase.LAUNCHER -> {
                val storedDraft = snapshot.draft
                val restored = remember(loadedPayload, storedDraft, bankFingerprint) {
                    storedDraft?.let { text ->
                        runCatching { PracticeDraft.decode(text) }.getOrNull()
                            ?.takeIf { it.fingerprint == bankFingerprint }
                            ?.let { draft -> draft.restore(loadedPayload)?.let { draft to it } }
                    }
                }
                DiagnosticLauncher(
                    modifier = Modifier.padding(padding),
                    legacyDataWithheld = snapshot.hasLegacyData && snapshot.draft == null && snapshot.report == null,
                    onStart = start@{ diagMode, anchor ->
                        if (phase != DiagnosticTestPhase.LAUNCHER) return@start
                        val attempt = advanceAttempt(renderedAttempt) ?: return@start
                        val newStepper = DiagnosticPlacementEngine.AdaptiveStepper(loadedPayload, diagMode, anchor)
                        activeAnchor = anchor
                        stepper = newStepper
                        itemsCompleted = 0
                        listeningSkipped = false
                        currentItem = newStepper.nextItem()
                        phase = DiagnosticTestPhase.INTERACTIVE
                        saveDraft(attempt, newStepper)
                    },
                    onSkip = ::closePractice,
                    onResume = restored?.let { (draft, restoredStepper) -> {
                        openRetained(renderedAttempt) retained@{ fresh ->
                            if (fresh.draft != storedDraft || advanceAttempt(renderedAttempt) == null) return@retained
                            activeAnchor = draft.anchor
                            stepper = restoredStepper
                            itemsCompleted = draft.responses.size
                            listeningSkipped = false
                            currentItem = restoredStepper.nextItem()
                            phase = DiagnosticTestPhase.INTERACTIVE
                        }
                    } },
                    onViewLast = snapshot.report?.let { renderedReport -> {
                        openRetained(renderedAttempt) retained@{ fresh ->
                            if (fresh.report != renderedReport) return@retained
                            val result = runCatching { ObservedPractice.decode(renderedReport) }.getOrNull() ?: return@retained
                            if (advanceAttempt(renderedAttempt) == null) return@retained
                            diagnosticReport = result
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
                        if (saving) Text("Checking these results...") else when (pendingReportState) {
                            EnglishPracticeReportState.RETRYABLE -> {
                                Text("These results were not saved.")
                                Button(onClick = { resolveReport(renderedAttempt, awaitingResult, PracticeReportAction.RETRY) }) {
                                    Text("Retry save")
                                }
                            }
                            EnglishPracticeReportState.BLOCKED ->
                                Text("This save could not be confirmed. Close this screen to start another check.")
                            else -> {
                                Text("Could not confirm these results were saved.")
                                if (pendingReportPlan != null) {
                                    Button(onClick = { resolveReport(renderedAttempt, awaitingResult, PracticeReportAction.CHECK) }) {
                                        Text("Check save")
                                    }
                                }
                            }
                        }
                    }
                } else if (activeStepper != null && item != null) {
                    DiagnosticInteractiveItem(
                        item = item,
                        stepNumber = itemsCompleted + 1,
                        totalSteps = activeStepper.totalTargetItems,
                        appLanguage = appLanguage,
                        targetLanguage = mode.partner,
                        modifier = Modifier.padding(padding),
                        onSkipListening = skip@{
                            if (!ownsAttempt(renderedAttempt) || stepper !== activeStepper || currentItem !== item ||
                                pendingReport != null || phase != DiagnosticTestPhase.INTERACTIVE
                            ) return@skip
                            listeningSkipped = true
                            activeStepper.skipListening()
                            finishPractice(renderedAttempt, observePractice(loadedPayload, activeStepper.recordedResponses(), true))
                        },
                        showReportingUnavailable = owner?.kind == ProfileKind.ADULT,
                        onSubmit = submit@{ response ->
                            if (!ownsAttempt(renderedAttempt) || stepper !== activeStepper || currentItem !== item ||
                                pendingReport != null || phase != DiagnosticTestPhase.INTERACTIVE
                            ) return@submit
                            activeStepper.submitResponse(item, response)
                            itemsCompleted += 1
                            val next = activeStepper.nextItem()
                            if (next != null) {
                                currentItem = next
                                saveDraft(renderedAttempt, activeStepper)
                            } else {
                                finishPractice(renderedAttempt, observePractice(loadedPayload, activeStepper.recordedResponses(), listeningSkipped))
                            }
                        },
                    )
                }
            }

            DiagnosticTestPhase.REPORT -> {
                diagnosticReport?.let { report ->
                    Column(
                        Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text("Practice results, not a proficiency level", style = MaterialTheme.typography.titleLarge)
                        Text("Grammar: ${report.grammar.guidance()}")
                        Text("Vocabulary: ${report.vocabulary.guidance()}")
                        Text("Listening: ${report.listeningGuidance()}")
                        Button(onClick = ::closePractice) { Text("Done") }
                        TextButton(onClick = restart@{
                            if (advanceAttempt(renderedAttempt) == null) return@restart
                            diagnosticReport = null
                            pendingReport = null
                            pendingReportPlan = null
                            stepper = null
                            currentItem = null
                            itemsCompleted = 0
                            listeningSkipped = false
                            phase = DiagnosticTestPhase.LAUNCHER
                        }) { Text("Start a new check") }
                    }
                }
            }
        }
    }
}


private data class PracticeDraft(
    val fingerprint: String,
    val mode: DiagnosticMode,
    val anchor: DiagnosticAnchor,
    val responses: List<DiagnosticRecordedResponse>,
) {
    fun encode(): String = JSONObject().put("bank", fingerprint)
        .put("mode", mode.name).put("anchor", anchor.name)
        .put("answers", org.json.JSONArray().also { array ->
            responses.forEach { response ->
                array.put(JSONObject().put("id", response.itemId).put("text", response.singleInput)
                    .put("blanks", org.json.JSONArray(response.blankInputs)))
            }
        }).toString()

    fun restore(payload: DiagnosticPayload): DiagnosticPlacementEngine.AdaptiveStepper? {
        val stepper = DiagnosticPlacementEngine.AdaptiveStepper(payload, mode, anchor)
        for (response in responses) {
            val item = stepper.nextItem() ?: return null
            if (item.id != response.itemId) return null
            stepper.submitResponse(item, response)
        }
        return stepper.takeIf { it.nextItem() != null }
    }

    companion object {
        fun decode(encoded: String): PracticeDraft = JSONObject(encoded).let { value ->
            val items = value.getJSONArray("answers")
            require(items.length() <= 26)
            PracticeDraft(value.getString("bank"), DiagnosticMode.valueOf(value.getString("mode")),
                DiagnosticAnchor.valueOf(value.getString("anchor")), List(items.length()) { index ->
                    val response = items.getJSONObject(index)
                    val blanks = response.getJSONArray("blanks")
                    DiagnosticRecordedResponse(response.getString("id"), response.getString("text"),
                        List(blanks.length()) { blank -> blanks.getString(blank) })
                })
        }
    }
}

private data class ObservedEvidence(var answered: Int = 0, var correct: Int = 0, var offered: Int = 0) {
    fun add(input: String, accepted: List<String>) {
        offered++
        if (input.isBlank()) return
        answered++
        if (DiagnosticAnswerGrader.gradeBlank(input, accepted, false)) correct++
    }

    fun guidance(): String = if (answered < 3) "Not measured ($answered answered)"
    else "$correct/$answered correct. " + if (correct == answered) "Try harder practice." else "Review missed items."
}

private data class ObservedPractice(
    val grammar: ObservedEvidence = ObservedEvidence(),
    val vocabulary: ObservedEvidence = ObservedEvidence(),
    val listening: ObservedEvidence = ObservedEvidence(),
    val skippedListening: Boolean,
) {
    fun encode(): String = JSONObject()
        .put("g", encodeEvidence(grammar)).put("v", encodeEvidence(vocabulary))
        .put("l", encodeEvidence(listening)).put("skipped", skippedListening).toString()

    companion object {
        private fun encodeEvidence(value: ObservedEvidence) = JSONObject()
            .put("offered", value.offered).put("answered", value.answered).put("correct", value.correct)

        private fun decodeEvidence(value: JSONObject) =
            ObservedEvidence(value.getInt("answered"), value.getInt("correct"), value.getInt("offered"))

        fun decode(value: String): ObservedPractice = JSONObject(value).let {
            ObservedPractice(decodeEvidence(it.getJSONObject("g")), decodeEvidence(it.getJSONObject("v")),
                decodeEvidence(it.getJSONObject("l")), it.getBoolean("skipped"))
        }
    }

    fun listeningGuidance(): String = when {
        skippedListening -> "Not measured (listening skipped)"
        listening.offered == 0 -> "Not measured (listening not offered)"
        else -> listening.guidance()
    }
}

private fun observePractice(
    payload: DiagnosticPayload,
    responses: List<DiagnosticRecordedResponse>,
    skipped: Boolean,
): ObservedPractice {
    val result = ObservedPractice(skippedListening = skipped)
    responses.distinctBy { it.itemId }.forEach { response ->
        payload.dualById[response.itemId]?.blanks?.forEachIndexed { index, blank ->
            val evidence = if (blank.role == "grammar") result.grammar else result.vocabulary
            evidence.add(response.blankInputs.getOrElse(index) { "" }, blank.accepted)
        }
        payload.morphologyItems.firstOrNull { it.id == response.itemId }?.let {
            result.grammar.add(response.singleInput, it.accepted)
        }
        payload.vocabById[response.itemId]?.let { result.vocabulary.add(response.singleInput, it.accepted) }
        payload.listeningById[response.itemId]?.let { result.listening.add(response.singleInput, it.accepted) }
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
) {
    var selectedAnchor by remember { mutableStateOf(DiagnosticAnchor.BASICS) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "English practice check",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Choose a starting difficulty. This check suggests what to practice, not a proficiency level.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        DiagnosticAnchor.entries.forEach { anchor ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedAnchor = anchor }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = (anchor == selectedAnchor),
                    onClick = { selectedAnchor = anchor },
                )
                Text(text = anchor.label, modifier = Modifier.padding(start = 8.dp))
            }
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onStart(DiagnosticMode.QUICK, selectedAnchor) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Quick Check (~90 sec)")
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { onStart(DiagnosticMode.FULL, selectedAnchor) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Full Diagnostic (6–8 min)")
        }
        Spacer(Modifier.height(12.dp))
        if (onResume != null) Button(onClick = onResume) { Text("Resume practice check") }
        if (onViewLast != null) TextButton(onClick = onViewLast) { Text("View last practice results") }
        if (legacyDataWithheld) {
            Text("Earlier practice data could not be verified for this learner. Start a new check when ready.")
        }
        TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
            Text("Skip")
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

    fun submitCurrent() {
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
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Question $stepNumber of $totalSteps",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val domainLabel = when (item) {
                is DiagnosticDualClozeItem, is DiagnosticMorphologyItem -> "Grammar"
                is DiagnosticVocabProbe -> "Vocabulary"
                is DiagnosticListeningItem -> "Listening"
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
                    OutlinedTextField(
                        value = blankInputs.getOrElse(index) { "" },
                        onValueChange = { value ->
                            if (index < blankInputs.size) blankInputs[index] = value
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(blankRequesters[index])
                            .onFocusChanged { if (it.isFocused) activeBlankIndex = index },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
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
                            { MaterialText(cue) }
                        },
                    )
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
                OutlinedTextField(
                    value = singleInput,
                    onValueChange = { singleInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitCurrent() }),
                    label = { Text("Answer") },
                )
            }

            is DiagnosticVocabProbe -> {
                Text(item.prompt, style = MaterialTheme.typography.titleLarge)
                val cue = item.localizedCue(appLanguage)
                if (cue.isNotBlank()) {
                    Text(
                        text = "Meaning: $cue",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                OutlinedTextField(
                    value = singleInput,
                    onValueChange = { singleInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitCurrent() }),
                    label = { Text("Vocabulary") },
                )
            }

            is DiagnosticListeningItem -> {
                Text(item.promptWithBlank, style = MaterialTheme.typography.titleLarge)
                val cue = item.localizedCue(appLanguage)
                if (cue.isNotBlank()) {
                    Text(
                        text = "Meaning: $cue",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                BundledSentenceAudioPlayer(audioFileName = item.audioFile, autoPlay = false)
                OutlinedTextField(
                    value = singleInput,
                    onValueChange = { singleInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitCurrent() }),
                    label = { Text("Type missing word") },
                )
                TextButton(
                    onClick = {
                        onSkipListening()
                    },
                ) {
                    Text("Can't listen right now — skip listening")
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
                ) {
                    Text(
                        text = if (hintRevealed) "Hint: $hintText" else "Tap for Hint",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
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

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { submitCurrent() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (stepNumber >= totalSteps) "Finish practice check" else "Next")
        }
    }
}
