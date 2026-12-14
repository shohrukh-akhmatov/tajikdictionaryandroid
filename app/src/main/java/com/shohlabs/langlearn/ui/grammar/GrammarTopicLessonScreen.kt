package com.shohlabs.langlearn.ui.grammar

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.GrammarTopicDetail
import com.shohlabs.langlearn.ui.components.AppCard

private val LESSON_STEPS = listOf(
    "1. Discover",
    "2. Meaning & Use",
    "3. Form & Sound",
    "4. Notes & Practice",
)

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
    modifier: Modifier = Modifier,
) {
    val topic by produceState<GrammarTopicDetail?>(initialValue = null, topicId, grammar) {
        value = grammar.loadTopic(topicId)
    }
    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle(initialValue = "en")
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)

    var stepIndex by rememberSaveable(topicId, initialStep) { mutableIntStateOf(initialStep.coerceIn(0, 3)) }
    var lookupWord by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(topic?.index?.id, stepIndex) {
        val t = topic ?: return@LaunchedEffect
        userData.recordGrammarLessonStage(
            topicId = t.index.id,
            unitId = t.index.unitId,
            levelId = t.index.level,
            stageBit = 1 shl stepIndex,
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(topic?.index?.title ?: topicId, fontWeight = FontWeight.Bold, maxLines = 1)
                        topic?.let {
                            Text(
                                "${it.index.level} · ${it.index.unitId}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        val detail = topic
        if (detail == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Loading lesson…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(LESSON_STEPS) { idx, label ->
                        FilterChip(
                            selected = idx == stepIndex,
                            onClick = { stepIndex = idx },
                            label = { Text(label) },
                        )
                    }
                }
            }

            item {
                if (detail.index.canDo.isNotBlank()) {
                    AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Can-Do Goal", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Text(detail.index.canDo, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            when (stepIndex) {
                0 -> {
                    item {
                        AppCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Guided Discovery", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "Tip: Tap any word below for an instant dictionary lookup & save.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                GrammarMarkdownSection(
                                    markdown = detail.sections["Discover"].orEmpty(),
                                    onWordTap = { lookupWord = it },
                                )
                            }
                        }
                    }
                }

                1 -> {
                    item {
                        AppCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Meaning & Use", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                GrammarMarkdownSection(
                                    markdown = detail.sections["Meaning and Use"].orEmpty(),
                                    onWordTap = { lookupWord = it },
                                )
                            }
                        }
                    }
                }

                2 -> {
                    item {
                        AppCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Form", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                GrammarMarkdownSection(
                                    markdown = detail.sections["Form"].orEmpty(),
                                    onWordTap = { lookupWord = it },
                                )
                            }
                        }
                    }
                    detail.sections["Spelling and Sound"]?.takeIf { it.isNotBlank() }?.let { soundMd ->
                        item {
                            AppCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Spelling & Sound", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
                                    Text("Learner Notes (L1 Contrastive)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
                                    Text("Common Mistakes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    GrammarMarkdownSection(markdown = mistakesMd)
                                }
                            }
                        }
                    }
                    detail.sections["Examples"]?.takeIf { it.isNotBlank() }?.let { exMd ->
                        item {
                            AppCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Examples", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    GrammarMarkdownSection(markdown = exMd, onWordTap = { lookupWord = it })
                                }
                            }
                        }
                    }
                    detail.sections["Key Points"]?.takeIf { it.isNotBlank() }?.let { kpMd ->
                        item {
                            AppCard {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Key Points", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    GrammarMarkdownSection(markdown = kpMd)
                                }
                            }
                        }
                    }
                }
            }

            item {
                AppCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Practice & Mastery Check", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            detail.practice.forEachIndexed { idx, ex ->
                                val stageLabel = when (idx) {
                                    0 -> "P1 Recognition"
                                    1 -> "P2 Controlled"
                                    2 -> "P3 Semi-Controlled"
                                    3 -> "P4 Free Write"
                                    else -> "Practice ${idx + 1}"
                                }
                                OutlinedButton(onClick = { onOpenExercise("practice", ex.id) }) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    Text(" $stageLabel (${ex.items.size})")
                                }
                            }
                        }
                        if (detail.test != null) {
                            Button(
                                onClick = { onOpenExercise("topic_test", detail.index.id) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.Quiz, contentDescription = null)
                                Text(" Topic Mastery Test (${(detail.test.passMark * 100).toInt()}% pass)")
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (stepIndex > 0) {
                        OutlinedButton(onClick = { stepIndex-- }) { Text("Previous Step") }
                    } else {
                        Spacer(Modifier)
                    }
                    if (stepIndex < LESSON_STEPS.lastIndex) {
                        Button(onClick = { stepIndex++ }) { Text("Next Step") }
                    } else if (detail.practice.isNotEmpty()) {
                        Button(onClick = { onOpenExercise("practice", detail.practice.first().id) }) {
                            Text("Start P1 Practice")
                        }
                    }
                }
            }
        }
    }

    lookupWord?.let { w ->
        InlineWordLookupSheet(
            word = w,
            dictionary = dictionary,
            userData = userData,
            studyMode = studyMode,
            onDismiss = { lookupWord = null },
        )
    }
}
