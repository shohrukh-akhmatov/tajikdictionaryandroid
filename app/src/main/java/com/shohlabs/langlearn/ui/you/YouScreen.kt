package com.shohlabs.langlearn.ui.you

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.LearnerPreferenceChange
import com.shohlabs.langlearn.data.settings.LearnerPreferencesSnapshot
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.ImmersionMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyPlan
import com.shohlabs.langlearn.ui.components.PlansButton
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.ParentGateDialog
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.study.ProfileHeaderChip
import com.shohlabs.langlearn.ui.study.ProfileSwitcherSheet
import com.shohlabs.langlearn.ui.study.localizedDisplayName
import com.shohlabs.langlearn.ui.study.rememberWordGameSourceSnapshot
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors

/** Informational unavailable notices only: neither feature has an admitted data-action path. */
internal fun showUnavailableOnlineProfileFeatures(
    observedOwner: PracticeOwnership?,
    activeProfile: LearnerProfile,
    renderedFrame: PracticePresentation,
    currentFrame: PracticePresentation,
): Boolean = observedOwner != null &&
    observedOwner.admitsAdultFeature &&
    activeProfile.kind == ProfileKind.ADULT &&
    observedOwner.learner.profileId == activeProfile.id &&
    observedOwner.createdAtMs == activeProfile.createdAtMs &&
    renderedFrame === currentFrame && currentFrame.allows(observedOwner)

/** The unverified metrics provider cannot be enabled from You. OFF is monotonic. */
internal fun admitsYouMetricsDisable(
    requestedEnabled: Boolean, preference: Boolean?, owner: PracticeOwnership?, exactCurrent: Boolean,
): Boolean = !requestedEnabled && preference == true && (owner?.registered == true || owner?.admitsAdultFeature == true) &&
    owner?.kind == ProfileKind.ADULT && exactCurrent

/** Only a coherent mounted learner snapshot may supply personal progress. */
internal fun admitsYouProgress(
    sourceOwner: PracticeOwnership?,
    observedOwner: PracticeOwnership?,
    activeProfile: LearnerProfile,
    renderedFrame: PracticePresentation,
    currentFrame: PracticePresentation,
): Boolean = sourceOwner != null && sourceOwner == observedOwner &&
    sourceOwner.learner.profileId == activeProfile.id &&
    sourceOwner.createdAtMs == activeProfile.createdAtMs && sourceOwner.kind == activeProfile.kind &&
    renderedFrame === currentFrame && currentFrame.allows(sourceOwner)

/** Counts recorded activity, not CEFR, proficiency, unaided production, or mastery. */
internal data class YouPracticeEvidence(
    val markedKnown: Int,
    val reviewed: Int,
    val higherReviewStage: Int,
    val form: Int,
    val recognition: Int,
    val context: Int,
    val collocation: Int,
    val listening: Int,
    val production: Int,
    val milestoneWords: Int,
)

internal fun computeYouPracticeEvidence(
    cards: List<FlashcardEntity>, nowMs: Long = System.currentTimeMillis(),
): YouPracticeEvidence {
    // Ignore impossible IDs and ambiguous duplicate rows instead of inventing
    // evidence. The Room primary key normally already guarantees uniqueness.
    val unique = cards.filter { it.entryId > 0L }.groupBy { it.entryId }.values
        .mapNotNull { it.singleOrNull() }
        .filter { card -> Language.entries.any { it.code == card.lang } && card.headword.isNotBlank() }
    fun recordedSkill(card: FlashcardEntity): Boolean =
        card.formReps > 0 || card.recognitionReps > 0 || card.contextReps > 0 ||
            card.collocationReps > 0 || card.listeningReps > 0 || card.productionReps > 0
    // Mark-known itself writes lastReviewedAt, repetitions and stage 4.
    // Those fields alone cannot establish actual skill practice, especially for
    // older records whose manual flag may have been cleared. Count only rows
    // with a review timestamp and explicit recorded skill activity. Preexisting
    // skill counters on a subsequently self-marked card remain visible.
    // A clock rollback or malformed future review cannot establish evidence on
    // this observation. Do not change its persisted scheduling or history.
    val reviewed = unique.filter { it.lastReviewedAt?.let { timestamp -> timestamp in 1L..nowMs } == true && recordedSkill(it) }
    // KNOWN can also be set by the scheduler (not only by manual marking).
    // Only the explicit isKnownSkipped flag identifies a manual Known mark.
    // Suspended cards can retain historical skill activity but are not active
    // advanced-review or milestone evidence while suspended.
    val higherStage = reviewed.filter { !it.isKnownSkipped && it.isSuspended == 0 && it.masteryStage >= 4 }
    return YouPracticeEvidence(
        markedKnown = unique.count { it.isKnownSkipped },
        reviewed = reviewed.size,
        higherReviewStage = higherStage.size,
        form = reviewed.count { it.formReps > 0 },
        recognition = reviewed.count { it.recognitionReps > 0 },
        context = reviewed.count { it.contextReps > 0 },
        collocation = reviewed.count { it.collocationReps > 0 },
        listening = reviewed.count { it.listeningReps > 0 },
        production = reviewed.count { it.productionReps > 0 },
        milestoneWords = higherStage.count { it.productionReps > 0 },
    )
}

internal enum class YouLocalAction { PROFILES, SETTINGS }

/** Identity of one rendered UI action; never transfer the parent's answer to another request. */
internal class YouLocalActionToken(
    val owner: PracticeOwnership,
    private val frame: PracticePresentation,
    private val visit: Any,
    val action: YouLocalAction,
) {
    fun permits(currentOwner: PracticeOwnership?, currentFrame: PracticePresentation, currentVisit: Any?): Boolean =
        currentOwner == owner && currentFrame === frame && currentVisit === visit && currentFrame.allows(owner)

    fun canApprove(
        presented: YouLocalActionToken?,
        currentOwner: PracticeOwnership?,
        currentFrame: PracticePresentation,
        currentVisit: Any?,
    ): Boolean = presented === this && owner.kind == ProfileKind.CHILD &&
        permits(currentOwner, currentFrame, currentVisit)
}

private class YouLocalActionRequest(
    val token: YouLocalActionToken,
    val source: WordGameLaunchSnapshot,
)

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
    val observedLearnerPreferences by settings.learnerPreferences.collectAsStateWithLifecycle(initialValue = null)
    val onlineNoticeOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val onlineNoticeFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    @Suppress("StateFlowValueCalledInComposition")
    val liveOnlineNoticeFrame = settings.practicePresentation.value
    val learnerPreferences = observedLearnerPreferences?.takeIf {
        it.matches(activeProfile, liveOnlineNoticeFrame) && it.frame === onlineNoticeFrame
    }
    val activeImmersion = learnerPreferences?.let { ImmersionMode.fromCode(it.immersionLevel) }
    val ifThenPlanSaved = learnerPreferences?.ifThenPlan.orEmpty()
    var ifThenDraft by remember(learnerPreferences?.owner, learnerPreferences?.frame, ifThenPlanSaved) {
        mutableStateOf(ifThenPlanSaved)
    }
    val showOnlineUnavailable = showUnavailableOnlineProfileFeatures(
        onlineNoticeOwner, activeProfile, onlineNoticeFrame, liveOnlineNoticeFrame,
    )
    val analyticsOptIn by settings.analyticsOptIn.collectAsStateWithLifecycle(initialValue = null)
    val metricsWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)

    // The existing snapshot helper qualifies the actual mounted Room receipt,
    // learner activation and Settings frame. Ambient row flows are not render data.
    val source = rememberWordGameSourceSnapshot(userData, settings)
    val progressSource = source?.takeIf {
        admitsYouProgress(it.settings.owner, onlineNoticeOwner, activeProfile, onlineNoticeFrame,
            settings.practicePresentation.value)
    }
    val metricsAttachmentCurrent = if (progressSource == null) false else
        progressSource.receipt.settingsAttachment.isCurrent.collectAsStateWithLifecycle().value
    val habit = remember(progressSource) {
        progressSource?.let {
            ZeroWillpowerEngine.computeWeeklyHabit(it.rows.dailyStats.map { day -> day.toSnapshot() },
                it.settings.weeklyGoalDays)
        }
    }
    val evidenceNowMs = System.currentTimeMillis()
    val evidence = remember(progressSource, evidenceNowMs) {
        progressSource?.rows?.flashcards?.let { computeYouPracticeEvidence(it, evidenceNowMs) }
    }
    // A cached placement estimate or manual Known mark cannot prove production
    // or automatically unlock a real-world skill milestone.
    val milestones = remember(evidence) {
        evidence?.let { ZeroWillpowerEngine.realWorldMilestones(it.milestoneWords) }.orEmpty()
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val plan by settings.studyPlan.collectAsStateWithLifecycle(initialValue = StudyPlan.FREE)
    val profileLimit = StudyAccessPolicy.effectiveProfileLimit(plan)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var actionVisit by remember(lifecycle, settings, userData) { mutableStateOf<Any?>(null) }
    var admittingAction by remember { mutableStateOf<YouLocalActionRequest?>(null) }
    var profileSwitcherAction by remember { mutableStateOf<YouLocalActionRequest?>(null) }
    var parentGateAction by remember { mutableStateOf<YouLocalActionRequest?>(null) }
    val latestSource by rememberUpdatedState(progressSource)
    val latestProfiles by rememberUpdatedState(profiles)
    val latestOpenSettings by rememberUpdatedState(onOpenSettings)
    val latestMetricsPreference by rememberUpdatedState(analyticsOptIn)
    var metricsDisableRequest by remember(settings, userData) { mutableStateOf<Any?>(null) }
    val latestLearnerPreferences by rememberUpdatedState(learnerPreferences)
    var preferenceWrite by remember(settings, userData) { mutableStateOf<Any?>(null) }

    fun writeLearnerPreference(rendered: LearnerPreferencesSnapshot?, visit: Any?,
                               change: LearnerPreferenceChange, savedToast: Boolean = false) {
        val snapshot = rendered ?: return
        if (preferenceWrite != null || visit == null) return
        val request = Any()
        preferenceWrite = request
        fun current(): Boolean {
            val latest = latestLearnerPreferences
            return preferenceWrite === request && actionVisit === visit &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                latest != null && latest.owner == snapshot.owner && latest.frame === snapshot.frame &&
                settings.practicePresentation.value === snapshot.frame && snapshot.frame.allows(snapshot.owner)
        }
        scope.launch {
            try {
                if (current() && settings.updateLearnerPreference(snapshot, change, ::current) && current()) {
                    if (change is LearnerPreferenceChange.IfThenPlan) {
                        ifThenDraft = change.plan.trim().take(120)
                    }
                    if (savedToast) Toast.makeText(context, R.string.entry_word_saved_status, Toast.LENGTH_SHORT).show()
                }
            } finally {
                if (preferenceWrite === request) preferenceWrite = null
            }
        }
    }

    // The preference is an old global privacy switch, not learner statistics.
    // OFF may be requested only from the exact currently mounted registered adult.
    fun metricsOwnerCurrent(rendered: WordGameLaunchSnapshot, frame: PracticePresentation, visit: Any?): Boolean {
        val current = latestSource ?: return false
        val witness = metricsWitness ?: return false
        val receipt = rendered.receipt
        return visit != null && actionVisit === visit &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            current.receipt === receipt && current.settings.owner == rendered.settings.owner &&
            showUnavailableOnlineProfileFeatures(rendered.settings.owner, activeProfile, frame,
                settings.practicePresentation.value) &&
            receipt.settingsAttachment.isCurrent.value && receipt.mountedStore.witness === witness &&
            userData.currentLearnStoreWitness() === witness &&
            userData.isCurrentReaderLibraryMount(receipt, frame, witness)
    }

    fun disableMetrics(requestedEnabled: Boolean, rendered: WordGameLaunchSnapshot?,
                       frame: PracticePresentation, visit: Any?) {
        val snapshot = rendered ?: return
        if (metricsDisableRequest != null || !admitsYouMetricsDisable(requestedEnabled,
                latestMetricsPreference, snapshot.settings.owner, metricsOwnerCurrent(snapshot, frame, visit))) return
        val request = Any()
        metricsDisableRequest = request
        fun current(): Boolean = metricsDisableRequest === request && metricsOwnerCurrent(snapshot, frame, visit)
        fun unavailable() {
            if (current()) Toast.makeText(context, R.string.you_metrics_disable_unconfirmed, Toast.LENGTH_SHORT).show()
        }
        scope.launch {
            try {
                var accepted = false
                val admitted = if (current()) userData.withCurrentLearnOwnerReceipt(snapshot.receipt) {
                    accepted = metricsDisableRequest === request && actionVisit === visit &&
                        latestSource?.receipt === snapshot.receipt &&
                        settings.practicePresentation.value === frame && latestMetricsPreference == true
                } else false
                if (admitted && accepted && current() && latestMetricsPreference == true) {
                    // Legacy setting is global; a late commit can only turn it OFF.
                    // Observe the committed preference flow; never claim success here.
                    settings.setAnalyticsOptIn(false)
                } else if (latestMetricsPreference == true) unavailable()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                unavailable()
            } finally {
                if (metricsDisableRequest === request) metricsDisableRequest = null
            }
        }
    }

    fun retireActions() {
        actionVisit = null
        admittingAction = null
        profileSwitcherAction = null
        parentGateAction = null
    }

    DisposableEffect(lifecycle, settings, userData) {
        fun mount() {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && actionVisit == null)
                actionVisit = Any()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mount()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> retireActions()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mount()
        onDispose {
            lifecycle.removeObserver(observer)
            retireActions()
        }
    }

    fun ownsAction(request: YouLocalActionRequest): Boolean {
        val current = latestSource ?: return false
        return lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            current.receipt === request.source.receipt &&
            request.token.permits(current.settings.owner, settings.practicePresentation.value, actionVisit)
    }

    LaunchedEffect(progressSource?.receipt, onlineNoticeFrame, actionVisit) {
        if (admittingAction?.let { !ownsAction(it) } == true) admittingAction = null
        if (parentGateAction?.let { !ownsAction(it) } == true) parentGateAction = null
        if (profileSwitcherAction?.let { !ownsAction(it) } == true) profileSwitcherAction = null
    }

    fun showUnavailableAction() {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            Toast.makeText(context, R.string.progress_snapshot_unavailable, Toast.LENGTH_SHORT).show()
    }

    // Called only under the current physical-store/Settings receipt fence.
    fun perform(request: YouLocalActionRequest) {
        when (request.token.action) {
            YouLocalAction.PROFILES -> profileSwitcherAction = request
            YouLocalAction.SETTINGS -> latestOpenSettings()
        }
    }

    fun requestLocalAction(action: YouLocalAction, rendered: WordGameLaunchSnapshot?,
                           renderedFrame: PracticePresentation, renderedVisit: Any?) {
        if (admittingAction != null || parentGateAction != null || profileSwitcherAction != null) return
        if (rendered == null || renderedVisit == null) { showUnavailableAction(); return }
        val request = YouLocalActionRequest(
            YouLocalActionToken(rendered.settings.owner, renderedFrame, renderedVisit, action), rendered,
        )
        if (!ownsAction(request)) { showUnavailableAction(); return }
        admittingAction = request
        scope.launch {
            try {
                val admitted = userData.withCurrentLearnOwnerReceipt(request.source.receipt) {
                    if (admittingAction === request && ownsAction(request)) {
                        if (request.token.owner.kind == ProfileKind.CHILD) parentGateAction = request
                        else perform(request)
                    }
                }
                if (!admitted && admittingAction === request) showUnavailableAction()
            } finally {
                if (admittingAction === request) admittingAction = null
            }
        }
    }

    fun approveParentAction(request: YouLocalActionRequest) {
        val current = latestSource ?: return
        if (parentGateAction !== request || admittingAction != null || !ownsAction(request) ||
            !request.token.canApprove(parentGateAction?.token, current.settings.owner,
                settings.practicePresentation.value, actionVisit)
        ) return
        // Consume this exact dialog before launching the final physical receipt check.
        parentGateAction = null
        admittingAction = request
        scope.launch {
            try {
                val admitted = userData.withCurrentLearnOwnerReceipt(request.source.receipt) {
                    if (admittingAction === request && ownsAction(request) &&
                        request.token.owner.kind == ProfileKind.CHILD) perform(request)
                }
                if (!admitted && admittingAction === request) showUnavailableAction()
            } finally {
                if (admittingAction === request) admittingAction = null
            }
        }
    }

    fun openSettingsFromProfileSheet(request: YouLocalActionRequest) {
        if (profileSwitcherAction !== request || admittingAction != null || !ownsAction(request)) return
        profileSwitcherAction = null
        admittingAction = request
        scope.launch {
            try {
                userData.withCurrentLearnOwnerReceipt(request.source.receipt) {
                    if (admittingAction === request && ownsAction(request)) latestOpenSettings()
                }
            } finally {
                if (admittingAction === request) admittingAction = null
            }
        }
    }

    fun selectFromProfileSheet(request: YouLocalActionRequest, target: LearnerProfile) {
        if (profileSwitcherAction !== request || admittingAction != null || !ownsAction(request) ||
            latestProfiles.singleOrNull { it.id == target.id } != target) return
        profileSwitcherAction = null
        admittingAction = request
        scope.launch {
            try {
                var allowed = false
                userData.withCurrentLearnOwnerReceipt(request.source.receipt) {
                    allowed = admittingAction === request && ownsAction(request) &&
                        latestProfiles.singleOrNull { it.id == target.id } == target
                }
                // Preserve the existing local profile-switch journey. This pre-dispatch
                // admission does NOT make switchProfile's later DataStore write atomic
                // with the source receipt; that owner-bound setter remains a separate gate.
                if (allowed && admittingAction === request && ownsAction(request) &&
                    latestProfiles.singleOrNull { it.id == target.id } == target) settings.switchProfile(target.id)
            } finally {
                if (admittingAction === request) admittingAction = null
            }
        }
    }
    val renderedActionVisit = actionVisit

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
                        onClick = { requestLocalAction(YouLocalAction.PROFILES, progressSource, onlineNoticeFrame, renderedActionVisit) },
                    )
                },
            )
        },
    ) { padding ->
        val layout = LocalResponsiveLayout.current
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .responsiveWidth(),
            contentPadding = PaddingValues(layout.screenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
        ) {
            item(key = "habit_card") {
                if (habit == null || progressSource == null) {
                    AppCard {
                        Text(
                            stringResource(R.string.progress_snapshot_unavailable),
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                progressSource.settings.profile.localizedDisplayName(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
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
                    title = stringResource(R.string.you_evidence_title),
                    actionLabel = stringResource(R.string.progress_link_title),
                    onAction = onOpenProgress,
                )
                if (evidence != null) {
                    Spacer(Modifier.height(6.dp))
                    AppCard {
                        RecordedPracticeMetrics(evidence)
                    }
                }
            }

            if (evidence != null) item(key = "mastery_6d") {
                    AppCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                stringResource(R.string.you_evidence_skills),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                stringResource(R.string.you_evidence_skills_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val dimensions = listOf(
                                R.string.you_evidence_form to evidence.form,
                                R.string.you_evidence_recognition to evidence.recognition,
                                R.string.you_evidence_context to evidence.context,
                                R.string.you_evidence_collocation to evidence.collocation,
                                R.string.you_evidence_listening to evidence.listening,
                                R.string.you_evidence_production to evidence.production,
                            )
                            dimensions.forEach { (label, count) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(stringResource(label), modifier = Modifier.weight(1f).alignByBaseline(),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(stringResource(R.string.you_evidence_word_count, count),
                                        modifier = Modifier.alignByBaseline(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
            }

            if (evidence != null) item(key = "milestones") {
                    SectionHeader(title = stringResource(R.string.you_evidence_milestones))
                    Spacer(Modifier.height(6.dp))
                    AppCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                stringResource(R.string.you_evidence_milestones_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (m.unlocked) "✓ $label" else label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (m.unlocked) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (m.unlocked) LocalExtendedColors.current.success else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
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

            if (com.shohlabs.langlearn.BuildConfig.PLAY_BILLING_ENABLED) {
                item(key = "plans") { PlansButton(settings, modifier = Modifier.fillMaxWidth()) }
            }
            if (showOnlineUnavailable) item(key = "accountless_sync") {
                    SectionHeader(title = stringResource(R.string.settings_backup))
                    Spacer(Modifier.height(6.dp))
                    AppCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(stringResource(R.string.cloud_backup_temporarily_unavailable))
                            // Settings offers local export and inspection only; do not promise import or restore.
                            Text(
                                stringResource(R.string.backup_export_json) + "\n" +
                                    stringResource(R.string.backup_check),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = {
                                    requestLocalAction(YouLocalAction.SETTINGS, progressSource, onlineNoticeFrame, renderedActionVisit)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.tab_settings)) }
                        }
                    }
            }

            item(key = "if_then_plan") {
                SectionHeader(title = stringResource(R.string.nav_if_then_title))
                Spacer(Modifier.height(6.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            stringResource(R.string.nav_if_then_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = ifThenDraft,
                            enabled = learnerPreferences != null && preferenceWrite == null && renderedActionVisit != null,
                            onValueChange = { ifThenDraft = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text(stringResource(R.string.nav_if_then_label)) },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.nav_if_then_example),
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
                                enabled = learnerPreferences != null && preferenceWrite == null && renderedActionVisit != null,
                                onClick = {
                                    val draft = ifThenDraft
                                    writeLearnerPreference(learnerPreferences, renderedActionVisit,
                                        LearnerPreferenceChange.IfThenPlan(draft), savedToast = true)
                                },
                                shape = RoundedCornerShape(10.dp),
                            ) { Text(stringResource(R.string.save)) }
                            if (ifThenPlanSaved.isNotBlank() || ifThenDraft.isNotBlank()) {
                                TextButton(
                                    enabled = learnerPreferences != null && preferenceWrite == null && renderedActionVisit != null,
                                    onClick = {
                                        writeLearnerPreference(learnerPreferences, renderedActionVisit,
                                            LearnerPreferenceChange.IfThenPlan(""))
                                    },
                                ) { Text(stringResource(R.string.clear)) }
                            }
                        }
                    }
                }
            }

            item(key = "immersion_dial") {
                SectionHeader(title = stringResource(R.string.nav_immersion_title))
                Spacer(Modifier.height(6.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (activeImmersion != null) {
                            Text(
                                text = stringResource(when (activeImmersion) {
                                    ImmersionMode.SUPPORT -> R.string.nav_support_title
                                    ImmersionMode.BRIDGE -> R.string.nav_bridge_title
                                    ImmersionMode.IMMERSION -> R.string.nav_full_immersion_title
                                }),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(when (activeImmersion) {
                                    ImmersionMode.SUPPORT -> R.string.nav_support_subtitle
                                    ImmersionMode.BRIDGE -> R.string.nav_bridge_subtitle
                                    ImmersionMode.IMMERSION -> R.string.nav_full_immersion_subtitle
                                }),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ImmersionMode.entries.forEach { modeOption ->
                                FilterChip(
                                    selected = activeImmersion == modeOption,
                                    enabled = learnerPreferences != null && preferenceWrite == null && renderedActionVisit != null,
                                    onClick = {
                                        writeLearnerPreference(learnerPreferences, renderedActionVisit,
                                            LearnerPreferenceChange.Immersion(modeOption.code))
                                    },
                                    label = { Text(stringResource(when (modeOption) {
                                        ImmersionMode.SUPPORT -> R.string.nav_support_short
                                        ImmersionMode.BRIDGE -> R.string.nav_bridge_short
                                        ImmersionMode.IMMERSION -> R.string.nav_full_immersion_short
                                    })) },
                                )
                            }
                        }
                    }
                }
            }

            if (showOnlineUnavailable) item(key = "study_buddy") {
                    AppCard {
                        Text(
                            stringResource(R.string.study_buddy_temporarily_unavailable),
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
            }

            item(key = "history_settings") {
                AppCard {
                    val renderedMetricsSource = progressSource
                    if (metricsAttachmentCurrent && renderedMetricsSource != null &&
                        metricsOwnerCurrent(renderedMetricsSource, onlineNoticeFrame, renderedActionVisit)) {
                        ListItem(
                            colors = transparentRow,
                            leadingContent = { Icon(Icons.Filled.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
                            headlineContent = { Text(stringResource(R.string.you_metrics_title)) },
                            supportingContent = { Text(stringResource(R.string.you_metrics_unavailable)) },
                            trailingContent = {
                                // Unknown preference is not represented as OFF.
                                if (analyticsOptIn != null) {
                                    Switch(
                                        checked = analyticsOptIn == true,
                                        enabled = analyticsOptIn == true && metricsDisableRequest == null,
                                        onCheckedChange = { enabled ->
                                            disableMetrics(enabled, renderedMetricsSource, onlineNoticeFrame, renderedActionVisit)
                                        },
                                    )
                                }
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
                        modifier = Modifier.clickable {
                            requestLocalAction(YouLocalAction.SETTINGS, progressSource, onlineNoticeFrame, renderedActionVisit)
                        },
                        leadingContent = { Icon(Icons.Filled.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(stringResource(R.string.tab_settings)) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    )
                }
            }
        }
    }

    profileSwitcherAction?.takeIf(::ownsAction)?.let { request ->
        val renderedProfiles = if (profileLimit > 1) profiles else
            profiles.filter { it.id == activeProfile.id || (activeProfile.isChild && !it.isChild) }
        key(request.token) {
            ProfileSwitcherSheet(
                settings = settings,
                profileLimit = profileLimit,
                profiles = renderedProfiles,
                activeProfile = activeProfile,
                statsByProfile = profileStats,
                onSelectProfile = { id ->
                    renderedProfiles.singleOrNull { it.id == id }?.let { selectFromProfileSheet(request, it) }
                },
                onAddProfileClick = { openSettingsFromProfileSheet(request) },
                onEditProfileClick = { openSettingsFromProfileSheet(request) },
                onDismiss = { if (profileSwitcherAction === request) profileSwitcherAction = null },
            )
        }
    }

    parentGateAction?.takeIf(::ownsAction)?.let { request ->
        key(request.token) {
            ParentGateDialog(
                onSuccess = { approveParentAction(request) },
                onDismiss = { if (parentGateAction === request) parentGateAction = null },
            )
        }
    }
}

internal enum class RecordedPracticeLayout { COLUMNS, STACKED }

internal fun recordedPracticeLayout(
    availableWidthDp: Float,
    fontScale: Float,
    widestCountDp: Float,
): RecordedPracticeLayout {
    // Reserve room for naturally wrapped localized captions without shrinking
    // text, and for the actual largest count measured in the current typeface.
    val columnWidth = maxOf(84f * fontScale.coerceAtLeast(1f), widestCountDp)
    return if (availableWidthDp >= 3f * columnWidth + 16f) {
        RecordedPracticeLayout.COLUMNS
    } else {
        RecordedPracticeLayout.STACKED
    }
}

@Composable
private fun RecordedPracticeMetrics(evidence: YouPracticeEvidence) {
    val metrics = listOf(
        stringResource(R.string.you_evidence_marked_known) to evidence.markedKnown,
        stringResource(R.string.you_evidence_reviewed) to evidence.reviewed,
        stringResource(R.string.you_evidence_high_review_stage) to evidence.higherReviewStage,
    )
    val density = LocalDensity.current
    val countStyle = MaterialTheme.typography.titleLarge.copy(
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    )
    val textMeasurer = rememberTextMeasurer()
    val widestCountDp = metrics.maxOf { (_, count) ->
        with(density) { textMeasurer.measure(count.toString(), style = countStyle).size.width.toDp().value }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        when (recordedPracticeLayout(maxWidth.value, density.fontScale, widestCountDp)) {
            RecordedPracticeLayout.COLUMNS -> Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                // Never vertically center columns of different caption heights.
                verticalAlignment = Alignment.Top,
            ) {
                metrics.forEach { (title, count) ->
                    SkillMetricColumn(title, count, Modifier.weight(1f))
                }
            }
            RecordedPracticeLayout.STACKED -> Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                metrics.forEach { (title, count) ->
                    SkillMetricColumn(title, count, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun SkillMetricColumn(title: String, count: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
