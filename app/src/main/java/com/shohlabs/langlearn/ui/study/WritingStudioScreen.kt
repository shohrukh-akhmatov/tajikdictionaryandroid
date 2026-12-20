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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WritingAnalysisResult
import com.shohlabs.langlearn.domain.model.WritingAnalyzer
import com.shohlabs.langlearn.domain.model.WritingTrack
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.StudyFeatureGateScreen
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
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    var unlocked by rememberSaveable { mutableStateOf(false) }
    if (!unlocked && !activeProfile.isChild) {
        StudyFeatureGateScreen(
            title = stringResource(R.string.writing_studio_title),
            message = stringResource(R.string.gate_writing_studio_msg),
            isChildProfile = false,
            onBack = onBack,
            onUnlocked = { unlocked = true },
            modifier = modifier,
        )
        return
    }
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessionId = remember { UUID.randomUUID().toString() }

    var selectedTrack by rememberSaveable { mutableStateOf(WritingTrack.DUE_WORDS) }
    var promptOffset by rememberSaveable { mutableIntStateOf(0) }
    var draft by rememberSaveable { mutableStateOf("") }
    var analysis by remember { mutableStateOf<WritingAnalysisResult?>(null) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var rewardedCheck by rememberSaveable(sessionId) { mutableStateOf(false) }
    var reviewedIdsRaw by rememberSaveable(sessionId) { mutableStateOf("") }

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
                !it.isKnownSkipped && it.isSuspended == 0 && (it.lang == Language.ENGLISH.code || it.preview.any { ch -> ch in 'a'..'z' })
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
                title = { Text(stringResource(R.string.writing_studio_title), fontWeight = FontWeight.Bold) },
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
                                text = stringResource(R.string.writing_studio_level_meta, activePrompt.level, activePrompt.minWords, activePrompt.maxWords),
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
                            Text(stringResource(R.string.writing_studio_switch_prompt))
                        }
                    }

                    if (targetWords.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.writing_studio_target_words),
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
                            text = stringResource(R.string.writing_studio_connectors, activePrompt.suggestedConnectors.joinToString(" · ")),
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
                placeholder = {
                    Text(
                        text = stringResource(R.string.writing_studio_placeholder),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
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
                    text = stringResource(R.string.writing_studio_word_count, liveWordCount, activePrompt.minWords),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (liveWordCount >= activePrompt.minWords) LocalExtendedColors.current.success else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (draft.isNotEmpty()) {
                    TextButton(onClick = { draft = ""; analysis = null }) {
                        Text(stringResource(R.string.clear))
                    }
                }
            }

            Button(
                enabled = draft.isNotBlank() && !isAnalyzing,
                onClick = {
                    val draftSnapshot = draft
                    val targetsSnapshot = targetWords
                    val promptSnapshot = activePrompt
                    isAnalyzing = true
                    scope.launch {
                        val res = WritingAnalyzer.analyzeAsync(
                            text = draftSnapshot,
                            targetWords = targetsSnapshot,
                            minWords = promptSnapshot.minWords,
                            maxWords = promptSnapshot.maxWords,
                        )
                        isAnalyzing = false
                        if (draft == draftSnapshot) {
                            analysis = res
                        }
                        val now = System.currentTimeMillis()
                        val alreadyReviewed = reviewedIdsRaw.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
                        val dueNow = dueCards.filter {
                            !it.isKnownSkipped && it.isSuspended == 0 &&
                                it.nextReviewAt <= now && it.entryId !in alreadyReviewed
                        }
                        val newlyReviewed = ArrayList<Long>()
                        // Advance FSRS productionReps only on cards that are actually due, once per session.
                        dueNow.forEach { entity ->
                            val targetWord = if (entity.lang == Language.ENGLISH.code) entity.headword else entity.preview.substringBefore(',').trim()
                            if (targetWord in res.usedTargetWords) {
                                val lang = Language.entries.firstOrNull { it.code == entity.lang } ?: Language.TAJIK
                                userData.recordGameReview(
                                    card = WordCardCandidate(
                                        entryId = entity.entryId,
                                        language = lang,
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
                                newlyReviewed += entity.entryId
                            }
                        }
                        if (newlyReviewed.isNotEmpty()) {
                            reviewedIdsRaw = (alreadyReviewed + newlyReviewed).joinToString(",")
                        }
                        // Log detected grammar issues for closed error loop
                        res.issues.forEach { issue ->
                            userData.recordErrorEvent(
                                category = issue.grammarTopicId,
                                source = "writing_studio",
                                itemId = promptSnapshot.id,
                                sessionId = sessionId,
                                expectedText = issue.suggestion,
                                actualText = issue.original,
                            )
                        }
                        if (res.wordCount >= promptSnapshot.minWords && !rewardedCheck) {
                            rewardedCheck = true
                            userData.recordRoundCompleted(bonusXp = 20)
                            Toast.makeText(context, context.getString(R.string.writing_studio_checked_toast), Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (isAnalyzing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.writing_studio_check_offline))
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
                            text = stringResource(R.string.writing_studio_score, res.scorePct),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(res.summary, style = MaterialTheme.typography.bodyMedium)

                        if (res.cohesionMarkersFound.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.writing_studio_cohesion_used, res.cohesionMarkersFound.joinToString(", ")),
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalExtendedColors.current.success,
                            )
                        }

                        if (res.issues.isNotEmpty()) {
                            Text(stringResource(R.string.writing_studio_suggestions), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            res.issues.forEach { issue ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = stringResource(R.string.writing_studio_suggestion_item, issue.original, issue.suggestion),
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
                                            Text(stringResource(R.string.writing_studio_review_topic, issue.grammarTopicId))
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
