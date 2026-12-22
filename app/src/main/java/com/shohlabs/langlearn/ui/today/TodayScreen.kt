package com.shohlabs.langlearn.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Person
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.text.TajikTransliterator
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.ui.study.rememberWordGameSourceSnapshot
import com.shohlabs.langlearn.ui.study.sourceComebackPlan
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Entry
import com.shohlabs.langlearn.domain.model.ErrorEventSnapshot
import com.shohlabs.langlearn.domain.model.FluencyCheckpointStore
import com.shohlabs.langlearn.domain.model.FluencyCtaMode
import com.shohlabs.langlearn.domain.model.FluencyResumePolicy
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LookupToUseAction
import com.shohlabs.langlearn.domain.model.LookupToUsePhase
import com.shohlabs.langlearn.domain.model.LookupToUseSessionState
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import com.shohlabs.langlearn.domain.model.TodaySummaryPolicy
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.ModeSwitcher
import com.shohlabs.langlearn.ui.components.WordIllustration
import com.shohlabs.langlearn.ui.study.localizedDisplayName
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors

private data class TodayWordOfTheDay(
    val entry: Entry,
    val preview: String,
    val imageKey: String?,
)

@Composable
internal fun TodayDashboardSection(
    userData: UserDataRepository,
    settings: SettingsRepository,
    onContinuePractice: (WordGameLaunchSnapshot, Int, Boolean) -> Unit,
    onStartComeback: (WordGameLaunchSnapshot, List<Long>, Long) -> Unit,
    onOpenListening: () -> Unit,
    onOpenReader: () -> Unit,
    onOpenGrammarFsrsReview: () -> Unit = {},
    onOpenGrammarUnit: (String) -> Unit = {},
    onOpenGrammarRoadmap: () -> Unit = {},
    onOpenGrammarTopic: (String) -> Unit = {},
    onOpenWritingStudio: () -> Unit = {},
    onOpenPronunciationLab: () -> Unit = {},
    onOpenFluencySprint: () -> Unit = {},
    lookupToUseSession: LookupToUseSessionState? = null,
    lookupToUsePrompt: String = "",
    lookupToUseModelAnswer: String = "",
    onLookupToUseAction: (LookupToUseAction, String) -> Unit = { _, _ -> },
    onOpenLookupToUseDay7: () -> Unit = {},
    fluencyCheckpointStore: FluencyCheckpointStore? = null,
    fluencyStoreIncarnation: String? = null,
    modifier: Modifier = Modifier,
) {
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    val anchorCode by settings.routineAnchor.collectAsStateWithLifecycle(initialValue = "evening")
    val anchor = remember(anchorCode) { RoutineAnchor.fromCode(anchorCode) }
    val weeklyGoalDays by settings.weeklyGoalDays.collectAsStateWithLifecycle(initialValue = 3)
    val dueGoalSelection by settings.dailyGoalSelection.collectAsStateWithLifecycle(initialValue = null)
    val dueRowsFlow = remember(userData) { userData.observeTodayDueRows() }
    val dueRows by dueRowsFlow.collectAsStateWithLifecycle(initialValue = null)
    val autoLearnAll by settings.autoLearnAllLookups.collectAsStateWithLifecycle(initialValue = false)
    val sprinterExamTag by settings.sprinterExamTag.collectAsStateWithLifecycle(initialValue = "")
    val sprinterTargetEpochDay by settings.sprinterTargetEpochDay.collectAsStateWithLifecycle(initialValue = 0L)
    val ifThenPlan by settings.ifThenPlan.collectAsStateWithLifecycle(initialValue = "")

    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val history by userData.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val dailyStats by userData.dailyStats.collectAsStateWithLifecycle(initialValue = emptyList())
    val grammarProgress by userData.grammarProgress.collectAsStateWithLifecycle(initialValue = emptyList())
    val errorEvents by userData.errorEvents.collectAsStateWithLifecycle(initialValue = emptyList())
    val diagnosticReport by settings.diagnosticReport.collectAsStateWithLifecycle(initialValue = null)

    var selectedCardsCount by rememberSaveable { mutableIntStateOf(5) }
    val nowMs by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(30_000L)
            value = System.currentTimeMillis()
        }
    }

    val cardSnapshots = remember(flashcards) { flashcards.map { it.toSnapshot() } }
    val logSnapshots = remember(dailyStats) { dailyStats.map { it.toSnapshot() } }

    val habit = remember(logSnapshots, weeklyGoalDays) {
        ZeroWillpowerEngine.computeWeeklyHabit(logSnapshots, weeklyGoalDays)
    }
    val sourceSnapshot = rememberWordGameSourceSnapshot(userData, settings)
    val comebackAtMs = nowMs
    val comebackPlan = remember(sourceSnapshot, comebackAtMs) {
        sourceSnapshot?.let { sourceComebackPlan(it, comebackAtMs) }
    }
    val cappedDue = remember(dueRows, dueGoalSelection, nowMs) {
        dueRows?.cappedDue(dueGoalSelection, nowMs).orEmpty()
    }
    val dueGrammarTopics = remember(grammarProgress, nowMs) {
        grammarProgress
            .filter { (it.passed || it.nextReviewAtMs > 0L) && it.nextReviewAtMs in 1..nowMs }
            .sortedBy { it.nextReviewAtMs }
    }
    val weakGrammarUnits = remember(diagnosticReport) {
        diagnosticReport?.weakGrammarUnitIds.orEmpty().distinct()
    }
    val recurringErrorPatterns = remember(errorEvents) {
        ZeroWillpowerEngine.detectRecurringErrorPatterns(
            events = errorEvents.map { ErrorEventSnapshot(it.category, it.sessionId, it.createdAtMs) },
        )
    }
    val autoCaptureIds = remember(history, flashcards, autoLearnAll) {
        val counts = history.associate { it.entryId to it.lookupCount }
        val existingIds = flashcards.map { it.entryId }.toSet()
        ZeroWillpowerEngine.autoCaptureCandidateIds(counts, existingIds, autoLearnAll = autoLearnAll)
    }
    val knownCount = remember(flashcards) {
        flashcards.count { it.isKnownSkipped || it.vocabState == VocabState.KNOWN.code || it.masteryStage >= 4 }
    }
    val todayKey = remember(nowMs) { java.time.LocalDate.now().toString() }
    val completedTodayCount = remember(dailyStats, todayKey) {
        dailyStats.firstOrNull { it.dateKey == todayKey }?.wordsReviewed ?: 0
    }
    val totalDueEligible = remember(cardSnapshots, nowMs) {
        cardSnapshots.count { !it.isKnownSkipped && it.lastReviewedAtMs != null && it.nextReviewAtMs <= nowMs }
    }
    val dueQueueState = remember(totalDueEligible, completedTodayCount, comebackPlan, dueGoalSelection) {
        TodaySummaryPolicy.evaluateDueQueue(
            totalDueCount = totalDueEligible,
            completedTodayCount = completedTodayCount,
            isComebackMode = comebackPlan != null,
            requestedDailyGoal = dueGoalSelection?.second ?: ZeroWillpowerEngine.DEFAULT_DAILY_DUE_CAP,
        )
    }
    val honestCounts = remember(cardSnapshots, habit) {
        TodaySummaryPolicy.computeHonestCounts(
            cards = cardSnapshots,
            weeklyCompletedDays = habit.completedDaysThisWeek,
            weeklyGoalDays = habit.goalDays,
        )
    }
    val confirmedFluencyCheckpoint = remember(fluencyCheckpointStore, activeProfile.id, fluencyStoreIncarnation) {
        val store = fluencyCheckpointStore
        val inc = fluencyStoreIncarnation
        if (store != null && !inc.isNullOrBlank()) store.loadConfirmed(activeProfile.id, inc) else null
    }
    val fluencyCtaMode = remember(confirmedFluencyCheckpoint, activeProfile.id, fluencyStoreIncarnation, fluencyCheckpointStore) {
        FluencyResumePolicy.ctaMode(
            checkpoint = confirmedFluencyCheckpoint,
            currentOwnerId = activeProfile.id,
            currentStoreIncarnation = fluencyStoreIncarnation,
            confirmedDurable = fluencyCheckpointStore != null,
        )
    }
    val milestones = remember(knownCount) { ZeroWillpowerEngine.realWorldMilestones(knownCount) }
    val nextMilestone = remember(milestones) { milestones.firstOrNull { !it.unlocked } ?: milestones.last() }

    val approxMinutes = ((selectedCardsCount * 18 + 59) / 60).coerceAtLeast(1)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (lookupToUseSession != null && lookupToUseSession.phase != LookupToUsePhase.UNAVAILABLE) {
            LookupToUseCard(
                state = lookupToUseSession,
                promptText = lookupToUsePrompt,
                modelAnswer = lookupToUseModelAnswer,
                onAction = onLookupToUseAction,
                onOpenDay7 = onOpenLookupToUseDay7,
            )
        }

        if (dueQueueState.showPost50RestCue) {
            AppCard(containerColor = LocalExtendedColors.current.successContainer.copy(alpha = 0.65f)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.lu_post_50_rest_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.lu_post_50_rest_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (comebackPlan != null) {
            AppCard(
                containerColor = LocalExtendedColors.current.successContainer.copy(alpha = 0.7f),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.comeback_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.comeback_sub, comebackPlan.retainedPercentEstimate),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = { sourceSnapshot?.let { onStartComeback(it, comebackPlan.cardIds, comebackAtMs) } },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.continue_learning))
                    }
                }
            }
        }

        AppCard(
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val anchorLabel = when (anchor) {
                    RoutineAnchor.MORNING_TEA -> stringResource(R.string.anchor_morning_tea)
                    RoutineAnchor.COMMUTE -> stringResource(R.string.anchor_commute)
                    RoutineAnchor.LUNCH -> stringResource(R.string.anchor_lunch)
                    RoutineAnchor.EVENING -> stringResource(R.string.anchor_evening)
                }
                Text(
                    anchorLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                if (ifThenPlan.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "Plan: $ifThenPlan",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                AdaptiveChipRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf(
                        1 to stringResource(R.string.session_30s),
                        5 to stringResource(R.string.session_1m),
                        10 to stringResource(R.string.session_3m),
                    ).forEach { (size, label) ->
                        FilterChip(
                            selected = selectedCardsCount == size,
                            onClick = { selectedCardsCount = size },
                            label = { Text(label, maxLines = 1) },
                        )
                    }
                }
                Button(
                    onClick = { sourceSnapshot?.let { onContinuePractice(it, selectedCardsCount, it.rows.flashcards.isEmpty()) } },
                    enabled = sourceSnapshot != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${stringResource(R.string.continue_learning)} · ${stringResource(R.string.continue_subtitle_min, approxMinutes, selectedCardsCount)}",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        AppCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.weekly_goal_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.weekly_streak_weeks, habit.weeklyStreakWeeks),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    stringResource(R.string.weekly_goal_days, honestCounts.weeklyCompletedDays, honestCounts.weeklyDenominator),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(
                    progress = { habit.fraction },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.lu_counts_known, honestCounts.knownCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.lu_counts_mastered, honestCounts.masteredCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.lu_counts_app_learned, honestCounts.appLearnedCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (habit.isPausedThisWeek) {
                    Text(
                        stringResource(R.string.weekly_streak_paused),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalExtendedColors.current.success,
                    )
                }
                if (sprinterExamTag.isNotBlank() && sprinterTargetEpochDay > 0L) {
                    val daysLeft = (sprinterTargetEpochDay - java.time.LocalDate.now().toEpochDay()).coerceAtLeast(1L)
                    val dailyPace = SettingsRepository.sprinterDailyPace(daysLeft)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    ) {
                        Text(
                            "Sprinter (${sprinterExamTag.uppercase()}): ~$dailyPace cards/day · $daysLeft days left",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        if (recurringErrorPatterns.isNotEmpty()) {
            val topPattern = recurringErrorPatterns.first()
            AppCard(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Fix Recurring Pattern",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            text = "${topPattern.errorCount} mistakes across ${topPattern.distinctSessions} sessions in ${topPattern.category}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    Button(
                        onClick = {
                            if ("-T" in topPattern.category) {
                                onOpenGrammarTopic(topPattern.category)
                            } else {
                                onOpenGrammarRoadmap()
                            }
                        },
                    ) {
                        Text("Fix")
                    }
                }
            }
        }

        if (dueGrammarTopics.isNotEmpty() || weakGrammarUnits.isNotEmpty()) {
            AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (dueGrammarTopics.isNotEmpty()) {
                            Text(
                                text = if (dueGrammarTopics.size == 1) {
                                    stringResource(R.string.grammar_due_topic_one, 1)
                                } else {
                                    stringResource(R.string.grammar_due_topic_many, dueGrammarTopics.size)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.grammar_fsrs_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = stringResource(
                                    R.string.grammar_today_weak_title_fmt,
                                    weakGrammarUnits.take(3).joinToString(" · "),
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.grammar_today_weak_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (dueGrammarTopics.isNotEmpty()) {
                        Button(onClick = onOpenGrammarFsrsReview) {
                            Text(stringResource(R.string.grammar_review_btn))
                        }
                    } else {
                        OutlinedButton(onClick = { onOpenGrammarUnit(weakGrammarUnits.first()) }) {
                            Text(stringResource(R.string.grammar_today_practice_btn))
                        }
                    }
                }
            }
        }

        if (autoCaptureIds.isNotEmpty() || cappedDue.isNotEmpty()) {
            AppCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = sourceSnapshot != null) { sourceSnapshot?.let { onContinuePractice(it, selectedCardsCount, false) } }
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        text = if (autoCaptureIds.isNotEmpty()) {
                            stringResource(R.string.recommended_reason_lookups, autoCaptureIds.size)
                        } else {
                            stringResource(R.string.recommended_reason_due, cappedDue.size)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (dueQueueState.overflowCount > 0) {
                Text(
                    text = stringResource(
                        R.string.lu_due_overflow_note,
                        dueQueueState.visibleDueCount,
                        dueQueueState.totalDueCount,
                        dueQueueState.dailyCap,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = onOpenFluencySprint,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(
                        if (fluencyCtaMode == FluencyCtaMode.CONTINUE) R.string.lu_fluency_continue
                        else R.string.fluency_home_start,
                    ),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onOpenListening,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Filled.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.listening_mode_title), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenReader,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.reader_mode_title), maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = onOpenWritingStudio,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.writing_studio_title))
            }
            OutlinedButton(
                onClick = onOpenPronunciationLab,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Pronunciation Lab & Shadowing")
            }
        }

        val mLabel = when (nextMilestone.id) {
            "greetings" -> stringResource(R.string.milestone_greetings)
            "cafe" -> stringResource(R.string.milestone_cafe)
            "travel" -> stringResource(R.string.milestone_travel)
            "work" -> stringResource(R.string.milestone_work)
            else -> stringResource(R.string.milestone_media)
        }
        AppCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.real_world_milestones), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(mLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                LinearProgressIndicator(
                    progress = { nextMilestone.progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                )
                Text(
                    "${minOf(nextMilestone.currentKnownWords, nextMilestone.targetKnownWords)} / ${nextMilestone.targetKnownWords}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodayScreen(
    userData: UserDataRepository,
    settings: SettingsRepository,
    onContinuePractice: (WordGameLaunchSnapshot, Int, Boolean) -> Unit,
    onStartComeback: (WordGameLaunchSnapshot, List<Long>, Long) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenListening: () -> Unit,
    onOpenReader: () -> Unit,
    onOpenYou: () -> Unit = {},
    onOpenGrammarFsrsReview: () -> Unit = {},
    onOpenGrammarUnit: (String) -> Unit = {},
    onOpenGrammarRoadmap: () -> Unit = {},
    onOpenGrammarTopic: (String) -> Unit = {},
    onOpenWritingStudio: () -> Unit = {},
    onOpenPronunciationLab: () -> Unit = {},
    onOpenFluencySprint: () -> Unit = {},
    lookupToUseSession: LookupToUseSessionState? = null,
    lookupToUsePrompt: String = "",
    lookupToUseModelAnswer: String = "",
    onLookupToUseAction: (LookupToUseAction, String) -> Unit = { _, _ -> },
    onOpenLookupToUseDay7: () -> Unit = {},
    fluencyCheckpointStore: FluencyCheckpointStore? = null,
    fluencyStoreIncarnation: String? = null,
    modifier: Modifier = Modifier,
    dictionary: DictionaryRepository? = null,
    wordImages: WordImageCatalog = WordImageCatalog.Empty,
    onOpenEntry: (Long) -> Unit = {},
) {
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    val mode by settings.mode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_RU)
    val scope = rememberCoroutineScope()
    val anchorCode by settings.routineAnchor.collectAsStateWithLifecycle(initialValue = "evening")
    val anchor = remember(anchorCode) { RoutineAnchor.fromCode(anchorCode) }
    val weeklyGoalDays by settings.weeklyGoalDays.collectAsStateWithLifecycle(initialValue = 3)
    val dueGoalSelection by settings.dailyGoalSelection.collectAsStateWithLifecycle(initialValue = null)
    val dueRowsFlow = remember(userData) { userData.observeTodayDueRows() }
    val dueRows by dueRowsFlow.collectAsStateWithLifecycle(initialValue = null)
    val autoLearnAll by settings.autoLearnAllLookups.collectAsStateWithLifecycle(initialValue = false)
    val sprinterExamTag by settings.sprinterExamTag.collectAsStateWithLifecycle(initialValue = "")
    val sprinterTargetEpochDay by settings.sprinterTargetEpochDay.collectAsStateWithLifecycle(initialValue = 0L)
    val ifThenPlan by settings.ifThenPlan.collectAsStateWithLifecycle(initialValue = "")

    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val history by userData.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val dailyStats by userData.dailyStats.collectAsStateWithLifecycle(initialValue = emptyList())
    val grammarProgress by userData.grammarProgress.collectAsStateWithLifecycle(initialValue = emptyList())
    val errorEvents by userData.errorEvents.collectAsStateWithLifecycle(initialValue = emptyList())
    val diagnosticReport by settings.diagnosticReport.collectAsStateWithLifecycle(initialValue = null)

    var selectedCardsCount by rememberSaveable { mutableIntStateOf(5) }
    val nowMs by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(30_000L)
            value = System.currentTimeMillis()
        }
    }

    val cardSnapshots = remember(flashcards) { flashcards.map { it.toSnapshot() } }
    val logSnapshots = remember(dailyStats) { dailyStats.map { it.toSnapshot() } }

    val habit = remember(logSnapshots, weeklyGoalDays) {
        ZeroWillpowerEngine.computeWeeklyHabit(logSnapshots, weeklyGoalDays)
    }
    val sourceSnapshot = rememberWordGameSourceSnapshot(userData, settings)
    val comebackAtMs = nowMs
    val comebackPlan = remember(sourceSnapshot, comebackAtMs) {
        sourceSnapshot?.let { sourceComebackPlan(it, comebackAtMs) }
    }
    val cappedDue = remember(dueRows, dueGoalSelection, nowMs) {
        dueRows?.cappedDue(dueGoalSelection, nowMs).orEmpty()
    }
    val dueGrammarTopics = remember(grammarProgress, nowMs) {
        grammarProgress
            .filter { (it.passed || it.nextReviewAtMs > 0L) && it.nextReviewAtMs in 1..nowMs }
            .sortedBy { it.nextReviewAtMs }
    }
    val weakGrammarUnits = remember(diagnosticReport) {
        diagnosticReport?.weakGrammarUnitIds.orEmpty().distinct()
    }
    val recurringErrorPatterns = remember(errorEvents) {
        ZeroWillpowerEngine.detectRecurringErrorPatterns(
            events = errorEvents.map { ErrorEventSnapshot(it.category, it.sessionId, it.createdAtMs) },
        )
    }
    val autoCaptureIds = remember(history, flashcards, autoLearnAll) {
        val counts = history.associate { it.entryId to it.lookupCount }
        val existingIds = flashcards.map { it.entryId }.toSet()
        ZeroWillpowerEngine.autoCaptureCandidateIds(counts, existingIds, autoLearnAll = autoLearnAll)
    }
    val knownCount = remember(flashcards) {
        flashcards.count { it.isKnownSkipped || it.vocabState == VocabState.KNOWN.code || it.masteryStage >= 4 }
    }
    val todayKey = remember(nowMs) { java.time.LocalDate.now().toString() }
    val completedTodayCount = remember(dailyStats, todayKey) {
        dailyStats.firstOrNull { it.dateKey == todayKey }?.wordsReviewed ?: 0
    }
    val totalDueEligible = remember(cardSnapshots, nowMs) {
        cardSnapshots.count { !it.isKnownSkipped && it.lastReviewedAtMs != null && it.nextReviewAtMs <= nowMs }
    }
    val dueQueueState = remember(totalDueEligible, completedTodayCount, comebackPlan, dueGoalSelection) {
        TodaySummaryPolicy.evaluateDueQueue(
            totalDueCount = totalDueEligible,
            completedTodayCount = completedTodayCount,
            isComebackMode = comebackPlan != null,
            requestedDailyGoal = dueGoalSelection?.second ?: ZeroWillpowerEngine.DEFAULT_DAILY_DUE_CAP,
        )
    }
    val honestCounts = remember(cardSnapshots, habit) {
        TodaySummaryPolicy.computeHonestCounts(
            cards = cardSnapshots,
            weeklyCompletedDays = habit.completedDaysThisWeek,
            weeklyGoalDays = habit.goalDays,
        )
    }
    val confirmedFluencyCheckpoint = remember(fluencyCheckpointStore, activeProfile.id, fluencyStoreIncarnation) {
        val store = fluencyCheckpointStore
        val inc = fluencyStoreIncarnation
        if (store != null && !inc.isNullOrBlank()) store.loadConfirmed(activeProfile.id, inc) else null
    }
    val fluencyCtaMode = remember(confirmedFluencyCheckpoint, activeProfile.id, fluencyStoreIncarnation, fluencyCheckpointStore) {
        FluencyResumePolicy.ctaMode(
            checkpoint = confirmedFluencyCheckpoint,
            currentOwnerId = activeProfile.id,
            currentStoreIncarnation = fluencyStoreIncarnation,
            confirmedDurable = fluencyCheckpointStore != null,
        )
    }
    val milestones = remember(knownCount) { ZeroWillpowerEngine.realWorldMilestones(knownCount) }
    val nextMilestone = remember(milestones) { milestones.firstOrNull { !it.unlocked } ?: milestones.last() }

    val wordOfTheDay by produceState<TodayWordOfTheDay?>(initialValue = null, dictionary, wordImages, mode) {
        val repo = dictionary ?: return@produceState
        val entry = repo.illustratedWordOfTheDay(wordImages) ?: return@produceState
        val preview = repo.preview(entry.id, mode)
        val imageKey = wordImages.imageKeyFor(entry.language, entry.headword)
        value = TodayWordOfTheDay(entry = entry, preview = preview, imageKey = imageKey)
    }

    val approxMinutes = ((selectedCardsCount * 18 + 59) / 60).coerceAtLeast(1)

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text(stringResource(R.string.tab_today), fontWeight = FontWeight.Bold)
                        Text(
                            activeProfile.localizedDisplayName(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    Row(
                        modifier = Modifier.padding(end = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModeSwitcher(
                            mode = mode,
                            onModeChange = { chosen -> scope.launch { settings.setMode(chosen) } },
                        )
                        if (!activeProfile.isChild) {
                            Surface(
                                onClick = onOpenYou,
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Icon(
                                    Icons.Outlined.Person,
                                    contentDescription = stringResource(R.string.tab_you),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(7.dp).size(18.dp),
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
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
            item(key = "search_shortcut") {
                Surface(
                    onClick = onOpenSearch,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    tonalElevation = 1.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            stringResource(R.string.search_hint_generic),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            mode.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            wordOfTheDay?.let { wotd ->
                item(key = "word_of_the_day") {
                    AppCard(
                        onClick = { onOpenEntry(wotd.entry.id) },
                        borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.word_of_the_day).uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = wotd.entry.headword,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (wotd.entry.language == Language.TAJIK) {
                                    val latin = TajikTransliterator.toLatin(wotd.entry.headword)
                                    if (latin.isNotEmpty()) {
                                        Text(
                                            text = "/$latin/",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (wotd.preview.isNotBlank()) {
                                    Text(
                                        text = wotd.preview,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (wotd.imageKey != null) {
                                WordIllustration(
                                    imageKey = wotd.imageKey,
                                    contentDescription = wotd.entry.headword,
                                    size = 84.dp,
                                    cornerRadius = 14.dp,
                                )
                            }
                        }
                    }
                }
            }

            if (lookupToUseSession != null && lookupToUseSession.phase != LookupToUsePhase.UNAVAILABLE) {
                item(key = "lookup_to_use") {
                    LookupToUseCard(
                        state = lookupToUseSession,
                        promptText = lookupToUsePrompt,
                        modelAnswer = lookupToUseModelAnswer,
                        onAction = onLookupToUseAction,
                        onOpenDay7 = onOpenLookupToUseDay7,
                    )
                }
            }

            if (dueQueueState.showPost50RestCue) {
                item(key = "post_50_rest_cue") {
                    AppCard(containerColor = LocalExtendedColors.current.successContainer.copy(alpha = 0.65f)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.lu_post_50_rest_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.lu_post_50_rest_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (comebackPlan != null) {
                item(key = "comeback_card") {
                    AppCard(
                        containerColor = LocalExtendedColors.current.successContainer.copy(alpha = 0.7f),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                stringResource(R.string.comeback_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                stringResource(R.string.comeback_sub, comebackPlan.retainedPercentEstimate),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Button(
                                onClick = { sourceSnapshot?.let { onStartComeback(it, comebackPlan.cardIds, comebackAtMs) } },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(stringResource(R.string.continue_learning))
                            }
                        }
                    }
                }
            }

            item(key = "primary_continue") {
                AppCard(
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val anchorLabel = when (anchor) {
                            RoutineAnchor.MORNING_TEA -> stringResource(R.string.anchor_morning_tea)
                            RoutineAnchor.COMMUTE -> stringResource(R.string.anchor_commute)
                            RoutineAnchor.LUNCH -> stringResource(R.string.anchor_lunch)
                            RoutineAnchor.EVENING -> stringResource(R.string.anchor_evening)
                        }
                        Text(
                            anchorLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (ifThenPlan.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = "Plan: $ifThenPlan",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                        AdaptiveChipRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            listOf(
                                1 to stringResource(R.string.session_30s),
                                5 to stringResource(R.string.session_1m),
                                10 to stringResource(R.string.session_3m),
                            ).forEach { (size, label) ->
                                FilterChip(
                                    selected = selectedCardsCount == size,
                                    onClick = { selectedCardsCount = size },
                                    label = { Text(label, maxLines = 1) },
                                )
                            }
                        }
                        Button(
                            onClick = { sourceSnapshot?.let { onContinuePractice(it, selectedCardsCount, it.rows.flashcards.isEmpty()) } },
                    enabled = sourceSnapshot != null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${stringResource(R.string.continue_learning)} · ${stringResource(R.string.continue_subtitle_min, approxMinutes, selectedCardsCount)}",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            item(key = "weekly_goal") {
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.weekly_goal_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(R.string.weekly_streak_weeks, habit.weeklyStreakWeeks),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            stringResource(R.string.weekly_goal_days, honestCounts.weeklyCompletedDays, honestCounts.weeklyDenominator),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LinearProgressIndicator(
                            progress = { habit.fraction },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                stringResource(R.string.lu_counts_known, honestCounts.knownCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(R.string.lu_counts_mastered, honestCounts.masteredCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(R.string.lu_counts_app_learned, honestCounts.appLearnedCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (habit.isPausedThisWeek) {
                            Text(
                                stringResource(R.string.weekly_streak_paused),
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalExtendedColors.current.success,
                            )
                        }
                        if (sprinterExamTag.isNotBlank() && sprinterTargetEpochDay > 0L) {
                            val daysLeft = (sprinterTargetEpochDay - java.time.LocalDate.now().toEpochDay()).coerceAtLeast(1L)
                            val dailyPace = SettingsRepository.sprinterDailyPace(daysLeft)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            ) {
                                Text(
                                    "Sprinter (${sprinterExamTag.uppercase()}): ~$dailyPace cards/day · $daysLeft days left",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (recurringErrorPatterns.isNotEmpty()) {
                val topPattern = recurringErrorPatterns.first()
                item(key = "recurring_error_loop") {
                    AppCard(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Fix Recurring Pattern",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    text = "${topPattern.errorCount} mistakes across ${topPattern.distinctSessions} sessions in ${topPattern.category}.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                            Button(
                                onClick = {
                                    if ("-T" in topPattern.category) {
                                        onOpenGrammarTopic(topPattern.category)
                                    } else {
                                        onOpenGrammarRoadmap()
                                    }
                                },
                            ) {
                                Text("Fix")
                            }
                        }
                    }
                }
            }

            if (dueGrammarTopics.isNotEmpty() || weakGrammarUnits.isNotEmpty()) {
                item(key = "grammar_focus") {
                    AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (dueGrammarTopics.isNotEmpty()) {
                                    Text(
                                        text = if (dueGrammarTopics.size == 1) {
                                            stringResource(R.string.grammar_due_topic_one, 1)
                                        } else {
                                            stringResource(R.string.grammar_due_topic_many, dueGrammarTopics.size)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = stringResource(R.string.grammar_fsrs_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Text(
                                        text = stringResource(
                                            R.string.grammar_today_weak_title_fmt,
                                            weakGrammarUnits.take(3).joinToString(" · "),
                                        ),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = stringResource(R.string.grammar_today_weak_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (dueGrammarTopics.isNotEmpty()) {
                                Button(onClick = onOpenGrammarFsrsReview) {
                                    Text(stringResource(R.string.grammar_review_btn))
                                }
                            } else {
                                OutlinedButton(onClick = { onOpenGrammarUnit(weakGrammarUnits.first()) }) {
                                    Text(stringResource(R.string.grammar_today_practice_btn))
                                }
                            }
                        }
                    }
                }
            }

            if (autoCaptureIds.isNotEmpty() || cappedDue.isNotEmpty()) {
                item(key = "explainable_rec") {
                    AppCard(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = sourceSnapshot != null) { sourceSnapshot?.let { onContinuePractice(it, selectedCardsCount, false) } }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = if (autoCaptureIds.isNotEmpty()) {
                                    stringResource(R.string.recommended_reason_lookups, autoCaptureIds.size)
                                } else {
                                    stringResource(R.string.recommended_reason_due, cappedDue.size)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            item(key = "quick_modes") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onOpenListening,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Filled.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.listening_mode_title), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenReader,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.reader_mode_title), maxLines = 1)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onOpenWritingStudio,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Writing Studio", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenFluencySprint,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    if (fluencyCtaMode == FluencyCtaMode.CONTINUE) R.string.lu_fluency_continue
                                    else R.string.fluency_home_start,
                                ),
                            )
                        }
                    }
                    if (dueQueueState.overflowCount > 0) {
                        Text(
                            text = stringResource(
                                R.string.lu_due_overflow_note,
                                dueQueueState.visibleDueCount,
                                dueQueueState.totalDueCount,
                                dueQueueState.dailyCap,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenPronunciationLab,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pronunciation Lab & Shadowing")
                    }
                }
            }

            item(key = "next_milestone") {
                val mLabel = when (nextMilestone.id) {
                    "greetings" -> stringResource(R.string.milestone_greetings)
                    "cafe" -> stringResource(R.string.milestone_cafe)
                    "travel" -> stringResource(R.string.milestone_travel)
                    "work" -> stringResource(R.string.milestone_work)
                    else -> stringResource(R.string.milestone_media)
                }
                AppCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.real_world_milestones), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(mLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(
                            progress = { nextMilestone.progress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                        )
                        Text(
                            "${minOf(nextMilestone.currentKnownWords, nextMilestone.targetKnownWords)} / ${nextMilestone.targetKnownWords}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
