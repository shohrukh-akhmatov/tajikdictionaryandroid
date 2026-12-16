package com.shohlabs.langlearn.ui.study

import android.widget.Toast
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.grammar.GrammarRepository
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
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.BundledSentenceAudioPlayer
import com.shohlabs.langlearn.ui.components.SpecialCharKeyboardBar
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.Dispatchers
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacementTestScreen(
    dictionary: DictionaryRepository,
    grammar: GrammarRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
) {
    val mode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle(initialValue = "en")
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var phase by remember { mutableStateOf(DiagnosticTestPhase.INTERACTIVE) }
    var payload by remember { mutableStateOf<DiagnosticPayload?>(null) }
    var stepper by remember { mutableStateOf<DiagnosticPlacementEngine.AdaptiveStepper?>(null) }
    var currentItem by remember { mutableStateOf<DiagnosticItem?>(null) }
    var itemsCompleted by remember { mutableIntStateOf(0) }
    var listeningSkipped by remember { mutableStateOf(false) }
    var diagnosticReport by remember { mutableStateOf<DiagnosticReport?>(null) }

    fun startAdaptiveSession(loaded: DiagnosticPayload, diagMode: DiagnosticMode = DiagnosticMode.QUICK) {
        val newStepper = DiagnosticPlacementEngine.AdaptiveStepper(loaded, diagMode, DiagnosticAnchor.BASICS)
        stepper = newStepper
        itemsCompleted = 0
        listeningSkipped = false
        diagnosticReport = null
        currentItem = newStepper.nextItem()
        phase = DiagnosticTestPhase.INTERACTIVE
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            context.assets.open("placement_diagnostic.json").use { stream ->
                DiagnosticLoader.parse(stream)
            }
        }
        payload = loaded
        if (stepper == null) {
            startAdaptiveSession(loaded, DiagnosticMode.QUICK)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { StudyLanguageTitle(stringResource(R.string.placement_title), settings) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val loadedPayload = payload
        if (loadedPayload == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        when (phase) {
            DiagnosticTestPhase.LAUNCHER -> {
                DiagnosticLauncher(
                    modifier = Modifier.padding(padding),
                    onStart = { diagMode, anchor ->
                        val newStepper = DiagnosticPlacementEngine.AdaptiveStepper(loadedPayload, diagMode, anchor)
                        stepper = newStepper
                        itemsCompleted = 0
                        listeningSkipped = false
                        currentItem = newStepper.nextItem()
                        phase = DiagnosticTestPhase.INTERACTIVE
                    },
                    onSkip = onBack,
                )
            }

            DiagnosticTestPhase.INTERACTIVE -> {
                val activeStepper = stepper
                val item = currentItem
                if (activeStepper != null && item != null) {
                    DiagnosticInteractiveItem(
                        item = item,
                        stepNumber = itemsCompleted + 1,
                        totalSteps = activeStepper.totalTargetItems,
                        appLanguage = appLanguage,
                        targetLanguage = mode.partner,
                        modifier = Modifier.padding(padding),
                        onSkipListening = {
                            listeningSkipped = true
                            activeStepper.skipListening()
                        },
                        onAppeal = { inputsSummary ->
                            scope.launch {
                                val installId = settings.getOrCreateInstallId()
                                SupabaseSyncClient.submitContentFeedback(
                                    installId = installId,
                                    entryId = null,
                                    headword = item.id,
                                    feedbackType = "diagnostic_appeal",
                                    payloadJson = JSONObject()
                                        .put("item_id", item.id)
                                        .put("inputs", inputsSummary),
                                )
                                Toast.makeText(context, "Feedback saved for review", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onSubmit = { response ->
                            activeStepper.submitResponse(item, response)
                            itemsCompleted += 1
                            val next = activeStepper.nextItem()
                            if (next != null) {
                                currentItem = next
                            } else {
                                val responses = activeStepper.recordedResponses()
                                val report = DiagnosticPlacementEngine.evaluate(
                                    payload = loadedPayload,
                                    mode = activeStepper.mode,
                                    responses = responses,
                                    skipListening = listeningSkipped,
                                )
                                diagnosticReport = report
                                phase = DiagnosticTestPhase.REPORT
                                scope.launch {
                                    runCatching {
                                        val index = grammar.loadIndex()
                                        val testedTopics = report.testedOutGrammarUnitIds.flatMap { unitId ->
                                            index.unitById[unitId]?.topics.orEmpty().map { t ->
                                                Triple(t.id, t.unitId, t.level)
                                            }
                                        }
                                        if (testedTopics.isNotEmpty()) {
                                            userData.markGrammarTopicsTestedOut(testedTopics)
                                        }

                                        val missedKeywords = LinkedHashSet<String>()
                                        for (resp in responses) {
                                            loadedPayload.vocabById[resp.itemId]?.let { probe ->
                                                val ok = DiagnosticAnswerGrader.gradeBlank(
                                                    resp.singleInput,
                                                    probe.accepted,
                                                    probe.typoTolerance,
                                                )
                                                if (!ok) {
                                                    probe.accepted.firstOrNull()?.let { missedKeywords.add(it) }
                                                }
                                            }
                                            loadedPayload.dualById[resp.itemId]?.let { dual ->
                                                dual.blanks.forEachIndexed { idx, blank ->
                                                    if (blank.role == "vocab") {
                                                        val ans = resp.blankInputs.getOrElse(idx) { "" }
                                                        val ok = DiagnosticAnswerGrader.gradeBlank(ans, blank.accepted, blank.typoTolerance)
                                                        if (!ok) {
                                                            blank.accepted.firstOrNull()?.let { missedKeywords.add(it) }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        val matchedEntryIds = missedKeywords.take(10).mapNotNull { word ->
                                            dictionary.search(word, mode, limit = 1).results.firstOrNull()?.id
                                        }.distinct()
                                        if (matchedEntryIds.isNotEmpty()) {
                                            val candidates = dictionary.learningCandidatesForIds(matchedEntryIds, mode)
                                            userData.enqueueDiagnosticFocusWords(candidates)
                                        }
                                    }
                                    settings.applyDiagnosticPlacement(report)
                                }
                            }
                        },
                    )
                }
            }

            DiagnosticTestPhase.REPORT -> {
                diagnosticReport?.let { report ->
                    DiagnosticReportUI(
                        report = report,
                        modifier = Modifier.padding(padding),
                        onManualOverride = { chosen ->
                            diagnosticReport = report.copy(
                                grammarLevel = chosen,
                                vocabLevel = chosen,
                                ieltsHigh = chosen >= CefrLevel.C1,
                                highCeilingReached = chosen >= CefrLevel.C1,
                            )
                            scope.launch {
                                settings.applyManualCefrOverride(chosen)
                                Toast.makeText(
                                    context,
                                    "Level updated to ${chosen.code}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onDone = onBack,
                        onRetake = {
                            startAdaptiveSession(loadedPayload, DiagnosticMode.QUICK)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun DiagnosticLauncher(
    onStart: (DiagnosticMode, DiagnosticAnchor) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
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
            text = stringResource(R.string.placement_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Choose where you feel most comfortable starting. Adaptive difficulty adjusts immediately.",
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
    onAppeal: (String) -> Unit,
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
    var appealSubmitted by remember(item.id) { mutableStateOf(false) }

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
                    text = "$domainLabel · ${item.level}",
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
                    val cue = blank.localizedCue(appLanguage)
                    val labelText = if (cue.isNotBlank()) "${index + 1}. $cue" else {
                        "${index + 1}. ${if (blank.role == "grammar") "Grammar" else "Word"}"
                    }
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
                        label = {
                            Text(
                                text = labelText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                BundledSentenceAudioPlayer(audioFileName = item.audioFile, autoPlay = true)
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
                        onSubmit(DiagnosticRecordedResponse(itemId = item.id))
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

            TextButton(
                enabled = !appealSubmitted,
                onClick = {
                    appealSubmitted = true
                    val summary = if (item is DiagnosticDualClozeItem) {
                        blankInputs.joinToString(" | ")
                    } else {
                        singleInput
                    }
                    onAppeal(summary)
                },
            ) {
                Text(if (appealSubmitted) "Feedback sent" else "I was right")
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { submitCurrent() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (stepNumber >= totalSteps) "Finish Diagnostic" else "Next")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticReportUI(
    report: DiagnosticReport,
    onManualOverride: (CefrLevel) -> Unit,
    onDone: () -> Unit,
    onRetake: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var fieldsExpanded by remember { mutableStateOf(false) }
    var showOverrideSheet by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = LocalExtendedColors.current.success,
            modifier = Modifier.size(64.dp),
        )

        Text(report.grammarHeadline, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(report.vocabHeadline, style = MaterialTheme.typography.titleMedium)

        if (report.listeningLevel != null) {
            Text(
                text = "Listening: ${report.listeningLevel.code}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        } else if (report.listeningSkipped) {
            Text(
                text = "Listening skipped — you can practice anytime in Learn -> Listening.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (report.testedOutGrammarUnitIds.isNotEmpty()) {
            AppCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Tested Out of ${report.testedOutGrammarUnitIds.size} Grammar Units",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = LocalExtendedColors.current.success,
                    )
                    Text(
                        text = report.testedOutGrammarUnitIds.take(6).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        AppCard(onClick = { fieldsExpanded = !fieldsExpanded }) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val weakCount = report.fieldAssessments.count { it.status == DiagnosticFieldStatus.WEAK_POINT }
                    val strongCount = report.fieldAssessments.count { it.status == DiagnosticFieldStatus.STRONG }
                    Text(
                        text = "12-Field Grammar Breakdown ($strongCount strong · $weakCount weak)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Icon(
                        imageVector = if (fieldsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                    )
                }

                val summaryAssessments = if (fieldsExpanded) {
                    report.fieldAssessments
                } else {
                    report.fieldAssessments.filter { it.status == DiagnosticFieldStatus.WEAK_POINT }
                }

                AnimatedVisibility(visible = summaryAssessments.isNotEmpty() || fieldsExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        summaryAssessments.forEach { assessment ->
                            val (label, color) = when (assessment.status) {
                                DiagnosticFieldStatus.WEAK_POINT ->
                                    "${assessment.field.id} ${assessment.field.name} (${assessment.correct}/${assessment.total})" to MaterialTheme.colorScheme.error
                                DiagnosticFieldStatus.NEEDS_REVIEW ->
                                    "${assessment.field.id} ${assessment.field.name} (review · ${assessment.correct}/${assessment.total})" to MaterialTheme.colorScheme.tertiary
                                DiagnosticFieldStatus.STRONG ->
                                    "${assessment.field.id} ${assessment.field.name} (${assessment.correct}/${assessment.total})" to LocalExtendedColors.current.success
                                DiagnosticFieldStatus.ASSUMED_MASTERED ->
                                    "${assessment.field.id} ${assessment.field.name} (assumed mastered)" to LocalExtendedColors.current.success
                                DiagnosticFieldStatus.NOT_TESTED ->
                                    "${assessment.field.id} ${assessment.field.name} (not sampled)" to MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = color,
                            )
                        }
                    }
                }
            }
        }

        TextButton(onClick = { showOverrideSheet = true }) {
            Text("Manually override CEFR level")
        }

        Spacer(Modifier.height(8.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text("Start Learning")
        }
        OutlinedButton(onClick = onRetake, modifier = Modifier.fillMaxWidth()) {
            Text("Retake Test")
        }
    }

    if (showOverrideSheet) {
        ModalBottomSheet(onDismissRequest = { showOverrideSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Choose Your CEFR Level",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                CefrLevel.entries.forEach { level ->
                    ListItem(
                        headlineContent = { Text("${level.code} — ${cefrTitle(level)}", fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text("~${level.baselineKnownWords} core words") },
                        trailingContent = {
                            if (level == report.grammarLevel) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                        modifier = Modifier.clickable {
                            onManualOverride(level)
                            showOverrideSheet = false
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
