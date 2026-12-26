package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import com.shohlabs.langlearn.ui.responsive.AdaptiveButtonPair
import com.shohlabs.langlearn.ui.responsive.AssistChip
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.ResponsiveContentBox
import com.shohlabs.langlearn.ui.responsive.TextButton
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.GrammarRoadmapTopicProgress
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.GrammarTopicDetail
import com.shohlabs.langlearn.ui.components.AppCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.FileNotFoundException
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GrammarTopicLessonScreen(
    topicId: String,
    initialStep: Int = 0,
    grammar: GrammarRepository,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    onOpenExercise: (scope: String, targetId: String) -> Unit,
    onOpenTopic: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    onReopen: ((Int) -> Boolean)? = null,
) {
    val assessmentMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = null)
    // One route mount may attempt capture once; a mode/profile/store transition
    // must not remint a replacement while this old screen is still present.
    var captureAttempted by remember(topicId, grammar, userData, settings) { mutableStateOf(false) }
    var stageRetired by remember(topicId, grammar, userData, settings) { mutableStateOf(false) }
    var stageVisit by remember(topicId, grammar, userData, settings) {
        mutableStateOf<UserDataRepository.GrammarLessonStageVisit?>(null)
    }
    var acceptedTicket by remember(topicId, grammar, userData, settings) { mutableStateOf<Any?>(null) }
    var lookupWord by remember(topicId, grammar, userData, settings) { mutableStateOf<GrammarLookupModal?>(null) }
    fun revokeStageVisit() {
        stageRetired = true
        stageVisit?.revoke()
        lookupWord?.revoke()
        acceptedTicket = null
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val escapeGate = remember(topicId, grammar, userData, settings, lifecycle) { GrammarRouteEscapeGate() }
    var backTicket by remember(escapeGate) { mutableStateOf<Any?>(null) }
    var resumed by remember(escapeGate) { mutableStateOf(false) }
    DisposableEffect(escapeGate, lifecycle) {
        fun mountEscape() {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && backTicket == null) {
                backTicket = escapeGate.mount()
                resumed = true
            }
        }
        fun retireEscape() {
            escapeGate.retire()
            backTicket = null
            resumed = false
            revokeStageVisit()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mountEscape()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> retireEscape()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mountEscape()
        onDispose {
            lifecycle.removeObserver(observer)
            retireEscape()
        }
    }
    val renderedBackTicket = backTicket
    fun closeCurrentRoute(rendered: Any?, closeRead: () -> Unit = {}) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || !escapeGate.consume(rendered)) return
        backTicket = null
        resumed = false
        revokeStageVisit()
        closeRead()
        onBack()
    }
    if (assessmentMode?.partner != com.shohlabs.langlearn.domain.model.Language.ENGLISH) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (assessmentMode != null) Text(stringResource(R.string.loc_learning_ru_grammar_unavailable))
            TextButton(onClick = { closeCurrentRoute(renderedBackTicket) }) { Text(stringResource(R.string.back)) }
        }
        BackHandler(enabled = renderedBackTicket != null) { closeCurrentRoute(renderedBackTicket) }
        return
    }
    val lessonSteps = listOf(
        stringResource(R.string.grammar_step_discover),
        stringResource(R.string.grammar_step_meaning),
        stringResource(R.string.grammar_step_form),
        stringResource(R.string.grammar_step_notes),
    )
    val reads = remember(topicId, grammar, assessmentMode, userData) {
        GrammarTopicReadController<GrammarTopicDetail>()
    }
    val read by key(reads) { reads.state.collectAsStateWithLifecycle() }
    val currentRead = read
    val loaded = when (currentRead) {
        is GrammarTopicRead.Ready -> currentRead
        else -> null
    }
    val topic = loaded?.detail
    val ownerObserved by remember(settings) {
        settings.generalLearningOwnership.map { true to it }
    }.collectAsStateWithLifecycle(initialValue = false to null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    DisposableEffect(reads) {
        onDispose {
            revokeStageVisit()
            reads.close()
        }
    }
    LaunchedEffect(ownerObserved.second, frame) {
        val visit = stageVisit ?: return@LaunchedEffect
        if (ownerObserved.second != visit.receipt.settingsOwner || !frame.allows(visit.receipt.settingsOwner))
            revokeStageVisit()
    }
    LaunchedEffect(reads, currentRead.ticket, ownerObserved.first, resumed) {
        if (currentRead !is GrammarTopicRead.Loading || !ownerObserved.first || !resumed)
            return@LaunchedEffect
        if (!captureAttempted && !stageRetired) {
            captureAttempted = true
            val expected = ownerObserved.second
            if (expected != null && expected.mode == assessmentMode && frame.allows(expected)) {
                val receipt = userData.captureLearnOwnerReceipt(expected)
                currentCoroutineContext().ensureActive()
                if (receipt != null && !stageRetired && resumed && ownerObserved.second == expected && frame.allows(expected)) {
                    stageVisit = UserDataRepository.GrammarLessonStageVisit(receipt, topicId)
                }
            }
        }
        val visit = stageVisit
        var started = false
        if (visit != null && resumed) {
            userData.withCurrentLearnOwnerReceipt(visit.receipt) {
                if (resumed && reads.state.value === currentRead) started = visit.startRead(currentRead.ticket)
            }
        }
        // The lesson remains readable even when learner storage cannot be admitted.
        reads.load(currentRead) { grammar.loadTopic(topicId) }
        val ready = reads.state.value as? GrammarTopicRead.Ready<GrammarTopicDetail> ?: return@LaunchedEffect
        if (started && visit != null) {
            userData.withCurrentLearnOwnerReceipt(visit.receipt) {
                if (resumed && reads.canAward(ready) && visit.acceptRead(ready.ticket, ready.detail)) {
                    acceptedTicket = ready.ticket
                }
            }
        }
    }
    // An opaque signal from the same physical store avoids loading the entire
    // historical test journal. The displayed badge uses the same earned-only
    // projection as the roadmap; raw legacy testedOut rows remain untouched.
    val progressSignal by remember(userData) { userData.observeGrammarRoadmapInvalidations() }
        .collectAsStateWithLifecycle(initialValue = null)
    val visibleVisit = stageVisit?.takeIf {
        !stageRetired && resumed && acceptedTicket === loaded?.ticket && acceptedTicket != null &&
            ownerObserved.second == it.receipt.settingsOwner && frame.allows(it.receipt.settingsOwner)
    }
    val latestProgressSignal by rememberUpdatedState(progressSignal)
    val latestVisibleVisit by rememberUpdatedState(visibleVisit)
    var admittedProgress by remember(reads, visibleVisit, acceptedTicket, progressSignal) {
        mutableStateOf<GrammarRoadmapTopicProgress?>(null)
    }
    LaunchedEffect(visibleVisit, acceptedTicket, progressSignal) {
        val visit = visibleVisit ?: return@LaunchedEffect
        val ticket = acceptedTicket ?: return@LaunchedEffect
        val signal = progressSignal ?: return@LaunchedEffect
        if (signal.storeWitness !== visit.receipt.mountedStore.witness) return@LaunchedEffect
        userData.withCurrentGrammarLessonBadge(visit, ticket, topicId, signal) { row ->
            if (resumed && acceptedTicket === ticket && reads.state.value === loaded &&
                latestProgressSignal === signal && latestVisibleVisit === visit) admittedProgress = row
        }
    }
    val topicProgress = admittedProgress.takeIf { visibleVisit != null &&
        progressSignal?.storeWitness === visibleVisit.receipt.mountedStore.witness &&
        userData.currentLearnStoreWitness() === visibleVisit.receipt.mountedStore.witness &&
        settings.practicePresentation.value === frame }

    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle(initialValue = "en")
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)

    var stepIndex by rememberSaveable(topicId, initialStep) { mutableIntStateOf(initialStep.coerceIn(0, 3)) }

    var stepRevision by remember(reads) { mutableStateOf(Any()) }
    fun chooseStep(next: Int) {
        if (next != stepIndex) {
            stageVisit?.retireStage()
            lookupWord?.revoke()
            stepRevision = Any()
            stepIndex = next.coerceIn(0, 3)
        }
    }
    BackHandler(enabled = lookupWord == null && renderedBackTicket != null) {
        closeCurrentRoute(renderedBackTicket) { reads.close() }
    }

    val renderedStep = stepIndex
    val renderedRevision = stepRevision
    val renderedLookupFrame = frame
    // Both the public word tap and any private Save & Learn authority are
    // bound to the exact original presented read, step, route and frame.
    // A later composition cannot re-admit this same modal.
    fun openLookup(word: String) {
        val ready = loaded ?: return
        val visit = visibleVisit
        fun currentReadableRoute(): Boolean =
            resumed && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                escapeGate.isCurrent(renderedBackTicket) && reads.canAward(ready) &&
                stepRevision === renderedRevision && stepIndex == renderedStep &&
                frame === renderedLookupFrame && settings.practicePresentation.value === renderedLookupFrame
        if (!currentReadableRoute() || lookupWord != null) return
        lookupWord = GrammarLookupModal(word) {
            currentReadableRoute() && !stageRetired && visit != null && stageVisit === visit &&
                acceptedTicket === ready.ticket && ownerObserved.second == visit.receipt.settingsOwner &&
                renderedLookupFrame.allows(visit.receipt.settingsOwner)
        }
    }
    val scope = rememberCoroutineScope()
    val canNavigate = visibleVisit != null && renderedBackTicket != null
    // A pause permanently retires the old stage receipt. Recovery is an explicit
    // route replacement, never a new receipt or replay inside this retired visit.
    var reopenOperation by remember(escapeGate) { mutableStateOf<Any?>(null) }
    var reopenRequiresBack by remember(escapeGate) { mutableStateOf(false) }
    val recoveryReceipt = stageVisit?.receipt
    val showRecovery = stageRetired && !canNavigate && topic != null && resumed &&
        renderedBackTicket != null && lookupWord == null
    val canReopen = onReopen != null && !reopenRequiresBack &&
        recoveryReceipt != null && ownerObserved.second == recoveryReceipt.settingsOwner &&
        frame === settings.practicePresentation.value && frame.allows(recoveryReceipt.settingsOwner)
    fun reopenLesson() {
        val receipt = recoveryReceipt ?: return
        val dispatch = onReopen ?: return
        if (!showRecovery || !canReopen || reopenOperation != null ||
            !escapeGate.isCurrent(renderedBackTicket)) return
        val token = Any()
        reopenOperation = token
        fun current(): Boolean = reopenOperation === token && stageRetired && resumed && lookupWord == null &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            escapeGate.isCurrent(renderedBackTicket) && stepRevision === renderedRevision && stepIndex == renderedStep &&
            ownerObserved.second == receipt.settingsOwner && frame === settings.practicePresentation.value &&
            frame.allows(receipt.settingsOwner)
        scope.launch {
            try {
                var dispatched = false
                userData.withCurrentLearnOwnerReceipt(receipt) {
                    if (current()) {
                        dispatched = escapeGate.dispatchReopen(renderedBackTicket) { dispatch(renderedStep) }
                    }
                }
                if (!dispatched && current()) reopenRequiresBack = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (current()) reopenRequiresBack = true
            } finally {
                if (reopenOperation === token) reopenOperation = null
            }
        }
    }
    fun navigateFromRead(kind: UserDataRepository.GrammarLessonNavigationKind, target: String) {
        val visit = visibleVisit ?: return
        val ready = loaded ?: return
        fun currentRenderedRoute(): Boolean =
            resumed && !stageRetired && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                escapeGate.isCurrent(renderedBackTicket) && stageVisit === visit &&
                acceptedTicket === ready.ticket && reads.canAward(ready) &&
                stepRevision === renderedRevision && stepIndex == renderedStep &&
                ownerObserved.second == visit.receipt.settingsOwner && frame.allows(visit.receipt.settingsOwner)
        if (!currentRenderedRoute()) return
        val navigation = visit.beginNavigation(ready.ticket, ready.detail, kind, target) ?: return
        scope.launch {
            try {
                userData.withCurrentGrammarLessonNavigation(navigation, ::currentRenderedRoute) { action ->
                    // No successful old event may navigate after either fence
                    // releases. Consume the current route escape while still
                    // synchronous, revoke its learning visit, and dispatch.
                    check(escapeGate.consume(renderedBackTicket))
                    backTicket = null
                    resumed = false
                    revokeStageVisit()
                    when (action.kind) {
                        UserDataRepository.GrammarLessonNavigationKind.TOPIC -> onOpenTopic(action.target)
                        UserDataRepository.GrammarLessonNavigationKind.PRACTICE -> onOpenExercise("practice", action.target)
                        UserDataRepository.GrammarLessonNavigationKind.TOPIC_TEST -> onOpenExercise("topic_test", action.target)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* fail closed; no successor navigation or false success */ }
        }
    }
    LaunchedEffect(reads, loaded?.ticket, visibleVisit, acceptedTicket, renderedRevision) {
        val visit = visibleVisit ?: return@LaunchedEffect
        val ready = loaded ?: return@LaunchedEffect
        if (!reads.canAward(ready) || acceptedTicket !== ready.ticket ||
            stepRevision !== renderedRevision || stepIndex != renderedStep || stageRetired)
            return@LaunchedEffect
        currentCoroutineContext().ensureActive()
        val operation = visit.begin(ready.ticket, ready.detail, renderedStep) ?: return@LaunchedEffect
        // No optimistic success, grade, reward or auto-retry. A lost ACK is
        // consumed; any subsequent fresh screen reads actual durable storage.
        userData.recordOwnedGrammarLessonStage(operation)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            topic?.index?.title ?: topicId,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val loadedTopic = topic
                        if (loadedTopic != null) {
                            val subtitle = "${loadedTopic.index.level} · ${loadedTopic.index.unitId}"
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { closeCurrentRoute(renderedBackTicket) { reads.close() } }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        bottomBar = {
            val detail = topic
            if (showRecovery) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        ResponsiveContentBox {
                            Column(
                                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(stringResource(if (canReopen) R.string.grammar_topic_reopen_detail
                                    else R.string.grammar_topic_reopen_back_detail), style = MaterialTheme.typography.bodySmall)
                                Button(
                                    enabled = reopenOperation == null,
                                    onClick = {
                                        if (canReopen) reopenLesson()
                                        else closeCurrentRoute(renderedBackTicket) { reads.close() }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(if (canReopen) R.string.grammar_topic_reopen
                                        else R.string.back))
                                }
                            }
                        }
                    }
                }
            } else if (stepIndex == lessonSteps.lastIndex && detail != null &&
                grammarMasteryTarget(detail, topicId) == topicId
            ) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        ResponsiveContentBox {
                            Column(
                                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Button(
                                    enabled = canNavigate,
                                    onClick = { navigateFromRead(UserDataRepository.GrammarLessonNavigationKind.TOPIC_TEST, detail.index.id) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(if (topicProgress?.passed == true) R.string.grammar_retake_mastery_test
                                        else R.string.grammar_take_mastery_test))
                                }
                                if (!canNavigate) Text(stringResource(R.string.grammar_owned_review_unavailable),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        val detail = topic
        if (currentRead is GrammarTopicRead.Loading) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.grammar_loading_lesson), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }
        if (currentRead is GrammarTopicRead.Unavailable) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.grammar_topic_read_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { reads.retry(currentRead) }) {
                    Text(stringResource(R.string.grammar_topic_retry))
                }
            }
            return@Scaffold
        }
        if (detail == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.grammar_not_found), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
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
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(lessonSteps) { idx, label ->
                        FilterChip(
                            selected = idx == stepIndex,
                            onClick = { chooseStep(idx) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            if (detail.index.canDo.isNotBlank() || detail.index.objectives.isNotEmpty()) {
                item {
                    AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (detail.index.canDo.isNotBlank()) {
                                Text(stringResource(R.string.grammar_can_do_goal), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Text(detail.index.canDo, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (detail.index.objectives.isNotEmpty()) {
                                Text(stringResource(R.string.grammar_objectives_title), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                detail.index.objectives.forEach { obj ->
                                    Text("• $obj", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }

            if (detail.index.prerequisites.isNotEmpty() || detail.index.recycles.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (detail.index.prerequisites.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    stringResource(R.string.grammar_prerequisites_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                                detail.index.prerequisites.forEach { preId ->
                                    if (canNavigate) {
                                        AssistChip(onClick = { navigateFromRead(UserDataRepository.GrammarLessonNavigationKind.TOPIC, preId) }, label = { Text(preId) })
                                    } else Text(preId, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        if (detail.index.recycles.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    stringResource(R.string.grammar_recycles_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                                detail.index.recycles.forEach { recId ->
                                    if (canNavigate) {
                                        AssistChip(onClick = { navigateFromRead(UserDataRepository.GrammarLessonNavigationKind.TOPIC, recId) }, label = { Text(recId) })
                                    } else Text(recId, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }

            when (stepIndex) {
                0 -> {
                    item {
                        AppCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(stringResource(R.string.grammar_guided_discovery), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    stringResource(R.string.grammar_tap_word_tip),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                GrammarMarkdownSection(
                                    markdown = detail.sections["Discover"].orEmpty(),
                                    onWordTap = ::openLookup,
                                )
                            }
                        }
                    }
                }

                1 -> {
                    item {
                        AppCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(stringResource(R.string.grammar_meaning_use), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                GrammarMarkdownSection(
                                    markdown = detail.sections["Meaning and Use"].orEmpty(),
                                    onWordTap = ::openLookup,
                                )
                            }
                        }
                    }
                }

                2 -> {
                    item {
                        AppCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(stringResource(R.string.grammar_form_heading), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                GrammarMarkdownSection(
                                    markdown = detail.sections["Form"].orEmpty(),
                                    onWordTap = ::openLookup,
                                )
                            }
                        }
                    }
                    detail.sections["Spelling and Sound"]?.takeIf { it.isNotBlank() }?.let { soundMd ->
                        item {
                            AppCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(stringResource(R.string.grammar_spelling_sound), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    IpaChipRow(soundMd)
                                    GrammarMarkdownSection(markdown = soundMd)
                                }
                            }
                        }
                    }
                }

                else -> {
                    detail.sections["Learner Language Notes"]?.takeIf { it.isNotBlank() }?.let { notesMd ->
                        item {
                            AppCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(stringResource(R.string.grammar_learner_notes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    GrammarMarkdownSection(
                                        markdown = notesMd,
                                        appLanguage = appLanguage,
                                        prioritizeL1Notes = true,
                                    )
                                }
                            }
                        }
                    }
                    detail.sections["Common Mistakes"]?.takeIf { it.isNotBlank() }?.let { mistakesMd ->
                        item {
                            AppCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(stringResource(R.string.grammar_common_mistakes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    GrammarMarkdownSection(markdown = mistakesMd)
                                }
                            }
                        }
                    }
                    detail.sections["Examples"]?.takeIf { it.isNotBlank() }?.let { exMd ->
                        item {
                            AppCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(stringResource(R.string.grammar_examples_heading), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    GrammarMarkdownSection(markdown = exMd, onWordTap = ::openLookup)
                                }
                            }
                        }
                    }
                    detail.sections["Key Points"]?.takeIf { it.isNotBlank() }?.let { kpMd ->
                        item {
                            AppCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(stringResource(R.string.grammar_key_points), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    GrammarMarkdownSection(markdown = kpMd)
                                }
                            }
                        }
                    }
                    detail.sections["Remediation and Review"]?.takeIf { it.isNotBlank() }?.let { remMd ->
                        item {
                            AppCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(stringResource(R.string.grammar_remediation_guide), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    GrammarMarkdownSection(markdown = remMd)
                                }
                            }
                        }
                    }
                }
            }

            item {
                val mask = topicProgress?.lessonStageMask ?: 0
                val totalPractice = detail.practice.size
                val donePractice = (0 until totalPractice).count { (mask and (1 shl (4 + it))) != 0 }
                val stageLabels = listOf(
                    stringResource(R.string.grammar_stage_rec_title) to stringResource(R.string.grammar_stage_rec_sub),
                    stringResource(R.string.grammar_stage_ctrl_title) to stringResource(R.string.grammar_stage_ctrl_sub),
                    stringResource(R.string.grammar_stage_build_title) to stringResource(R.string.grammar_stage_build_sub),
                    stringResource(R.string.grammar_stage_write_title) to stringResource(R.string.grammar_stage_write_sub),
                )
                val successColor = LocalExtendedColors.current.success

                AppCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.grammar_practice_mastery),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            if (totalPractice > 0) {
                                Surface(
                                    color = (if (donePractice == totalPractice) successColor else MaterialTheme.colorScheme.primary).copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.grammar_practice_progress_fmt, donePractice, totalPractice),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (donePractice == totalPractice) successColor else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }

                        if (totalPractice > 0) {
                            LinearProgressIndicator(
                                progress = { donePractice.toFloat() / totalPractice.coerceAtLeast(1).toFloat() },
                                color = if (donePractice == totalPractice) successColor else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            detail.practice.forEachIndexed { idx, ex ->
                                val (stageTitle, stageSub) = stageLabels.getOrElse(idx) { "Practice ${idx + 1}" to "" }
                                val done = (mask and (1 shl (4 + idx))) != 0
                                Surface(
                                    onClick = {
                                        if (canNavigate) navigateFromRead(UserDataRepository.GrammarLessonNavigationKind.PRACTICE, ex.id)
                                    },
                                    enabled = canNavigate,
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (done) successColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer,
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                if (done) {
                                                    Icon(
                                                        Icons.Filled.Check,
                                                        contentDescription = null,
                                                        tint = successColor,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                } else {
                                                    Text(
                                                        text = "${idx + 1}",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(stageTitle, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                text = if (stageSub.isNotBlank()) "${ex.items.size} · $stageSub"
                                                else stringResource(R.string.grammar_items_count_fmt, ex.items.size),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (done) {
                                            Surface(
                                                color = successColor.copy(alpha = 0.12f),
                                                shape = RoundedCornerShape(999.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.grammar_stage_done),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = successColor,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                )
                                            }
                                        } else {
                                            Icon(
                                                Icons.Filled.ChevronRight,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (detail.test != null && grammarMasteryTarget(detail, topicId) == topicId) {
                            HorizontalDivider()
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (topicProgress?.passed == true) Icons.Filled.CheckCircle else Icons.Filled.EmojiEvents,
                                        contentDescription = null,
                                        tint = if (topicProgress?.passed == true) successColor else MaterialTheme.colorScheme.primary,
                                    )
                                    Column {
                                        Text(
                                            text = stringResource(R.string.grammar_mastery_test_title),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        val best = topicProgress?.bestScorePct ?: 0
                                        val passPct = (detail.test.passMark * 100).toInt()
                                        Text(
                                            text = if (best > 0) stringResource(R.string.grammar_mastery_pass_best_fmt, passPct, best)
                                            else stringResource(R.string.grammar_mastery_pass_fmt, passPct),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (stepIndex != lessonSteps.lastIndex) {
                                    Button(
                                        enabled = canNavigate,
                                        onClick = { navigateFromRead(UserDataRepository.GrammarLessonNavigationKind.TOPIC_TEST, detail.index.id) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            stringResource(
                                                if (topicProgress?.passed == true) R.string.grammar_retake_mastery_test
                                                else R.string.grammar_take_mastery_test,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                val mask = topicProgress?.lessonStageMask ?: 0
                val nextPractice = detail.practice.withIndex().firstOrNull { (idx, _) -> (mask and (1 shl (4 + idx))) == 0 }?.value
                    ?: detail.practice.firstOrNull()
                val showPrev = stepIndex > 0
                val showNext = stepIndex < lessonSteps.lastIndex
                val showContinuePractice = !showNext && nextPractice != null &&
                    (mask and ((1 shl detail.practice.size) - 1 shl 4)) != ((1 shl detail.practice.size) - 1 shl 4)
                if (showPrev && (showNext || showContinuePractice)) {
                    AdaptiveButtonPair(
                        spacing = 10.dp,
                        first = { mod ->
                            OutlinedButton(onClick = { chooseStep(stepIndex - 1) }, modifier = mod) {
                                Text(stringResource(R.string.grammar_prev_step))
                            }
                        },
                        second = { mod ->
                            if (showNext) {
                                Button(onClick = { chooseStep(stepIndex + 1) }, modifier = mod) {
                                    Text(stringResource(R.string.grammar_next_step))
                                }
                            } else if (nextPractice != null) {
                                Button(
                                    enabled = canNavigate,
                                    onClick = { navigateFromRead(UserDataRepository.GrammarLessonNavigationKind.PRACTICE, nextPractice.id) },
                                    modifier = mod,
                                ) {
                                    Text(stringResource(R.string.grammar_continue_practice))
                                }
                            }
                        },
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (showPrev) {
                            OutlinedButton(onClick = { chooseStep(stepIndex - 1) }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.grammar_prev_step))
                            }
                        } else if (showNext) {
                            Button(onClick = { chooseStep(stepIndex + 1) }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.grammar_next_step))
                            }
                        } else if (showContinuePractice && nextPractice != null) {
                            Button(
                                enabled = canNavigate,
                                onClick = { navigateFromRead(UserDataRepository.GrammarLessonNavigationKind.PRACTICE, nextPractice.id) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.grammar_continue_practice))
                            }
                        }
                    }
                }
            }
            // After the final explanatory stage and practice entry controls.
            // Active assessment mounts are separate routes with no ad admission.
            if (stepIndex == lessonSteps.lastIndex && lookupWord == null && resumed) {
                item(key = "ad_grammar_lesson_end") {
                    InlineBanner(AdPlacement.GRAMMAR_LESSON_END,
                        admits = { stepIndex == lessonSteps.lastIndex && lookupWord == null && resumed })
                }
            }
        }
    }

    lookupWord?.let { modal ->
        val lessonVisit = visibleVisit
        val lessonRead = loaded
        InlineWordLookupSheet(
            modal = modal,
            dictionary = dictionary,
            userData = userData,
            settings = settings,
            studyMode = studyMode,
            parentReceipt = lessonVisit?.receipt,
            parentCurrent = {
                lookupWord === modal && modal.permitsParentWrite() && lessonVisit != null && lessonRead != null &&
                    resumed && !stageRetired && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    escapeGate.isCurrent(renderedBackTicket) && stageVisit === lessonVisit &&
                    acceptedTicket === lessonRead.ticket && reads.canAward(lessonRead) &&
                    stepRevision === renderedRevision && stepIndex == renderedStep &&
                    ownerObserved.second == lessonVisit.receipt.settingsOwner &&
                    settings.practicePresentation.value === frame && frame.allows(lessonVisit.receipt.settingsOwner)
            },
            onDismiss = {
                modal.revoke()
                if (lookupWord === modal) lookupWord = null
            },
        )
    }
}

/** Read-only Back uses the exact visible route epoch, never an old retained closure. */
internal class GrammarRouteEscapeGate {
    private var ticket: Any? = null

    fun mount(): Any = Any().also { ticket = it }
    fun isCurrent(expected: Any?): Boolean = expected != null && ticket === expected
    fun retire() { ticket = null }
    fun consume(expected: Any?): Boolean {
        if (!isCurrent(expected)) return false
        retire()
        return true
    }

    // The parent validates the exact resumed NavBackStackEntry and replaces it.
    // Keep Back available if navigation failed; never retire a newer ticket.
    fun dispatchReopen(expected: Any?, dispatch: () -> Boolean): Boolean {
        if (!isCurrent(expected) || !dispatch()) return false
        consume(expected)
        return true
    }
}

internal sealed interface GrammarTopicRead<out T> {
    val ticket: Any

    class Loading(override val ticket: Any = Any()) : GrammarTopicRead<Nothing>
    class Missing(override val ticket: Any) : GrammarTopicRead<Nothing>
    class Unavailable(override val ticket: Any) : GrammarTopicRead<Nothing>
    class Ready<T>(override val ticket: Any, val detail: T) : GrammarTopicRead<T>
}

/** Owned by one mounted topic route. Calls and publication are confined to the screen's UI dispatcher. */
internal class GrammarTopicReadController<T : Any> {
    private val mutableState = MutableStateFlow<GrammarTopicRead<T>>(GrammarTopicRead.Loading())
    val state = mutableState.asStateFlow()
    private var closed = false

    fun close() {
        closed = true
    }

    fun retry(failed: GrammarTopicRead.Unavailable) {
        if (!closed && mutableState.value === failed) {
            mutableState.value = GrammarTopicRead.Loading()
        }
    }

    suspend fun load(attempt: GrammarTopicRead.Loading, loader: suspend () -> T?) {
        if (closed || mutableState.value !== attempt) return
        currentCoroutineContext().ensureActive()
        val result: GrammarTopicRead<T> = try {
            val detail = loader()
            if (detail == null) GrammarTopicRead.Missing(attempt.ticket)
            else GrammarTopicRead.Ready(attempt.ticket, detail)
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (_: FileNotFoundException) {
            GrammarTopicRead.Missing(attempt.ticket)
        } catch (_: IOException) {
            GrammarTopicRead.Unavailable(attempt.ticket)
        } catch (_: Exception) {
            GrammarTopicRead.Missing(attempt.ticket)
        }
        currentCoroutineContext().ensureActive()
        if (!closed && mutableState.value === attempt) mutableState.value = result
    }

    fun canAward(loaded: GrammarTopicRead.Ready<T>): Boolean =
        !closed && mutableState.value === loaded
}
