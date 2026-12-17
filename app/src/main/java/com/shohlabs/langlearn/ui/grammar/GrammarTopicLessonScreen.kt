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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import com.shohlabs.langlearn.ui.responsive.AssistChip
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.GrammarTopicDetail
import com.shohlabs.langlearn.ui.components.AppCard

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
) {
    val assessmentMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = null)
    if (assessmentMode?.partner != com.shohlabs.langlearn.domain.model.Language.ENGLISH) {
        Column(modifier.fillMaxSize().padding(24.dp)) {
            if (assessmentMode != null) Text("Russian grammar lessons are not available yet.")
            androidx.compose.material3.TextButton(onClick = onBack) { Text("Back") }
        }
        return
    }
    val lessonSteps = listOf(
        stringResource(R.string.grammar_step_discover),
        stringResource(R.string.grammar_step_meaning),
        stringResource(R.string.grammar_step_form),
        stringResource(R.string.grammar_step_notes),
    )
    var topicLoaded by remember(topicId) { mutableStateOf(false) }
    val topic by produceState<GrammarTopicDetail?>(initialValue = null, topicId, grammar) {
        value = grammar.loadTopic(topicId)
        topicLoaded = true
    }
    val progressList by userData.grammarProgress.collectAsStateWithLifecycle(initialValue = emptyList())
    val topicProgress = remember(progressList, topicId) { progressList.firstOrNull { it.topicId == topicId } }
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
                        val loadedTopic = topic
                        if (loadedTopic != null) {
                            val subtitle = "${loadedTopic.index.level} · ${loadedTopic.index.unitId}"
                            Text(
                                subtitle,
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
        if (detail == null && !topicLoaded) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.grammar_loading_lesson), color = MaterialTheme.colorScheme.onSurfaceVariant)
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

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 16.dp,
                bottom = padding.calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(lessonSteps) { idx, label ->
                        FilterChip(
                            selected = idx == stepIndex,
                            onClick = { stepIndex = idx },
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
                                    AssistChip(onClick = { onOpenTopic(preId) }, label = { Text(preId) })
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
                                    AssistChip(onClick = { onOpenTopic(recId) }, label = { Text(recId) })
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
                                Text(stringResource(R.string.grammar_meaning_use), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
                                Text(stringResource(R.string.grammar_form_heading), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
                                    GrammarMarkdownSection(markdown = exMd, onWordTap = { lookupWord = it })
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
                AppCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.grammar_practice_mastery), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            detail.practice.forEachIndexed { idx, ex ->
                                val stageLabel = when (idx) {
                                    0 -> stringResource(R.string.grammar_stage_p1)
                                    1 -> stringResource(R.string.grammar_stage_p2)
                                    2 -> stringResource(R.string.grammar_stage_p3)
                                    3 -> stringResource(R.string.grammar_stage_p4)
                                    else -> "Practice ${idx + 1}"
                                }
                                val done = ((topicProgress?.lessonStageMask ?: 0) and (1 shl (4 + idx))) != 0
                                OutlinedButton(onClick = { onOpenExercise("practice", ex.id) }) {
                                    Icon(
                                        imageVector = if (done) Icons.Filled.CheckCircle else Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                    )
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
                                Text(" " + stringResource(R.string.grammar_topic_mastery_test_fmt, (detail.test.passMark * 100).toInt()))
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
                        OutlinedButton(onClick = { stepIndex-- }) { Text(stringResource(R.string.grammar_prev_step)) }
                    } else {
                        Spacer(Modifier)
                    }
                    if (stepIndex < lessonSteps.lastIndex) {
                        Button(onClick = { stepIndex++ }) { Text(stringResource(R.string.grammar_next_step)) }
                    } else if (detail.practice.isNotEmpty()) {
                        Button(onClick = { onOpenExercise("practice", detail.practice.first().id) }) {
                            Text(stringResource(R.string.grammar_start_p1))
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
