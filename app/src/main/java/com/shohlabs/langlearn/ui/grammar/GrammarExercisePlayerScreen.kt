package com.shohlabs.langlearn.ui.grammar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.KeyboardOptions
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
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R

import com.shohlabs.langlearn.data.cloud.AiAssistantResponse
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.FsrsRating
import com.shohlabs.langlearn.domain.model.GrammarGradeResult
import com.shohlabs.langlearn.domain.model.GrammarGrader
import com.shohlabs.langlearn.domain.model.GrammarItem
import com.shohlabs.langlearn.domain.model.GrammarItemType
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyAccessRules
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.StudyGateCard
import kotlinx.coroutines.flow.first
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
    val itemTopicIds: Map<Int, String> = emptyMap(),
    val itemKeyPointsByTopic: Map<String, String> = emptyMap(),
    val fsrsMode: String = "",
    val priorConsecutiveFails: Int = 0,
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
    modifier: Modifier = Modifier,
) {
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = null)
    if (studyMode?.partner != com.shohlabs.langlearn.domain.model.Language.ENGLISH) {
        Column(modifier.fillMaxSize().padding(24.dp)) {
            if (studyMode != null) Text("Russian grammar exercises are not available yet.")
            TextButton(onClick = onBack) { Text("Back") }
        }
        return
    }
    var shuffleSeed by remember { mutableIntStateOf(0) }
    var sessionLoaded by remember(scopeType, targetId, shuffleSeed) { mutableStateOf(false) }
    val session by produceState<LoadedGrammarSession?>(initialValue = null, scopeType, targetId, shuffleSeed) {
        value = loadSession(grammar, userData, settings, scopeType, targetId, shuffleSeed)
        sessionLoaded = true
    }
    val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val gateUnlocked = StudyAccessPolicy.isStudyUnlimited || plusActive
    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle(initialValue = "en")
    val scope = rememberCoroutineScope()
    val sessionId = remember(scopeType, targetId, shuffleSeed) { java.util.UUID.randomUUID().toString() }

    var currentIndex by remember(scopeType, targetId, shuffleSeed) { mutableIntStateOf(0) }
    var textAnswer by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf("") }
    val blankAnswers = remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateListOf<String>() }
    var activeBlankIndex by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableIntStateOf(0) }
    val orderedTokens = remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateListOf<Int>() }
    var selectedLeft by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf<String?>(null) }
    val matchedPairs = remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateMapOf<String, String>() }
    val rubricChecks = remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateMapOf<Int, Boolean>() }

    var hintTier by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableIntStateOf(0) }
    var lastGrade by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf<GrammarGradeResult?>(null) }
    var showModelAnswer by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf(false) }
    var coachResponse by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf<AiAssistantResponse?>(null) }
    var coachLoading by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf(false) }

    val gradedItems = remember(scopeType, targetId, shuffleSeed) { mutableStateMapOf<Int, Boolean>() }
    val missedByIndex = remember(scopeType, targetId, shuffleSeed) { mutableStateMapOf<Int, String>() }
    val appealedIndices = remember(scopeType, targetId, shuffleSeed) { mutableStateMapOf<Int, Boolean>() }
    val confidenceByIndex = remember(scopeType, targetId, shuffleSeed) { mutableStateMapOf<Int, String>() }
    val submittedByIndex = remember(scopeType, targetId, shuffleSeed) { mutableStateMapOf<Int, String>() }
    var finished by remember(scopeType, targetId, shuffleSeed) { mutableStateOf(false) }
    var completionPersisted by remember(scopeType, targetId, shuffleSeed) { mutableStateOf(false) }

    val barTitle = when {
        session?.fsrsMode == "interleaved" -> stringResource(R.string.grammar_fsrs_interleaved_title)
        session?.fsrsMode == "single" -> stringResource(R.string.grammar_fsrs_single_title_fmt, session?.title.orEmpty())
        else -> session?.title ?: stringResource(R.string.grammar_practice_default_title)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(barTitle, fontWeight = FontWeight.Bold, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
            val scorePct = if (autoIndices.isEmpty()) 0 else (correctAuto * 100) / totalAuto
            val passed = autoIndices.isNotEmpty() && (correctAuto.toDouble() / totalAuto) >= loaded.passMark
            val uniqueMissed = missedByIndex.values.distinct()
            val showContinueAnyway = loaded.testScope == "topic" && !passed && (loaded.priorConsecutiveFails + 1) >= 2

            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    AppCard(
                        containerColor = if (passed) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                        },
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = if (passed) Icons.Filled.Verified else Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                )
                                Text(
                                    text = when {
                                        loaded.testScope == "level" && passed -> stringResource(R.string.grammar_level_completed_title)
                                        loaded.isTest && passed -> stringResource(R.string.grammar_test_passed_fmt, scorePct)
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
                            if (loaded.testScope == "level" && passed) {
                                Text(
                                    stringResource(R.string.grammar_level_disclaimer_fmt, loaded.levelId),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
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
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { onOpenRemediationTopic(tId, 2) },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(stringResource(R.string.grammar_topic_form_btn_fmt, tId))
                                        }
                                        OutlinedButton(
                                            onClick = { onOpenRemediationTopic(tId, 3) },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(stringResource(R.string.grammar_topic_notes_p2_btn_fmt, tId))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (showContinueAnyway) {
                    item {
                        AppCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.grammar_continue_anyway_title), fontWeight = FontWeight.Bold)
                                Text(
                                    stringResource(R.string.grammar_continue_anyway_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            userData.scheduleGrammarTopicForFsrsSupport(
                                                topicId = loaded.targetId,
                                                unitId = loaded.unitId,
                                                levelId = loaded.levelId,
                                            )
                                            onBack()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.grammar_add_fsrs_continue_btn))
                                }
                            }
                        }
                    }
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                shuffleSeed++
                                currentIndex = 0
                                finished = false
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Text(" " + stringResource(R.string.grammar_retake_btn))
                        }
                        Button(
                            onClick = { onBack() },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.grammar_done_btn))
                        }
                    }
                }
            }
            return@Scaffold
        }

        val item = loaded.items[currentIndex]
        if (item.type == GrammarItemType.GAP_FILL && blankAnswers.size != item.blanks.size) {
            blankAnswers.clear()
            repeat(item.blanks.size) { blankAnswers.add("") }
        }

        val shuffledRightOptions = remember(item.id) {
            item.pairs.map { it.second }.sorted()
        }

        val activeTopicId = loaded.itemTopicIds[currentIndex] ?: loaded.targetId
        val activeKeyPointsMd = loaded.itemKeyPointsByTopic[activeTopicId].orEmpty().ifBlank { loaded.keyPointsMd }
        val shownInstruction = when (loaded.fsrsMode) {
            "interleaved" -> stringResource(R.string.grammar_fsrs_interleaved_instruction)
            "single" -> stringResource(R.string.grammar_fsrs_single_instruction)
            else -> loaded.instruction
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            stringResource(R.string.grammar_item_progress_fmt, currentIndex + 1, loaded.items.size),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = if (loaded.fsrsMode == "interleaved") {
                                    stringResource(R.string.grammar_fsrs_topic_badge_fmt, activeTopicId)
                                } else {
                                    friendlyGrammarItemType(item.type)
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
                                            .onFocusChanged { if (it.isFocused) activeBlankIndex = bIdx },
                                    )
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
                                OutlinedTextField(
                                    value = textAnswer,
                                    onValueChange = { if (lastGrade == null) textAnswer = it },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.grammar_your_corrected_sentence),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                ApostropheHelperBar(
                                    enabled = lastGrade == null,
                                    onInsert = { ch -> textAnswer += ch },
                                )
                            }

                            GrammarItemType.ORDER_WORDS -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    val built = orderedTokens.map { item.tokens[it] }.joinToString(" ")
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
                                                if (lastGrade != null) return@FilterChip
                                                if (used) orderedTokens.remove(tIdx) else orderedTokens.add(tIdx)
                                                textAnswer = orderedTokens.map { item.tokens[it] }.joinToString(" ")
                                            },
                                            label = { Text(token) },
                                        )
                                    }
                                }
                            }

                            GrammarItemType.FREE_WRITE -> {
                                OutlinedTextField(
                                    value = textAnswer,
                                    onValueChange = { textAnswer = it },
                                    placeholder = {
                                        Text(
                                            text = stringResource(R.string.grammar_write_response_fmt, item.minWords),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    },
                                    minLines = 4,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                val currentWords = textAnswer.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
                                Text(
                                    stringResource(R.string.grammar_free_write_status_fmt, currentWords, item.minWords),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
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
                                        enabled = currentWords >= 3 && !coachLoading,
                                        onClick = {
                                            coachLoading = true
                                            scope.launch {
                                                coachResponse = SupabaseSyncClient.offlineStudyFeedback(
                                                    action = "grammar_write_coach",
                                                    headword = loaded.title,
                                                    targetLang = "en",
                                                    baseLang = appLanguage,
                                                    pos = null,
                                                    translations = emptyList(),
                                                    example = item.prompt,
                                                    learnerLevel = loaded.levelId,
                                                    learnerGoal = "grammar",
                                                    userInput = textAnswer,
                                                    grammarTopicId = activeTopicId,
                                                    grammarRule = activeKeyPointsMd,
                                                    rubric = item.rubric,
                                                    modelAnswer = item.modelAnswers.firstOrNull(),
                                                )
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
                                coachResponse?.let { coach ->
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
                                val canCheck = when (item.type) {
                                    GrammarItemType.FREE_WRITE -> true
                                    GrammarItemType.GAP_FILL -> blankAnswers.any { it.isNotBlank() }
                                    GrammarItemType.MATCH -> item.pairs.isNotEmpty() && matchedPairs.size == item.pairs.size
                                    GrammarItemType.ORDER_WORDS -> orderedTokens.isNotEmpty()
                                    else -> textAnswer.isNotBlank()
                                }
                                Button(
                                    enabled = canCheck,
                                    onClick = {
                                        val submitted = buildSubmittedAnswer(item, textAnswer, blankAnswers, matchedPairs)
                                        submittedByIndex[currentIndex] = submitted
                                        val res = GrammarGrader.grade(
                                            item = item,
                                            textInput = textAnswer,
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
                                    onClick = {
                                        val finalWrong = item.type.isAutoGraded &&
                                            lastGrade?.isCorrect == false &&
                                            appealedIndices[currentIndex] != true
                                        if (finalWrong) {
                                            val conf = confidenceByIndex[currentIndex]
                                            val actualText = buildString {
                                                append(submittedByIndex[currentIndex].orEmpty())
                                                if (!conf.isNullOrBlank()) append(" [$conf]")
                                            }
                                            scope.launch {
                                                userData.recordGrammarErrorEvent(
                                                    category = "grammar:${loaded.testScope}:${item.targets ?: activeTopicId}",
                                                    source = loaded.testScope,
                                                    itemId = item.id,
                                                    sessionId = sessionId,
                                                    expectedText = lastGrade?.expectedDisplay.orEmpty(),
                                                    actualText = actualText,
                                                )
                                            }
                                        }
                                        if (currentIndex + 1 < loaded.items.size) {
                                            currentIndex++
                                        } else {
                                            finished = true
                                            if (!completionPersisted) {
                                                completionPersisted = true
                                                scope.launch {
                                                    persistSessionCompletion(
                                                        loaded = loaded,
                                                        gradedItems = gradedItems,
                                                        missedByIndex = missedByIndex,
                                                        confidenceByIndex = confidenceByIndex,
                                                        userData = userData,
                                                        settings = settings,
                                                    )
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
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

private suspend fun persistSessionCompletion(
    loaded: LoadedGrammarSession,
    gradedItems: Map<Int, Boolean>,
    missedByIndex: Map<Int, String>,
    confidenceByIndex: Map<Int, String>,
    userData: UserDataRepository,
    settings: SettingsRepository,
) {
    val autoIndices = loaded.items.indices.filter { loaded.items[it].type.isAutoGraded }

    if (loaded.testScope == "practice") {
        val correctCount = autoIndices.count { gradedItems[it] == true }
        val recIndices = autoIndices.filter { loaded.items[it].type.isReceptive }
        val prodIndices = autoIndices.filter { !loaded.items[it].type.isReceptive }
        val recRatio = if (recIndices.isEmpty()) 0.5 else recIndices.count { gradedItems[it] == true }.toDouble() / recIndices.size
        val prodRatio = if (prodIndices.isEmpty()) 0.5 else prodIndices.count { gradedItems[it] == true }.toDouble() / prodIndices.size
        userData.recordGrammarPracticeCompletion(
            topicId = loaded.targetId,
            unitId = loaded.unitId,
            levelId = loaded.levelId,
            stageIndex = loaded.practiceStageIndex.coerceIn(0, 3),
            correctCount = correctCount,
            totalCount = autoIndices.size,
            receptiveRatio = recRatio,
            productiveRatio = prodRatio,
            isFreeWrite = autoIndices.isEmpty() || loaded.practiceStageIndex == 3,
        )
        return
    }

    if (loaded.testScope == "unit_review") {
        userData.recordGrammarUnitReviewCompletion()
        return
    }

    if (autoIndices.isEmpty()) return

    if (loaded.testScope == "fsrs_review") {
        val byTopic = autoIndices.groupBy { loaded.itemTopicIds[it] ?: loaded.targetId }
        for ((topicId, indices) in byTopic) {
            val correctCount = indices.count { gradedItems[it] == true }
            val ratio = correctCount.toDouble() / indices.size
            val guessedCorrect = indices.count { gradedItems[it] == true && confidenceByIndex[it] == "guessed" }
            val anyGuessed = guessedCorrect > 0 && guessedCorrect >= correctCount
            val rating = when {
                ratio < 0.65 -> FsrsRating.AGAIN
                ratio < 0.85 || anyGuessed -> FsrsRating.HARD
                ratio >= 0.95 -> FsrsRating.EASY
                else -> FsrsRating.GOOD
            }
            val recIndices = indices.filter { loaded.items[it].type.isReceptive }
            val prodIndices = indices.filter { !loaded.items[it].type.isReceptive }
            val recRatio = if (recIndices.isEmpty()) 0.5 else recIndices.count { gradedItems[it] == true }.toDouble() / recIndices.size
            val prodRatio = if (prodIndices.isEmpty()) 0.5 else prodIndices.count { gradedItems[it] == true }.toDouble() / prodIndices.size
            val metaTopic = loaded.items.getOrNull(indices.first())?.targets ?: topicId
            userData.recordGrammarFsrsReview(
                topicId = topicId.ifBlank { metaTopic },
                unitId = loaded.unitId,
                levelId = loaded.levelId,
                rating = rating,
                receptiveCorrectRatio = recRatio,
                productiveCorrectRatio = prodRatio,
            )
        }
        settings.recordGrammarFsrsSeenItems(loaded.items.map { it.id })
        return
    }

    if (loaded.isTest) {
        val correctCount = autoIndices.count { gradedItems[it] == true }
        val recIndices = autoIndices.filter { loaded.items[it].type.isReceptive }
        val prodIndices = autoIndices.filter { !loaded.items[it].type.isReceptive }
        val recRatio = if (recIndices.isEmpty()) 0.5 else recIndices.count { gradedItems[it] == true }.toDouble() / recIndices.size
        val prodRatio = if (prodIndices.isEmpty()) 0.5 else prodIndices.count { gradedItems[it] == true }.toDouble() / prodIndices.size
        userData.recordGrammarTestAttempt(
            scope = loaded.testScope,
            targetId = loaded.targetId,
            unitId = loaded.unitId,
            levelId = loaded.levelId,
            correctCount = correctCount,
            totalCount = autoIndices.size,
            passMark = loaded.passMark,
            missedTargets = missedByIndex.values.distinct(),
            receptiveRatio = recRatio,
            productiveRatio = prodRatio,
        )
    }
}

private suspend fun loadSession(
    grammar: GrammarRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    scopeType: String,
    targetId: String,
    shuffleSeed: Int,
): LoadedGrammarSession? {
    fun maybeShuffle(items: List<GrammarItem>): List<GrammarItem> =
        if (shuffleSeed == 0) items else items.shuffled(java.util.Random(shuffleSeed.toLong()))

    suspend fun priorFailStreak(scope: String, id: String): Int {
        val attempts = runCatching { userData.grammarTestAttempts.first() }.getOrDefault(emptyList())
        return attempts
            .filter { it.scope == scope && it.targetId == id }
            .sortedByDescending { it.createdAtMs }
            .takeWhile { !it.passed }
            .count()
    }

    return when (scopeType) {
        "practice" -> {
            val parts = targetId.split("-")
            val topicId = if (parts.size >= 3) parts.take(3).joinToString("-") else targetId
            val topic = grammar.loadTopic(topicId) ?: return null
            val idx = topic.practice.indexOfFirst { it.id == targetId }.let { if (it >= 0) it else 0 }
            val ex = topic.practice.getOrNull(idx) ?: return null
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
                items = maybeShuffle(ex.items),
            )
        }
        "topic_test" -> {
            val topic = grammar.loadTopic(targetId) ?: return null
            val test = topic.test ?: return null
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
                priorConsecutiveFails = priorFailStreak("topic", topic.index.id),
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
                priorConsecutiveFails = priorFailStreak("unit", unit.index.id),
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
                priorConsecutiveFails = priorFailStreak("level", targetId),
                items = maybeShuffle(test.items),
            )
        }
        "fsrs_review" -> {
            val recentSeenIds = runCatching { settings.recentGrammarFsrsItemIds.first().toSet() }.getOrDefault(emptySet())
            val nowMs = System.currentTimeMillis()
            val rnd = java.util.Random(nowMs + shuffleSeed)

            fun prioritizedItems(topic: com.shohlabs.langlearn.domain.model.GrammarTopicDetail): List<GrammarItem> {
                val all = (topic.practice.filter { it.stage != "free" }.flatMap { it.items } + topic.test?.items.orEmpty())
                    .filter { it.type.isAutoGraded }
                val unseen = all.filter { it.id !in recentSeenIds }.shuffled(rnd)
                val seen = all.filter { it.id in recentSeenIds }.shuffled(rnd)
                return unseen + seen
            }

            if (targetId == "interleaved") {
                val progress = runCatching { userData.grammarProgress.first() }.getOrDefault(emptyList())
                val dueList = progress
                    .filter { (it.passed || it.nextReviewAtMs > 0L) && it.nextReviewAtMs in 1..nowMs }
                    .sortedBy { it.nextReviewAtMs }
                    .take(3)
                if (dueList.isEmpty()) return null

                val perTopic = dueList.mapNotNull { entry ->
                    grammar.loadTopic(entry.topicId)?.let { detail ->
                        detail to prioritizedItems(detail).take(3).toMutableList()
                    }
                }
                val interleaved = ArrayList<GrammarItem>(8)
                val itemTopicIds = HashMap<Int, String>()
                val kpMap = HashMap<String, String>()
                perTopic.forEach { (detail, _) ->
                    kpMap[detail.index.id] = detail.sections["Key Points"].orEmpty()
                }
                while (interleaved.size < 8 && perTopic.any { it.second.isNotEmpty() }) {
                    for ((detail, queue) in perTopic) {
                        if (queue.isNotEmpty() && interleaved.size < 8) {
                            itemTopicIds[interleaved.size] = detail.index.id
                            interleaved.add(queue.removeAt(0))
                        }
                    }
                }
                val firstMeta = perTopic.first().first.index
                LoadedGrammarSession(
                    title = "",
                    instruction = "",
                    isTest = false,
                    testScope = "fsrs_review",
                    targetId = firstMeta.id,
                    unitId = firstMeta.unitId,
                    levelId = firstMeta.level,
                    passMark = 0.75,
                    keyPointsMd = kpMap[firstMeta.id].orEmpty(),
                    itemTopicIds = itemTopicIds,
                    itemKeyPointsByTopic = kpMap,
                    fsrsMode = "interleaved",
                    items = interleaved,
                )
            } else {
                val topic = grammar.loadTopic(targetId) ?: return null
                val pool = prioritizedItems(topic).take(6)
                val kp = topic.sections["Key Points"].orEmpty()
                LoadedGrammarSession(
                    title = topic.index.title,
                    instruction = "",
                    isTest = false,
                    testScope = "fsrs_review",
                    targetId = topic.index.id,
                    unitId = topic.index.unitId,
                    levelId = topic.index.level,
                    passMark = 0.75,
                    keyPointsMd = kp,
                    itemKeyPointsByTopic = mapOf(topic.index.id to kp),
                    fsrsMode = "single",
                    items = pool,
                )
            }
        }
        else -> null
    }
}
