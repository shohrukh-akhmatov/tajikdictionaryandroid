package com.shohlabs.langlearn.ui.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R

import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.FluencyCheckpointStore
import com.shohlabs.langlearn.domain.model.FluencyCtaMode
import com.shohlabs.langlearn.domain.model.FluencyResumePolicy
import com.shohlabs.langlearn.domain.model.FluencySprintCheckpoint
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class SprintItem(
    val headword: String,
    val correctMeaning: String,
    val distractorMeaning: String,
    val correctOnRight: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FluencySprintScreen(
    userData: UserDataRepository,
    settings: SettingsRepository,
    onStartNormalPractice: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    normalPracticeAvailable: Boolean = false,
    ownerId: String? = null,
    storeIncarnation: String? = null,
    checkpointStore: FluencyCheckpointStore? = null,
) {
    val scope = rememberCoroutineScope()
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val confirmedCheckpoint = remember(checkpointStore, ownerId, storeIncarnation) {
        if (checkpointStore != null && !ownerId.isNullOrBlank() && !storeIncarnation.isNullOrBlank()) {
            checkpointStore.loadConfirmed(ownerId, storeIncarnation)
        } else {
            null
        }
    }
    val ctaMode = remember(confirmedCheckpoint, ownerId, storeIncarnation, checkpointStore) {
        FluencyResumePolicy.ctaMode(
            checkpoint = confirmedCheckpoint,
            currentOwnerId = ownerId,
            currentStoreIncarnation = storeIncarnation,
            confirmedDurable = checkpointStore != null,
        )
    }

    // Strictly draw only fluent/well-stabilized words — never NEW or RELEARNING.
    val fluentPool: List<FlashcardEntity> = remember(flashcards) {
        flashcards.filter { card ->
            card.isSuspended == 0 &&
                card.vocabState != VocabState.NEW.code &&
                card.vocabState != VocabState.RELEARNING.code &&
                card.preview.isNotBlank() &&
                (card.stabilityDays >= 7.0 || card.isKnownSkipped || card.vocabState == VocabState.KNOWN.code)
        }
    }

    val sprintDeck: List<SprintItem> = remember(fluentPool) {
        if (fluentPool.size < 4) {
            emptyList()
        } else {
            val shuffled = fluentPool.shuffled()
            shuffled.mapIndexed { idx, card ->
                val other = shuffled[(idx + 1 + (idx % (shuffled.size - 1))) % shuffled.size]
                SprintItem(
                    headword = card.headword,
                    correctMeaning = card.preview,
                    distractorMeaning = other.preview,
                    correctOnRight = idx % 2 == 1,
                )
            }
        }
    }

    var secondsLeft by remember(sprintDeck) { mutableIntStateOf(45) }
    var isRunning by remember(sprintDeck) { mutableStateOf(false) }
    var isFinished by remember(sprintDeck) { mutableStateOf(false) }
    var itemIdx by remember(sprintDeck) { mutableIntStateOf(0) }
    var answeredCount by remember(sprintDeck) { mutableIntStateOf(0) }
    var correctCount by remember(sprintDeck) { mutableIntStateOf(0) }
    var xpAwarded by remember(sprintDeck) { mutableStateOf(false) }

    LaunchedEffect(isRunning, secondsLeft) {
        if (!isRunning || isFinished) return@LaunchedEffect
        if (secondsLeft <= 0) {
            isRunning = false
            isFinished = true
            if (!xpAwarded) {
                xpAwarded = true
                if (checkpointStore != null && !ownerId.isNullOrBlank() && !storeIncarnation.isNullOrBlank()) {
                    checkpointStore.clear(ownerId, storeIncarnation)
                }
                scope.launch { userData.recordRoundCompleted(bonusXp = 15) }
            }
            return@LaunchedEffect
        }
        delay(1000L)
        secondsLeft -= 1
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.fluency_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        if (sprintDeck.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.fluency_locked_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.fluency_locked_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Button(onClick = onStartNormalPractice, enabled = normalPracticeAvailable, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.fluency_practice_deck))
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!isRunning && !isFinished) {
                Spacer(Modifier.height(12.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                        Text(stringResource(R.string.fluency_drill_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = stringResource(R.string.fluency_drill_body, sprintDeck.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Button(
                    onClick = {
                        if (ctaMode == FluencyCtaMode.CONTINUE && confirmedCheckpoint != null) {
                            itemIdx = confirmedCheckpoint.stageIndex.coerceIn(0, (sprintDeck.size - 1).coerceAtLeast(0))
                        }
                        isRunning = true
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        stringResource(
                            if (ctaMode == FluencyCtaMode.CONTINUE) R.string.lu_fluency_continue
                            else R.string.fluency_start,
                        ),
                    )
                }
            } else if (isFinished) {
                val elapsedSecs = (45 - secondsLeft).coerceAtLeast(1)
                val cpm = ((answeredCount * 60f) / elapsedSecs).toInt()
                Spacer(Modifier.height(12.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = LocalExtendedColors.current.success,
                            modifier = Modifier.size(56.dp),
                        )
                        Text(stringResource(R.string.fluency_complete_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = stringResource(R.string.fluency_complete_stats, correctCount, answeredCount, cpm),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            secondsLeft = 45
                            answeredCount = 0
                            correctCount = 0
                            itemIdx = 0
                            isFinished = false
                            isRunning = true
                            xpAwarded = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.fluency_sprint_again))
                    }
                    OutlinedButton(
                        onClick = { onBack() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.fluency_done))
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stringResource(R.string.fluency_seconds_left, secondsLeft), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.fluency_correct_count, correctCount), style = MaterialTheme.typography.titleMedium)
                    }
                    LinearProgressIndicator(
                        progress = { secondsLeft / 45f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                val current = sprintDeck[itemIdx % sprintDeck.size]
                AppCard(cornerRadius = 24.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = current.headword,
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.fluency_tap_meaning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                val leftText = if (current.correctOnRight) current.distractorMeaning else current.correctMeaning
                val rightText = if (current.correctOnRight) current.correctMeaning else current.distractorMeaning
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    listOf(false to leftText, true to rightText).forEach { (isRightBtn, label) ->
                        Surface(
                            onClick = {
                                answeredCount += 1
                                if (isRightBtn == current.correctOnRight) correctCount += 1
                                val nextStage = itemIdx + 1
                                itemIdx = nextStage
                                if (checkpointStore != null && !ownerId.isNullOrBlank() && !storeIncarnation.isNullOrBlank()) {
                                    checkpointStore.saveConfirmed(
                                        FluencySprintCheckpoint(
                                            ownerId = ownerId,
                                            storeIncarnation = storeIncarnation,
                                            stageIndex = nextStage,
                                            completedIds = emptyList(),
                                            updatedAtMs = System.currentTimeMillis(),
                                        ),
                                    )
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
