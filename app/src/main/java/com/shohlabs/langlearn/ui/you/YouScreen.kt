package com.shohlabs.langlearn.ui.you

import android.widget.Toast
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.ImmersionMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyPlan
import com.shohlabs.langlearn.ui.components.PlansButton
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.ParentGateDialog
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.study.ProfileHeaderChip
import com.shohlabs.langlearn.ui.study.ProfileSwitcherSheet
import com.shohlabs.langlearn.ui.study.localizedDisplayName
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors

/** Informational unavailable notices only: neither feature has an admitted data-action path. */
internal fun showUnavailableOnlineProfileFeatures(
    observedOwner: PracticeOwnership?,
    activeProfile: LearnerProfile,
    renderedFrame: PracticePresentation,
    currentFrame: PracticePresentation,
): Boolean = observedOwner != null &&
    observedOwner.registered && observedOwner.kind == ProfileKind.ADULT &&
    activeProfile.kind == ProfileKind.ADULT &&
    observedOwner.learner.profileId == activeProfile.id &&
    observedOwner.createdAtMs == activeProfile.createdAtMs &&
    renderedFrame === currentFrame && currentFrame.allows(observedOwner)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun YouScreen(
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProgress: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    val profiles by settings.profiles.collectAsStateWithLifecycle(initialValue = listOf(LearnerProfile.defaultProfile()))
    val profileStats by settings.profileStats.collectAsStateWithLifecycle(initialValue = emptyMap())
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val dailyStats by userData.dailyStats.collectAsStateWithLifecycle(initialValue = emptyList())
    val weeklyGoalDays by settings.weeklyGoalDays.collectAsStateWithLifecycle(initialValue = 3)
    val immersionLevelRaw by settings.immersionLevel.collectAsStateWithLifecycle(initialValue = "SUPPORT")
    val activeImmersion = remember(immersionLevelRaw) { ImmersionMode.fromCode(immersionLevelRaw) }
    val ifThenPlanSaved by settings.ifThenPlan.collectAsStateWithLifecycle(initialValue = "")
    var ifThenDraft by remember(ifThenPlanSaved) { mutableStateOf(ifThenPlanSaved) }
    val onlineNoticeOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val onlineNoticeFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val showOnlineUnavailable = showUnavailableOnlineProfileFeatures(
        onlineNoticeOwner, activeProfile, onlineNoticeFrame, settings.practicePresentation.value,
    )
    val analyticsOptIn by settings.analyticsOptIn.collectAsStateWithLifecycle(initialValue = false)

    val habit = remember(dailyStats, weeklyGoalDays) {
        ZeroWillpowerEngine.computeWeeklyHabit(dailyStats.map { it.toSnapshot() }, weeklyGoalDays)
    }
    // Study Buddy must not create an installation identity or disclose a learner's
    // name/habit merely by visiting You. Keep the stored link untouched while held.
    val recognitionCount = remember(flashcards) { flashcards.count { it.recognitionReps > 0 || it.repetitions > 0 } }
    val contextRecallCount = remember(flashcards) { flashcards.count { it.contextReps > 0 || it.masteryStage >= 2 } }
    val productionCount = remember(flashcards) { flashcards.count { it.productionReps > 0 || it.vocabState == VocabState.KNOWN.code } }
    val knownCount = remember(flashcards) {
        flashcards.count { it.isKnownSkipped || it.vocabState == VocabState.KNOWN.code || it.masteryStage >= 4 }
    }
    val milestones = remember(knownCount, activeProfile, profileStats) {
        val estimated = maxOf(knownCount, profileStats[activeProfile.id]?.knownWordsCount ?: 0)
        ZeroWillpowerEngine.realWorldMilestones(estimated)
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val plan by settings.studyPlan.collectAsStateWithLifecycle(initialValue = StudyPlan.FREE)
    val profileLimit = StudyAccessPolicy.effectiveProfileLimit(plan)
    var showProfileSwitcher by remember { mutableStateOf(false) }
    var parentGateAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val guardAdultAction: (() -> Unit) -> Unit = { action ->
        if (activeProfile.isChild) {
            parentGateAction = action
        } else {
            action()
        }
    }

    val transparentRow = ListItemDefaults.colors(containerColor = Color.Transparent)

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.tab_you), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.back),
                            )
                        }
                    }
                },
                actions = {
                    ProfileHeaderChip(
                        activeProfile = activeProfile,
                        profileCount = minOf(profiles.size, profileLimit),
                        onClick = { guardAdultAction { showProfileSwitcher = true } },
                    )
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "habit_card") {
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(activeProfile.localizedDisplayName(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                stringResource(R.string.weekly_streak_weeks, habit.weeklyStreakWeeks),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            stringResource(R.string.weekly_goal_days, habit.completedDaysThisWeek, habit.goalDays),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LinearProgressIndicator(
                            progress = { habit.fraction },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
                        )
                        if (habit.isPausedThisWeek) {
                            Text(
                                stringResource(R.string.weekly_streak_paused),
                                style = MaterialTheme.typography.labelMedium,
                                color = LocalExtendedColors.current.success,
                            )
                        }
                    }
                }
            }

            item(key = "skills") {
                SectionHeader(
                    title = "Skills & Progress",
                    actionLabel = stringResource(R.string.progress_link_title),
                    onAction = onOpenProgress,
                )
                Spacer(Modifier.height(6.dp))
                AppCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SkillMetricColumn("Recognition", recognitionCount, Modifier.weight(1f))
                        SkillMetricColumn("Context / Recall", contextRecallCount, Modifier.weight(1f))
                        SkillMetricColumn("Production", productionCount, Modifier.weight(1f))
                    }
                }
            }

            item(key = "mastery_6d") {
                val formRepsSum = remember(flashcards) { flashcards.sumOf { it.formReps } }
                val meaningRepsSum = remember(flashcards) { flashcards.sumOf { it.recognitionReps } }
                val contextRepsSum = remember(flashcards) { flashcards.sumOf { it.contextReps } }
                val collocationRepsSum = remember(flashcards) { flashcards.sumOf { it.collocationReps } }
                val receptiveRepsSum = remember(flashcards) { flashcards.sumOf { it.recognitionReps + it.listeningReps } }
                val productiveRepsSum = remember(flashcards) { flashcards.sumOf { it.productionReps } }

                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "6-Dimension Language Mastery",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )

                        val dimensions = listOf(
                            "Form & Spelling" to formRepsSum,
                            "Meaning Recognition" to meaningRepsSum,
                            "Context & Cloze" to contextRepsSum,
                            "Collocation & Grammar" to collocationRepsSum,
                            "Receptive (Reading/Audio)" to receptiveRepsSum,
                            "Productive (Typing/Spoken)" to productiveRepsSum,
                        )

                        dimensions.forEach { (name, count) ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("$count reps", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                                LinearProgressIndicator(
                                    progress = { (count.toFloat() / 50f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "milestones") {
                SectionHeader(title = stringResource(R.string.real_world_milestones))
                Spacer(Modifier.height(6.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        milestones.forEach { m ->
                            val label = when (m.id) {
                                "greetings" -> stringResource(R.string.milestone_greetings)
                                "cafe" -> stringResource(R.string.milestone_cafe)
                                "travel" -> stringResource(R.string.milestone_travel)
                                "work" -> stringResource(R.string.milestone_work)
                                else -> stringResource(R.string.milestone_media)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = if (m.unlocked) "✓ $label" else label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (m.unlocked) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (m.unlocked) LocalExtendedColors.current.success else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        "${minOf(m.currentKnownWords, m.targetKnownWords)} / ${m.targetKnownWords}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { m.progress },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "plans") { PlansButton(settings) }
            item(key = "accountless_sync") {
                if (showOnlineUnavailable) {
                    SectionHeader(title = stringResource(R.string.settings_backup))
                    Spacer(Modifier.height(6.dp))
                    AppCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(stringResource(R.string.cloud_backup_temporarily_unavailable))
                            // Manual JSON remains an existing separate Settings path.
                            Text(
                                stringResource(R.string.tab_settings) + " · " +
                                    stringResource(R.string.backup_export_profiles_title) + "\n" +
                                    stringResource(R.string.backup_import_profiles_title),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item(key = "if_then_plan") {
                SectionHeader(title = "If–Then Learning Plan")
                Spacer(Modifier.height(6.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "Optional implementation intention (e.g. \"After dinner, review 5 English words\").",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = ifThenDraft,
                            onValueChange = { ifThenDraft = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("My If–Then plan") },
                            placeholder = {
                                Text(
                                    text = "After dinner, I will review 5 words",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Button(
                                onClick = {
                                    scope.launch { settings.setIfThenPlan(ifThenDraft) }
                                    Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(10.dp),
                            ) { Text("Save") }
                            if (ifThenPlanSaved.isNotBlank() || ifThenDraft.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        ifThenDraft = ""
                                        scope.launch { settings.setIfThenPlan("") }
                                    },
                                ) { Text("Clear") }
                            }
                        }
                    }
                }
            }

            item(key = "immersion_dial") {
                SectionHeader(title = "Immersion Dial")
                Spacer(Modifier.height(6.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = activeImmersion.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = activeImmersion.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ImmersionMode.entries.forEach { modeOption ->
                                FilterChip(
                                    selected = activeImmersion == modeOption,
                                    onClick = { scope.launch { settings.setImmersionLevel(modeOption.code) } },
                                    label = { Text(modeOption.code.lowercase().replaceFirstChar { it.uppercase() }) },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "study_buddy") {
                if (showOnlineUnavailable) {
                    AppCard {
                        Text(
                            stringResource(R.string.study_buddy_temporarily_unavailable),
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "history_settings") {
                AppCard {
                    if (!activeProfile.isChild) {
                    ListItem(
                        colors = transparentRow,
                        leadingContent = { Icon(Icons.Filled.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
                        headlineContent = { Text("Anonymous Progress Metrics") },
                        supportingContent = { Text("Optional zero-PII study funnel telemetry") },
                        trailingContent = {
                            Switch(
                                checked = analyticsOptIn,
                                onCheckedChange = { enabled ->
                                    scope.launch {
                                        settings.setAnalyticsOptIn(enabled)
                                        if (enabled) {
                                            val inst = settings.getOrCreateInstallId()
                                            SupabaseSyncClient.logAnonymousFunnelEvent(
                                                installId = inst,
                                                eventName = "analytics_opt_in_enabled",
                                                props = org.json.JSONObject().put("platform", "android"),
                                            )
                                        }
                                    }
                                },
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable(onClick = onOpenHistory),
                        leadingContent = { Icon(Icons.Filled.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(stringResource(R.string.tab_history)) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable { guardAdultAction(onOpenSettings) },
                        leadingContent = { Icon(Icons.Filled.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(stringResource(R.string.tab_settings)) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showProfileSwitcher) {
        ProfileSwitcherSheet(
            settings = settings,
            profileLimit = profileLimit,
            profiles = if (profileLimit > 1) profiles else profiles.filter { it.id == activeProfile.id || (activeProfile.isChild && !it.isChild) },
            activeProfile = activeProfile,
            statsByProfile = profileStats,
            onSelectProfile = { id ->
                scope.launch { settings.switchProfile(id) }
                showProfileSwitcher = false
            },
            onAddProfileClick = {
                showProfileSwitcher = false
                onOpenSettings()
            },
            onEditProfileClick = {
                showProfileSwitcher = false
                onOpenSettings()
            },
            onDismiss = { showProfileSwitcher = false },
        )
    }

    parentGateAction?.let { action ->
        ParentGateDialog(
            onSuccess = {
                parentGateAction = null
                action()
            },
            onDismiss = { parentGateAction = null },
        )
    }
}

@Composable
private fun SkillMetricColumn(title: String, count: Int, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$count", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
