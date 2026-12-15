package com.shohlabs.langlearn.ui.study

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.TextButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.*
import com.shohlabs.langlearn.ui.components.BundledSentenceAudioPlayer
import com.shohlabs.langlearn.ui.components.keyboardDismissExempt
import com.shohlabs.langlearn.ui.components.localizedLabel
import com.shohlabs.langlearn.ui.components.localizedTopicName
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import java.util.Locale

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
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
) {
    val mode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var phase by remember { mutableStateOf(DiagnosticTestPhase.LAUNCHER) }
    var payload by remember { mutableStateOf<DiagnosticPayload?>(null) }
    var stepper by remember { mutableStateOf<DiagnosticPlacementEngine.AdaptiveStepper?>(null) }
    var currentItem by remember { mutableStateOf<DiagnosticItem?>(null) }
    var diagnosticReport by remember { mutableStateOf<DiagnosticReport?>(null) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            context.assets.open("placement_diagnostic.json").use { stream ->
                DiagnosticLoader.parse(stream)
            }
        }
        payload = loaded
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { StudyLanguageTitle(stringResource(R.string.placement_title), settings) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        if (payload == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        when (phase) {
            DiagnosticTestPhase.LAUNCHER -> {
                DiagnosticLauncher(
                    onStart = { diagMode, anchor ->
                        val newStepper = DiagnosticPlacementEngine.AdaptiveStepper(payload!!, diagMode, anchor)
                        stepper = newStepper
                        currentItem = newStepper.nextItem()
                        phase = DiagnosticTestPhase.INTERACTIVE
                    },
                    onSkip = onBack
                )
            }
            DiagnosticTestPhase.INTERACTIVE -> {
                val item = currentItem
                if (item != null) {
                    DiagnosticInteractiveItem(
                        item = item,
                        stepper = stepper!!,
                        appLanguage = "tg",
                        onNext = {
                            val next = stepper!!.nextItem()
                            if (next != null) {
                                currentItem = next
                            } else {
                                val report = DiagnosticPlacementEngine.evaluate(
                                    payload = payload!!,
                                    mode = stepper!!.mode,
                                    responses = stepper!!.recordedResponses(),
                                    skipListening = false
                                )
                                diagnosticReport = report
                                scope.launch {
                                    // Map tested out unit IDs to topic IDs
                                    val testedUnitIds = report.testedOutGrammarUnitIds
                                    // We need to resolve these to Triple<String,String,String> for the API
                                    val mappedTopics = testedUnitIds.map { Triple(it.replace("U", "T01-"), "", "") }
                                    userData.markGrammarTopicsTestedOut(mappedTopics)
                                    
                                    // In a real app we would enqueue the missed focus entries
                                    // userData.enqueueDiagnosticFocusWords(report.focusEntryIds)
                                    
                                    settings.applyDiagnosticPlacement(report)
                                }
                                phase = DiagnosticTestPhase.REPORT
                            }
                        }
                    )
                }
            }
            DiagnosticTestPhase.REPORT -> {
                diagnosticReport?.let { report ->
                    DiagnosticReportUI(
                        report = report,
                        onDone = onBack,
                        onRetake = {
                            phase = DiagnosticTestPhase.LAUNCHER
                            diagnosticReport = null
                            stepper = null
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun DiagnosticLauncher(
    onStart: (DiagnosticMode, DiagnosticAnchor) -> Unit,
    onSkip: () -> Unit
) {
    var selectedAnchor by remember { mutableStateOf(DiagnosticAnchor.BASICS) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Diagnostic Placement Test", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))

        Text("Select your current level to begin:", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))

        DiagnosticAnchor.entries.forEach { anchor ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = (anchor == selectedAnchor),
                    onClick = { selectedAnchor = anchor }
                )
                Text(text = anchor.label, modifier = Modifier.padding(start = 8.dp))
            }
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onStart(DiagnosticMode.QUICK, selectedAnchor) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Quick Check (90s)")
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { onStart(DiagnosticMode.FULL, selectedAnchor) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Full Diagnostic (6-8m)")
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
            Text("Skip")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticInteractiveItem(
    item: DiagnosticItem,
    stepper: DiagnosticPlacementEngine.AdaptiveStepper,
    appLanguage: String,
    onNext: () -> Unit
) {
    var input1 by remember(item.id) { mutableStateOf("") }
    var input2 by remember(item.id) { mutableStateOf("") }
    var hintRevealed by remember(item.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        when (item) {
            is DiagnosticDualClozeItem -> {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    val parts = item.prompt.split("___")
                    parts.forEachIndexed { index, part ->
                        if (part.isNotBlank()) {
                            Text(part, style = MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.CenterVertically))
                        }
                        if (index < parts.size - 1) {
                            OutlinedTextField(
                                value = if (index == 0) input1 else input2,
                                onValueChange = { if (index == 0) input1 = it else input2 = it },
                                modifier = Modifier.size(width = 140.dp, height = 56.dp),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = if (index == 0) ImeAction.Next else ImeAction.Done),
                                label = { Text(if (index == 0) "Grammar" else "Vocab") }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                // Hint Chip
                val targetAnswer = "example" // Replace with item target property when available
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    onClick = { hintRevealed = true }
                ) {
                    val hintText = if (hintRevealed) "${targetAnswer.first()}····· (${targetAnswer.length})" else "Tap for Hint"
                    Text(
                        text = hintText,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { /* userData.submitContentFeedback() */ }) {
                    Text("I was right")
                }
            }
            is DiagnosticMorphologyItem -> {
                Text(item.prompt, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = input1,
                    onValueChange = { input1 = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Answer") }
                )
            }
            is DiagnosticVocabProbe -> {
                Text(item.prompt, style = MaterialTheme.typography.titleLarge)
                Text("Hint: ${item.localizedCue(appLanguage)}", color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = input1,
                    onValueChange = { input1 = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Vocabulary") }
                )
            }
            is DiagnosticListeningItem -> {
                Text(item.promptWithBlank, style = MaterialTheme.typography.titleLarge)
                Text("Hint: ${item.localizedCue(appLanguage)}", color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
                BundledSentenceAudioPlayer(audioFileName = item.audioFile)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = input1,
                    onValueChange = { input1 = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Listening") }
                )
                TextButton(onClick = {
                    stepper.skipListening()
                    onNext()
                }) {
                    Text("Can't listen right now — skip listening")
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = {
                val response = DiagnosticRecordedResponse(
                    itemId = item.id,
                    singleInput = input1,
                    blankInputs = listOf(input1, input2).filter { it.isNotBlank() }
                )
                stepper.submitResponse(item, response)
                onNext()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Next")
        }
    }
}

@Composable
fun DiagnosticReportUI(
    report: DiagnosticReport,
    onDone: () -> Unit,
    onRetake: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = LocalExtendedColors.current.success,
            modifier = Modifier.size(64.dp),
        )
        Spacer(Modifier.height(16.dp))

        Text(report.grammarHeadline, style = MaterialTheme.typography.titleLarge)
        Text(report.vocabHeadline, style = MaterialTheme.typography.titleLarge)

        report.listeningLevel?.let {
            Text("Listening: ${it.code}", style = MaterialTheme.typography.titleMedium)
        }

        Spacer(Modifier.height(24.dp))

        Text("Weak Points (${report.weakFields.size} fields)", style = MaterialTheme.typography.bodyLarge)
        report.fieldAssessments.forEach { assessment ->
            if (assessment.status == DiagnosticFieldStatus.WEAK_POINT) {
                Text("- ${assessment.field.name} (${assessment.correct}/${assessment.total})", color = MaterialTheme.colorScheme.error)
            } else if (assessment.status == DiagnosticFieldStatus.STRONG) {
                Text("- ${assessment.field.name} (Strong)", color = LocalExtendedColors.current.success)
            }
        }
        
        // Manual override dummy
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = { /* open manual override sheet */ }) {
            Text("Manually override CEFR level")
        }

        Spacer(Modifier.height(32.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text("Start Learning")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onRetake, modifier = Modifier.fillMaxWidth()) {
            Text("Retake Test")
        }
    }
}
