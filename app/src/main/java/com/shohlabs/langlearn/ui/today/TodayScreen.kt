package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.InlineBanner

import android.widget.Toast
import android.util.Log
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
import com.shohlabs.langlearn.ui.responsive.AdaptiveButtonPair
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.text.TajikTransliterator
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.data.settings.EnglishPracticeRead
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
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
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.LookupToUseAction
import com.shohlabs.langlearn.domain.model.LookupToUsePhase
import com.shohlabs.langlearn.domain.model.LookupToUseSessionState
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import com.shohlabs.langlearn.domain.model.TodaySummaryPolicy
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.ModeSwitcher
import com.shohlabs.langlearn.ui.components.WordIllustration
import com.shohlabs.langlearn.ui.study.localizedDisplayName
import com.shohlabs.langlearn.ui.study.FluencyLocalDeck
import com.shohlabs.langlearn.ui.you.admitsYouProgress
import com.shohlabs.langlearn.ui.you.computeYouPracticeEvidence
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors

private data class TodayWordOfTheDay(
    val entry: Entry,
    val preview: String,
    val imageKey: String?,
)

internal enum class TodayHomeActivity { REVIEW, LEVEL_CHECK, READ }
internal enum class TodayHomeCompletion { IGNORE, CLEAR, RETRY }
internal fun todayHomeCompletion(
    expectedVisit: Any?, currentVisit: Any?, expectedToken: Any, currentToken: Any?,
    ownerCurrent: Boolean, resumed: Boolean, launched: Boolean,
): TodayHomeCompletion = when {
    expectedToken !== currentToken -> TodayHomeCompletion.IGNORE
    expectedVisit == null || expectedVisit !== currentVisit || !ownerCurrent || !resumed || launched ->
        TodayHomeCompletion.CLEAR
    else -> TodayHomeCompletion.RETRY
}
private data class TodayHomeFailure(
    val snapshot: WordGameLaunchSnapshot, val frame: PracticePresentation, val visit: Any,
)

/** Home review never invents a new flashcard or reinterprets a reused dictionary ID. */
internal fun todayReviewRows(rows: List<FlashcardEntity>, mode: DictionaryMode, nowMs: Long): List<FlashcardEntity> {
    val unique = rows.groupingBy { it.entryId }.eachCount()
    return rows.filter { row ->
        row.entryId > 0 && unique[row.entryId] == 1 && row.lang == mode.base.code &&
            row.headword.isNotBlank() && row.preview.isNotBlank() && row.isSuspended == 0 &&
            !row.isKnownSkipped && row.vocabState != "SUSPENDED" &&
            row.lastReviewedAt?.let { it in 1L..nowMs } == true && row.nextReviewAt in 1L..nowMs
    }.sortedWith(compareBy<FlashcardEntity> { it.nextReviewAt }.thenBy { it.entryId }).take(5)
}
internal fun todayExactReviewIds(rows: List<FlashcardEntity>, candidates: List<WordCardCandidate>, mode: DictionaryMode): List<Long> =
    rows.mapNotNull { row ->
        val fresh = candidates.singleOrNull { it.entryId == row.entryId } ?: return@mapNotNull null
        row.entryId.takeIf { fresh.language == mode.base && fresh.language.code == row.lang &&
            fresh.headword == row.headword && fresh.preview == row.preview }
    }
internal fun todayHomeActivity(hasExactReview: Boolean, needsPlacement: Boolean): TodayHomeActivity = when {
    hasExactReview -> TodayHomeActivity.REVIEW
    needsPlacement -> TodayHomeActivity.LEVEL_CHECK
    else -> TodayHomeActivity.READ
}
private data class TodayReviewOffer(val snapshot: WordGameLaunchSnapshot, val ids: List<Long>)

/** A reused logical learner ID or equal row signal is not a physical store receipt. */
internal fun admitsTodayPhysicalMount(
    observedWitness: Any?, receiptWitness: Any?, currentWitness: Any?,
    attachmentCurrent: Boolean, exactMountCurrent: Boolean,
): Boolean = observedWitness != null && observedWitness === receiptWitness &&
    observedWitness === currentWitness && attachmentCurrent && exactMountCurrent

/** Comeback is an exact owned review set, not an estimate of retained words. */
internal fun admitsTodayComebackCards(
    rows: List<FlashcardEntity>, ids: List<Long>, nowMs: Long,
): Boolean {
    if (ids.isEmpty() || ids.size > 7 || ids.any { it <= 0L } || ids.distinct().size != ids.size) return false
    return ids.all { id ->
        val row = rows.singleOrNull { it.entryId == id } ?: return@all false
        row.isSuspended == 0 && !row.isKnownSkipped &&
            row.lastReviewedAt?.let { it in 1L..nowMs } == true &&
            Language.entries.any { it.code == row.lang } && row.headword.isNotBlank()
    }
}

@Composable
internal fun TodayDashboardSection(
    showWordFallbackBanner: Boolean = false,
    userData: UserDataRepository,
    settings: SettingsRepository,
    dictionary: DictionaryRepository,
    onStartHomeReview: (WordGameLaunchSnapshot, List<Long>, Long, (Boolean) -> Unit) -> Unit,
    onOpenPlacement: () -> Unit,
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
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val renderedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    // The legacy routine anchor preference is not bound to the mounted
    // learner snapshot. Do not render a personal hint from it here.
    val nowMs by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(30_000L)
            value = System.currentTimeMillis()
        }
    }

    // Only the same mounted adult learner's exact store/settings snapshot may
    // provide summary data or a practice request. No raw Room/Settings stream
    // supplies personal plans, history counts, diagnostic weaknesses or progress.
    val candidate = rememberWordGameSourceSnapshot(userData, settings)
    // A same-owner store may be replaced without changing row values. Observe
    // its physical activation and the exact receipt attachment, not just rows.
    val observedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val attachmentCurrent = if (candidate == null) false else
        candidate.receipt.settingsAttachment.isCurrent.collectAsStateWithLifecycle().value

    fun physicalCurrent(snapshot: WordGameLaunchSnapshot, frame: PracticePresentation): Boolean {
        val witness = observedWitness ?: return false
        val receipt = snapshot.receipt
        return admitsTodayPhysicalMount(
            witness, receipt.mountedStore.witness, userData.currentLearnStoreWitness(),
            receipt.settingsAttachment.isCurrent.value,
            userData.isCurrentReaderLibraryMount(receipt, frame, witness),
        )
    }
    val sourceSnapshot = candidate?.takeIf {
        attachmentCurrent && physicalCurrent(it, renderedFrame) &&
            it.settings.owner.kind == ProfileKind.ADULT &&
            admitsYouProgress(it.settings.owner, observedOwner, activeProfile, renderedFrame,
                settings.practicePresentation.value)
    }
    val englishRead by settings.englishPracticeRead.collectAsStateWithLifecycle(initialValue = null)
    val englishSnapshot = (englishRead as? EnglishPracticeRead.Ready)?.snapshot
    val dueRows = remember(sourceSnapshot, nowMs) {
        sourceSnapshot?.let { todayReviewRows(it.rows.flashcards, it.settings.owner.mode, nowMs) }.orEmpty()
    }
    val reviewedOffer by produceState<TodayReviewOffer?>(null, sourceSnapshot, dueRows, dictionary) {
        value = null
        val current = sourceSnapshot ?: return@produceState
        if (dueRows.isEmpty()) return@produceState
        val candidates = try {
            dictionary.learningCandidates(forEntryIds = dueRows.map { it.entryId }, mode = current.settings.owner.mode)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { emptyList() }
        val ids = todayExactReviewIds(dueRows, candidates, current.settings.owner.mode)
        if (ids.isNotEmpty()) value = TodayReviewOffer(current, ids)
    }
    val verifiedReview = reviewedOffer?.takeIf {
        it.snapshot == sourceSnapshot && it.snapshot.receipt === sourceSnapshot?.receipt &&
            it.ids.all { id -> dueRows.any { it.entryId == id } }
    }
    val needsPlacement = sourceSnapshot?.let { current ->
        current.settings.owner.mode.partner == Language.ENGLISH && current.settings.placementLevel == null &&
            englishSnapshot?.let { it.identity == current.settings.owner && !it.hasLegacyData && it.report == null } == true
    } == true
    val homeActivity = todayHomeActivity(verifiedReview != null, needsPlacement)
    val fluencyAvailable = remember(sourceSnapshot) {
        sourceSnapshot?.let { FluencyLocalDeck.build(it.rows.flashcards, it.settings.owner.mode,
            kotlin.random.Random(0)).isNotEmpty() } == true
    }
    val today = java.time.LocalDate.now()
    val habit = remember(sourceSnapshot, today) {
        sourceSnapshot?.let {
            ZeroWillpowerEngine.computeWeeklyHabit(it.rows.dailyStats.map { day -> day.toSnapshot() },
                it.settings.weeklyGoalDays, today)
        }
    }
    val evidenceNowMs = System.currentTimeMillis()
    val evidence = remember(sourceSnapshot, evidenceNowMs) {
        sourceSnapshot?.rows?.flashcards?.let { computeYouPracticeEvidence(it, evidenceNowMs) }
    }
    val completedTodayCount = remember(sourceSnapshot, today) {
        sourceSnapshot?.rows?.dailyStats?.singleOrNull { it.dateKey == today.toString() }
            ?.wordsReviewed?.coerceAtLeast(0) ?: 0
    }
    val comebackAtMs = nowMs
    val comebackPlan = remember(sourceSnapshot, comebackAtMs) {
        sourceSnapshot?.let { snapshot ->
            sourceComebackPlan(snapshot, comebackAtMs)?.takeIf {
                admitsTodayComebackCards(snapshot.rows.flashcards, it.cardIds, comebackAtMs)
            }
        }
    }
    // FluencyCheckpointStore.loadConfirmed currently reads an in-memory cache,
    // not a durable receipt for this mounted learner and visit. A neutral
    // feature name is truthful without reading any prior checkpoint.
    val milestones = remember(evidence) {
        evidence?.let { ZeroWillpowerEngine.realWorldMilestones(it.milestoneWords) }.orEmpty()
    }
    val nextMilestone = remember(milestones) { milestones.firstOrNull { !it.unlocked } ?: milestones.lastOrNull() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var launchVisit by remember(lifecycle, settings, userData) { mutableStateOf<Any?>(null) }
    var pendingLaunch by remember { mutableStateOf<Any?>(null) }
    var homeFailure by remember(lifecycle, settings, userData) { mutableStateOf<TodayHomeFailure?>(null) }
    val latestHomeOwner by rememberUpdatedState(observedOwner)
    val latestSource by rememberUpdatedState(sourceSnapshot)
    val latestHomeActivity by rememberUpdatedState(homeActivity)
    val latestReview by rememberUpdatedState(verifiedReview)
    val latestEnglish by rememberUpdatedState(englishSnapshot)
    val latestHomeReview by rememberUpdatedState(onStartHomeReview)
    val latestPlacement by rememberUpdatedState(onOpenPlacement)
    val latestReader by rememberUpdatedState(onOpenReader)
    val latestComeback by rememberUpdatedState(onStartComeback)

    DisposableEffect(lifecycle, settings, userData) {
        fun mount() {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && launchVisit == null)
                launchVisit = Any()
        }
        fun retire() { launchVisit = null; pendingLaunch = null; homeFailure = null }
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
    val renderedVisit = launchVisit

    fun homeOwnerCurrent(snapshot: WordGameLaunchSnapshot, frame: PracticePresentation): Boolean =
        latestHomeOwner == snapshot.settings.owner &&
            snapshot.settings.owner.kind == ProfileKind.ADULT &&
            settings.practicePresentation.value === frame && frame.allows(snapshot.settings.owner) &&
            physicalCurrent(snapshot, frame)

    val showHomeFailure = homeFailure?.let {
        it.visit === renderedVisit && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            homeOwnerCurrent(it.snapshot, it.frame)
    } == true

    fun launchPractice(
        rendered: WordGameLaunchSnapshot, frame: PracticePresentation, visit: Any?,
        size: Int, comebackIds: List<Long>, comebackTime: Long,
    ) {
        if (pendingLaunch != null || visit == null || !physicalCurrent(rendered, frame)) return
        val token = Any()
        fun eligible(): Boolean = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            launchVisit === visit && pendingLaunch === token &&
            settings.practicePresentation.value === frame && frame.allows(rendered.settings.owner) &&
            rendered.settings.owner.kind == ProfileKind.ADULT && latestSource == rendered &&
            latestSource?.receipt === rendered.receipt && physicalCurrent(rendered, frame) &&
            size == comebackIds.size &&
                admitsTodayComebackCards(rendered.rows.flashcards, comebackIds, System.currentTimeMillis())
        pendingLaunch = token
        scope.launch {
            try {
                var dispatched = false
                if (eligible()) {
                    userData.withUnchangedWordGameLaunchSnapshot(rendered, null) {
                        if (eligible()) {
                            latestComeback(rendered, comebackIds, comebackTime)
                            dispatched = true
                        }
                    }
                }
                if (!dispatched && pendingLaunch === token &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    Toast.makeText(context, R.string.wordgame_session_unavailable, Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (pendingLaunch === token && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                    Toast.makeText(context, R.string.wordgame_session_unavailable, Toast.LENGTH_SHORT).show()
            } finally {
                if (pendingLaunch === token) pendingLaunch = null
            }
        }
    }

    fun launchHome(rendered: WordGameLaunchSnapshot, frame: PracticePresentation, visit: Any?,
                   activity: TodayHomeActivity, review: TodayReviewOffer?) {
        if (pendingLaunch != null || visit == null || !physicalCurrent(rendered, frame)) {
            Log.d("JahonHomeActivity", "action=${activity.name} reason=mount_unavailable")
            return
        }
        val token = Any()
        fun eligible(): Boolean = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            launchVisit === visit && pendingLaunch === token && latestSource == rendered &&
            latestSource?.receipt === rendered.receipt && homeOwnerCurrent(rendered, frame) &&
            latestHomeActivity == activity &&
            (activity != TodayHomeActivity.REVIEW || (review != null && latestReview == review &&
                review.snapshot.receipt === rendered.receipt && review.ids.all { id ->
                    todayReviewRows(rendered.rows.flashcards, rendered.settings.owner.mode, System.currentTimeMillis())
                        .any { it.entryId == id }
                })) &&
            (activity != TodayHomeActivity.LEVEL_CHECK || latestEnglish?.let {
                it.identity == rendered.settings.owner && !it.hasLegacyData && it.report == null
            } == true)

        // The completion of openWordGame is asynchronous. Returning from its
        // Unit callback is NOT navigation evidence. Hold the same pending token
        // until the coordinator confirms the actual navigation or rejects it.
        fun complete(launched: Boolean) {
            if (pendingLaunch !== token) return
            val result = todayHomeCompletion(visit, launchVisit, token, pendingLaunch,
                homeOwnerCurrent(rendered, frame), lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED), launched)
            when (result) {
                TodayHomeCompletion.IGNORE -> Unit
                TodayHomeCompletion.CLEAR -> pendingLaunch = null
                TodayHomeCompletion.RETRY -> {
                    pendingLaunch = null
                    homeFailure = TodayHomeFailure(rendered, frame, visit)
                    Log.d("JahonHomeActivity", "action=${activity.name} reason=current_launch_rejected")
                }
            }
        }
        homeFailure = null
        pendingLaunch = token
        scope.launch {
            var waitingForReviewResult = false
            try {
                if (!eligible()) return@launch
                userData.withUnchangedWordGameLaunchSnapshot(rendered, null) {
                    if (eligible()) {
                        val reason = when (activity) {
                            TodayHomeActivity.REVIEW -> "exact_due_review"
                            TodayHomeActivity.LEVEL_CHECK -> "unplaced_english"
                            TodayHomeActivity.READ -> "no_verified_review_or_placement"
                        }
                        // Local diagnostic ONLY: action and reason; no learner or content.
                        Log.d("JahonHomeActivity", "action=${activity.name} reason=$reason")
                        when (activity) {
                            TodayHomeActivity.REVIEW -> review?.let {
                                waitingForReviewResult = true
                                latestHomeReview(rendered, it.ids, System.currentTimeMillis(), ::complete)
                            } ?: Unit
                            TodayHomeActivity.LEVEL_CHECK -> { latestPlacement(); complete(true) }
                            TodayHomeActivity.READ -> { latestReader(); complete(true) }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                // A retired visit is not a launch failure; do not show a
                // notification in the successor route or learner.
                if (pendingLaunch === token && !waitingForReviewResult) pendingLaunch = null
                throw cancelled
            } catch (_: Exception) {
                complete(false)
                Log.d("JahonHomeActivity", "action=${activity.name} reason=route_unavailable")
            } finally {
                if (!waitingForReviewResult && pendingLaunch === token) complete(false)
            }
        }
    }

    // The parent route normally hides Today for children. Also decline to
    // present old adult shortcuts while either current role signal is Child.
    if (activeProfile.isChild || observedOwner?.kind == ProfileKind.CHILD) return

    val layout = LocalResponsiveLayout.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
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

        if (sourceSnapshot != null && completedTodayCount >= 50) {
            AppCard(containerColor = LocalExtendedColors.current.successContainer.copy(alpha = 0.65f)) {
                Column(modifier = Modifier.padding(layout.cardPadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.practice_rest),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        if (comebackPlan != null && sourceSnapshot != null) {
            AppCard(
                containerColor = LocalExtendedColors.current.successContainer.copy(alpha = 0.7f),
            ) {
                Column(
                    modifier = Modifier.padding(layout.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.today_local_comeback_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.today_local_comeback_detail),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = { launchPractice(sourceSnapshot, renderedFrame, renderedVisit,
                            comebackPlan.cardIds.size, comebackPlan.cardIds.toList(), comebackAtMs) },
                        enabled = renderedVisit != null && pendingLaunch == null,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.today_local_comeback_start))
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            AppCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)) {
                Column(modifier = Modifier.padding(layout.cardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.today_activity_title),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Button(
                        onClick = { sourceSnapshot?.let { launchHome(it, renderedFrame, renderedVisit, homeActivity, verifiedReview) } },
                        enabled = sourceSnapshot != null && renderedVisit != null && pendingLaunch == null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(when (homeActivity) {
                            TodayHomeActivity.REVIEW -> R.string.today_activity_review
                            TodayHomeActivity.LEVEL_CHECK -> R.string.today_activity_level_check
                            TodayHomeActivity.READ -> R.string.today_activity_read
                        }), fontWeight = FontWeight.Bold)
                    }
                    when {
                        showHomeFailure -> Text(
                            stringResource(R.string.today_activity_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        pendingLaunch != null -> Text(
                            stringResource(R.string.today_local_preparing),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        sourceSnapshot == null || renderedVisit == null -> Text(
                            stringResource(R.string.wordgame_session_unavailable),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (showWordFallbackBanner && sourceSnapshot != null && pendingLaunch == null) {
                InlineBanner(AdPlacement.DICTIONARY_HOME_WORD, admits = { pendingLaunch == null })
            }
        }

        if (habit != null && evidence != null) Column(modifier = Modifier.fillMaxWidth()) {
            AppCard {
                Column(
                    modifier = Modifier.padding(layout.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.weekly_goal_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            stringResource(R.string.weekly_streak_weeks, habit.weeklyStreakWeeks),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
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
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            R.string.you_evidence_marked_known to evidence.markedKnown,
                            R.string.you_evidence_reviewed to evidence.reviewed,
                            R.string.you_evidence_high_review_stage to evidence.higherReviewStage,
                        ).forEach { (label, count) ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(label), modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(count.toString(), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        Text(stringResource(R.string.today_local_evidence_note),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (habit.isPausedThisWeek) {
                        Text(
                            stringResource(R.string.weekly_streak_paused),
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalExtendedColors.current.success,
                        )
                    }
                }
            }

            if (pendingLaunch == null) {
                InlineBanner(AdPlacement.DICTIONARY_HOME_WEEKLY_GOAL, admits = { pendingLaunch == null })
            }
        }

        // Personalized grammar recommendations, private plan/sprinter text and
        // history-based auto-capture counts remain held until those projections
        // carry the same current mounted learner receipt. Their existing feature
        // destinations and saved data are unchanged.
        val compactBtnPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (fluencyAvailable) OutlinedButton(
                onClick = {
                    val current = sourceSnapshot
                    if (current != null && renderedVisit != null &&
                        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        launchVisit === renderedVisit && pendingLaunch == null &&
                        latestSource == current && latestSource?.receipt === current.receipt &&
                        physicalCurrent(current, renderedFrame) &&
                        settings.practicePresentation.value === renderedFrame &&
                        renderedFrame.allows(current.settings.owner) &&
                        current.settings.owner.kind == ProfileKind.ADULT && fluencyAvailable
                    ) {
                        // The destination owns recovery. No checkpoint is read
                        // here and no resume or successful opening is promised.
                        onOpenFluencySprint()
                    }
                },
                enabled = sourceSnapshot != null && renderedVisit != null && pendingLaunch == null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.fluency_title))
            }
            AdaptiveButtonPair(
                spacing = 8.dp,
                first = { mod ->
                    OutlinedButton(
                        onClick = onOpenListening,
                        modifier = mod,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = compactBtnPadding,
                    ) {
                        Icon(Icons.Filled.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.listening_mode_title))
                    }
                },
                second = { mod ->
                    OutlinedButton(
                        onClick = onOpenReader,
                        modifier = mod,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = compactBtnPadding,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.reader_mode_title))
                    }
                },
            )
            AdaptiveButtonPair(
                spacing = 8.dp,
                first = { mod ->
                    OutlinedButton(
                        onClick = onOpenWritingStudio,
                        modifier = mod,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = compactBtnPadding,
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.writing_studio_title))
                    }
                },
                second = { mod ->
                    OutlinedButton(
                        onClick = onOpenPronunciationLab,
                        modifier = mod,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = compactBtnPadding,
                    ) {
                        Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.today_local_pronunciation))
                    }
                },
            )
        }

        if (nextMilestone != null) {
            val mLabel = when (nextMilestone.id) {
                "greetings" -> stringResource(R.string.milestone_greetings)
                "cafe" -> stringResource(R.string.milestone_cafe)
                "travel" -> stringResource(R.string.milestone_travel)
                "work" -> stringResource(R.string.milestone_work)
                else -> stringResource(R.string.milestone_media)
            }
            AppCard {
                Column(modifier = Modifier.padding(layout.cardPadding), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.you_evidence_milestones), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.you_evidence_milestones_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        val layout = LocalResponsiveLayout.current
        LazyColumn(
            modifier = Modifier.fillMaxSize().responsiveWidth(),
            contentPadding = PaddingValues(
                start = layout.screenHorizontalPadding,
                end = layout.screenHorizontalPadding,
                top = padding.calculateTopPadding() + 10.dp,
                bottom = padding.calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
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
                                    text = stringResource(R.string.loc_learning_plan_fmt, ifThenPlan),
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.weekly_goal_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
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
                                    stringResource(R.string.loc_learning_sprinter_fmt, sprinterExamTag.uppercase(), dailyPace, daysLeft),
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
                                    text = stringResource(R.string.loc_learning_fix_pattern),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    text = stringResource(R.string.loc_learning_pattern_fmt, topPattern.errorCount, topPattern.distinctSessions, topPattern.category),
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
                                Text(stringResource(R.string.loc_learning_fix))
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
                val compactBtnPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdaptiveButtonPair(
                        spacing = 8.dp,
                        first = { mod ->
                            OutlinedButton(
                                onClick = onOpenListening,
                                modifier = mod,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = compactBtnPadding,
                            ) {
                                Icon(Icons.Filled.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.listening_mode_title))
                            }
                        },
                        second = { mod ->
                            OutlinedButton(
                                onClick = onOpenReader,
                                modifier = mod,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = compactBtnPadding,
                            ) {
                                Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.reader_mode_title))
                            }
                        },
                    )
                    AdaptiveButtonPair(
                        spacing = 8.dp,
                        first = { mod ->
                            OutlinedButton(
                                onClick = onOpenWritingStudio,
                                modifier = mod,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = compactBtnPadding,
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.writing_studio_title))
                            }
                        },
                        second = { mod ->
                            OutlinedButton(
                                onClick = onOpenFluencySprint,
                                modifier = mod.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = compactBtnPadding,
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
                        },
                    )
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
                        Text(stringResource(R.string.pron_lab_title))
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
