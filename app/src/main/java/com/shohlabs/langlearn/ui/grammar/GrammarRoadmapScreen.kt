package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Verified
import com.shohlabs.langlearn.ui.responsive.AdaptiveButtonPair
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.user.GrammarRoadmapSnapshot
import com.shohlabs.langlearn.data.user.GrammarRoadmapTopicProgress
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.GrammarCourseIndex
import com.shohlabs.langlearn.domain.model.GrammarUnitDetail
import com.shohlabs.langlearn.ui.components.AppCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.FileNotFoundException
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GrammarRoadmapScreen(
    grammar: GrammarRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: (() -> Unit)? = null,
    onOpenTopic: (String) -> Unit,
    onOpenExercise: (scope: String, targetId: String) -> Unit,
    onOpenPlacement: () -> Unit,
    initialUnitId: String? = null,
    onInitialUnitConsumed: () -> Unit = {},
    headerActions: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var originalReceipt by remember { mutableStateOf<LearnOwnerReceipt?>(null) }
    val assessmentMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = null)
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
            if (onBack != null) TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
        }
        return
    }
    var indexAttempt by remember(grammar, assessmentMode) { mutableStateOf(Any()) }
    val indexLoad = remember(grammar, assessmentMode, indexAttempt) {
        mutableStateOf<GrammarRoadmapIndexState>(GrammarRoadmapIndexState.Loading)
    }
    val currentIndexLoad by rememberUpdatedState(indexLoad)
    LaunchedEffect(indexLoad) {
        loadGrammarRoadmapIndex(
            grammar = grammar,
            isCurrent = { currentIndexLoad === indexLoad },
            publish = { indexLoad.value = it },
        )
    }
    val indexState = indexLoad.value
    val index = (indexState as? GrammarRoadmapIndexState.Ready)?.index
    // Keep the public curriculum independent from private progress admission.
    // The settings flow is projected to just owner + placement, not report/draft data.
    val owner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val witness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val placementSignals = remember(settings) {
        settings.wordGameLaunchSettings.map { it?.let { value ->
            GrammarRoadmapPlacement(value.owner, value.placementLevel)
        } }.distinctUntilChanged()
    }
    val placementSignal by placementSignals.collectAsStateWithLifecycle(initialValue = null)
    val renderedOwner = owner?.takeIf { it.mode == assessmentMode && frame.allows(it) &&
        settings.practicePresentation.value === frame && placementSignal?.owner == it }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val attachmentCurrent = originalReceipt?.let {
        it.settingsAttachment.isCurrent.collectAsStateWithLifecycle().value
    } ?: false
    val observation = remember(userData, settings, lifecycle, renderedOwner, frame, witness, placementSignal) {
        mutableStateOf<GrammarRoadmapSnapshot?>(null)
    }
    val currentObservation by rememberUpdatedState(observation)
    LaunchedEffect(settings, frame) { settings.refreshPracticePresentation() }
    LaunchedEffect(observation) {
        val expectedOwner = renderedOwner ?: return@LaunchedEffect
        val expectedFrame = frame
        val expectedWitness = witness ?: return@LaunchedEffect
        val expectedPlacement = placementSignal ?: return@LaunchedEffect
        fun current() = currentObservation === observation && renderedOwner == expectedOwner &&
            settings.practicePresentation.value === expectedFrame && expectedFrame.allows(expectedOwner) &&
            witness === expectedWitness && userData.currentLearnStoreWitness() === expectedWitness &&
            placementSignal == expectedPlacement
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                userData.observeGrammarRoadmapInvalidations().collectLatest { signal ->
                    observation.value = null
                    if (!current() || signal?.storeWitness !== expectedWitness) return@collectLatest
                    val receipt = originalReceipt ?: userData.captureLearnOwnerReceipt(expectedOwner)
                        ?.takeIf { current() && userData.isCurrentReaderLibraryMount(it, expectedFrame, expectedWitness) }
                        ?.also { originalReceipt = it }
                        ?: return@collectLatest
                    if (receipt.settingsOwner != expectedOwner ||
                        !receipt.settingsAttachment.isCurrent.value ||
                        !userData.isCurrentReaderLibraryMount(receipt, expectedFrame, expectedWitness)) return@collectLatest
                    val snapshot = userData.readGrammarRoadmapSnapshot(receipt)
                    if (snapshot != null && snapshot.receipt === originalReceipt && current() &&
                        snapshot.placementLevel == expectedPlacement.level &&
                        receipt.settingsAttachment.isCurrent.value &&
                        userData.isCurrentReaderLibraryMount(receipt, expectedFrame, expectedWitness)) {
                        observation.value = snapshot
                    }
                }
            } finally {
                observation.value = null
            }
        }
    }
    val mountedReceiptCurrent = originalReceipt?.let { receipt ->
        val currentWitness = witness
        currentWitness != null && receipt.settingsOwner == renderedOwner &&
            attachmentCurrent && receipt.settingsAttachment.isCurrent.value &&
            settings.practicePresentation.value === frame && frame.allows(receipt.settingsOwner) &&
            currentWitness === userData.currentLearnStoreWitness() &&
            userData.isCurrentReaderLibraryMount(receipt, frame, currentWitness)
    } ?: false
    val admittedSnapshot = observation.value?.takeIf { snapshot ->
        mountedReceiptCurrent && snapshot.receipt === originalReceipt &&
            placementSignal?.level == snapshot.placementLevel
    }
    val progressMap = remember(index, admittedSnapshot) {
        if (index == null || admittedSnapshot == null) null
        else roadmapProgressForCourse(index, admittedSnapshot.progress)
    }
    val passedLevelTests = admittedSnapshot?.passedLevels.orEmpty()
    val placementLevel = admittedSnapshot?.placementLevel
    val nowMs = remember { System.currentTimeMillis() }

    // A user-chosen public curriculum level stays selected during a private
    // refresh. Only the initial default follows a confirmed placement.
    var selectedLevelOverride by rememberSaveable { mutableStateOf<String?>(null) }
    // Keep the same public level while a same-owner table refresh is in flight.
    // It is never retained as a personal default after the mounted owner changes.
    var lastConfirmedPlacement by remember { mutableStateOf<CefrLevel?>(null) }
    LaunchedEffect(admittedSnapshot) {
        if (admittedSnapshot != null) lastConfirmedPlacement = admittedSnapshot.placementLevel
    }
    val defaultLevel = if (admittedSnapshot != null) placementLevel else
        lastConfirmedPlacement.takeIf { mountedReceiptCurrent }
    val selectedLevel = selectedLevelOverride ?: defaultLevel?.code
        ?.takeIf { it in setOf("A0", "A1", "A2", "B1", "B2", "C1", "C2") } ?: "A0"
    var expandedUnitId by rememberSaveable { mutableStateOf<String?>(initialUnitId) }

    LaunchedEffect(index, initialUnitId) {
        val targetUnitId = initialUnitId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val unit = index?.unitById?.get(targetUnitId) ?: return@LaunchedEffect
        selectedLevelOverride = unit.level
        expandedUnitId = unit.id
        onInitialUnitConsumed()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.grammar_roadmap_title),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        }
                    }
                },
                actions = { headerActions() },
            )
        },
    ) { padding ->
        val course = index
        if (course == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (indexState) {
                    GrammarRoadmapIndexState.Loading -> Text(
                        stringResource(R.string.grammar_loading_curriculum),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    GrammarRoadmapIndexState.BundledUnavailable, GrammarRoadmapIndexState.RetryableReadFailure -> {
                        Text(
                            stringResource(R.string.grammar_roadmap_index_unavailable),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (indexState == GrammarRoadmapIndexState.RetryableReadFailure) {
                            OutlinedButton(onClick = {
                                if (currentIndexLoad === indexLoad &&
                                    indexLoad.value == GrammarRoadmapIndexState.RetryableReadFailure
                                ) {
                                    indexLoad.value = GrammarRoadmapIndexState.Loading
                                    indexAttempt = Any()
                                }
                            }) {
                                Text(stringResource(R.string.grammar_roadmap_index_retry))
                            }
                        }
                    }
                    is GrammarRoadmapIndexState.Ready -> Unit
                }
            }
            return@Scaffold
        }

        val currentLevelSummary = course.levels.firstOrNull { it.id == selectedLevel }
            ?: course.levels.firstOrNull()
            ?: return@Scaffold
        val currentLevelId = currentLevelSummary.id
        val levelUnits = remember(course, currentLevelId) {
            course.units.filter { it.level == currentLevelId }
        }

        val layout = LocalResponsiveLayout.current
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).responsiveWidth(),
            contentPadding = PaddingValues(
                horizontal = layout.screenHorizontalPadding,
                vertical = 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
        ) {
            // Personalized FSRS review is held until an exact owned learner
            // projection and executable review are available. Do not advertise
            // a route that currently rejects every fsrs_review request.

            // Diagnostic focus remains held; no ambient diagnostic rows can
            // introduce learner-specific claims into the public curriculum.
            if (progressMap == null) {
                item {
                    Text(stringResource(R.string.grammar_roadmap_progress_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            item {
                AppCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(layout.cardPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.grammar_placement_title), fontWeight = FontWeight.SemiBold)
                            Text(
                                placementLevel?.let { stringResource(R.string.grammar_placement_current_fmt, it.code) }
                                    ?: stringResource(R.string.grammar_placement_default),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = onOpenPlacement) {
                            Text(stringResource(R.string.grammar_placement_btn))
                        }
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(course.levels) { lvl ->
                        FilterChip(
                            selected = lvl.id == currentLevelId,
                            onClick = {
                                selectedLevelOverride = lvl.id
                                expandedUnitId = null
                            },
                            label = { Text("${lvl.id} · ${lvl.name}") },
                        )
                    }
                }
            }

            item {
                AppCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${currentLevelSummary.id} (${currentLevelSummary.cefr}) — ${currentLevelSummary.name}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "GSE ${currentLevelSummary.gseRange.first}–${currentLevelSummary.gseRange.second}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                        Text(
                            currentLevelSummary.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (currentLevelSummary.id in passedLevelTests) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Filled.Verified, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                    Text(
                                        stringResource(R.string.grammar_level_completed_badge),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            items(levelUnits, key = { it.id }) { unit ->
                val passedCount = progressMap?.let { owned -> unit.topics.count { owned[it.id]?.passed == true } }
                val progress = passedCount?.takeIf { unit.topics.isNotEmpty() }?.let { it.toFloat() / unit.topics.size }
                val isExpanded = expandedUnitId == unit.id || (expandedUnitId == null && unit == levelUnits.firstOrNull())
                var detailAttempt by remember(grammar, course, unit.id) { mutableStateOf(Any()) }
                val detailLoad = remember(grammar, course, unit.id, isExpanded, detailAttempt) {
                    mutableStateOf<GrammarRoadmapUnitState>(GrammarRoadmapUnitState.Loading)
                }
                val currentDetailLoad by rememberUpdatedState(detailLoad)
                LaunchedEffect(detailLoad) {
                    if (isExpanded) {
                        loadGrammarRoadmapUnit(
                            unitId = unit.id,
                            read = { grammar.loadUnit(unit.id) },
                            isCurrent = { currentDetailLoad === detailLoad },
                            publish = { detailLoad.value = it },
                        )
                    }
                }
                val unitDetail = (detailLoad.value as? GrammarRoadmapUnitState.Ready)?.detail
                var showChecklist by rememberSaveable(unit.id) { mutableStateOf(false) }

                AppCard {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        val expansionState = stringResource(if (isExpanded)
                            R.string.grammar_unit_expanded else R.string.grammar_unit_collapsed)
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable(role = Role.Button) {
                                    expandedUnitId = if (isExpanded) "__none__" else unit.id
                                }
                                .semantics { stateDescription = expansionState },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${unit.id} · ${unit.title}", fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    if (passedCount == null) stringResource(
                                        R.string.grammar_roadmap_unit_public_stats_fmt,
                                        unit.topics.size, unit.estimatedMinutes,
                                    ) else stringResource(
                                        R.string.grammar_unit_stats_fmt, unit.topics.size,
                                        unit.estimatedMinutes, passedCount, unit.topics.size,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null,
                            )
                        }
                        if (progress != null) LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        )

                        if (isExpanded) {
                            Spacer(Modifier.height(4.dp))
                            unit.topics.forEachIndexed { idx, topic ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                val st = progressMap?.get(topic.id)
                                TopicRow(
                                    title = topic.title,
                                    canDo = topic.canDo,
                                    minutes = topic.estimatedMinutes,
                                    progress = st,
                                    nowMs = nowMs,
                                    onClick = { onOpenTopic(topic.id) },
                                )
                            }
                            when (detailLoad.value) {
                                GrammarRoadmapUnitState.Loading -> Text(
                                    stringResource(R.string.grammar_loading_lesson),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                GrammarRoadmapUnitState.BundledUnavailable, GrammarRoadmapUnitState.RetryableReadFailure -> {
                                    Text(stringResource(R.string.grammar_unit_detail_unavailable),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (detailLoad.value == GrammarRoadmapUnitState.RetryableReadFailure) {
                                        OutlinedButton(onClick = {
                                            if (currentDetailLoad === detailLoad &&
                                                detailLoad.value == GrammarRoadmapUnitState.RetryableReadFailure) {
                                                detailLoad.value = GrammarRoadmapUnitState.Loading
                                                detailAttempt = Any()
                                            }
                                        }) { Text(stringResource(R.string.search_retry)) }
                                    }
                                }
                                is GrammarRoadmapUnitState.Ready -> Unit
                            }
                            unitDetail?.checklistMd?.takeIf { it.isNotBlank() }?.let { checklistMd ->
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { showChecklist = !showChecklist },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.grammar_unit_checklist))
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        imageVector = if (showChecklist) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                    )
                                }
                                if (showChecklist) {
                                    Spacer(Modifier.height(6.dp))
                                    GrammarMarkdownSection(markdown = checklistMd)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            AdaptiveButtonPair(
                                spacing = 8.dp,
                                first = { mod ->
                                    OutlinedButton(
                                        onClick = { onOpenExercise("unit_review", unit.id) },
                                        modifier = mod,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        Text(stringResource(R.string.grammar_unit_review_btn))
                                    }
                                },
                                second = { mod ->
                                    Button(
                                        onClick = { onOpenExercise("unit_test", unit.id) },
                                        modifier = mod,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        Text(stringResource(R.string.grammar_unit_test_btn))
                                    }
                                },
                            )
                        }
                    }
                }
            }

            item {
                AppCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(layout.cardPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.grammar_level_exit_title_fmt, currentLevelSummary.id), fontWeight = FontWeight.Bold)
                            Text(
                                stringResource(R.string.grammar_level_exit_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(onClick = { onOpenExercise("level_test", currentLevelSummary.id) }) {
                            Text(stringResource(R.string.grammar_start_test_btn))
                        }
                    }
                }
            }
            if (levelUnits.isNotEmpty()) {
                item(key = "ad_grammar_library") {
                    InlineBanner(AdPlacement.GRAMMAR_LIBRARY)
                }
            }
        }
    }
}

private data class GrammarRoadmapPlacement(val owner: PracticeOwnership, val level: CefrLevel?)

/** Only progress that names the exact current bundled topic, unit and level is displayed. */
internal fun roadmapProgressForCourse(
    course: GrammarCourseIndex,
    rows: List<GrammarRoadmapTopicProgress>,
): Map<String, GrammarRoadmapTopicProgress>? {
    val result = mutableMapOf<String, GrammarRoadmapTopicProgress>()
    for (row in rows) {
        val topic = course.topicById[row.topicId] ?: continue // Unknown historical topic: preserved, not shown.
        if (topic.unitId != row.unitId || topic.level != row.levelId ||
            row.lessonStageMask < 0 || row.bestScorePct !in 0..100 || row.nextReviewAtMs < 0 ||
            result.put(row.topicId, row) != null) return null
    }
    return result
}

internal sealed interface GrammarRoadmapIndexState {
    data object Loading : GrammarRoadmapIndexState
    data object BundledUnavailable : GrammarRoadmapIndexState
    data object RetryableReadFailure : GrammarRoadmapIndexState
    data class Ready(val index: GrammarCourseIndex) : GrammarRoadmapIndexState
}

internal suspend fun loadGrammarRoadmapIndex(
    grammar: GrammarRepository,
    isCurrent: () -> Boolean,
    publish: (GrammarRoadmapIndexState) -> Unit,
) {
    val caller = currentCoroutineContext()
    caller.ensureActive()
    if (!isCurrent()) return

    val state = try {
        val index = grammar.loadIndex()
        // A successful empty parse is cached by the repository. Repeating it cannot
        // repair the immutable bundled curriculum in this app version.
        if (index.levels.isEmpty()) GrammarRoadmapIndexState.BundledUnavailable
        else GrammarRoadmapIndexState.Ready(index)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: FileNotFoundException) {
        GrammarRoadmapIndexState.BundledUnavailable
    } catch (_: IOException) {
        // A throwing read is not saved to the repository cache.
        GrammarRoadmapIndexState.RetryableReadFailure
    } catch (_: Exception) {
        // Parser failures and unclassified errors are not evidence that a retry is useful.
        GrammarRoadmapIndexState.BundledUnavailable
    }
    caller.ensureActive()
    if (isCurrent()) publish(state)
}

internal sealed interface GrammarRoadmapUnitState {
    data object Loading : GrammarRoadmapUnitState
    data object BundledUnavailable : GrammarRoadmapUnitState
    data object RetryableReadFailure : GrammarRoadmapUnitState
    data class Ready(val detail: GrammarUnitDetail) : GrammarRoadmapUnitState
}

internal suspend fun loadGrammarRoadmapUnit(
    unitId: String,
    read: suspend () -> GrammarUnitDetail?,
    isCurrent: () -> Boolean,
    publish: (GrammarRoadmapUnitState) -> Unit,
) {
    val caller = currentCoroutineContext()
    caller.ensureActive()
    if (!isCurrent()) return
    val state = try {
        val detail = read()
        if (detail == null || detail.index.id != unitId) GrammarRoadmapUnitState.BundledUnavailable
        else GrammarRoadmapUnitState.Ready(detail)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: FileNotFoundException) {
        GrammarRoadmapUnitState.BundledUnavailable
    } catch (_: IOException) {
        GrammarRoadmapUnitState.RetryableReadFailure
    } catch (_: Exception) {
        GrammarRoadmapUnitState.BundledUnavailable
    }
    caller.ensureActive()
    if (isCurrent()) publish(state)
}

@Composable
private fun TopicRow(
    title: String,
    canDo: String,
    minutes: Int,
    progress: GrammarRoadmapTopicProgress?,
    nowMs: Long,
    onClick: () -> Unit,
) {
    val badgeText = when {
        progress != null && (progress.passed || progress.nextReviewAtMs > 0L) && progress.nextReviewAtMs in 1..nowMs ->
            stringResource(R.string.grammar_badge_due)
        progress?.passed == true -> "${progress.bestScorePct}%"
        (progress?.lessonStageMask ?: 0) > 0 -> stringResource(R.string.grammar_badge_in_progress)
        else -> "~${minutes}m"
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (progress?.passed == true) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(title, fontWeight = FontWeight.SemiBold)
                }
                if (canDo.isNotBlank()) {
                    Text(
                        canDo,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}
