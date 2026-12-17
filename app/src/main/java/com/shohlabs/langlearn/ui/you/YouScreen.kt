package com.shohlabs.langlearn.ui.you

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.cloud.StudyBuddyStatus
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.ImmersionMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun YouScreen(
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenWallet: () -> Unit,
    onOpenReferral: () -> Unit,
    onOpenPlus: () -> Unit,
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
    val coinBalance by userData.coinBalance.collectAsStateWithLifecycle(initialValue = 0)
    val aiMemoryEnabled by settings.aiMemoryEnabled.collectAsStateWithLifecycle(initialValue = true)
    val immersionLevelRaw by settings.immersionLevel.collectAsStateWithLifecycle(initialValue = "SUPPORT")
    val activeImmersion = remember(immersionLevelRaw) { ImmersionMode.fromCode(immersionLevelRaw) }
    val learnerGoalTag by settings.learnerGoalTag.collectAsStateWithLifecycle(initialValue = "")
    val recurringMistakes by settings.recurringMistakes.collectAsStateWithLifecycle(initialValue = emptyMap())
    val recurringFocus = remember(recurringMistakes) { SettingsRepository.recurringFocusWords(recurringMistakes) }
    val ifThenPlanSaved by settings.ifThenPlan.collectAsStateWithLifecycle(initialValue = "")
    var ifThenDraft by remember(ifThenPlanSaved) { mutableStateOf(ifThenPlanSaved) }
    val syncCode by settings.syncCode.collectAsStateWithLifecycle(initialValue = "")
    val linkedBuddyCode by settings.linkedBuddyCode.collectAsStateWithLifecycle(initialValue = "")
    val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val analyticsOptIn by settings.analyticsOptIn.collectAsStateWithLifecycle(initialValue = false)

    androidx.compose.runtime.LaunchedEffect(Unit) {
        val inst = settings.getOrCreateInstallId()
        userData.syncPendingCoinTransactions(inst)
    }

    val habit = remember(dailyStats, weeklyGoalDays) {
        ZeroWillpowerEngine.computeWeeklyHabit(dailyStats.map { it.toSnapshot() }, weeklyGoalDays)
    }
    var buddyStatus by remember { mutableStateOf<StudyBuddyStatus?>(null) }
    var buddyCodeInput by remember { mutableStateOf("") }
    var myBuddyCode by remember { mutableStateOf("") }
    val lastActiveDay = remember(dailyStats) { dailyStats.maxByOrNull { it.dateKey }?.dateKey }
    androidx.compose.runtime.LaunchedEffect(habit.completedDaysThisWeek, weeklyGoalDays, activeProfile.name, linkedBuddyCode, lastActiveDay) {
        val inst = settings.getOrCreateInstallId()
        val code = "BD-" + inst.replace("-", "").take(6).uppercase()
        myBuddyCode = code
        val alias = activeProfile.name.ifBlank { "Learner" }
        val sig = "$inst|$alias|${habit.completedDaysThisWeek}|${habit.goalDays}|${lastActiveDay.orEmpty()}"
        if (settings.getLastSyncedBuddySignature() != sig) {
            val synced = SupabaseSyncClient.upsertStudyBuddyProfile(
                installId = inst,
                buddyCode = code,
                displayAlias = alias,
                weeklyActiveDays = habit.completedDaysThisWeek,
                weeklyGoalDays = habit.goalDays,
                lastActiveDay = lastActiveDay,
            )
            if (synced != null) settings.setLastSyncedBuddySignature(sig)
        }
        if (linkedBuddyCode.isNotBlank() && buddyStatus == null) {
            buddyStatus = SupabaseSyncClient.linkStudyBuddy(inst, linkedBuddyCode)
        }
    }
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
    var showProfileSwitcher by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var restoreInput by remember { mutableStateOf("") }
    var syncBusy by remember { mutableStateOf(false) }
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
                        profileCount = profiles.size,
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

            item(key = "rewards_plus") {
                AppCard {
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable(onClick = onOpenWallet),
                        leadingContent = { Icon(Icons.Filled.AccountBalanceWallet, contentDescription = null, tint = LocalExtendedColors.current.accentAmber) },
                        headlineContent = { Text(stringResource(R.string.wallet_title)) },
                        supportingContent = { Text(stringResource(R.string.wallet_balance, coinBalance)) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable { guardAdultAction(onOpenReferral) },
                        leadingContent = { Icon(Icons.Filled.CardGiftcard, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(stringResource(R.string.referral_title)) },
                        supportingContent = { Text(stringResource(R.string.referral_you_subtitle)) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable { guardAdultAction(onOpenPlus) },
                        leadingContent = { Icon(Icons.Filled.WorkspacePremium, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
                        headlineContent = { Text(stringResource(R.string.plus_title)) },
                        supportingContent = { Text(if (plusActive) "Active" else stringResource(R.string.plus_subtitle), maxLines = 1) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    )
                }
            }

            item(key = "accountless_sync") {
                SectionHeader(title = stringResource(R.string.sync_code_title))
                Spacer(Modifier.height(6.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            stringResource(R.string.sync_code_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val displayCode = syncCode.ifBlank { "Tap Backup to generate" }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = displayCode,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            if (syncCode.isNotBlank()) {
                                IconButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Sync Code", syncCode))
                                    Toast.makeText(context, context.getString(R.string.copied), Toast.LENGTH_SHORT).show()
                                }) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.copy))
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !syncBusy,
                                onClick = {
                                    syncBusy = true
                                    scope.launch {
                                        val hadExistingCode = syncCode.isNotBlank()
                                        val code = syncCode.ifBlank {
                                            val chars = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
                                            val generated = buildString {
                                                repeat(12) { idx ->
                                                    if (idx > 0 && idx % 4 == 0) append('-')
                                                    append(chars.random())
                                                }
                                            }
                                            settings.setSyncCode(generated)
                                            generated
                                        }
                                        var abortPush = false
                                        var backupMessage = "Backed up anonymously"
                                        if (hadExistingCode) {
                                            when (val pulled = SupabaseSyncClient.pullSyncSnapshotResult(code)) {
                                                is SupabaseSyncClient.PullSnapshotResult.Found -> {
                                                    val imported = runCatching {
                                                        userData.importProfilesBackup(pulled.payload, settings)
                                                    }
                                                    if (imported.isFailure) {
                                                        abortPush = true
                                                        backupMessage = "Could not restore remote backup — local backup not pushed"
                                                    }
                                                }
                                                SupabaseSyncClient.PullSnapshotResult.NotFound -> Unit
                                                SupabaseSyncClient.PullSnapshotResult.Failed -> {
                                                    abortPush = true
                                                    backupMessage = "Offline — backup not pushed to protect remote data"
                                                }
                                            }
                                        }
                                        var ok = false
                                        if (!abortPush) {
                                            val json = userData.exportAllProfiles(settings)
                                            ok = SupabaseSyncClient.pushSyncSnapshot(code, json)
                                            backupMessage = if (ok) "Backed up anonymously" else "Offline — backup will wait"
                                        }
                                        syncBusy = false
                                        Toast.makeText(
                                            context,
                                            backupMessage,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Backup Now")
                            }
                            OutlinedButton(
                                enabled = !syncBusy,
                                onClick = { showRestoreDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Restore")
                            }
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

            item(key = "ai_memory") {
                AppCard {
                    ListItem(
                        colors = transparentRow,
                        leadingContent = { Icon(Icons.Filled.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
                        headlineContent = { Text(stringResource(R.string.ai_memory_title)) },
                        supportingContent = {
                            val goalPart = if (learnerGoalTag.isBlank()) "Goal: General · Level personalization on device" else "Goal: $learnerGoalTag"
                            val focusPart = if (recurringFocus.isEmpty()) "" else "\nFocus words: ${recurringFocus.joinToString(", ")}"
                            Text(goalPart + focusPart)
                        },
                        trailingContent = {
                            Switch(
                                checked = aiMemoryEnabled,
                                onCheckedChange = { enabled -> scope.launch { settings.setAiMemoryEnabled(enabled) } },
                            )
                        },
                    )
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("everyday", "travel", "work", "exam", "study").forEach { tag ->
                            FilterChip(
                                selected = learnerGoalTag.equals(tag, ignoreCase = true),
                                onClick = {
                                    scope.launch {
                                        settings.setLearnerGoalTag(if (learnerGoalTag.equals(tag, ignoreCase = true)) "" else tag)
                                    }
                                },
                                label = { Text(tag.replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }
                    if (learnerGoalTag.isNotBlank() || recurringFocus.isNotEmpty()) {
                        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
                        TextButton(
                            onClick = {
                                scope.launch {
                                    settings.setLearnerGoalTag("")
                                    settings.clearRecurringMistakes()
                                    settings.setAiMemoryEnabled(true)
                                }
                                Toast.makeText(context, "Cleared", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        ) {
                            Text(stringResource(R.string.ai_memory_clear))
                        }
                    }
                }
            }

            item(key = "study_buddy") {
                SectionHeader(title = "1-on-1 Study Buddy")
                Spacer(Modifier.height(6.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "Share your weekly goal days with 1 trusted friend and send 1 encouraging nudge per day.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = myBuddyCode.ifBlank { "BD-......" },
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            IconButton(onClick = {
                                if (myBuddyCode.isNotBlank()) {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Buddy Code", myBuddyCode))
                                    Toast.makeText(context, context.getString(R.string.copied), Toast.LENGTH_SHORT).show()
                                }
                            }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.copy))
                            }
                        }
                        if (buddyStatus != null && (buddyStatus!!.partnerCode.isNotBlank() || buddyStatus!!.partnerAlias.isNotBlank())) {
                            val b = buddyStatus!!
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text("${b.partnerAlias} (${b.partnerCode})", fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${b.partnerActiveDays} / ${b.partnerGoalDays} days this week",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LocalExtendedColors.current.success,
                                    )
                                }
                                Button(
                                    enabled = b.canNudgeToday && b.partnerCode.isNotBlank(),
                                    onClick = {
                                        guardAdultAction {
                                            scope.launch {
                                                val inst = settings.getOrCreateInstallId()
                                                val ok = SupabaseSyncClient.sendBuddyNudgeByCode(inst, b.partnerCode)
                                                Toast.makeText(
                                                    context,
                                                    if (ok) "Encouraging nudge sent!" else "Already nudged today.",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ) { Text("Nudge 1/day") }
                            }
                        } else {
                            OutlinedTextField(
                                value = buddyCodeInput,
                                onValueChange = { buddyCodeInput = it.uppercase() },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("Friend's BD-XXXXXX code") },
                            )
                            OutlinedButton(
                                enabled = buddyCodeInput.trim().length >= 5,
                                onClick = {
                                    guardAdultAction {
                                        scope.launch {
                                            val inst = settings.getOrCreateInstallId()
                                            val codeClean = buddyCodeInput.trim()
                                            val linked = SupabaseSyncClient.linkStudyBuddy(inst, codeClean)
                                            if (linked != null) {
                                                settings.setLinkedBuddyCode(linked.partnerCode.ifBlank { codeClean })
                                            }
                                            buddyStatus = linked
                                            Toast.makeText(
                                                context,
                                                if (linked != null) "Linked with ${linked.partnerAlias}!" else "Buddy code not found yet.",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                            ) { Text("Link Study Buddy") }
                        }
                    }
                }
            }

            item(key = "history_settings") {
                AppCard {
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
            profiles = profiles,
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

    if (showRestoreDialog) {
        AlertDialog(
            onDismissRequest = { showRestoreDialog = false },
            title = { Text(stringResource(R.string.sync_code_title)) },
            text = {
                OutlinedTextField(
                    value = restoreInput,
                    onValueChange = { restoreInput = it.uppercase() },
                    singleLine = true,
                    label = { Text("XXXX-XXXX-XXXX") },
                )
            },
            confirmButton = {
                Button(
                    enabled = restoreInput.trim().length >= 8 && !syncBusy,
                    onClick = {
                        val code = restoreInput.trim()
                        showRestoreDialog = false
                        syncBusy = true
                        scope.launch {
                            val result = SupabaseSyncClient.pullSyncSnapshotResult(code)
                            val count = when (result) {
                                is SupabaseSyncClient.PullSnapshotResult.Found ->
                                    runCatching { userData.importProfilesBackup(result.payload, settings) }.getOrNull()
                                else -> null
                            }
                            if (count != null) settings.setSyncCode(code)
                            syncBusy = false
                            val message = when {
                                count != null -> "Restored $count words"
                                result is SupabaseSyncClient.PullSnapshotResult.Failed -> "Offline — could not reach sync service"
                                else -> "Sync code not found"
                            }
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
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
