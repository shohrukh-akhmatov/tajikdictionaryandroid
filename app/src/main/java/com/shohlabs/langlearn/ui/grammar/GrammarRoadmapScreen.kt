package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import com.shohlabs.langlearn.ui.responsive.AssistChip
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.GrammarTopicProgressEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.GrammarCourseIndex
import com.shohlabs.langlearn.domain.model.GrammarUnitDetail
import com.shohlabs.langlearn.ui.components.AppCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    val assessmentMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = null)
    if (assessmentMode?.partner != com.shohlabs.langlearn.domain.model.Language.ENGLISH) {
        Column(modifier.fillMaxSize().padding(24.dp)) {
            if (assessmentMode != null) Text(stringResource(R.string.loc_learning_ru_grammar_unavailable))
            if (onBack != null) androidx.compose.material3.TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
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
    val progressList by userData.grammarProgress.collectAsStateWithLifecycle(initialValue = emptyList())
    val attempts by userData.grammarTestAttempts.collectAsStateWithLifecycle(initialValue = emptyList())
    val placementLevel by settings.placementLevel.collectAsStateWithLifecycle(initialValue = null)
    val diagnosticReport by settings.diagnosticReport.collectAsStateWithLifecycle(initialValue = null)

    val progressMap = remember(progressList) { progressList.associateBy { it.topicId } }
    val passedLevelTests = remember(attempts) {
        attempts.filter { it.scope == "level" && it.passed }.map { it.targetId }.toSet()
    }
    val nowMs = remember { System.currentTimeMillis() }
    val weakUnitIds = remember(diagnosticReport) {
        diagnosticReport?.weakGrammarUnitIds.orEmpty().distinct()
    }
    val weakUnitSet = remember(weakUnitIds) { weakUnitIds.toSet() }

    var selectedLevel by rememberSaveable(placementLevel) {
        mutableStateOf(
            placementLevel?.code?.takeIf { it in setOf("A0", "A1", "A2", "B1", "B2", "C1", "C2") } ?: "A0",
        )
    }
    var expandedUnitId by rememberSaveable { mutableStateOf<String?>(initialUnitId) }

    LaunchedEffect(index, initialUnitId) {
        val targetUnitId = initialUnitId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val unit = index?.unitById?.get(targetUnitId) ?: return@LaunchedEffect
        selectedLevel = unit.level
        expandedUnitId = unit.id
        onInitialUnitConsumed()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.grammar_roadmap_title), fontWeight = FontWeight.Bold) },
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

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Personalized FSRS review is held until an exact owned learner
            // projection and executable review are available. Do not advertise
            // a route that currently rejects every fsrs_review request.

            if (weakUnitIds.isNotEmpty()) {
                item {
                    AppCard(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f)) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                stringResource(R.string.grammar_focus_units_title),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                            Text(
                                stringResource(R.string.grammar_focus_units_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                weakUnitIds.forEach { uId ->
                                    val unitMeta = course.unitById[uId]
                                    AssistChip(
                                        onClick = {
                                            if (unitMeta != null) {
                                                selectedLevel = unitMeta.level
                                            }
                                            expandedUnitId = uId
                                        },
                                        label = {
                                            Text(unitMeta?.let { "${it.id} · ${it.title}" } ?: uId)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                AppCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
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
                                selectedLevel = lvl.id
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
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${currentLevelSummary.id} (${currentLevelSummary.cefr}) — ${currentLevelSummary.name}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "GSE ${currentLevelSummary.gseRange.first}–${currentLevelSummary.gseRange.second}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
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
                val passedCount = unit.topics.count { progressMap[it.id]?.passed == true }
                val progress = if (unit.topics.isNotEmpty()) passedCount.toFloat() / unit.topics.size else 0f
                val isExpanded = expandedUnitId == unit.id || (expandedUnitId == null && unit == levelUnits.firstOrNull())
                val isFocusUnit = unit.id in weakUnitSet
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
                                    if (isFocusUnit) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                            shape = RoundedCornerShape(999.dp),
                                        ) {
                                            Text(
                                                stringResource(R.string.grammar_focus_badge),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    stringResource(
                                        R.string.grammar_unit_stats_fmt,
                                        unit.topics.size,
                                        unit.estimatedMinutes,
                                        passedCount,
                                        unit.topics.size,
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
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        )

                        if (isExpanded) {
                            Spacer(Modifier.height(4.dp))
                            unit.topics.forEachIndexed { idx, topic ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                val st = progressMap[topic.id]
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
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenExercise("unit_review", unit.id) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.grammar_unit_review_btn))
                                }
                                Button(
                                    onClick = { onOpenExercise("unit_test", unit.id) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.grammar_unit_test_btn))
                                }
                            }
                        }
                    }
                }
            }

            item {
                AppCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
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
    progress: GrammarTopicProgressEntity?,
    nowMs: Long,
    onClick: () -> Unit,
) {
    val badgeText = when {
        progress?.testedOut == true -> stringResource(R.string.grammar_badge_tested_out)
        progress != null && (progress.passed || progress.nextReviewAtMs > 0L) && progress.nextReviewAtMs in 1..nowMs ->
            stringResource(R.string.grammar_badge_due)
        progress?.passed == true -> "${progress.bestScorePct}%"
        (progress?.lessonStageMask ?: 0) > 0 -> stringResource(R.string.grammar_badge_in_progress)
        else -> "~${minutes}m"
    }
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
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
