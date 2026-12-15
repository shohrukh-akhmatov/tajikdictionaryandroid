package com.shohlabs.langlearn.ui.study

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WritingAnalysisResult
import com.shohlabs.langlearn.domain.model.WritingAnalyzer
import com.shohlabs.langlearn.domain.model.WritingTrack
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WritingStudioScreen(
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenGrammarTopic: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessionId = remember { UUID.randomUUID().toString() }

    var selectedTrack by rememberSaveable { mutableStateOf(WritingTrack.DUE_WORDS) }
    var promptOffset by rememberSaveable { mutableIntStateOf(0) }
    var draft by rememberSaveable { mutableStateOf("") }
    var analysis by remember { mutableStateOf<WritingAnalysisResult?>(null) }

    val promptsForTrack = remember(selectedTrack) {
        WritingAnalyzer.PROMPTS.filter { it.track == selectedTrack }
    }
    val activePrompt = remember(promptsForTrack, promptOffset) {
        promptsForTrack[promptOffset % promptsForTrack.size.coerceAtLeast(1)]
    }

    val dueCards = remember(flashcards, selectedTrack) {
        if (selectedTrack != WritingTrack.DUE_WORDS) emptyList()
        else {
            val englishEligible = flashcards.filter {
                !it.isKnownSkipped && (it.lang == Language.ENGLISH.code || it.preview.any { ch -> ch in 'a'..'z' })
            }
            val prioritized = englishEligible.sortedWith(
                compareBy<com.shohlabs.langlearn.data.user.FlashcardEntity> { it.nextReviewAt }
                    .thenBy { it.stabilityDays },
            )
            prioritized.take(3)
        }
    }

    val targetWords = remember(dueCards, selectedTrack) {
        if (selectedTrack != WritingTrack.DUE_WORDS) emptyList()
        else dueCards.map { card ->
            if (card.lang == Language.ENGLISH.code) card.headword else card.preview.substringBefore(',').substringBefore(';').trim()
        }.filter { it.isNotBlank() }.ifEmpty {
            listOf("decision", "although", "improve")
        }
    }

    val liveDraftLower = remember(draft) { draft.lowercase() }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("Writing Studio", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WritingTrack.entries.forEach { track ->
                    FilterChip(
                        selected = selectedTrack == track,
                        onClick = {
                            selectedTrack = track
                            promptOffset = 0
                            analysis = null
                        },
                        label = { Text(track.label) },
                    )
                }
            }

            AppCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(activePrompt.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = "${activePrompt.level} · ${activePrompt.minWords}–${activePrompt.maxWords}w",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Text(activePrompt.prompt, style = MaterialTheme.typography.bodyMedium)

                    if (promptsForTrack.size > 1) {
                        TextButton(
                            onClick = {
                                promptOffset += 1
                                analysis = null
                            },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text("Switch prompt")
                        }
                    }

                    if (targetWords.isNotEmpty()) {
                        Text(
                            text = "Target words (turn green when used):",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            targetWords.forEach { word ->
                                val used = WritingAnalyzer.containsLemmaOrInflection(liveDraftLower, word)
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (used) {
                                        LocalExtendedColors.current.successContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                ) {
                                    Text(
                                        text = if (used) "✓ $word" else word,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (used) FontWeight.Bold else FontWeight.Medium,
                                        color = if (used) {
                                            LocalExtendedColors.current.success
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (activePrompt.suggestedConnectors.isNotEmpty()) {
                        Text(
                            text = "Connectors: ${activePrompt.suggestedConnectors.joinToString(" · ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft,
                onValueChange = {
                    draft = it
                    analysis = null
                },
                label = { Text("Write your response in English") },
                minLines = 5,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth(),
            )

            val liveWordCount = remember(draft) {
                draft.trim().split(Regex("\\s+")).count { it.isNotBlank() }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "$liveWordCount words (goal: ${activePrompt.minWords}+)",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (liveWordCount >= activePrompt.minWords) LocalExtendedColors.current.success else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (draft.isNotEmpty()) {
                    TextButton(onClick = { draft = ""; analysis = null }) {
                        Text("Clear")
                    }
                }
            }

            Button(
                enabled = draft.isNotBlank(),
                onClick = {
                    val res = WritingAnalyzer.analyze(
                        text = draft,
                        targetWords = targetWords,
                        minWords = activePrompt.minWords,
                        maxWords = activePrompt.maxWords,
                    )
                    analysis = res
                    scope.launch {
                        // Advance FSRS productionReps on verified target cards
                        dueCards.forEach { entity ->
                            val targetWord = if (entity.lang == Language.ENGLISH.code) entity.headword else entity.preview.substringBefore(',').trim()
                            if (targetWord in res.usedTargetWords) {
                                userData.recordGameReview(
                                    card = WordCardCandidate(
                                        entryId = entity.entryId,
                                        language = Language.fromCode(entity.lang),
                                        headword = entity.headword,
                                        preview = entity.preview,
                                        pos = null,
                                        frequency = 70,
                                        topic = null,
                                        exampleTg = null,
                                        examplePartner = null,
                                    ),
                                    isCorrect = true,
                                    usedHintOrNearMiss = false,
                                    responseMs = 4000L,
                                    wasRetriedInRound = false,
                                    skill = LearningSkill.PRODUCTION,
                                )
                            }
                        }
                        // Log detected grammar issues for closed error loop
                        res.issues.forEach { issue ->
                            userData.recordErrorEvent(
                                category = issue.grammarTopicId,
                                source = "writing_studio",
                                itemId = activePrompt.id,
                                sessionId = sessionId,
                                expectedText = issue.suggestion,
                                actualText = issue.original,
                            )
                        }
                        if (res.wordCount >= activePrompt.minWords) {
                            userData.recordRoundCompleted(bonusXp = 20)
                            Toast.makeText(context, "Writing checked (+20 XP)", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Check Writing (Offline)")
            }

            analysis?.let { res ->
                AppCard(
                    containerColor = if (res.issues.isEmpty()) {
                        LocalExtendedColors.current.successContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Score: ${res.scorePct}%",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(res.summary, style = MaterialTheme.typography.bodyMedium)

                        if (res.cohesionMarkersFound.isNotEmpty()) {
                            Text(
                                text = "Cohesion connectors used: ${res.cohesionMarkersFound.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalExtendedColors.current.success,
                            )
                        }

                        if (res.issues.isNotEmpty()) {
                            Text("Suggestions:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            res.issues.forEach { issue ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "\"${issue.original}\" -> ${issue.suggestion}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        Text(
                                            text = issue.reason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        OutlinedButton(
                                            onClick = { onOpenGrammarTopic(issue.grammarTopicId) },
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text("Review ${issue.grammarTopicId}")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
