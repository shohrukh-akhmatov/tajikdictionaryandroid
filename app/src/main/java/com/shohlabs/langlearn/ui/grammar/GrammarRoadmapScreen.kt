package com.shohlabs.langlearn.ui.grammar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.GrammarTopicProgressEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.GrammarCourseIndex
import com.shohlabs.langlearn.ui.components.AppCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrammarRoadmapScreen(
    grammar: GrammarRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    onOpenTopic: (String) -> Unit,
    onOpenExercise: (scope: String, targetId: String) -> Unit,
    onOpenPlacement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val index by produceState<GrammarCourseIndex?>(initialValue = null, grammar) {
        value = grammar.loadIndex()
    }
    val progressList by userData.grammarProgress.collectAsStateWithLifecycle(initialValue = emptyList())
    val attempts by userData.grammarTestAttempts.collectAsStateWithLifecycle(initialValue = emptyList())
    val placementLevel by settings.placementLevel.collectAsStateWithLifecycle(initialValue = null)

    val progressMap = remember(progressList) { progressList.associateBy { it.topicId } }
    val passedLevelTests = remember(attempts) {
        attempts.filter { it.scope == "level" && it.passed }.map { it.targetId }.toSet()
    }
    val nowMs = remember { System.currentTimeMillis() }
    val dueTopics = remember(progressList, nowMs) {
        progressList.filter { it.passed && it.nextReviewAtMs in 1..nowMs }
    }

    var selectedLevel by rememberSaveable(placementLevel) {
        mutableStateOf(
            placementLevel?.code?.takeIf { it in setOf("A0", "A1", "A2", "B1", "B2", "C1", "C2") } ?: "A0",
        )
    }
    var expandedUnitId by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Grammar A0–C2", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        val course = index
        if (course == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Loading A0–C2 grammar curriculum…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }

        val currentLevelSummary = course.levels.firstOrNull { it.id == selectedLevel } ?: course.levels.first()
        val levelUnits = remember(course, selectedLevel) {
            course.units.filter { it.level == selectedLevel }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (dueTopics.isNotEmpty()) {
                item {
                    AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Filled.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        "${dueTopics.size} grammar topic${if (dueTopics.size == 1) "" else "s"} due",
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    "Spaced FSRS review keeps rules active.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(onClick = { onOpenExercise("fsrs_review", dueTopics.first().topicId) }) {
                                Text("Review")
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
                            Text("Find or change your starting level", fontWeight = FontWeight.SemiBold)
                            Text(
                                placementLevel?.let { "Current placement: ${it.code} · Jump to any level below" }
                                    ?: "Start at A0 or take the placement check anytime.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = onOpenPlacement) {
                            Text("Placement")
                        }
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(course.levels) { lvl ->
                        FilterChip(
                            selected = lvl.id == selectedLevel,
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
                                        "Course Level Completed",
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

                AppCard {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${unit.id} · ${unit.title}", fontWeight = FontWeight.Bold)
                                Text(
                                    "${unit.topics.size} topics · ~${unit.estimatedMinutes} min · $passedCount/${unit.topics.size} passed",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = {
                                expandedUnitId = if (isExpanded) "__none__" else unit.id
                            }) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = "Toggle unit",
                                )
                            }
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
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenExercise("unit_review", unit.id) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Unit Review")
                                }
                                Button(
                                    onClick = { onOpenExercise("unit_test", unit.id) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Unit Test (75%)")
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
                            Text("${currentLevelSummary.id} Level Exit Test", fontWeight = FontWeight.Bold)
                            Text(
                                "Score >= 75% to mark this course level completed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(onClick = { onOpenExercise("level_test", currentLevelSummary.id) }) {
                            Text("Start Test")
                        }
                    }
                }
            }
        }
    }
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
        progress?.testedOut == true -> "Tested Out"
        progress?.passed == true && progress.nextReviewAtMs in 1..nowMs -> "Due"
        progress?.passed == true -> "${progress.bestScorePct}%"
        (progress?.lessonStageMask ?: 0) > 0 -> "In Progress"
        else -> "~${minutes}m"
    }
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface) {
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
