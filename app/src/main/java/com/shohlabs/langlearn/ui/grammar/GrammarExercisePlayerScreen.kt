package com.shohlabs.langlearn.ui.grammar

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.FsrsRating
import com.shohlabs.langlearn.domain.model.GrammarGradeResult
import com.shohlabs.langlearn.domain.model.GrammarGrader
import com.shohlabs.langlearn.domain.model.GrammarItem
import com.shohlabs.langlearn.domain.model.GrammarItemType
import com.shohlabs.langlearn.ui.components.AppCard
import kotlinx.coroutines.launch
import org.json.JSONObject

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
    val items: List<GrammarItem>,
)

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
    var shuffleSeed by remember { mutableIntStateOf(0) }
    val session by produceState<LoadedGrammarSession?>(initialValue = null, scopeType, targetId, shuffleSeed) {
        value = loadSession(grammar, scopeType, targetId, shuffleSeed)
    }
    val coinBalance by userData.coinBalance.collectAsStateWithLifecycle(initialValue = 0)
    val scope = rememberCoroutineScope()

    var currentIndex by remember(scopeType, targetId, shuffleSeed) { mutableIntStateOf(0) }
    var textAnswer by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf("") }
    val blankAnswers = remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateListOf<String>() }
    val orderedTokens = remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateListOf<Int>() }
    var selectedLeft by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf<String?>(null) }
    val matchedPairs = remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateMapOf<String, String>() }
    val rubricChecks = remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateMapOf<Int, Boolean>() }

    var hintTier by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableIntStateOf(0) }
    var lastGrade by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf<GrammarGradeResult?>(null) }
    var appealedCurrent by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf(false) }
    var showModelAnswer by remember(scopeType, targetId, shuffleSeed, currentIndex) { mutableStateOf(false) }

    val gradedItems = remember(scopeType, targetId, shuffleSeed) { mutableStateMapOf<Int, Boolean>() }
    val missedTargets = remember(scopeType, targetId, shuffleSeed) { mutableStateListOf<String>() }
    var finished by remember(scopeType, targetId, shuffleSeed) { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(session?.title ?: "Grammar Practice", fontWeight = FontWeight.Bold, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        val loaded = session
        if (loaded == null || loaded.items.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Loading exercises…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }

        if (finished) {
            val autoIndices = loaded.items.indices.filter { loaded.items[it].type.isAutoGraded }
            val totalAuto = autoIndices.size.coerceAtLeast(1)
            val correctAuto = autoIndices.count { gradedItems[it] == true }
            val scorePct = (correctAuto * 100) / totalAuto
            val passed = (correctAuto.toDouble() / totalAuto) >= loaded.passMark
            val uniqueMissed = missedTargets.distinct()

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
                                        loaded.testScope == "level" && passed -> "Course Level Completed!"
                                        loaded.isTest && passed -> "Test Passed ($scorePct%)"
                                        loaded.isTest -> "Review & Try Again ($scorePct%)"
                                        else -> "Practice Complete ($scorePct%)"
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                text = "$correctAuto / $totalAuto auto-graded items correct · Pass threshold ${(loaded.passMark * 100).toInt()}%",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (loaded.testScope == "level" && passed) {
                                Text(
                                    "You completed all curriculum exit checks for ${loaded.levelId} (internal course milestone, not an official CEFR exam).",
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
                                Text("Targeted Remediation", fontWeight = FontWeight.Bold)
                                Text(
                                    "Review the Form and Common Mistakes for each missed topic, then retake with shuffled items.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                targetsToReview.forEach { tId ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { onOpenRemediationTopic(tId, 2) },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("$tId · Form")
                                        }
                                        OutlinedButton(
                                            onClick = { onOpenRemediationTopic(tId, 3) },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("$tId · Notes & P2")
                                        }
                                    }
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
                            Text(" Retake")
                        }
                        Button(onClick = onBack, modifier = Modifier.weight(1f)) {
                            Text("Done")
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
                            "Item ${currentIndex + 1} of ${loaded.items.size}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            item.type.wire.replace('_', ' ').uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (currentIndex + 1).toFloat() / loaded.items.size },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (loaded.instruction.isNotBlank()) {
                        Text(
                            loaded.instruction,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (loaded.keyPointsMd.isNotBlank() && currentIndex == 0) {
                item {
                    AppCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("FSRS Key Points Refresher", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            GrammarMarkdownSection(markdown = loaded.keyPointsMd)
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
                                    text = "Cue: $cue",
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
                                    listOf("True" to "true", "False" to "false").forEach { (label, value) ->
                                        val selected = textAnswer == value
                                        OutlinedButton(
                                            onClick = { if (lastGrade == null) textAnswer = value },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(if (selected) "● $label" else label)
                                        }
                                    }
                                }
                            }

                            GrammarItemType.MATCH -> {
                                Text(
                                    "Tap a left item, then tap its matching right item:",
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
                                        label = { Text("Blank ${bIdx + 1}") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                ApostropheHelperBar(
                                    enabled = lastGrade == null,
                                    onInsert = { ch ->
                                        if (blankAnswers.isNotEmpty()) {
                                            blankAnswers[0] = blankAnswers[0] + ch
                                        }
                                    },
                                )
                            }

                            GrammarItemType.TRANSFORM,
                            GrammarItemType.ERROR_CORRECTION -> {
                                if (item.type == GrammarItemType.ERROR_CORRECTION && !item.error.isNullOrBlank()) {
                                    Text(
                                        "Highlighted error: \"${item.error}\"",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                OutlinedTextField(
                                    value = textAnswer,
                                    onValueChange = { if (lastGrade == null) textAnswer = it },
                                    label = { Text("Your corrected sentence") },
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
                                        text = built.ifBlank { "Tap words below in order…" },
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
                                    label = { Text("Write your response (self-check, min ${item.minWords} words)") },
                                    minLines = 4,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                val currentWords = textAnswer.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
                                Text(
                                    "$currentWords / ${item.minWords} words · Self-check practice (does not grant permanent mastery alone)",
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
                                OutlinedButton(onClick = { showModelAnswer = !showModelAnswer }) {
                                    Text(if (showModelAnswer) "Hide Model Answer" else "Show Model Answer")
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
                            }
                        }

                        if (hintTier > 0) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Hint $hintTier: ${GrammarGrader.hint(item, hintTier)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }

                        lastGrade?.let { res ->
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
                                            if (res.isCorrect) "Correct!" else "Expected: ${res.expectedDisplay}",
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    res.feedback?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (!res.isCorrect && !res.isSelfCheck && !appealedCurrent) {
                                        TextButton(onClick = {
                                            appealedCurrent = true
                                            gradedItems[currentIndex] = true
                                            scope.launch {
                                                val installId = runCatching { settings.getOrCreateInstallId() }.getOrNull()
                                                runCatching {
                                                    SupabaseSyncClient.submitContentFeedback(
                                                        installId = installId,
                                                        entryId = null,
                                                        headword = item.id,
                                                        feedbackType = "grammar_i_was_right",
                                                        payloadJson = JSONObject()
                                                            .put("item_id", item.id)
                                                            .put("input", textAnswer),
                                                    )
                                                }
                                            }
                                        }) {
                                            Text("I was right")
                                        }
                                    } else if (appealedCurrent) {
                                        Text("Marked as accepted & feedback sent.", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (lastGrade == null && hintTier < 3) {
                                OutlinedButton(
                                    onClick = {
                                        if (hintTier == 1 && coinBalance >= 5) {
                                            scope.launch {
                                                userData.spendCoins(5, "grammar_hint", "Grammar hint tier 2: ${item.id}")
                                            }
                                        }
                                        hintTier = (hintTier + 1).coerceAtMost(3)
                                    },
                                ) {
                                    Icon(Icons.Filled.Lightbulb, contentDescription = null)
                                    Text(
                                        when (hintTier) {
                                            0 -> " Hint (Free)"
                                            1 -> if (coinBalance >= 5) " Hint (5 coins)" else " Hint 2"
                                            else -> " Reveal"
                                        },
                                    )
                                }
                            }

                            if (lastGrade == null) {
                                Button(
                                    onClick = {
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
                                                missedTargets.add(item.targets ?: loaded.targetId)
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(if (item.type == GrammarItemType.FREE_WRITE) "Self-Check" else "Check")
                                }
                            } else {
                                Button(
                                    onClick = {
                                        if (currentIndex + 1 < loaded.items.size) {
                                            currentIndex++
                                        } else {
                                            finished = true
                                            scope.launch {
                                                persistSessionCompletion(loaded, gradedItems, missedTargets, userData)
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(if (currentIndex + 1 < loaded.items.size) "Next" else "Finish")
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
    missedTargets: List<String>,
    userData: UserDataRepository,
) {
    val autoIndices = loaded.items.indices.filter { loaded.items[it].type.isAutoGraded }
    if (autoIndices.isEmpty()) return
    val correctCount = autoIndices.count { gradedItems[it] == true }
    val recIndices = autoIndices.filter { loaded.items[it].type.isReceptive }
    val prodIndices = autoIndices.filter { !loaded.items[it].type.isReceptive }
    val recRatio = if (recIndices.isEmpty()) 0.5 else recIndices.count { gradedItems[it] == true }.toDouble() / recIndices.size
    val prodRatio = if (prodIndices.isEmpty()) 0.5 else prodIndices.count { gradedItems[it] == true }.toDouble() / prodIndices.size

    if (loaded.testScope == "fsrs_review") {
        val ratio = correctCount.toDouble() / autoIndices.size
        val rating = when {
            ratio < 0.65 -> FsrsRating.AGAIN
            ratio < 0.85 -> FsrsRating.HARD
            ratio >= 0.95 -> FsrsRating.EASY
            else -> FsrsRating.GOOD
        }
        userData.recordGrammarFsrsReview(
            topicId = loaded.targetId,
            unitId = loaded.unitId,
            levelId = loaded.levelId,
            rating = rating,
            receptiveCorrectRatio = recRatio,
            productiveCorrectRatio = prodRatio,
        )
    } else if (loaded.isTest) {
        userData.recordGrammarTestAttempt(
            scope = loaded.testScope,
            targetId = loaded.targetId,
            unitId = loaded.unitId,
            levelId = loaded.levelId,
            correctCount = correctCount,
            totalCount = autoIndices.size,
            passMark = loaded.passMark,
            missedTargets = missedTargets,
            receptiveRatio = recRatio,
            productiveRatio = prodRatio,
        )
    }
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
            val ex = topic.practice.firstOrNull { it.id == targetId } ?: topic.practice.firstOrNull() ?: return null
            LoadedGrammarSession(
                title = "${topic.index.title} · ${ex.stage.uppercase()}",
                instruction = ex.instruction,
                isTest = false,
                testScope = "practice",
                targetId = topic.index.id,
                unitId = topic.index.unitId,
                levelId = topic.index.level,
                passMark = 0.75,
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
        "fsrs_review" -> {
            val topic = grammar.loadTopic(targetId) ?: return null
            val pool = (topic.practice.filter { it.stage != "free" }.flatMap { it.items } + topic.test?.items.orEmpty())
                .shuffled(java.util.Random(System.currentTimeMillis() + shuffleSeed))
                .take(6)
            LoadedGrammarSession(
                title = "FSRS Review · ${topic.index.title}",
                instruction = "Refresh key points and answer rotating practice items.",
                isTest = false,
                testScope = "fsrs_review",
                targetId = topic.index.id,
                unitId = topic.index.unitId,
                levelId = topic.index.level,
                passMark = 0.75,
                keyPointsMd = topic.sections["Key Points"].orEmpty(),
                items = pool,
            )
        }
        else -> null
    }
}
