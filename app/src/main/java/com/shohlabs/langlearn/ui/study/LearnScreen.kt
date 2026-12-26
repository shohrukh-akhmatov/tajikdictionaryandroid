package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Spellcheck
import com.shohlabs.langlearn.ui.share.ShareCardIconButton
import com.shohlabs.langlearn.ui.share.ShareCardsContent
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.AlertDialog
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.EnglishPracticeRead
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.SprinterPlanSnapshot
import com.shohlabs.langlearn.data.settings.SprinterPlanValue
import com.shohlabs.langlearn.data.settings.sprinterExamForMode
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.FluencyCheckpointStore
import com.shohlabs.langlearn.domain.model.FluencyCtaMode
import com.shohlabs.langlearn.domain.model.FluencyResumePolicy
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LexiconStats
import com.shohlabs.langlearn.domain.model.TopicCount
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyAllowance
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.ParentGateDialog
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.components.StudyGateCard
import com.shohlabs.langlearn.ui.components.localizedStudyDuration
import com.shohlabs.langlearn.ui.components.localizedTopicName
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.BarChart
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import com.shohlabs.langlearn.ui.you.computeYouPracticeEvidence
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.domain.model.GamificationSummary
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.StudyPlan

internal fun admitsLearnLandingVisit(rendered: Any?, current: Any?, resumed: Boolean): Boolean =
    rendered != null && rendered === current && resumed

/** Advanced exam actions must retain the exact visible visit and physical source. */
internal fun admitsLearnExamAction(rendered: Any?, current: Any?, resumed: Boolean, physicalCurrent: Boolean): Boolean =
    physicalCurrent && admitsLearnLandingVisit(rendered, current, resumed)

/** The admitted source already includes an exact daily-log read. */
internal fun learnLandingDataReady(settingsReady: Boolean, sourceReady: Boolean): Boolean =
    settingsReady && sourceReady

/** Both Learn presentations require the exact current source owner and physical mount. */
internal fun admitsLearnSourcePresentation(
    renderedOwner: PracticeOwnership?, snapshotOwner: PracticeOwnership, receiptOwner: PracticeOwnership,
    frame: PracticePresentation, currentFrame: PracticePresentation,
    receiptWitness: Any, observedWitness: Any?, actualWitness: Any?,
    attachmentCurrent: Boolean, mountCurrent: Boolean,
): Boolean = renderedOwner != null && renderedOwner == snapshotOwner && renderedOwner == receiptOwner &&
    frame === currentFrame && frame.allows(renderedOwner) &&
    admitsProgressPhysicalMount(receiptWitness, observedWitness, receiptWitness, actualWitness,
        attachmentCurrent, mountCurrent)

/** Advanced-deck presentation hint from the admitted source; this is not a launch admission. */
internal fun learnOptionsWeakWordCount(cards: List<FlashcardEntity>): Int = cards.count {
    !it.isKnownSkipped && (it.lapses > 0 || (it.lastReviewedAt != null && it.masteryStage <= 1) || it.stabilityDays < 2.0)
}

/** A public topic catalog is tied to the current dictionary/mode read, never old rows. */
internal sealed interface LearnTopicsReadState {
    data object Loading : LearnTopicsReadState
    data object Unavailable : LearnTopicsReadState
    data class Ready(val topics: List<TopicCount>) : LearnTopicsReadState
}

internal fun learnTopicOffered(state: LearnTopicsReadState, topic: String): Boolean =
    (state as? LearnTopicsReadState.Ready)?.topics?.any { it.topic == topic } == true

internal fun learnEffectiveDeck(source: GameDeckSource, state: LearnTopicsReadState): GameDeckSource =
    if (source is GameDeckSource.Topic && !learnTopicOffered(state, source.topic)) GameDeckSource.SmartMix else source

internal suspend fun readLearnTopics(
    read: suspend () -> List<TopicCount>,
    current: () -> Boolean,
    publish: (LearnTopicsReadState) -> Unit,
) {
    val caller = currentCoroutineContext()
    caller.ensureActive()
    if (!current()) return
    val state = try {
        val topics = read().toList()
        if (topics.any { it.topic.isBlank() || it.count <= 0 } ||
            topics.map { it.topic }.distinct().size != topics.size) LearnTopicsReadState.Unavailable
        else LearnTopicsReadState.Ready(topics)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        LearnTopicsReadState.Unavailable
    }
    caller.ensureActive()
    if (current()) publish(state)
}

private data class LearnPracticeOffer(
    val snapshot: WordGameLaunchSnapshot,
    val source: GameDeckSource,
    val roundSize: Int,
    val starter: Boolean,
) {
    val owner: PracticeOwnership get() = snapshot.settings.owner
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LearnScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onStartGame: (WordGameLaunchSnapshot, GameDeckSource, Int, Boolean) -> Unit,
    onOpenFlashcards: (String?) -> Unit,
    onOpenPlacement: () -> Unit,
    onOpenProgress: () -> Unit,
    onOpenListening: () -> Unit = {},
    onOpenReader: () -> Unit = {},
    onOpenWritingStudio: () -> Unit = {},
    onOpenPronunciationLab: () -> Unit = {},
    onOpenFluencySprint: () -> Unit = {},
    headerActions: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
    minimalLanding: Boolean = false,
    onOpenLearningOptions: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    fluencyCheckpointStore: FluencyCheckpointStore? = null,
    fluencyStoreIncarnation: String? = null,
) {
    // Both Learn presentations use one exact mounted launch-source snapshot.
    val placementSnapshot by settings.hasCompletedPlacement.collectAsStateWithLifecycle(initialValue = null)
    val hasCompletedPlacement = placementSnapshot ?: true
    val profilesSnapshot by settings.profiles.collectAsStateWithLifecycle(initialValue = null)
    val profiles = profilesSnapshot ?: listOf(LearnerProfile.defaultProfile())
    val activeProfileSnapshot by settings.activeProfile.collectAsStateWithLifecycle(initialValue = null)
    val activeProfile = activeProfileSnapshot ?: LearnerProfile.defaultProfile()
    val candidateSnapshot = rememberWordGameSourceSnapshot(userData, settings, includeSaved = true)
    val profileStats by settings.profileStats.collectAsStateWithLifecycle(initialValue = emptyMap())
    val askWhoIsLearningSnapshot by settings.askWhoIsLearning.collectAsStateWithLifecycle(initialValue = null)
    val lastProfileSwitchSnapshot by settings.lastProfileSwitchMs.collectAsStateWithLifecycle(initialValue = null)
    val askWhoIsLearning = askWhoIsLearningSnapshot ?: true
    val lastProfileSwitchMs = lastProfileSwitchSnapshot ?: System.currentTimeMillis()

    val studyModeSnapshot by settings.studyMode.collectAsStateWithLifecycle(initialValue = null)
    val studyMode = studyModeSnapshot ?: DictionaryMode.TJ_EN
    // Project the admitted receipt only; draft/report payload stays out of Learn UI state.
    val admittedOwnerFlow = remember(settings) {
        settings.englishPracticeRead.map { (it as? EnglishPracticeRead.Ready)?.snapshot?.identity }
            .distinctUntilChanged()
    }
    val observedPracticeOwner by admittedOwnerFlow.collectAsStateWithLifecycle(initialValue = null)
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val presentation by settings.practicePresentation.collectAsStateWithLifecycle()
    val renderedOwner = observedOwner?.takeIf { owner ->
        settings.practicePresentation.value === presentation && presentation.allows(owner) &&
            owner.mode == studyModeSnapshot && owner.learner.profileId == activeProfileSnapshot?.id &&
            owner.kind == activeProfileSnapshot?.kind
    }
    var mountedOwner by remember { mutableStateOf<PracticeOwnership?>(null) }
    LaunchedEffect(renderedOwner) {
        if (mountedOwner == null && renderedOwner != null) mountedOwner = renderedOwner
    }
    LaunchedEffect(settings, presentation) {
        settings.refreshPracticePresentation()
    }
    val originalOwner = mountedOwner
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var landingVisit by remember(lifecycle) { mutableStateOf<Any?>(null) }
    var sprinterVisit by remember(lifecycle, minimalLanding) { mutableStateOf<Any?>(null) }
    val observedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    var originalLandingReceipt by remember { mutableStateOf<LearnOwnerReceipt?>(null) }
    val received = candidateSnapshot?.receipt
    val attachmentCurrent = if (received == null) false else
        received.settingsAttachment.isCurrent.collectAsStateWithLifecycle().value

    fun sourceMountCurrent(snapshot: WordGameLaunchSnapshot, expectedFrame: PracticePresentation): Boolean {
        val receipt = snapshot.receipt
        val witness = observedWitness ?: return false
        return admitsLearnSourcePresentation(renderedOwner, snapshot.settings.owner, receipt.settingsOwner,
            expectedFrame, settings.practicePresentation.value, receipt.mountedStore.witness, witness,
            userData.currentLearnStoreWitness(), attachmentCurrent && receipt.settingsAttachment.isCurrent.value,
            userData.isCurrentReaderLibraryMount(receipt, expectedFrame, witness))
    }

    fun landingCurrent(snapshot: WordGameLaunchSnapshot, expectedFrame: PracticePresentation): Boolean =
        originalLandingReceipt === snapshot.receipt && sourceMountCurrent(snapshot, expectedFrame)

    LaunchedEffect(minimalLanding, candidateSnapshot, observedWitness, renderedOwner, presentation, attachmentCurrent) {
        val snapshot = candidateSnapshot ?: return@LaunchedEffect
        val witness = observedWitness ?: return@LaunchedEffect
        if (minimalLanding && originalLandingReceipt == null && snapshot.settings.owner == renderedOwner &&
            attachmentCurrent && snapshot.receipt.settingsAttachment.isCurrent.value &&
            snapshot.receipt.mountedStore.witness === witness && userData.currentLearnStoreWitness() === witness &&
            userData.isCurrentReaderLibraryMount(snapshot.receipt, presentation, witness)) {
            originalLandingReceipt = snapshot.receipt
        }
    }
    DisposableEffect(lifecycle, minimalLanding) {
        fun mount() {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
            if (minimalLanding && landingVisit == null) landingVisit = Any()
            if (!minimalLanding && sprinterVisit == null) sprinterVisit = Any()
        }
        fun retire() { landingVisit = null; sprinterVisit = null }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mount()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> retire()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mount()
        onDispose { lifecycle.removeObserver(observer); retire() }
    }
    val renderedLandingVisit = landingVisit
    val sourceSnapshot = candidateSnapshot?.takeIf {
        sourceMountCurrent(it, presentation) &&
            (!minimalLanding || (renderedLandingVisit != null && landingCurrent(it, presentation)))
    }
    val optionCards = if (minimalLanding) emptyList() else sourceSnapshot?.rows?.flashcards.orEmpty()
    val optionHasSaved = !minimalLanding && sourceSnapshot?.rows?.savedFavorites?.isNotEmpty() == true
    val optionWeakCount = remember(optionCards) { learnOptionsWeakWordCount(optionCards) }
    fun landingVisitCurrent(): Boolean = admitsLearnLandingVisit(renderedLandingVisit, landingVisit,
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    fun openLandingOptions() {
        // Existing options route carries no personal snapshot; recovery remains
        // accessible even if a valid learner receipt has not mounted yet.
        if (landingVisitCurrent()) onOpenLearningOptions()
    }

    val completedRounds = remember(sourceSnapshot) {
        sourceSnapshot?.rows?.dailyStats?.let { logs -> WordGameEngine.checkedCompletedRounds(logs.map { it.toSnapshot() }) }
    }
    val mayChooseRoundSize = completedRounds != null && completedRounds >= 3
    var preferredRoundSize by rememberSaveable { mutableStateOf<Int?>(null) }
    val sourceProfileKind = sourceSnapshot?.settings?.profile?.kind ?: activeProfile.kind
    val activeRoundSize = remember(completedRounds, sourceProfileKind, preferredRoundSize) {
        WordGameEngine.recommendedRoundSize(
            completedRounds = completedRounds,
            profileKind = sourceProfileKind,
            preferredSize = if (sourceProfileKind != com.shohlabs.langlearn.domain.model.ProfileKind.CHILD && mayChooseRoundSize) preferredRoundSize else null,
        )
    }
    val landingDate = java.time.LocalDate.now()
    val landingHabit = remember(minimalLanding, sourceSnapshot, landingDate) {
        if (minimalLanding) sourceSnapshot?.let {
            val logs = it.rows.dailyStats.map { day -> day.toSnapshot() }
            if (WordGameEngine.isDailyHistorySummarizable(logs))
                ZeroWillpowerEngine.computeWeeklyHabit(logs, it.settings.weeklyGoalDays, landingDate)
            else null
        } else null
    }
    // Existing independently reviewed You evidence separates explicit known
    // from actual recorded skill practice; no new mastery/retention estimate.
    val landingEvidence = remember(minimalLanding, sourceSnapshot, landingDate) {
        if (minimalLanding) sourceSnapshot?.rows?.flashcards?.let { computeYouPracticeEvidence(it) } else null
    }
    val placementOwner = renderedOwner?.takeIf { owner ->
        owner == observedPracticeOwner && originalOwner != null &&
            owner.settingsIdentity === originalOwner.settingsIdentity &&
            owner.learner == originalOwner.learner && owner.kind == originalOwner.kind &&
            owner.createdAtMs == originalOwner.createdAtMs && owner.registered == originalOwner.registered &&
            owner.mode.partner == Language.ENGLISH
    }
    val observedSprinterPlan = if (minimalLanding) null else
        settings.sprinterPlan.collectAsStateWithLifecycle(initialValue = null).value
    val renderedSprinterVisit = sprinterVisit
    val renderedSprinterPlan = observedSprinterPlan?.takeIf {
        it.owner == renderedOwner && it.frame === presentation && renderedSprinterVisit != null &&
            sourceSnapshot?.let { snapshot -> sourceMountCurrent(snapshot, it.frame) } == true
    }
    val latestSprinterPlan by rememberUpdatedState(renderedSprinterPlan)
    var sprinterPending by remember(renderedSprinterVisit) { mutableStateOf(false) }
    var sprinterFailed by remember(renderedSprinterVisit, renderedOwner) { mutableStateOf(false) }
    val topicMode = studyModeSnapshot
    val topicFrame = presentation
    val topicOwner = renderedOwner
    var topicRetry by remember(dictionary, topicMode, topicFrame, topicOwner, minimalLanding) { mutableStateOf(Any()) }
    val topicLoad = remember(dictionary, topicMode, topicFrame, topicOwner, minimalLanding, topicRetry) {
        mutableStateOf<LearnTopicsReadState>(LearnTopicsReadState.Loading)
    }
    val currentTopicLoad by rememberUpdatedState(topicLoad)
    val latestTopicMode by rememberUpdatedState(topicMode)
    val latestTopicOwner by rememberUpdatedState(topicOwner)
    fun currentTopicRead(): Boolean = !minimalLanding && topicMode != null && topicOwner != null &&
        topicOwner.mode == topicMode && latestTopicOwner == topicOwner && topicFrame.allows(topicOwner) &&
        latestTopicMode == topicMode && currentTopicLoad === topicLoad &&
        settings.practicePresentation.value === topicFrame
    LaunchedEffect(topicLoad) {
        val requestedMode = topicMode ?: return@LaunchedEffect
        if (minimalLanding) return@LaunchedEffect
        readLearnTopics(
            read = { dictionary.topics(requestedMode) },
            current = ::currentTopicRead,
            publish = { topicLoad.value = it },
        )
    }
    val topicState = if (currentTopicRead()) topicLoad.value else LearnTopicsReadState.Loading
    val topics = (topicState as? LearnTopicsReadState.Ready)?.topics.orEmpty()
    fun topicCurrentlyOffered(source: GameDeckSource): Boolean =
        source !is GameDeckSource.Topic || (currentTopicRead() && learnTopicOffered(topicLoad.value, source.topic))
    val summary = if (minimalLanding) null else
        rememberGamificationSummaryFromSource(dictionary, sourceSnapshot)
    val latestShareSource by rememberUpdatedState(sourceSnapshot)
    val latestShareSummary by rememberUpdatedState(summary)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var selectedSource by remember(studyModeSnapshot) { mutableStateOf<GameDeckSource>(GameDeckSource.SmartMix) }
    val selectedDeck = learnEffectiveDeck(selectedSource, topicState)
    LaunchedEffect(topicLoad, topicState, selectedSource) {
        val selected = selectedSource
        if (currentTopicLoad === topicLoad && selected is GameDeckSource.Topic &&
            !topicCurrentlyOffered(selected)) selectedSource = GameDeckSource.SmartMix
    }
    val plan by settings.studyPlan.collectAsStateWithLifecycle(initialValue = StudyPlan.FREE)
    val profileLimit = StudyAccessPolicy.effectiveProfileLimit(plan)
    var showProfileSwitcher by rememberSaveable { mutableStateOf(false) }
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<LearnerProfile?>(null) }
    var profileEditorLaunch by remember { mutableStateOf<SettingsRepository.ProfileEditorReceipt?>(null) }
    val observedProfileOptions by settings.profileManagementOptions.collectAsStateWithLifecycle(initialValue = null)
    val renderedProfileOptions = observedProfileOptions?.takeIf {
        it.active == activeProfile && it.profiles == profiles
    }

    fun openProfileEditor(original: SettingsRepository.ProfileEditorReceipt?, closeSwitcher: Boolean) {
        val receipt = original ?: return
        if (profileEditorLaunch != null) return
        scope.launch {
            if (!settings.confirmProfileEditor(receipt) || profileEditorLaunch != null) return@launch
            profileEditorLaunch = receipt
            if (closeSwitcher) showProfileSwitcher = false
            editingProfile = receipt.target
            showAddProfileDialog = receipt.target == null
        }
    }

    var whoIsLearningChecked by rememberSaveable { mutableStateOf(false) }
    var trainingPlacementPrompt by remember { mutableStateOf<LearnPracticeOffer?>(null) }
    var skippedPlacementOwner by remember { mutableStateOf<PracticeOwnership?>(null) }
    var startPending by remember { mutableStateOf(false) }
    var showSentenceCheck by rememberSaveable { mutableStateOf(false) }
    val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val studyUnlimited = StudyAccessPolicy.isStudyUnlimited || plusActive
    val latestStudyUnlimited by rememberUpdatedState(studyUnlimited)
    fun sprinterMountCurrent(expected: SprinterPlanSnapshot): Boolean =
        admitsLearnLandingVisit(renderedSprinterVisit, sprinterVisit,
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) &&
            expected.frame === settings.practicePresentation.value &&
            sourceSnapshot?.let { snapshot ->
                snapshot.settings.owner == expected.owner && sourceMountCurrent(snapshot, expected.frame)
            } == true

    fun changeSprinterPlan(expected: SprinterPlanSnapshot?, requested: SprinterPlanValue?) {
        if (expected == null || sprinterPending || latestSprinterPlan != expected ||
            !sprinterMountCurrent(expected)) return
        sprinterPending = true
        sprinterFailed = false
        scope.launch {
            try {
                val saved = settings.updateSprinterPlan(expected, requested) { sprinterMountCurrent(expected) }
                if (!saved && sprinterMountCurrent(expected)) sprinterFailed = true
            } finally {
                sprinterPending = false
            }
        }
    }

    val readerRemaining by settings.remainingAllowanceFlow(StudyAllowance.TRANSLATIONS)
        .collectAsStateWithLifecycle(initialValue = StudyAllowance.TRANSLATIONS.dailyBaseLimit)
    var pendingAdultAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val guardAdultAction: (() -> Unit) -> Unit = { action ->
        if (activeProfile.isChild) {
            pendingAdultAction = action
        } else {
            action()
        }
    }

    fun requestProfileSwitch(original: SettingsRepository.ProfileSwitchReceipt?, closeSwitcher: Boolean) {
        val receipt = original ?: return
        scope.launch {
            if (!settings.confirmProfileSwitch(receipt)) return@launch
            val action: () -> Unit = {
                scope.launch {
                    if (settings.switchProfileFromSheet(receipt, parentConfirmed = receipt.needsParent) && closeSwitcher)
                        showProfileSwitcher = false
                }
                Unit
            }
            if (receipt.needsParent) {
                if (pendingAdultAction == null) pendingAdultAction = action
            } else action()
        }
    }


    fun requiresProfileConfirmation(): Boolean {
        if (profileLimit <= 1 || whoIsLearningChecked || profiles.size < 2 || activeProfile.isChild) return false
        whoIsLearningChecked = true
        val elapsed = System.currentTimeMillis() - lastProfileSwitchMs
        return askWhoIsLearning && elapsed > LearnerProfile.WHO_IS_LEARNING_COOLDOWN_MS
    }

    fun withRenderedOwner(
        owner: PracticeOwnership,
        practiceCheck: Boolean,
        action: () -> (() -> Unit)?,
    ) {
        if (startPending || (minimalLanding && (!landingVisitCurrent() ||
                sourceSnapshot?.let { landingCurrent(it, presentation) } != true))) return
        startPending = true
        scope.launch {
            try {
                var settingsAdmitted = false
                val checkedAction: (PracticeOwnership) -> Unit = { current ->
                    // Settings-only admission; no UDR monitor or navigation
                    // while the saved-row transition fence is held.
                    settingsAdmitted = current == owner && settings.practicePresentation.value === presentation &&
                        presentation.allows(owner) && (!minimalLanding || (landingVisitCurrent() &&
                            sourceSnapshot?.receipt === originalLandingReceipt))
                }
                val confirmed = if (practiceCheck) {
                    settings.withCurrentPracticeOwnership(owner, checkedAction)
                } else {
                    settings.withCurrentGeneralLearningOwnership(owner, checkedAction)
                }
                fun canDispatch(): Boolean {
                    val frameCurrent = settings.practicePresentation.value === presentation && presentation.allows(owner)
                    if (!confirmed || !settingsAdmitted || !frameCurrent) return false
                    return !minimalLanding || admitsPostSettingsLearnAction(
                        true, frameCurrent, landingVisitCurrent(),
                        sourceSnapshot?.let { landingCurrent(it, presentation) } == true,
                    )
                }
                // Re-admit the original physical receipt only after Settings unlocks.
                if (canDispatch()) {
                    val afterUnlock = action()
                    if (afterUnlock != null && canDispatch()) afterUnlock()
                }
            } finally {
                startPending = false
            }
        }
    }

    fun startLearning(source: GameDeckSource) {
        if (!topicCurrentlyOffered(source)) return
        val owner = renderedOwner ?: return
        val snapshot = sourceSnapshot?.takeIf { it.settings.owner == owner && sourceMountCurrent(it, presentation) &&
            (!minimalLanding || (landingVisitCurrent() && landingCurrent(it, presentation))) } ?: return
        val offer = LearnPracticeOffer(snapshot, source, activeRoundSize, completedRounds == 0)
        val offerPracticeCheck = placementOwner == owner && !hasCompletedPlacement &&
            offer.starter && skippedPlacementOwner != owner
        withRenderedOwner(owner, practiceCheck = offerPracticeCheck) {
            if (!sourceMountCurrent(offer.snapshot, presentation) || !topicCurrentlyOffered(offer.source))
                return@withRenderedOwner null
            if (minimalLanding && requiresProfileConfirmation()) {
                showProfileSwitcher = true
                null
            } else if (offerPracticeCheck) {
                trainingPlacementPrompt = offer
                null
            } else {
                { if (sourceMountCurrent(offer.snapshot, presentation) && topicCurrentlyOffered(offer.source))
                    onStartGame(offer.snapshot, offer.source, offer.roundSize, offer.starter) }
            }
        }
    }

    fun startExam(source: GameDeckSource.ExamPack) {
        val owner = renderedOwner ?: return
        val snapshot = sourceSnapshot?.takeIf { it.settings.owner == owner } ?: return
        val visit = renderedSprinterVisit
        fun currentExam(): Boolean = !minimalLanding && latestStudyUnlimited && admitsLearnExamAction(
            visit, sprinterVisit, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
            sourceMountCurrent(snapshot, presentation),
        )
        if (!currentExam()) return
        val size = activeRoundSize
        withRenderedOwner(owner, practiceCheck = false) {
            if (!currentExam()) return@withRenderedOwner null
            { if (currentExam()) onStartGame(snapshot, source, size, false) }
        }
    }

    LaunchedEffect(minimalLanding, profiles.size, askWhoIsLearning, lastProfileSwitchMs, activeProfile.isChild) {
        if (!minimalLanding && requiresProfileConfirmation()) showProfileSwitcher = true
    }

    LaunchedEffect(placementOwner, sourceSnapshot, minimalLanding) {
        if (trainingPlacementPrompt?.owner != placementOwner || (minimalLanding &&
                trainingPlacementPrompt?.snapshot?.let { landingCurrent(it, presentation) } != true))
            trainingPlacementPrompt = null
        if (skippedPlacementOwner != placementOwner) skippedPlacementOwner = null
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Text(
                        stringResource(if (minimalLanding) R.string.tab_learn else R.string.learn_options),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    }
                },
                actions = {
                    if (minimalLanding) {
                        IconButton(onClick = { openLandingOptions() }, enabled = renderedLandingVisit != null) {
                            Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.learn_options))
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProfileHeaderChip(
                                activeProfile = activeProfile,
                                profileCount = minOf(profiles.size, profileLimit),
                                onClick = { guardAdultAction { showProfileSwitcher = true } },
                            )
                            headerActions()
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (minimalLanding) {
            val ready = learnLandingDataReady(
                settingsReady = studyModeSnapshot != null &&
                    activeProfileSnapshot != null && placementSnapshot != null && profilesSnapshot != null &&
                    askWhoIsLearningSnapshot != null && lastProfileSwitchSnapshot != null,
                sourceReady = sourceSnapshot != null,
            )
            LearnLandingContent(
                language = sourceSnapshot?.settings?.owner?.mode?.partner,
                enabled = ready && renderedOwner != null && sourceSnapshot?.settings?.owner == renderedOwner && !startPending,
                optionsEnabled = renderedLandingVisit != null,
                showUnavailable = !startPending && (!ready || sourceSnapshot == null),
                weeklyDays = landingHabit?.let { it.completedDaysThisWeek to it.goalDays },
                recordedCounts = landingEvidence?.let { it.markedKnown to it.reviewed },
                admitsBanner = { renderedLandingVisit != null && !startPending && !showProfileSwitcher &&
                    trainingPlacementPrompt == null && pendingAdultAction == null },
                onLanguageOptions = { openLandingOptions() },
                onStart = { startLearning(GameDeckSource.SmartMix) },
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        val fullSummary = summary
        // Due practice does not depend on valid lifetime counters. A missing
        // owned source exposes no invented count and leaves Smart Mix usable.
        val dueNowCount = fullSummary?.dueNowCount ?: sourceSnapshot?.rows?.flashcards?.let { cards ->
            val now = System.currentTimeMillis()
            cards.count { it.isSuspended == 0 && !it.isKnownSkipped && it.lastReviewedAt != null && it.nextReviewAt <= now }
        } ?: 0
        val layout = LocalResponsiveLayout.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .responsiveWidth()
                .padding(
                    start = layout.screenHorizontalPadding,
                    end = layout.screenHorizontalPadding,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 12.dp
                ),
            verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
        ) {
            // Streak & Level Card
            if (fullSummary != null) {
                val levelTitle = levelTitle(fullSummary.level)
                AppCard {
                    Column(
                        modifier = Modifier.padding(layout.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (fullSummary.currentStreakDays > 0) LocalExtendedColors.current.accentAmber.copy(alpha = 0.14f)
                                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.LocalFireDepartment,
                                        contentDescription = null,
                                        tint = if (fullSummary.currentStreakDays > 0) LocalExtendedColors.current.accentAmber else MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                Column {
                                    Text(
                                        stringResource(R.string.game_streak_days, fullSummary.currentStreakDays),
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        stringResource(R.string.game_best_streak, fullSummary.longestStreakDays),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            val shareSource = sourceSnapshot
                            if (shareSource != null && shareSource.settings.owner.admitsAdultFeature) {
                                val shareFrame = presentation
                                ShareCardIconButton(
                                    expectedOwner = shareSource.settings.owner,
                                    sourceCurrent = {
                                        // Only the originally rendered data and its exact physical
                                        // owner may be made into a share payload. No repository I/O.
                                        latestShareSource == shareSource &&
                                            latestShareSource?.receipt === shareSource.receipt &&
                                            latestShareSummary == fullSummary &&
                                            sourceMountCurrent(shareSource, shareFrame)
                                    },
                                    content = { ctx -> ShareCardsContent.progress(ctx, fullSummary, levelTitle) },
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    stringResource(R.string.game_level_badge, fullSummary.level, levelTitle),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                )
                                Text(
                                    "${fullSummary.totalXp} XP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.game_todays_goal),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "${fullSummary.todayReviewed} / ${fullSummary.dailyGoal}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (fullSummary.todayReviewed >= fullSummary.dailyGoal) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { min(fullSummary.todayReviewed, fullSummary.dailyGoal).toFloat() / max(1, fullSummary.dailyGoal).toFloat() },
                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.game_level_progress),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "${fullSummary.xpInCurrentLevel} / ${fullSummary.xpForNextLevel} XP",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { fullSummary.xpInCurrentLevel.toFloat() / max(1, fullSummary.xpForNextLevel).toFloat() },
                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                        }
                    }
                }
    
            } else {
                AppCard {
                    Text(stringResource(R.string.progress_snapshot_unavailable), modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Word Trainer Hero Card (primary learning action at top)
            AppCard(
                cornerRadius = 20.dp,
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                stringResource(R.string.game_trainer_title),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                if (dueNowCount > 0) {
                                    stringResource(R.string.game_due_reviews, dueNowCount)
                                } else {
                                    stringResource(R.string.game_trainer_sub)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (dueNowCount > 0) {
                            Surface(
                                color = LocalExtendedColors.current.accentAmber,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    "${dueNowCount}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    StudyLanguagePicker(settings)

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 4.dp),
                    ) {
                        item(key = "smart_mix") {
                            TrainerDeckChip(
                                selected = selectedDeck == GameDeckSource.SmartMix,
                                label = stringResource(R.string.game_smart_mix),
                                onClick = { selectedSource = GameDeckSource.SmartMix },
                            )
                        }
                        if (dueNowCount > 0) {
                            item(key = "due_reviews") {
                                TrainerDeckChip(
                                    selected = selectedDeck == GameDeckSource.DueReviews,
                                    label = "${stringResource(R.string.game_due_reviews_chip)} (${dueNowCount})",
                                    onClick = { selectedSource = GameDeckSource.DueReviews },
                                )
                            }
                        }
                        if (optionWeakCount > 0) {
                            item(key = "weak_words") {
                                TrainerDeckChip(
                                    selected = selectedDeck == GameDeckSource.WeakWords,
                                    label = "${stringResource(R.string.game_weak_words)} ($optionWeakCount)",
                                    onClick = { selectedSource = GameDeckSource.WeakWords },
                                )
                            }
                        }
                        if (optionHasSaved) {
                            item(key = "saved") {
                                TrainerDeckChip(
                                    selected = selectedDeck == GameDeckSource.Saved,
                                    label = stringResource(R.string.tab_saved),
                                    onClick = { selectedSource = GameDeckSource.Saved },
                                )
                            }
                        }
                        items(topics, key = { it.topic }) { item ->
                            val topicSource = GameDeckSource.Topic(item.topic)
                            TrainerDeckChip(
                                selected = selectedDeck == topicSource,
                                label = localizedTopicName(item.topic),
                                onClick = { if (topicCurrentlyOffered(topicSource)) selectedSource = topicSource },
                            )
                        }
                    }

                    if (topicMode != null && topicOwner != null) when (topicState) {
                        LearnTopicsReadState.Loading -> Text(stringResource(R.string.learn_topics_loading),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LearnTopicsReadState.Unavailable -> Row(
                            modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.learn_topics_unavailable),
                                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = {
                                if (currentTopicRead() && topicLoad.value == LearnTopicsReadState.Unavailable) topicRetry = Any()
                            }) { Text(stringResource(R.string.search_retry)) }
                        }
                        is LearnTopicsReadState.Ready -> Unit
                    }

                    if (!activeProfile.isChild && mayChooseRoundSize) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.game_session_length),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(5, 10, 15).forEach { size ->
                                    val selected = activeRoundSize == size
                                    FilterChip(
                                        selected = selected,
                                        onClick = { preferredRoundSize = size },
                                        label = { Text("$size") },
                                    )
                                }
                            }
                        }
                    }

                    val isWarmUp = WordGameEngine.isStarterWarmUp(completedRounds)
                    val startLabel = if (isWarmUp && completedRounds != null) {
                        when {
                            completedRounds <= 0 -> stringResource(R.string.game_start_warmup_quick, activeRoundSize)
                            completedRounds == 1 -> stringResource(R.string.game_start_warmup_next, activeRoundSize)
                            else -> stringResource(R.string.game_start_warmup_practice, activeRoundSize)
                        }
                    } else {
                        stringResource(R.string.game_start_round_n, activeRoundSize)
                    }
                    val startCaption = if (isWarmUp && completedRounds != null) {
                        when {
                            completedRounds <= 0 -> stringResource(R.string.game_warmup_caption_1)
                            completedRounds == 1 -> stringResource(R.string.game_warmup_caption_2)
                            else -> stringResource(R.string.game_warmup_caption_3)
                        }
                    } else {
                        null
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Button(
                            onClick = { startLearning(selectedDeck) },
                            enabled = renderedOwner != null && sourceSnapshot?.settings?.owner == renderedOwner && !startPending,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.size(6.dp))
                            Text(
                                startLabel,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        startCaption?.let { cap ->
                            Text(
                                text = cap,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    val topicName = (selectedDeck as? GameDeckSource.Topic)?.topic
                    OutlinedButton(
                        onClick = { if (topicCurrentlyOffered(selectedDeck)) onOpenFlashcards(topicName) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Filled.Style, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.game_classic_flashcards))
                    }
                }
            }

            LearnLinkRow(
                icon = Icons.Filled.Headphones,
                title = stringResource(R.string.listening_mode_title),
                subtitle = stringResource(R.string.listening_mode_sub),
                onClick = onOpenListening,
            )

            LearnLinkRow(
                icon = Icons.AutoMirrored.Filled.MenuBook,
                title = stringResource(R.string.reader_mode_title),
                subtitle = if (studyUnlimited) stringResource(R.string.plan_unlimited) else stringResource(R.string.reader_allowance_left_fmt, readerRemaining),
                onClick = onOpenReader,
            )

            LearnLinkRow(
                icon = Icons.Filled.Spellcheck,
                title = stringResource(R.string.sentence_check_title),
                subtitle = if (studyUnlimited) stringResource(R.string.plan_unlimited) else stringResource(R.string.sentence_check_row_sub),
                onClick = { showSentenceCheck = true },
            )

            LearnLinkRow(
                icon = Icons.Filled.Edit,
                title = stringResource(R.string.loc_learning_writing_due),
                subtitle = stringResource(R.string.loc_learning_writing_due_sub),
                onClick = onOpenWritingStudio,
            )

            LearnLinkRow(
                icon = Icons.Filled.GraphicEq,
                title = stringResource(R.string.pron_lab_title),
                subtitle = stringResource(R.string.loc_learning_shadow_sub),
                onClick = onOpenPronunciationLab,
            )

            val confirmedFluencyCheckpoint = remember(fluencyCheckpointStore, activeProfile.id, fluencyStoreIncarnation) {
                val store = fluencyCheckpointStore
                val inc = fluencyStoreIncarnation
                if (store != null && !inc.isNullOrBlank()) store.loadConfirmed(activeProfile.id, inc) else null
            }
            val fluencyCtaMode = FluencyResumePolicy.ctaMode(
                checkpoint = confirmedFluencyCheckpoint,
                currentOwnerId = activeProfile.id,
                currentStoreIncarnation = fluencyStoreIncarnation,
                confirmedDurable = fluencyCheckpointStore != null,
            )
            LearnLinkRow(
                icon = Icons.Filled.Bolt,
                title = if (fluencyCtaMode == FluencyCtaMode.CONTINUE) {
                    stringResource(R.string.lu_fluency_continue)
                } else {
                    stringResource(R.string.fluency_title)
                },
                subtitle = if (fluencyCtaMode == FluencyCtaMode.CONTINUE && confirmedFluencyCheckpoint != null) {
                    stringResource(R.string.lu_fluency_resume_sub, confirmedFluencyCheckpoint.stageIndex)
                } else {
                    stringResource(R.string.fluency_home_start)
                },
                onClick = onOpenFluencySprint,
            )

            // Exam Packs & Deadline Sprinter Plan
            if (studyUnlimited) {
            AppCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.loc_learning_exam_sprinter), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                stringResource(R.string.loc_learning_exam_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (renderedSprinterPlan?.value != null) {
                            TextButton(
                                onClick = { changeSprinterPlan(renderedSprinterPlan, null) },
                                enabled = !sprinterPending && sprinterMountCurrent(renderedSprinterPlan),
                            ) {
                                Text(stringResource(R.string.clear))
                            }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val packs = listOf(
                            Triple("ielts", R.string.sprinter_exam_ielts, 14),
                            Triple("toefl", R.string.sprinter_exam_toefl, 21),
                            Triple("torfl_patent", R.string.sprinter_exam_torfl, 14),
                        )
                        items(packs, key = { it.first }) { (tag, labelRes, days) ->
                            val label = stringResource(labelRes)
                            val sprint = stringResource(R.string.sprinter_duration_fmt, days)
                            OutlinedButton(
                                onClick = { startExam(GameDeckSource.ExamPack(tag, label)) },
                                enabled = renderedOwner != null && sourceSnapshot?.settings?.owner == renderedOwner &&
                                    renderedSprinterVisit != null && !startPending,
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(stringResource(R.string.sprinter_pack_fmt, label, sprint))
                            }
                        }
                    }
                    val currentPlan = renderedSprinterPlan?.value
                    val planTag = renderedOwner?.mode?.let(::sprinterExamForMode)
                    if (renderedSprinterPlan == null) {
                        Text(stringResource(R.string.sprinter_plan_unavailable),
                            style = MaterialTheme.typography.bodySmall)
                    } else if (currentPlan != null) {
                        val daysLeft = (currentPlan.targetEpochDay - java.time.LocalDate.now().toEpochDay()).coerceAtLeast(0L)
                        val label = stringResource(when (currentPlan.examTag) {
                            "ielts" -> R.string.sprinter_exam_ielts
                            "toefl" -> R.string.sprinter_exam_toefl
                            "torfl_patent" -> R.string.sprinter_exam_torfl
                            else -> R.string.sprinter_exam_unknown
                        })
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (daysLeft == 0L) stringResource(R.string.sprinter_plan_expired_fmt, label)
                                else stringResource(R.string.loc_learning_sprinter_fmt, label,
                                    SettingsRepository.sprinterDailyPace(daysLeft), daysLeft),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    } else if (planTag != null) {
                        AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(14L, 30L).forEach { days ->
                                FilterChip(
                                    selected = false,
                                    enabled = !sprinterPending && sprinterMountCurrent(renderedSprinterPlan),
                                    onClick = {
                                        changeSprinterPlan(renderedSprinterPlan,
                                            SprinterPlanValue(planTag, java.time.LocalDate.now().toEpochDay() + days))
                                    },
                                    label = { Text(stringResource(R.string.sprinter_duration_fmt, days)) },
                                )
                            }
                        }
                    }
                    if (sprinterFailed && renderedSprinterPlan != null) {
                        Text(stringResource(R.string.sprinter_plan_save_unconfirmed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            } else {
                StudyGateCard(
                    title = stringResource(R.string.exam_packs_title),
                    message = stringResource(R.string.gate_exam_packs_msg),
                    settings = settings,
                )
            }

            // Multi-user Family & Learners Board (only when multi-profile is active)
            if (profileLimit > 1 && fullSummary != null) FamilyLearnersCard(
                profiles = profiles,
                activeProfile = activeProfile,
                activeSummary = fullSummary,
                statsByProfile = profileStats,
                onSelectProfile = { targetId ->
                    requestProfileSwitch(renderedProfileOptions?.select?.get(targetId), closeSwitcher = false)
                },
                onOpenSwitcher = { guardAdultAction { showProfileSwitcher = true } },
                onAddProfile = {
                    openProfileEditor(renderedProfileOptions?.add, closeSwitcher = false)
                },
            )

            // Shown until the placement test is taken once; afterwards it lives on the Progress screen.
            if (!hasCompletedPlacement && placementOwner != null && !startPending) {
                LearnLinkRow(
                    icon = Icons.Filled.Tune,
                    title = stringResource(R.string.learn_progress_english_practice_check),
                    subtitle = "",
                    onClick = { withRenderedOwner(placementOwner, practiceCheck = true) {
                        onOpenPlacement()
                        null
                    } },
                )
            }

            val progressSubtitle = if (fullSummary != null) {
                val unlocked = fullSummary.badges.count { it.unlocked }
                val estimatedWords = stringResource(R.string.learn_teaser_estimated_word_count,
                    fullSummary.estimatedKnownWords.toString())
                "${estimatedWords} · \uD83C\uDFC5 $unlocked/${fullSummary.badges.size}"
            } else stringResource(R.string.progress_snapshot_unavailable)
            LearnLinkRow(
                icon = Icons.Filled.BarChart,
                title = stringResource(R.string.progress_link_title),
                subtitle = progressSubtitle,
                onClick = onOpenProgress,
            )

            Spacer(Modifier.height(16.dp))
        }
    }

    val offer = trainingPlacementPrompt
    if (offer != null && offer.owner == placementOwner && sourceMountCurrent(offer.snapshot, presentation)) {
        AlertDialog(
            onDismissRequest = { trainingPlacementPrompt = null },
            title = { Text(stringResource(R.string.learn_progress_english_practice_check)) },
            confirmButton = {
                Button(
                    enabled = !startPending,
                    onClick = {
                        withRenderedOwner(offer.owner, practiceCheck = true) {
                            if (trainingPlacementPrompt == offer) {
                                trainingPlacementPrompt = null
                                onOpenPlacement()
                            }
                            null
                        }
                    },
                ) {
                    Text(stringResource(R.string.learn_progress_english_practice_check))
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !startPending,
                    onClick = {
                        withRenderedOwner(offer.owner, practiceCheck = true) {
                            if (trainingPlacementPrompt == offer && sourceMountCurrent(offer.snapshot, presentation)) {
                                trainingPlacementPrompt = null
                                skippedPlacementOwner = offer.owner
                                val continuation: () -> Unit = {
                                    if (sourceMountCurrent(offer.snapshot, presentation) && topicCurrentlyOffered(offer.source))
                                        onStartGame(offer.snapshot, offer.source, offer.roundSize, offer.starter)
                                }
                                continuation
                            } else null
                        }
                    },
                ) {
                    Text(stringResource(R.string.training_start_from_beginning))
                }
            },
        )
    }

    if (showProfileSwitcher) {
        ProfileSwitcherSheet(
            settings = settings,
            profileLimit = profileLimit,
            profiles = if (profileLimit > 1) profiles else profiles.filter { it.id == activeProfile.id || (activeProfile.isChild && !it.isChild) },
            activeProfile = activeProfile,
            statsByProfile = profileStats,
            onSelectProfile = { targetId ->
                requestProfileSwitch(renderedProfileOptions?.select?.get(targetId), closeSwitcher = true)
            },
            onAddProfileClick = {
                openProfileEditor(renderedProfileOptions?.add, closeSwitcher = true)
            },
            onEditProfileClick = { target ->
                openProfileEditor(renderedProfileOptions?.edit?.get(target), closeSwitcher = true)
            },
            onDismiss = {
                showProfileSwitcher = false
                scope.launch { settings.recordProfileConfirmed() }
            },
        )
    }

    // Keep a stale add dialog dismissible when a plan changes. Its original
    // receipt still cannot write under the changed entitlement.
    if (showAddProfileDialog) {
        profileEditorLaunch?.takeIf { it.target == null }?.let { original ->
            ProfileEditorDialog(
                settings = settings,
                launchReceipt = original,
                existingCount = profiles.size,
                canDelete = false,
                onSaved = { showAddProfileDialog = false; profileEditorLaunch = null },
                onDismiss = { showAddProfileDialog = false; profileEditorLaunch = null },
            )
        }
    }

    editingProfile?.let { target ->
        profileEditorLaunch?.takeIf { it.target == target }?.let { original ->
            ProfileEditorDialog(
                settings = settings,
                launchReceipt = original,
                existingCount = profiles.size,
                canDelete = profiles.size > 1,
                onSaved = { editingProfile = null; profileEditorLaunch = null },
                onDelete = { receipt ->
                    scope.launch {
                        val deleted = settings.deleteProfileFromEditor(receipt)
                        if (deleted) {
                            editingProfile = null
                            profileEditorLaunch = null
                            userData.deleteProfileData(context, target.id)
                        }
                    }
                },
                onDismiss = { editingProfile = null; profileEditorLaunch = null },
            )
        }
    }

    if (showSentenceCheck) {
        SentenceCheckSheet(
            settings = settings,
            onDismiss = { showSentenceCheck = false },
        )
    }

    pendingAdultAction?.let { action ->
        androidx.compose.runtime.key(action) {
            ParentGateDialog(
                onSuccess = {
                    if (pendingAdultAction === action) {
                        pendingAdultAction = null
                        action()
                    }
                },
                onDismiss = { if (pendingAdultAction === action) pendingAdultAction = null },
            )
        }
    }
}

@Composable
private fun LearnLandingContent(
    language: Language?,
    enabled: Boolean,
    optionsEnabled: Boolean,
    showUnavailable: Boolean,
    weeklyDays: Pair<Int, Int>?,
    recordedCounts: Pair<Int, Int>?,
    admitsBanner: () -> Boolean,
    onLanguageOptions: () -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        OutlinedButton(
            onClick = onLanguageOptions,
            enabled = optionsEnabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.study_language), style = MaterialTheme.typography.labelLarge)
                val label = when (language) {
                    Language.TAJIK -> R.string.lang_tajik
                    Language.RUSSIAN -> R.string.lang_russian
                    Language.ENGLISH -> R.string.lang_english
                    Language.UZBEK -> R.string.lang_uzbek
                    null -> R.string.learn_options
                }
                Text(stringResource(label), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        recordedCounts?.let { (known, reviewed) ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${stringResource(R.string.you_evidence_marked_known)}: ${stringResource(R.string.you_evidence_word_count, known)}",
                    style = MaterialTheme.typography.bodyMedium)
                Text("${stringResource(R.string.you_evidence_reviewed)}: ${stringResource(R.string.you_evidence_word_count, reviewed)}",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        weeklyDays?.let { (days, goal) ->
            Text(stringResource(R.string.weekly_goal_days, days, goal),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(
                progress = { (days.toFloat() / goal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(
            onClick = onStart,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(stringResource(R.string.learn_start_learning), textAlign = TextAlign.Center)
        }
        if (!showUnavailable && (recordedCounts != null || weeklyDays != null) && admitsBanner()) {
            // Keep the learning CTA intact and visibly separated from the ad.
            InlineBanner(AdPlacement.LEARN_PROGRESS, admits = admitsBanner)
        }
        if (showUnavailable) {
            Text(stringResource(R.string.wordgame_session_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center)
        }
    }
}

/** Streak, XP and today's goal from an exact admitted source. */
@Composable
internal fun rememberGamificationSummary(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
): GamificationSummary? = rememberGamificationSummaryFromSource(
    dictionary, rememberWordGameSourceSnapshot(userData, settings),
)

@Composable
private fun rememberGamificationSummaryFromSource(
    dictionary: DictionaryRepository,
    snapshot: WordGameLaunchSnapshot?,
): GamificationSummary? {
    val lexiconStats by produceState<LexiconStats?>(initialValue = null, dictionary) {
        value = try {
            dictionary.lexiconStats()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    return remember(snapshot, lexiconStats) {
        val source = snapshot ?: return@remember null
        computeOwnedProgressSummary(
            progress = source.rows.flashcards.map { it.toSnapshot() },
            logs = source.rows.dailyStats.map { it.toSnapshot() },
            dailyGoal = source.settings.dailyGoal,
            lexicon = lexiconStats,
            placementLevel = source.settings.placementLevel,
            // This launch input is the admitted mode-qualified placement baseline.
            placementBaselineWords = source.settings.placementStartOffset,
        )
    }
}

@Composable
internal fun levelTitle(level: Int): String = when (level) {
    1 -> stringResource(R.string.level_novice)
    2 -> stringResource(R.string.level_explorer)
    3 -> stringResource(R.string.level_learner)
    4 -> stringResource(R.string.level_speaker)
    5 -> stringResource(R.string.level_scholar)
    else -> stringResource(R.string.level_master)
}

/** Tappable row with an icon, title, subtitle and chevron (placement prompt, progress link). */
@Composable
private fun LearnLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TrainerDeckChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        label = { Text(label) },
    )
}
