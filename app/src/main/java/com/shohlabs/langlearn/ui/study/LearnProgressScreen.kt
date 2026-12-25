package com.shohlabs.langlearn.ui.study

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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoAwesome
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.WordGameSourceInvalidation
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.WordGameLaunchSettings
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LexiconStats
import com.shohlabs.langlearn.domain.model.GamificationSummary
import com.shohlabs.langlearn.domain.model.WordProgressSnapshot
import com.shohlabs.langlearn.domain.model.DailyStudySnapshot
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.TopicCount
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.components.localizedStudyDuration
import com.shohlabs.langlearn.ui.components.localizedTopicName
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.IconButton
/** A new mode is allowed within one mounted learner; a new owner must reopen Progress. */
internal fun sameProgressVisitOwner(mounted: PracticeOwnership, current: PracticeOwnership): Boolean =
    mounted.settingsIdentity === current.settingsIdentity &&
        mounted.learner == current.learner &&
        mounted.kind == current.kind &&
        mounted.createdAtMs == current.createdAtMs &&
        mounted.registered == current.registered

/** Latch general local-learning authority independently of the strict Practice Check route. */
internal fun latchProgressGeneralOwner(
    previous: PracticeOwnership?,
    observed: PracticeOwnership?,
    frame: PracticePresentation,
    currentFrame: PracticePresentation,
): PracticeOwnership? = previous ?: observed?.takeIf {
    frame === currentFrame && frame.allows(it)
}

/** Logical learner equality alone cannot authorize personal rows after a store replacement. */
internal fun admitsProgressPhysicalMount(
    mounted: Any?, observed: Any?, receipt: Any?, actual: Any?, attachmentCurrent: Boolean, exactMountCurrent: Boolean,
): Boolean = mounted != null && mounted === observed && mounted === receipt && mounted === actual &&
    attachmentCurrent && exactMountCurrent

/** A Settings admission is only a snapshot. Physical store/visit must still
 * be current after that fence is released, immediately before navigation. */
internal fun admitsPostSettingsLearnAction(
    settingsAdmitted: Boolean, frameCurrent: Boolean, visitCurrent: Boolean, physicalCurrent: Boolean,
): Boolean = settingsAdmitted && frameCurrent && visitCurrent && physicalCurrent

/** One Progress visit; a stale read cannot publish after another request or mount. */
internal class ProgressReadGate<K> {
    class Request<K>(val visit: Any, val signal: K)
    private var mounted: Any? = null
    private var latest: Request<K>? = null

    fun mount(): Any = mounted ?: Any().also { mounted = it }

    fun retire() {
        mounted = null
        latest = null
    }

    fun begin(visit: Any, signal: K): Request<K>? =
        if (mounted === visit) Request(visit, signal).also { latest = it } else null

    fun admits(request: Request<K>, signal: K): Boolean =
        mounted === request.visit && latest === request && request.signal == signal
}

/** A missing/placeholder dictionary is not evidence of zero learner progress. */
internal fun computeOwnedProgressSummary(
    progress: List<WordProgressSnapshot>,
    logs: List<DailyStudySnapshot>,
    dailyGoal: Int,
    lexicon: LexiconStats?,
    placementLevel: CefrLevel?,
    placementBaselineWords: Int,
): GamificationSummary? {
    if (lexicon == null || lexicon === LexiconStats.FALLBACK || lexicon.totalTajik <= 0 ||
        listOf(lexicon.tier90Count, lexicon.tier80Count, lexicon.tier70Count, lexicon.tierOtherCount).any { it < 0 }
    ) return null
    return WordGameEngine.computeSummary(
        progress = progress, logs = logs, dailyGoal = dailyGoal, lexiconStats = lexicon,
        placementLevel = placementLevel, placementBaselineWords = placementBaselineWords,
    )
}

/** A table signal is only a witness-specific invalidation, not learner data or authority. */
internal fun admitsProgressInvalidation(signal: WordGameSourceInvalidation?, witness: Any?): Boolean =
    witness != null && signal?.storeWitness === witness

private data class ProgressInvalidation(
    val owner: PracticeOwnership?,
    val frame: PracticePresentation,
    val witness: Any?,
    val attachmentCurrent: Boolean,
    val source: WordGameSourceInvalidation?,
    val learning: WordGameLaunchSettings?,
)

private data class ProgressPublication(
    val request: ProgressReadGate.Request<ProgressInvalidation>,
    val receipt: LearnOwnerReceipt?,
    val summary: GamificationSummary?, // Null is explicitly unavailable, not zero.
)

/**
 * Everything about "how am I doing": recognition level, stats, vocabulary tiers and achievements.
 * Split out of the Learn screen so that screen stays focused on starting today's practice (iOS `LearnProgressView`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnProgressScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    onOpenPlacement: () -> Unit,
    onOpenVocabulary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val practiceOwnership by settings.practiceOwnership.collectAsStateWithLifecycle(initialValue = null)
    val observedOwnership = practiceOwnership
    // This composition is one Progress visit. Do not remint its owner on a profile,
    // role, restore, registry, or Settings-instance change.
    var mountedOwnership by remember { mutableStateOf<PracticeOwnership?>(null) }
    LaunchedEffect(observedOwnership) {
        if (mountedOwnership == null && observedOwnership != null) {
            mountedOwnership = observedOwnership
        }
    }
    var openingPractice by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val gate = remember(settings, userData, dictionary, lifecycle) { ProgressReadGate<ProgressInvalidation>() }
    var visit by remember(gate) { mutableStateOf<Any?>(null) }
    var receipt by remember { mutableStateOf<LearnOwnerReceipt?>(null) }
    var publication by remember(gate) { mutableStateOf<ProgressPublication?>(null) }

    val generalOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val observedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    var mountedGeneralOwner by remember { mutableStateOf<PracticeOwnership?>(null) }
    var mountedWitness by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(generalOwner, frame, observedWitness) {
        mountedGeneralOwner = latchProgressGeneralOwner(
            mountedGeneralOwner, generalOwner, frame, settings.practicePresentation.value,
        )
        val owner = generalOwner
        val original = mountedGeneralOwner
        val witness = observedWitness
        if (mountedWitness == null && owner != null && original != null &&
            sameProgressVisitOwner(original, owner) && frame === settings.practicePresentation.value &&
            frame.allows(owner) && witness != null && witness === userData.currentLearnStoreWitness()) {
            mountedWitness = witness
        }
    }
    val firstOwner = mountedGeneralOwner
    val currentOwner = generalOwner?.takeIf {
        firstOwner != null && sameProgressVisitOwner(firstOwner, it) &&
            settings.practicePresentation.value === frame && frame.allows(it)
    }
    // Observe the exact mounted Room tables without hydrating duplicate cards/logs.
    // The signal only triggers a fresh owned read, never supplies progress values.
    val invalidations = remember(userData) { userData.observeWordGameSourceInvalidations(includeSaved = false) }
    val invalidatingSource by invalidations.collectAsStateWithLifecycle(initialValue = null)
    val invalidatingLearning by settings.wordGameLaunchSettings.collectAsStateWithLifecycle(initialValue = null)
    val heldReceipt = receipt
    val attachmentCurrent = if (heldReceipt == null) false else
        heldReceipt.settingsAttachment.isCurrent.collectAsStateWithLifecycle().value
    val signal = ProgressInvalidation(currentOwner, frame, observedWitness, attachmentCurrent,
        invalidatingSource, invalidatingLearning)
    val latestSignal by rememberUpdatedState(signal)

    fun witnessCurrent(expected: Any?): Boolean =
        expected != null && mountedWitness === expected && observedWitness === expected &&
            userData.currentLearnStoreWitness() === expected

    fun physicalCurrent(expected: LearnOwnerReceipt, expectedFrame: PracticePresentation, witness: Any?): Boolean {
        val original = mountedWitness ?: return false
        return receipt === expected && witness === original &&
            admitsProgressPhysicalMount(original, observedWitness, expected.mountedStore.witness,
                userData.currentLearnStoreWitness(), expected.settingsAttachment.isCurrent.value,
                userData.isCurrentReaderLibraryMount(expected, expectedFrame, original))
    }

    fun retireProgress() {
        gate.retire()
        visit = null
        publication = null
    }

    DisposableEffect(lifecycle, gate) {
        fun mountProgress() {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) visit = gate.mount()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mountProgress()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> retireProgress()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mountProgress()
        onDispose {
            lifecycle.removeObserver(observer)
            retireProgress()
        }
    }
    LaunchedEffect(settings, frame) { settings.refreshPracticePresentation() }
    LaunchedEffect(visit, signal, mountedWitness) {
        val mounted = visit ?: return@LaunchedEffect
        val request = gate.begin(mounted, signal) ?: return@LaunchedEffect
        publication = null
        fun eligible(): Boolean = gate.admits(request, latestSignal) &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            settings.practicePresentation.value === signal.frame
        fun unavailable() {
            if (eligible()) publication = ProgressPublication(request, null, null)
        }
        val owner = signal.owner
        if (owner == null || !witnessCurrent(signal.witness) ||
            !admitsProgressInvalidation(signal.source, signal.witness)) {
            unavailable()
            return@LaunchedEffect
        }
        try {
            // Once a real mounted store is captured, never replace that receipt
            // on a same-ID restore, Room clear, mode change, or away/back transition.
            var captured = receipt
            if (captured == null) {
                captured = userData.captureLearnOwnerReceipt(owner)
                currentCoroutineContext().ensureActive()
                if (!eligible() || !witnessCurrent(signal.witness)) return@LaunchedEffect
                if (captured != null) {
                    if (captured.mountedStore.witness !== signal.witness ||
                        !captured.settingsAttachment.isCurrent.value ||
                        !userData.isCurrentReaderLibraryMount(captured, signal.frame, signal.witness ?: return@LaunchedEffect)) {
                        unavailable()
                        return@LaunchedEffect
                    }
                    receipt = captured
                }
            }
            val ownerReceipt = captured
            if (ownerReceipt == null || ownerReceipt.settingsOwner != owner || !physicalCurrent(ownerReceipt, signal.frame, signal.witness)) {
                unavailable()
                return@LaunchedEffect
            }
            val snapshot = userData.readWordGameLaunchSnapshot(ownerReceipt, includeSaved = false)
            if (snapshot == null || snapshot.receipt !== ownerReceipt || snapshot.settings.owner != owner) {
                unavailable()
                return@LaunchedEffect
            }
            val lexicon = dictionary.lexiconStats()
            currentCoroutineContext().ensureActive()
            if (!eligible() || !physicalCurrent(ownerReceipt, signal.frame, signal.witness)) return@LaunchedEffect
            val summary = computeOwnedProgressSummary(
                progress = snapshot.rows.flashcards.map { it.toSnapshot() },
                logs = snapshot.rows.dailyStats.map { it.toSnapshot() },
                dailyGoal = snapshot.settings.dailyGoal,
                lexicon = lexicon,
                placementLevel = snapshot.settings.placementLevel,
                placementBaselineWords = snapshot.settings.placementStartOffset,
            )
            if (summary == null) {
                unavailable()
                return@LaunchedEffect
            }
            // Publish only after the actual same receipt and rows/settings are
            // re-admitted. No external chooser or asynchronous writer is authorized.
            val published = userData.withUnchangedWordGameLaunchSnapshot(snapshot, null) {
                if (eligible() && physicalCurrent(ownerReceipt, signal.frame, signal.witness)) {
                    publication = ProgressPublication(request, ownerReceipt, summary)
                }
            }
            if (!published) unavailable()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            unavailable()
        }
    }

    val rendered = publication?.takeIf {
        gate.admits(it.request, signal) && visit != null &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            settings.practicePresentation.value === frame && currentOwner != null &&
            (it.summary == null || it.receipt?.let { ownerReceipt ->
                physicalCurrent(ownerReceipt, frame, signal.witness)
            } == true)
    }
    val summary = rendered?.summary
    val renderReceipt = receipt
    val sourcePhysicalCurrent = currentOwner != null && renderReceipt != null &&
        currentOwner == renderReceipt.settingsOwner && attachmentCurrent &&
        physicalCurrent(renderReceipt, frame, signal.witness)
    val animatedRecognition by key(rendered?.request) {
        animateFloatAsState(
            targetValue = ((summary?.textRecognitionPercent ?: 0.0).toFloat() / 100f).coerceIn(0f, 1f),
            animationSpec = tween(600),
            label = "recognitionRing",
        )
    }

    val practiceAction: @Composable () -> Unit = {
        val renderedOwnership = observedOwnership
        val visitOwner = mountedOwnership
        val renderedVisit = visit
        val actionReceipt = renderReceipt
        val actionWitness = signal.witness
        val actionFrame = frame
        if (sourcePhysicalCurrent && actionReceipt != null && renderedOwnership != null && visitOwner != null &&
            renderedOwnership.mode.partner == Language.ENGLISH &&
            sameProgressVisitOwner(visitOwner, renderedOwnership)
        ) {
            OutlinedButton(
                onClick = {
                    if (!openingPractice && renderedVisit != null && visit === renderedVisit &&
                        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        physicalCurrent(actionReceipt, actionFrame, actionWitness)) {
                        openingPractice = true
                        scope.launch {
                            var opened = false
                            try {
                                var settingsAdmitted = false
                                val confirmed = settings.withCurrentPracticeOwnership(renderedOwnership) { current ->
                                    // Synchronous Settings-only admission; do not
                                    // acquire the UDR monitor or navigate under this fence.
                                    settingsAdmitted = visit === renderedVisit &&
                                        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                                        current == renderedOwnership &&
                                        sameProgressVisitOwner(visitOwner, current) &&
                                        settings.practicePresentation.value === actionFrame &&
                                        actionFrame.allows(current) && receipt === actionReceipt &&
                                        current.mode.partner == Language.ENGLISH
                                }
                                if (confirmed && settingsAdmitted &&
                                    admitsPostSettingsLearnAction(
                                        true, settings.practicePresentation.value === actionFrame &&
                                            actionFrame.allows(renderedOwnership),
                                        visit === renderedVisit && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
                                        physicalCurrent(actionReceipt, actionFrame, actionWitness),
                                    )) {
                                    onOpenPlacement()
                                    opened = true
                                }
                            } finally {
                                if (!opened) openingPractice = false
                            }
                        }
                    }
                },
                enabled = !openingPractice && renderedVisit != null,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    stringResource(R.string.learn_progress_english_practice_check),
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = { Text(stringResource(R.string.progress_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { retireProgress(); onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        if (summary == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (currentOwner == null || !witnessCurrent(signal.witness) ||
                    (renderReceipt != null && !sourcePhysicalCurrent) || rendered != null) {
                    Text(stringResource(R.string.progress_snapshot_unavailable))
                } else {
                    CircularProgressIndicator()
                }
                practiceAction()
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Text recognition estimate and supported English practice check
            AppCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val primaryColor = MaterialTheme.colorScheme.primary
                        val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        Box(
                            modifier = Modifier.size(84.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val strokeWidth = 9.dp.toPx()
                                drawArc(
                                    color = trackColor,
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                                )
                                drawArc(
                                    color = primaryColor,
                                    startAngle = -90f,
                                    sweepAngle = animatedRecognition * 360f,
                                    useCenter = false,
                                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    String.format(Locale.US, "%.0f%%", summary.textRecognitionPercent),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    stringResource(R.string.learn_progress_estimate_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                stringResource(R.string.hero_everyday_recognized),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                stringResource(R.string.learn_progress_vocab_practice_estimate),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                stringResource(R.string.hero_words_of_total, summary.estimatedKnownWords, summary.totalLexiconCount),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    practiceAction()
                }
            }

            // Study Analytics Card
            AppCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        stringResource(R.string.analytics_title),
                        style = MaterialTheme.typography.titleMedium,
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AnalyticsTile(
                            value = "${summary.estimatedKnownWords}",
                            label = stringResource(R.string.analytics_words_known),
                            icon = Icons.AutoMirrored.Filled.MenuBook,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        AnalyticsTile(
                            value = localizedStudyDuration(summary.totalStudySeconds),
                            label = stringResource(R.string.analytics_time_studied),
                            icon = Icons.Filled.Schedule,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AnalyticsTile(
                            value = "${summary.activeDaysCount}",
                            label = stringResource(R.string.analytics_active_days),
                            icon = Icons.Filled.CalendarMonth,
                            color = LocalExtendedColors.current.accentAmber,
                            modifier = Modifier.weight(1f),
                        )
                        AnalyticsTile(
                            value = if (summary.totalReviews > 0) "${summary.overallAccuracyPercent}%" else "—",
                            label = stringResource(R.string.analytics_reviews_count, summary.totalReviews),
                            icon = Icons.Filled.TrackChanges,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(R.string.analytics_last_7_days),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val maxCount = max(
                            summary.dailyGoal,
                            summary.recent7Days.maxOfOrNull { it.wordsReviewed } ?: 1,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().height(92.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            summary.recent7Days.forEach { day ->
                                val fraction = max(0.08f, day.wordsReviewed.toFloat() / max(1, maxCount).toFloat())
                                val barColor = when {
                                    day.metGoal -> MaterialTheme.colorScheme.primary
                                    day.wordsReviewed > 0 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Bottom,
                                ) {
                                    if (day.wordsReviewed > 0) {
                                        Text(
                                            "${day.wordsReviewed}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Box(
                                        modifier = Modifier
                                            .width(20.dp)
                                            .height((52.dp * fraction))
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(barColor),
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        day.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Vocabulary Progress & Frequency Tiers
            AppCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        onClick = {
                            val shown = rendered
                            val expected = shown?.receipt
                            if (shown != null && expected != null && gate.admits(shown.request, latestSignal) &&
                                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                                physicalCurrent(expected, frame, signal.witness)) onOpenVocabulary()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.game_vocab_progress),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.vocab_open_browser),
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VocabCountTile(summary.encounteredCount, stringResource(R.string.game_seen), MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                        VocabCountTile(summary.learningCount, stringResource(R.string.game_learning), LocalExtendedColors.current.accentAmber, Modifier.weight(1f))
                        VocabCountTile(
                            summary.masteredCount,
                            stringResource(R.string.learn_progress_known_title),
                            MaterialTheme.colorScheme.primary,
                            Modifier.weight(1f),
                        )
                    }
                    Text(
                        stringResource(R.string.learn_progress_known_explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    summary.tierBreakdown.forEach { tier ->
                        val tierTitle = when (tier.id) {
                            "t90" -> stringResource(R.string.tier_90_label)
                            "t80" -> stringResource(R.string.tier_80_label)
                            "t70" -> stringResource(R.string.tier_70_label)
                            else -> stringResource(R.string.tier_40_label)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(tierTitle, style = MaterialTheme.typography.labelMedium)
                                Text(
                                    "${tier.knownCount} / ${tier.totalCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (tier.knownCount.toFloat() / max(1, tier.totalCount).toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                        }
                    }
                }
            }

            // Achievements
            SectionHeader(title = stringResource(R.string.game_achievements))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                summary.badges.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { badge ->
                            val (titleText, subText, icon) = when (badge.id) {
                                "first_word" -> Triple(R.string.badge_first_word, R.string.badge_first_word_sub, Icons.Outlined.AutoAwesome)
                                "ten_words" -> Triple(R.string.badge_ten_words, R.string.badge_ten_words_sub, Icons.Filled.Eco)
                                "streak_3" -> Triple(R.string.badge_streak_3, R.string.badge_streak_3_sub, Icons.Filled.LocalFireDepartment)
                                "streak_7" -> Triple(R.string.badge_streak_7, R.string.badge_streak_7_sub, Icons.Filled.CalendarMonth)
                                "master_25" -> Triple(R.string.badge_master_25, R.string.badge_master_25_sub, Icons.Filled.EmojiEvents)
                                else -> Triple(R.string.badge_reviews_100, R.string.badge_reviews_100_sub, Icons.Filled.Bolt)
                            }
                            val badgeState = stringResource(achievementStateLabel(badge.unlocked))
                            AppCard(
                                modifier = Modifier.weight(1f)
                                    .alpha(if (badge.unlocked) 1f else 0.58f)
                                    .semantics(mergeDescendants = true) { stateDescription = badgeState },
                                cornerRadius = 16.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (badge.unlocked) MaterialTheme.colorScheme.primaryContainer
                                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            icon,
                                            contentDescription = null,
                                            tint = if (badge.unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(stringResource(titleText), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                        Text(stringResource(subText), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        // The merged card announces this state once, rather than a duplicate text node.
                                        Text(
                                            badgeState,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.clearAndSetSemantics {},
                                        )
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

internal fun achievementStateLabel(unlocked: Boolean): Int =
    if (unlocked) R.string.achievement_state_earned else R.string.achievement_state_not_yet_earned

@Composable
private fun AnalyticsTile(
    value: String,
    label: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = color.copy(alpha = 0.09f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            Column {
                Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun VocabCountTile(count: Int, label: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        color = color.copy(alpha = 0.1f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("$count", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
