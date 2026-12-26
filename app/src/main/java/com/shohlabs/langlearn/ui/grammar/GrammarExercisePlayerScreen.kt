package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.ui.components.AssessmentKeyboard
import com.shohlabs.langlearn.ui.components.bringIntoViewOnKeyboard
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import com.shohlabs.langlearn.ui.responsive.AdaptiveButtonPair
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R

import com.shohlabs.langlearn.data.cloud.AiAssistantResponse
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.GrammarGradeResult
import com.shohlabs.langlearn.domain.model.GrammarGrader
import com.shohlabs.langlearn.domain.model.GrammarItem
import com.shohlabs.langlearn.domain.model.GrammarItemType
import com.shohlabs.langlearn.domain.model.GrammarTopicDetail
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyAccessRules
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.StudyGateCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal fun friendlyGrammarItemType(type: GrammarItemType): String = when (type) {
    GrammarItemType.MCQ -> "Multiple Choice"
    GrammarItemType.TRUE_FALSE -> "True / False"
    GrammarItemType.MATCH -> "Match Pairs"
    GrammarItemType.GAP_FILL -> "Fill in the Blank"
    GrammarItemType.TRANSFORM -> "Rewrite"
    GrammarItemType.ORDER_WORDS -> "Word Order"
    GrammarItemType.ERROR_CORRECTION -> "Error Correction"
    GrammarItemType.FREE_WRITE -> "Free Writing"
}

/** Compose produceState may retain a prior value when a key changes. Never
 * display or grade it without its exact, currently mounted load identity. */
internal class GrammarExerciseGenerationGate {
    private val current = java.util.concurrent.atomic.AtomicReference<Any?>(null)
    fun mount(generation: Any) { current.set(generation) }
    fun isCurrent(generation: Any): Boolean = current.get() === generation
    fun retire(generation: Any): Boolean = current.compareAndSet(generation, null)
}

internal data class GrammarExerciseLoadResult<T>(val generation: Any, val value: T?) {
    fun matches(expected: Any): Boolean = generation === expected
}

/** Exact public topic test metadata, not a mastery claim or a write permission. */
internal fun grammarMasteryTarget(topic: GrammarTopicDetail, requestedTopic: String): String? {
    val test = topic.test ?: return null
    if (requestedTopic.isBlank() || topic.index.id != requestedTopic || topic.index.unitId.isBlank() ||
        topic.index.level.isBlank() || test.scope != "topic" || test.targetId != requestedTopic ||
        test.id != "$requestedTopic-TEST" || test.passMark != 0.8 || test.items.size < 6 ||
        test.items.map { it.type }.distinct().size < 3 ||
        test.items.map { it.id }.distinct().size != test.items.size) return null
    fun validText(text: String) = GrammarGrader.normalize(text).isNotBlank()
    val valid = test.items.all { item ->
        item.id.startsWith("${test.id}-") && item.id.length > test.id.length + 1 &&
            item.prompt.isNotBlank() && when (item.type) {
                GrammarItemType.MCQ -> item.options.size >= 2 && item.options.all(::validText) &&
                    item.options.map(GrammarGrader::normalize).distinct().size == item.options.size &&
                    item.answer?.let { answer ->
                        validText(answer) && item.options.count { GrammarGrader.normalize(it) == GrammarGrader.normalize(answer) } == 1
                    } == true
                GrammarItemType.TRUE_FALSE -> item.boolAnswer != null
                GrammarItemType.MATCH -> item.pairs.isNotEmpty() &&
                    item.pairs.all { validText(it.first) && validText(it.second) } &&
                    item.pairs.map { GrammarGrader.normalize(it.first) }.distinct().size == item.pairs.size &&
                    item.pairs.map { GrammarGrader.normalize(it.second) }.distinct().size == item.pairs.size
                GrammarItemType.GAP_FILL -> item.blanks.isNotEmpty() &&
                    item.blanks.all { it.isNotEmpty() && it.all(::validText) }
                GrammarItemType.TRANSFORM, GrammarItemType.ERROR_CORRECTION ->
                    item.answers.isNotEmpty() && item.answers.all(::validText)
                GrammarItemType.ORDER_WORDS -> item.tokens.isNotEmpty() && item.tokens.all { it.isNotBlank() } &&
                    item.answers.isNotEmpty() && item.answers.all(::validText)
                GrammarItemType.FREE_WRITE -> false
            }
    }
    return requestedTopic.takeIf { valid }
}

/** Exact existing practice ID to its own topic mastery route, never a guessed other topic. */
internal fun grammarPracticeMayNavigateToMastery(scope: String, practiceId: String, topicId: String): Boolean =
    scope == "practice" && topicId.isNotBlank() && (1..4).any { practiceId == "$topicId-P$it" }

internal fun grammarMasteryResultMatches(
    scope: String, practiceId: String, topicId: String?, expectedAttemptId: String?,
    committed: UserDataRepository.GrammarExerciseOutcome?,
): Boolean {
    val result = committed as? UserDataRepository.GrammarExerciseOutcome.Committed ?: return false
    return topicId != null && expectedAttemptId != null && expectedAttemptId.isNotBlank() &&
        result.attemptId == expectedAttemptId && result.passed == null &&
        grammarPracticeMayNavigateToMastery(scope, practiceId, topicId)
}

private data class LoadedGrammarSession(
    val title: String,
    val instruction: String,
    val isTest: Boolean,
    val testScope: String,
    val targetId: String,
    val unitId: String,
    val levelId: String,
    val passMark: Double,
    val keyPointsMd: String = "",
    val remediationMd: String = "",
    val practiceStageIndex: Int = -1,
    val masteryTarget: String? = null,
    val itemTopicIds: Map<Int, String> = emptyMap(),
    val itemKeyPointsByTopic: Map<String, String> = emptyMap(),
    val fsrsMode: String = "",
    val items: List<GrammarItem>,
)

internal fun buildSubmittedAnswer(
    item: GrammarItem,
    textAnswer: String,
    blankAnswers: List<String>,
    matchedPairs: Map<String, String>,
): String = when (item.type) {
    GrammarItemType.GAP_FILL -> blankAnswers.joinToString(" | ") { it.trim() }
    GrammarItemType.MATCH -> matchedPairs.entries.sortedBy { it.key }.joinToString("; ") { "${it.key} -> ${it.value}" }
    else -> textAnswer.trim()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GrammarExercisePlayerScreen(
    scopeType: String,
    targetId: String,
    grammar: GrammarRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    onOpenRemediationTopic: (topicId: String, step: Int) -> Unit,
    onOpenMasteryTest: (topicId: String) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = null)
    // Freeze the first settled mounted learner. A public fixed exercise can
    // still be answered without storage, but never bind to a replacement owner.
    val ownerObserved by remember(settings) {
        settings.generalLearningOwnership.map { true to it }
    }.collectAsStateWithLifecycle(initialValue = false to null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var captureAttempted by remember(scopeType, targetId, grammar, settings, userData, lifecycle) { mutableStateOf(false) }
    var receipt by remember(scopeType, targetId, grammar, settings, userData, lifecycle) { mutableStateOf<LearnOwnerReceipt?>(null) }
    var retired by remember(scopeType, targetId, grammar, settings, userData, lifecycle) { mutableStateOf(false) }
    var firstOwner by remember(scopeType, targetId, grammar, settings, userData, lifecycle) {
        mutableStateOf<com.shohlabs.langlearn.data.settings.PracticeOwnership?>(null)
    }
    var firstFrame by remember(scopeType, targetId, grammar, settings, userData, lifecycle) {
        mutableStateOf<com.shohlabs.langlearn.data.settings.PracticePresentation?>(null)
    }
    var shuffleSeed by remember(scopeType, targetId, grammar, settings, userData, lifecycle) { mutableIntStateOf(0) }
    val routeToken = remember(scopeType, targetId, grammar, settings, userData, lifecycle) { Any() }
    val routeGate = remember { GrammarExerciseGenerationGate() }
    DisposableEffect(routeToken) {
        routeGate.mount(routeToken)
        onDispose { routeGate.retire(routeToken) }
    }
    val loadGeneration = remember(routeToken, shuffleSeed) { Any() }
    val generationGate = remember { GrammarExerciseGenerationGate() }
    DisposableEffect(loadGeneration) {
        generationGate.mount(loadGeneration)
        onDispose { generationGate.retire(loadGeneration) }
    }
    fun currentGeneration(): Boolean = routeGate.isCurrent(routeToken) &&
        generationGate.isCurrent(loadGeneration) && !retired &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        studyMode?.partner == com.shohlabs.langlearn.domain.model.Language.ENGLISH &&
        (!captureAttempted || settings.practicePresentation.value === firstFrame)
    val attempt = remember(receipt, loadGeneration) {
        receipt?.let { UserDataRepository.OwnedGrammarExerciseAttempt(it, java.util.UUID.randomUUID().toString()) }
    }
    fun closeRoute() {
        // Back remains available in a held or failed lesson, but stale route
        // callbacks must not pop a different mounted destination.
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || !routeGate.retire(routeToken)) return
        generationGate.retire(loadGeneration)
        retired = true
        attempt?.revoke()
        onBack()
    }
    BackHandler { closeRoute() }
    DisposableEffect(lifecycle, attempt, loadGeneration) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) {
                retired = true
                generationGate.retire(loadGeneration)
                attempt?.revoke()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            attempt?.revoke()
            lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(routeToken, studyMode, ownerObserved, frame) {
        if (studyMode != null && studyMode?.partner != com.shohlabs.langlearn.domain.model.Language.ENGLISH) {
            retired = true
            generationGate.retire(loadGeneration)
            attempt?.revoke()
            return@LaunchedEffect
        }
        if (studyMode == null) return@LaunchedEffect
        if (captureAttempted && (ownerObserved.second != firstOwner || frame !== firstFrame)) {
            retired = true
            generationGate.retire(loadGeneration)
            attempt?.revoke()
        }
        if (!captureAttempted && ownerObserved.first && !retired) {
            captureAttempted = true
            val expected = ownerObserved.second
            val expectedFrame = frame
            firstOwner = expected
            firstFrame = expectedFrame
            if (expected != null && expected.mode == studyMode && expectedFrame.allows(expected)) {
                val admitted = userData.captureLearnOwnerReceipt(expected)
                currentCoroutineContext().ensureActive()
                if (!retired && routeGate.isCurrent(routeToken) && settings.practicePresentation.value === expectedFrame &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) receipt = admitted
            }
        }
    }
    if (retired || scopeType == "fsrs_review" ||
        studyMode?.partner != com.shohlabs.langlearn.domain.model.Language.ENGLISH) {
        Column(modifier.fillMaxSize().padding(24.dp)) {
            if (studyMode == null && !retired) Text(stringResource(R.string.grammar_loading_exercises))
            else Text(stringResource(R.string.grammar_owned_review_unavailable))
            TextButton(onClick = { closeRoute() }) { Text(stringResource(R.string.grammar_done_btn)) }
        }
        return
    }
    val loadedResult by produceState<GrammarExerciseLoadResult<LoadedGrammarSession>?>(null, loadGeneration) {
        val loaded = try { loadSession(grammar, scopeType, targetId, shuffleSeed) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        currentCoroutineContext().ensureActive()
        value = GrammarExerciseLoadResult(loadGeneration, loaded)
    }
    val currentLoad = loadedResult?.takeIf { it.matches(loadGeneration) }
    val sessionLoaded = currentLoad != null
    val session = currentLoad?.value
    val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val gateUnlocked = StudyAccessPolicy.isStudyUnlimited || plusActive
    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle(initialValue = "en")
    val scope = rememberCoroutineScope()

    var currentIndex by remember(loadGeneration) { mutableIntStateOf(0) }
    val responseItem = session?.items?.getOrNull(currentIndex)
    var textAnswer by remember(loadGeneration, currentIndex, responseItem) {
        // Productive error correction edits the whole original sentence. Do not
        // render keyboard helper chips as if they were selectable answers.
        mutableStateOf(responseItem?.takeIf { it.type == GrammarItemType.ERROR_CORRECTION }?.prompt.orEmpty())
    }
    val blankAnswers = remember(loadGeneration, currentIndex) { mutableStateListOf<String>() }
    var activeBlankIndex by remember(loadGeneration, currentIndex) { mutableIntStateOf(0) }
    val orderedTokens = remember(loadGeneration, currentIndex) { mutableStateListOf<Int>() }
    var selectedLeft by remember(loadGeneration, currentIndex) { mutableStateOf<String?>(null) }
    val matchedPairs = remember(loadGeneration, currentIndex) { mutableStateMapOf<String, String>() }
    val rubricChecks = remember(loadGeneration, currentIndex) { mutableStateMapOf<Int, Boolean>() }

    var hintTier by remember(loadGeneration, currentIndex) { mutableIntStateOf(0) }
    var lastGrade by remember(loadGeneration, currentIndex) { mutableStateOf<GrammarGradeResult?>(null) }
    var showModelAnswer by remember(loadGeneration, currentIndex) { mutableStateOf(false) }
    var coachResponse by remember(loadGeneration, currentIndex) { mutableStateOf<AiAssistantResponse?>(null) }
    var coachLoading by remember(loadGeneration, currentIndex) { mutableStateOf(false) }

    val gradedItems = remember(loadGeneration) { mutableStateMapOf<Int, Boolean>() }
    val missedByIndex = remember(loadGeneration) { mutableStateMapOf<Int, String>() }
    val mistakes = remember(loadGeneration) { mutableStateMapOf<Int, UserDataRepository.GrammarExerciseMistake>() }
    val confidenceByIndex = remember(loadGeneration) { mutableStateMapOf<Int, String>() }
    val submittedByIndex = remember(loadGeneration) { mutableStateMapOf<Int, String>() }
    var finished by remember(loadGeneration) { mutableStateOf(false) }
    var completionPending by remember(loadGeneration) { mutableStateOf(false) }
    var masteryOpening by remember(loadGeneration) { mutableStateOf(false) }
    var masteryFailed by remember(loadGeneration) { mutableStateOf(false) }
    var completionOutcome by remember(loadGeneration) {
        mutableStateOf<UserDataRepository.GrammarExerciseOutcome?>(null)
    }

    fun openRemediation(topic: String, step: Int) {
        val captured = attempt ?: return
        if (!currentGeneration() || !captured.isActive()) return
        scope.launch {
            userData.withCurrentLearnOwnerReceipt(captured.receipt) {
                if (currentGeneration() && captured.isActive() && routeGate.retire(routeToken)) {
                    generationGate.retire(loadGeneration)
                    captured.revoke()
                    retired = true
                    onOpenRemediationTopic(topic, step)
                }
            }
        }
    }

    fun openMastery(loaded: LoadedGrammarSession) {
        val captured = attempt ?: return
        val topic = loaded.masteryTarget ?: return
        val result = completionOutcome
        fun resultCurrent(): Boolean = finished && !completionPending && currentGeneration() &&
            captured.isActive() && completionOutcome === result && session === loaded &&
            grammarMasteryResultMatches(scopeType, targetId, topic, captured.id, result)
        if (masteryOpening || !resultCurrent()) return
        masteryOpening = true
        masteryFailed = false
        scope.launch {
            var opened = false
            try {
                // Receipt read/validation only. A new destination gets a fresh
                // attempt; the committed practice is never reused or re-written.
                userData.withCurrentLearnOwnerReceipt(captured.receipt) {
                    if (resultCurrent() && masteryOpening && onOpenMasteryTest(topic)) {
                        opened = true
                        routeGate.retire(routeToken)
                        generationGate.retire(loadGeneration)
                        captured.revoke()
                        retired = true
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed replacement must leave the original current result usable.
            } finally {
                if (!opened && resultCurrent()) {
                    masteryOpening = false
                    masteryFailed = true
                }
            }
        }
    }

    val barTitle = when {
        session?.fsrsMode == "interleaved" -> stringResource(R.string.grammar_fsrs_interleaved_title)
        session?.fsrsMode == "single" -> stringResource(R.string.grammar_fsrs_single_title_fmt, session?.title.orEmpty())
        session == null -> stringResource(R.string.grammar_practice_default_title)
        session.testScope == "practice" -> {
            val stageRes = when (session.practiceStageIndex) {
                0 -> R.string.grammar_stage_rec_title
                1 -> R.string.grammar_stage_ctrl_title
                2 -> R.string.grammar_stage_build_title
                else -> R.string.grammar_stage_write_title
            }
            session.title.substringBeforeLast(" · ") + " · " + stringResource(stageRes)
        }
        session.testScope == "topic" -> stringResource(R.string.loc_learning_topic_test, session.title.substringBeforeLast(" · "))
        session.testScope == "unit_review" -> stringResource(R.string.loc_learning_unit_review, session.unitId)
        session.testScope == "unit" -> stringResource(R.string.loc_learning_unit_test, session.unitId)
        session.testScope == "level" -> stringResource(R.string.grammar_level_exit_title_fmt, session.levelId)
        else -> session.title
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        barTitle,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { closeRoute() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        val loaded = session
        if (loaded == null && !sessionLoaded) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.grammar_loading_exercises), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }
        if (loaded == null || loaded.items.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.grammar_not_found), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = {
                    if (currentGeneration() && generationGate.retire(loadGeneration)) {
                        attempt?.revoke()
                        shuffleSeed++
                    }
                }) { Text(stringResource(R.string.grammar_topic_retry)) }
            }
            return@Scaffold
        }

        val needsGate = StudyAccessRules.requiresGate(
            scope = scopeType,
            hasWriting = loaded.items.any { it.type == GrammarItemType.FREE_WRITE },
        )
        if (needsGate && !gateUnlocked) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            ) {
                StudyGateCard(
                    title = barTitle,
                    message = stringResource(R.string.gate_grammar_advanced_msg),
                    settings = settings,
                )
            }
            return@Scaffold
        }

        if (finished) {
            val autoIndices = loaded.items.indices.filter { loaded.items[it].type.isAutoGraded }
            val totalAuto = autoIndices.size.coerceAtLeast(1)
            val correctAuto = autoIndices.count { gradedItems[it] == true }
            val scorePct = if (autoIndices.isEmpty()) 0 else ((correctAuto.toDouble() / totalAuto) * 100).roundToInt()
            val passed = autoIndices.isNotEmpty() && (correctAuto.toDouble() / totalAuto) >= loaded.passMark
            val uniqueMissed = missedByIndex.values.distinct()
            val committed = completionOutcome as? UserDataRepository.GrammarExerciseOutcome.Committed

            val layout = LocalResponsiveLayout.current
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).responsiveWidth(),
                contentPadding = PaddingValues(layout.screenHorizontalPadding),
                verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
            ) {
                item {
                    AppCard(
                        containerColor = if (autoIndices.isEmpty() || committed == null) {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        } else if (passed) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                        },
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = if (autoIndices.isEmpty() || committed == null) Icons.Filled.CheckCircle
                                        else if (passed) Icons.Filled.Verified else Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                )
                                Text(
                                    text = when {
                                        committed == null -> stringResource(R.string.grammar_local_result_title)
                                        autoIndices.isEmpty() -> stringResource(R.string.grammar_local_result_title)
                                        loaded.testScope == "level" && committed.passed == true -> stringResource(R.string.grammar_level_completed_title)
                                        loaded.isTest && committed.passed == true -> stringResource(R.string.grammar_test_passed_fmt, scorePct)
                                        loaded.isTest -> stringResource(R.string.grammar_review_try_again_fmt, scorePct)
                                        else -> stringResource(R.string.grammar_practice_complete_fmt, scorePct)
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            if (autoIndices.isNotEmpty()) {
                                Text(
                                    text = stringResource(
                                        R.string.grammar_summary_score_fmt,
                                        correctAuto,
                                        totalAuto,
                                        (loaded.passMark * 100).toInt(),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (autoIndices.isEmpty()) {
                                Text(stringResource(R.string.grammar_self_check_no_auto_score),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (committed == null) {
                                Text(
                                    stringResource(if (completionOutcome == UserDataRepository.GrammarExerciseOutcome.Unknown)
                                        R.string.grammar_completion_unknown else R.string.grammar_completion_not_saved),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (loaded.testScope == "level" && committed?.passed == true) {
                                Text(
                                    stringResource(R.string.grammar_level_disclaimer_fmt, loaded.levelId),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                if (grammarMasteryResultMatches(scopeType, targetId, loaded.masteryTarget,
                        attempt?.id, committed) && attempt?.isActive() == true && currentGeneration()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { openMastery(loaded) },
                                enabled = !masteryOpening,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.grammar_take_mastery_test)) }
                            if (masteryFailed) Text(
                                stringResource(R.string.grammar_owned_review_unavailable),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                if (loaded.isTest && !passed) {
                    val targetsToReview = if (uniqueMissed.isNotEmpty()) uniqueMissed else listOf(loaded.targetId)
                    item {
                        AppCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.grammar_targeted_remediation), fontWeight = FontWeight.Bold)
                                Text(
                                    stringResource(R.string.grammar_remediation_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (loaded.remediationMd.isNotBlank()) {
                                    GrammarMarkdownSection(markdown = loaded.remediationMd)
                                }
                                targetsToReview.forEach { tId ->
                                    AdaptiveButtonPair(
                                        spacing = 8.dp,
                                        first = { mod ->
                                            OutlinedButton(
                                                enabled = attempt?.isActive() == true,
                                                onClick = { openRemediation(tId, 2) },
                                                modifier = mod,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                            ) {
                                                Text(stringResource(R.string.grammar_topic_form_btn_fmt, tId))
                                            }
                                        },
                                        second = { mod ->
                                            OutlinedButton(
                                                enabled = attempt?.isActive() == true,
                                                onClick = { openRemediation(tId, 3) },
                                                modifier = mod,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                            ) {
                                                Text(stringResource(R.string.grammar_topic_notes_p2_btn_fmt, tId))
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    AdaptiveButtonPair(
                        spacing = 10.dp,
                        first = { mod ->
                            OutlinedButton(
                                enabled = completionOutcome != UserDataRepository.GrammarExerciseOutcome.Unknown,
                                onClick = {
                                    if (finished && !completionPending && currentGeneration() &&
                                        completionOutcome != UserDataRepository.GrammarExerciseOutcome.Unknown &&
                                        generationGate.retire(loadGeneration)) {
                                        attempt?.revoke()
                                        shuffleSeed++
                                    }
                                },
                                modifier = mod,
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Text(" " + stringResource(R.string.grammar_retake_btn))
                            }
                        },
                        second = { mod ->
                            Button(
                                onClick = { closeRoute() },
                                modifier = mod,
                            ) {
                                Text(stringResource(R.string.grammar_done_btn))
                            }
                        },
                    )
                }
            }
            return@Scaffold
        }

        val renderedIndex = currentIndex
        val item = loaded.items.getOrNull(renderedIndex) ?: return@Scaffold
        fun currentQuestion(): Boolean = currentGeneration() && !finished && !completionPending &&
            currentIndex == renderedIndex && loaded.items.getOrNull(renderedIndex) === item
        fun analysisFits(): Boolean = GrammarExerciseAnalysisBudget.fitsAnalysis(
            item.type, textAnswer, blankAnswers, matchedPairs,
        )
        fun canCheckAnswer(): Boolean = analysisFits() && when (item.type) {
            GrammarItemType.FREE_WRITE -> textAnswer.isNotBlank() &&
                textAnswer.trim().split(Regex("\\s+")).size >= item.minWords.coerceAtLeast(1)
            GrammarItemType.GAP_FILL -> blankAnswers.any { it.isNotBlank() }
            GrammarItemType.MATCH -> item.pairs.isNotEmpty() && matchedPairs.size == item.pairs.size
            GrammarItemType.ORDER_WORDS -> GrammarGrader.isCompleteOrder(item, orderedTokens)
            GrammarItemType.ERROR_CORRECTION -> textAnswer.isNotBlank() && textAnswer.trim() != item.prompt.trim()
            else -> textAnswer.isNotBlank()
        }
        if (item.type == GrammarItemType.GAP_FILL && blankAnswers.size != item.blanks.size) {
            blankAnswers.clear()
            repeat(item.blanks.size) { blankAnswers.add("") }
        }

        val shuffledRightOptions = remember(loadGeneration, renderedIndex, item.id) {
            item.pairs.map { it.second }.sorted()
        }

        val activeTopicId = loaded.itemTopicIds[currentIndex] ?: loaded.targetId
        val activeKeyPointsMd = loaded.itemKeyPointsByTopic[activeTopicId].orEmpty().ifBlank { loaded.keyPointsMd }
        val shownInstruction = when (loaded.fsrsMode) {
            "interleaved" -> stringResource(R.string.grammar_fsrs_interleaved_instruction)
            "single" -> stringResource(R.string.grammar_fsrs_single_instruction)
            else -> loaded.instruction
        }

        val layout = LocalResponsiveLayout.current
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().responsiveWidth(),
            contentPadding = PaddingValues(layout.screenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.grammar_item_progress_fmt, currentIndex + 1, loaded.items.size),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = if (loaded.fsrsMode == "interleaved") {
                                    stringResource(R.string.grammar_fsrs_topic_badge_fmt, activeTopicId)
                                } else {
                                    stringResource(when (item.type) {
                                        GrammarItemType.MCQ -> R.string.loc_learning_type_mcq
                                        GrammarItemType.TRUE_FALSE -> R.string.loc_learning_type_tf
                                        GrammarItemType.MATCH -> R.string.loc_learning_type_match
                                        GrammarItemType.GAP_FILL -> R.string.loc_learning_fill_blank
                                        GrammarItemType.TRANSFORM -> R.string.loc_learning_type_rewrite
                                        GrammarItemType.ORDER_WORDS -> R.string.loc_learning_type_order
                                        GrammarItemType.ERROR_CORRECTION -> R.string.loc_learning_type_correction
                                        GrammarItemType.FREE_WRITE -> R.string.grammar_stage_write_title
                                    })
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (currentIndex + 1).toFloat() / loaded.items.size },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (shownInstruction.isNotBlank()) {
                        Text(
                            shownInstruction,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (activeKeyPointsMd.isNotBlank() && (loaded.fsrsMode == "interleaved" || currentIndex == 0)) {
                item {
                    AppCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.grammar_fsrs_refresher), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            GrammarMarkdownSection(markdown = activeKeyPointsMd)
                        }
                    }
                }
            }

            item {
                AppCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(item.prompt, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        item.cue?.takeIf { it.isNotBlank() }?.let { cue ->
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.grammar_cue_fmt, cue),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        when (item.type) {
                            GrammarItemType.MCQ -> {
                                item.options.forEach { option ->
                                    val selected = textAnswer == option
                                    Surface(
                                        onClick = { if (lastGrade == null) textAnswer = option },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = option,
                                            modifier = Modifier.padding(14.dp),
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    }
                                }
                            }

                            GrammarItemType.TRUE_FALSE -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    listOf(
                                        stringResource(R.string.grammar_true_label) to "true",
                                        stringResource(R.string.grammar_false_label) to "false",
                                    ).forEach { (label, value) ->
                                        val selected = textAnswer == value
                                        Surface(
                                            onClick = { if (lastGrade == null) textAnswer = value },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                            border = BorderStroke(
                                                1.5.dp,
                                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            ),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(vertical = 14.dp, horizontal = 12.dp),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                if (selected) {
                                                    Icon(
                                                        Icons.Filled.CheckCircle,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                                Text(
                                                    text = label,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            GrammarItemType.MATCH -> {
                                Text(
                                    stringResource(R.string.grammar_match_instruction),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    item.pairs.forEach { (left, _) ->
                                        val pairedRight = matchedPairs[left]
                                        FilterChip(
                                            selected = selectedLeft == left || pairedRight != null,
                                            onClick = {
                                                if (lastGrade != null) return@FilterChip
                                                if (pairedRight != null) {
                                                    matchedPairs.remove(left)
                                                } else {
                                                    selectedLeft = if (selectedLeft == left) null else left
                                                }
                                            },
                                            label = { Text(if (pairedRight != null) "$left → $pairedRight" else left) },
                                        )
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    shuffledRightOptions.forEach { right ->
                                        val alreadyUsed = matchedPairs.values.contains(right)
                                        OutlinedButton(
                                            enabled = !alreadyUsed && selectedLeft != null && lastGrade == null,
                                            onClick = {
                                                val left = selectedLeft ?: return@OutlinedButton
                                                matchedPairs[left] = right
                                                selectedLeft = null
                                            },
                                        ) {
                                            Text(right)
                                        }
                                    }
                                }
                            }

                            GrammarItemType.GAP_FILL -> {
                                blankAnswers.forEachIndexed { bIdx, value ->
                                    AssessmentKeyboard {
                                        OutlinedTextField(
                                            value = value,
                                            onValueChange = { if (lastGrade == null) blankAnswers[bIdx] = it },
                                            label = {
                                                Text(
                                                    text = stringResource(R.string.grammar_blank_fmt, bIdx + 1),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = item.id)
                                                .onFocusChanged { if (it.isFocused) activeBlankIndex = bIdx },
                                        )
                                    }
                                }
                                ApostropheHelperBar(
                                    enabled = lastGrade == null,
                                    onInsert = { ch ->
                                        if (blankAnswers.isNotEmpty()) {
                                            val idx = activeBlankIndex.coerceIn(0, blankAnswers.lastIndex)
                                            blankAnswers[idx] = blankAnswers[idx] + ch
                                        }
                                    },
                                )
                            }

                            GrammarItemType.TRANSFORM,
                            GrammarItemType.ERROR_CORRECTION -> {
                                if (item.type == GrammarItemType.ERROR_CORRECTION) {
                                    Text(stringResource(R.string.grammar_error_full_sentence_instruction),
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                                AssessmentKeyboard {
                                    OutlinedTextField(
                                        value = textAnswer,
                                        onValueChange = { if (currentQuestion() && lastGrade == null) textAnswer = it },
                                        label = {
                                            Text(
                                                text = stringResource(R.string.grammar_your_corrected_sentence),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                        minLines = if (item.type == GrammarItemType.ERROR_CORRECTION) 2 else 1,
                                        modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = item.id),
                                    )
                                }
                                if (item.type == GrammarItemType.TRANSFORM) {
                                    ApostropheHelperBar(
                                        enabled = lastGrade == null,
                                        onInsert = { ch -> if (currentQuestion() && lastGrade == null) textAnswer += ch },
                                    )
                                }
                            }

                            GrammarItemType.ORDER_WORDS -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    val built = GrammarGrader.renderOrderedTokens(item.tokens, orderedTokens).orEmpty()
                                    Text(
                                        text = built.ifBlank { stringResource(R.string.grammar_order_words_hint) },
                                        modifier = Modifier.padding(12.dp),
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    item.tokens.forEachIndexed { tIdx, token ->
                                        val used = tIdx in orderedTokens
                                        FilterChip(
                                            selected = used,
                                            onClick = {
                                                if (!currentQuestion() || lastGrade != null) return@FilterChip
                                                if (tIdx in orderedTokens) orderedTokens.remove(tIdx) else orderedTokens.add(tIdx)
                                                textAnswer = GrammarGrader.renderOrderedTokens(item.tokens, orderedTokens).orEmpty()
                                            },
                                            label = { Text(token) },
                                        )
                                    }
                                }
                            }

                            GrammarItemType.FREE_WRITE -> {
                                AssessmentKeyboard {
                                    OutlinedTextField(keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                        value = textAnswer,
                                        onValueChange = { if (currentQuestion() && lastGrade == null) textAnswer = it },
                                        placeholder = {
                                            Text(
                                                text = stringResource(R.string.grammar_write_response_fmt, item.minWords),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        },
                                        minLines = 4,
                                        modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 100.dp, triggerKey = item.id),
                                    )
                                }
                                val currentWords = if (analysisFits())
                                    textAnswer.trim().split(Regex("\\s+")).count { it.isNotEmpty() } else null
                                if (currentWords != null) {
                                    Text(
                                        stringResource(R.string.grammar_free_write_status_fmt, currentWords, item.minWords),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                item.rubric.forEachIndexed { rIdx, criterion ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = rubricChecks[rIdx] == true,
                                            onCheckedChange = { rubricChecks[rIdx] = it },
                                        )
                                        Text(criterion, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(onClick = { showModelAnswer = !showModelAnswer }) {
                                        Text(
                                            stringResource(
                                                if (showModelAnswer) R.string.grammar_hide_model_answer else R.string.grammar_show_model_answer,
                                            ),
                                        )
                                    }
                                    OutlinedButton(
                                        enabled = currentWords != null && currentWords >= 3 && !coachLoading,
                                        onClick = {
                                            if (!currentQuestion() || coachLoading || !analysisFits()) return@OutlinedButton
                                            val capturedText = textAnswer
                                            if (!GrammarExerciseAnalysisBudget.fitsSubmitted(capturedText) ||
                                                capturedText.trim().split(Regex("\\s+")).count { it.isNotEmpty() } < 3) return@OutlinedButton
                                            coachLoading = true
                                            scope.launch {
                                                val result = SupabaseSyncClient.offlineStudyFeedback(
                                                    action = "grammar_write_coach",
                                                    headword = loaded.title,
                                                    targetLang = "en",
                                                    baseLang = appLanguage,
                                                    pos = null,
                                                    translations = emptyList(),
                                                    example = item.prompt,
                                                    learnerLevel = loaded.levelId,
                                                    learnerGoal = "grammar",
                                                    userInput = capturedText,
                                                    grammarTopicId = activeTopicId,
                                                    grammarRule = activeKeyPointsMd,
                                                    rubric = item.rubric,
                                                    modelAnswer = item.modelAnswers.firstOrNull(),
                                                )
                                                currentCoroutineContext().ensureActive()
                                                if (currentQuestion() && GrammarExerciseAnalysisBudget.fitsSubmitted(textAnswer) &&
                                                    textAnswer == capturedText) coachResponse = result
                                                coachLoading = false
                                            }
                                        },
                                    ) {
                                        if (coachLoading) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }
                                        Text(
                                            " " + stringResource(
                                                if (coachLoading) R.string.grammar_asking_ai_coach else R.string.grammar_check_writing_offline,
                                            ),
                                        )
                                    }
                                }
                                if (showModelAnswer && item.modelAnswers.isNotEmpty()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Text(
                                            item.modelAnswers.first(),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    }
                                }
                                coachResponse?.takeIf { analysisFits() }?.let { coach ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(coach.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                            Text(coach.text, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }

                        if (lastGrade == null && !analysisFits()) {
                            Text(stringResource(R.string.sentence_check_too_long),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }

                        if (lastGrade == null && item.type.isAutoGraded) {
                            val selectedConf = confidenceByIndex[currentIndex]
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.grammar_confidence_short),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                                listOf(
                                    "certain" to R.string.grammar_conf_certain,
                                    "unsure" to R.string.grammar_conf_unsure,
                                    "guessed" to R.string.grammar_conf_guessed,
                                ).forEach { (key, resId) ->
                                    FilterChip(
                                        selected = selectedConf == key,
                                        onClick = {
                                            if (selectedConf == key) {
                                                confidenceByIndex.remove(currentIndex)
                                            } else {
                                                confidenceByIndex[currentIndex] = key
                                            }
                                        },
                                        label = { Text(stringResource(resId), style = MaterialTheme.typography.labelSmall) },
                                    )
                                }
                            }
                        }

                        if (hintTier > 0) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.grammar_hint_fmt, hintTier, GrammarGrader.hint(item, hintTier)),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }

                        lastGrade?.let { res ->
                            val currentConf = confidenceByIndex[currentIndex]
                            Surface(
                                color = if (res.isCorrect) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(
                                            if (res.isCorrect) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                                            contentDescription = null,
                                        )
                                        Text(
                                            if (res.isCorrect) {
                                                stringResource(R.string.grammar_correct_excl)
                                            } else {
                                                stringResource(R.string.grammar_expected_fmt, res.expectedDisplay)
                                            },
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    if (item.type == GrammarItemType.ERROR_CORRECTION && !item.error.isNullOrBlank()) {
                                        Text(
                                            stringResource(R.string.grammar_error_word_fmt, item.error),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    res.feedback?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (res.isCorrect && currentConf == "guessed") {
                                        Text(
                                            stringResource(R.string.grammar_conf_guessed_tip),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    } else if (!res.isCorrect && currentConf == "certain") {
                                        Text(
                                            stringResource(R.string.grammar_conf_certain_miss_tip),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (lastGrade == null && hintTier < 2) {
                                OutlinedButton(
                                    onClick = { hintTier += 1 },
                                ) {
                                    Icon(Icons.Filled.Lightbulb, contentDescription = null)
                                    Text(
                                        " " + stringResource(
                                            if (hintTier == 0) R.string.grammar_hint_btn else R.string.grammar_more_help_btn,
                                        ),
                                    )
                                }
                            }

                            if (lastGrade == null) {
                                val canCheck = canCheckAnswer()
                                Button(
                                    enabled = canCheck,
                                    onClick = {
                                        if (!currentQuestion() || lastGrade != null || !canCheckAnswer()) return@Button
                                        val exactText = if (item.type == GrammarItemType.ORDER_WORDS) {
                                            if (!GrammarGrader.isCompleteOrder(item, orderedTokens)) return@Button
                                            GrammarGrader.renderOrderedTokens(item.tokens, orderedTokens) ?: return@Button
                                        } else textAnswer
                                        if (item.type == GrammarItemType.ERROR_CORRECTION &&
                                            (exactText.isBlank() || exactText.trim() == item.prompt.trim())) return@Button
                                        if (!GrammarExerciseAnalysisBudget.fitsAnalysis(item.type, exactText, blankAnswers, matchedPairs)) return@Button
                                        val submitted = buildSubmittedAnswer(item, exactText, blankAnswers, matchedPairs)
                                        if (!GrammarExerciseAnalysisBudget.fitsSubmitted(submitted)) return@Button
                                        submittedByIndex[currentIndex] = submitted
                                        val res = GrammarGrader.grade(
                                            item = item,
                                            textInput = exactText,
                                            blankInputs = blankAnswers.toList(),
                                            pairInputs = matchedPairs.entries.map { it.key to it.value },
                                        )
                                        lastGrade = res
                                        if (item.type.isAutoGraded) {
                                            gradedItems[currentIndex] = res.isCorrect
                                            if (!res.isCorrect) {
                                                missedByIndex[currentIndex] = item.targets ?: activeTopicId
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        stringResource(
                                            if (item.type == GrammarItemType.FREE_WRITE) {
                                                R.string.grammar_self_check_btn
                                            } else {
                                                R.string.grammar_check_btn
                                            },
                                        ),
                                    )
                                }
                            } else {
                                Button(
                                    enabled = !completionPending,
                                    onClick = {
                                        if (!currentQuestion() || lastGrade == null) return@Button
                                        if (item.type.isAutoGraded && lastGrade?.isCorrect == false) {
                                            val conf = confidenceByIndex[currentIndex]
                                            val submitted = submittedByIndex[currentIndex] ?: return@Button
                                            val actualText = GrammarExerciseAnalysisBudget.diagnosticActualText(submitted, conf) ?: return@Button
                                            mistakes[currentIndex] = UserDataRepository.GrammarExerciseMistake(
                                                itemId = item.id, target = item.targets ?: activeTopicId,
                                                expectedText = lastGrade?.expectedDisplay.orEmpty(),
                                                actualText = actualText,
                                            )
                                        }
                                        if (currentIndex + 1 < loaded.items.size) {
                                            currentIndex++
                                        } else {
                                            val captured = attempt
                                            val evidence = if (submittedByIndex.values.all(GrammarExerciseAnalysisBudget::fitsSubmitted) &&
                                                mistakes.values.all { GrammarExerciseAnalysisBudget.fitsDiagnostic(it.actualText) }) {
                                                grammarCompletionEvidence(
                                                    loaded, gradedItems.toMap(), missedByIndex.values.distinct(),
                                                    mistakes.values.toList(),
                                                )
                                            } else null
                                            if (captured == null || evidence == null || !captured.isActive()) {
                                                completionOutcome = UserDataRepository.GrammarExerciseOutcome.Denied
                                                finished = true
                                            } else {
                                                completionPending = true
                                                scope.launch {
                                                    val result = userData.recordOwnedGrammarExercise(captured, evidence)
                                                    currentCoroutineContext().ensureActive()
                                                    if (captured.isActive() && currentGeneration()) {
                                                        var published = false
                                                        userData.withCurrentLearnOwnerReceipt(captured.receipt) {
                                                            if (captured.isActive() && currentGeneration()) {
                                                                val committed = result as? UserDataRepository.GrammarExerciseOutcome.Committed
                                                                completionOutcome = if (committed != null && committed.attemptId != captured.id)
                                                                    UserDataRepository.GrammarExerciseOutcome.Unknown else result
                                                                finished = true
                                                                published = true
                                                            }
                                                        }
                                                        if (!published) { retired = true; captured.revoke() }
                                                    }
                                                    completionPending = false
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        stringResource(
                                            if (currentIndex + 1 < loaded.items.size) {
                                                R.string.grammar_next_btn
                                            } else {
                                                R.string.grammar_finish_btn
                                            },
                                        ),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApostropheHelperBar(enabled: Boolean, onInsert: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf("'", "n't", "'m", "'re", "'s", "'ve", "?").forEach { chip ->
            OutlinedButton(
                enabled = enabled,
                onClick = { onInsert(chip) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(chip, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** An untested modality is null; an assessed zero is genuinely zero. */
internal fun grammarModalityRatio(indices: List<Int>, graded: Map<Int, Boolean>): Double? =
    if (indices.isEmpty() || indices.any { it !in graded }) null
    else indices.count { graded[it] == true }.toDouble() / indices.size

private fun grammarCompletionEvidence(
    loaded: LoadedGrammarSession,
    graded: Map<Int, Boolean>,
    missed: List<String>,
    mistakes: List<UserDataRepository.GrammarExerciseMistake>,
): UserDataRepository.GrammarExerciseEvidence? {
    val auto = loaded.items.indices.filter { loaded.items[it].type.isAutoGraded }
    if (auto.any { it !in graded }) return null
    val receptive = auto.filter { loaded.items[it].type.isReceptive }
    val productive = auto.filter { !loaded.items[it].type.isReceptive }
    return UserDataRepository.GrammarExerciseEvidence(
        scope = loaded.testScope, targetId = loaded.targetId, unitId = loaded.unitId,
        levelId = loaded.levelId, practiceStage = loaded.practiceStageIndex,
        correct = auto.count { graded[it] == true }, total = auto.size, passMark = loaded.passMark,
        receptive = grammarModalityRatio(receptive, graded), productive = grammarModalityRatio(productive, graded),
        freeWrite = auto.isEmpty() || loaded.practiceStageIndex == 3,
        missedTargets = missed, mistakes = mistakes,
    ).takeIf { it.isValid() }
}

private suspend fun loadSession(
    grammar: GrammarRepository,
    scopeType: String,
    targetId: String,
    shuffleSeed: Int,
): LoadedGrammarSession? {
    fun maybeShuffle(items: List<GrammarItem>): List<GrammarItem> =
        if (shuffleSeed == 0) items else items.shuffled(java.util.Random(shuffleSeed.toLong()))

    return when (scopeType) {
        "practice" -> {
            val parts = targetId.split("-")
            val topicId = if (parts.size >= 3) parts.take(3).joinToString("-") else targetId
            val topic = grammar.loadTopic(topicId) ?: return null
            val idx = topic.practice.indexOfFirst { it.id == targetId }
            if (idx !in 0..3) return null
            val ex = topic.practice.getOrNull(idx) ?: return null
            val mastery = grammarMasteryTarget(topic, topicId)?.takeIf {
                ex.topicId == it && grammarPracticeMayNavigateToMastery(scopeType, targetId, it) &&
                    topic.practice.count { practice -> practice.id == targetId } == 1
            }
            LoadedGrammarSession(
                title = "${topic.index.title} · ${ex.stage.uppercase()}",
                instruction = ex.instruction,
                isTest = false,
                testScope = "practice",
                targetId = topic.index.id,
                unitId = topic.index.unitId,
                levelId = topic.index.level,
                passMark = 0.75,
                keyPointsMd = topic.sections["Key Points"].orEmpty(),
                practiceStageIndex = idx,
                masteryTarget = mastery,
                items = maybeShuffle(ex.items),
            )
        }
        "topic_test" -> {
            val topic = grammar.loadTopic(targetId) ?: return null
            val test = topic.test ?: return null
            if (grammarMasteryTarget(topic, targetId) != targetId) return null
            LoadedGrammarSession(
                title = "${topic.index.title} · Topic Test",
                instruction = test.instruction,
                isTest = true,
                testScope = "topic",
                targetId = topic.index.id,
                unitId = topic.index.unitId,
                levelId = topic.index.level,
                passMark = test.passMark,
                remediationMd = topic.sections["Remediation and Review"].orEmpty(),
                items = maybeShuffle(test.items),
            )
        }
        "unit_review" -> {
            val unit = grammar.loadUnit(targetId) ?: return null
            val review = unit.review ?: return null
            LoadedGrammarSession(
                title = "${unit.index.id} · Unit Review",
                instruction = review.instruction,
                isTest = false,
                testScope = "unit_review",
                targetId = unit.index.id,
                unitId = unit.index.id,
                levelId = unit.index.level,
                passMark = 0.75,
                items = maybeShuffle(review.items),
            )
        }
        "unit_test" -> {
            val unit = grammar.loadUnit(targetId) ?: return null
            val test = unit.unitTest ?: return null
            LoadedGrammarSession(
                title = "${unit.index.id} · Unit Test",
                instruction = test.instruction,
                isTest = true,
                testScope = "unit",
                targetId = unit.index.id,
                unitId = unit.index.id,
                levelId = unit.index.level,
                passMark = test.passMark,
                items = maybeShuffle(test.items),
            )
        }
        "level_test" -> {
            val test = grammar.loadLevelTest(targetId) ?: return null
            LoadedGrammarSession(
                title = "$targetId Level Exit Test",
                instruction = test.instruction,
                isTest = true,
                testScope = "level",
                targetId = targetId,
                unitId = targetId,
                levelId = targetId,
                passMark = test.passMark,
                items = maybeShuffle(test.items),
            )
        }
        // Personalized FSRS must use an admitted learner-specific source and writer.
        "fsrs_review" -> null
        else -> null
    }
}
