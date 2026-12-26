package com.shohlabs.langlearn.ui.study

import android.os.SystemClock
import androidx.activity.compose.BackHandler

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.FluencyCheckpointStore
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

/** Identity, not value equality: a replacement of the same learner/store
 * must not authorize a previously rendered private task. */
internal fun fluencyExactPhysicalWitness(expected: Any?, observed: Any?, physical: Any?): Boolean =
    expected != null && observed === expected && physical === expected

/** Retain one original learner/frame/store across explicit fresh local rounds.
 * Retired callbacks cannot affect a replacement ticket or reopen a changed source. */
internal class FluencyRouteRecoveryFence<Owner : Any> {
    private var ticket = Any()
    private var originalOwner: Owner? = null
    private var originalFrame: Any? = null
    private var originalWitness: Any? = null
    private var retired = false
    private var closed = false

    @Synchronized fun ticket(): Any = ticket
    @Synchronized fun isActive(candidate: Any): Boolean = candidate === ticket && !retired && !closed
    private fun matches(owner: Owner?, frame: Any?, witness: Any?): Boolean =
        originalOwner != null && originalOwner == owner && originalFrame === frame && originalWitness === witness

    @Synchronized fun permitsOffer(candidate: Any, owner: Owner, frame: Any, witness: Any): Boolean =
        isActive(candidate) && (originalOwner == null || matches(owner, frame, witness))

    @Synchronized fun pin(candidate: Any, owner: Owner, frame: Any, witness: Any): Boolean {
        if (!permitsOffer(candidate, owner, frame, witness)) return false
        if (originalOwner == null) {
            originalOwner = owner
            originalFrame = frame
            originalWitness = witness
        }
        return true
    }

    @Synchronized fun observe(candidate: Any, owner: Owner?, frame: Any?, witness: Any?): Boolean {
        if (candidate !== ticket || closed) return false
        if (originalOwner != null && !matches(owner, frame, witness)) {
            retired = true
            closed = true
        }
        return !closed
    }

    @Synchronized fun retire(candidate: Any, owner: Owner?, frame: Any?, witness: Any?, recoverable: Boolean) {
        if (candidate !== ticket || closed) return
        retired = true
        if (!recoverable || !matches(owner, frame, witness)) closed = true
    }

    @Synchronized fun canRetry(candidate: Any, owner: Owner?, frame: Any?, witness: Any?, foreground: Boolean): Boolean =
        candidate === ticket && retired && !closed && foreground && matches(owner, frame, witness)

    @Synchronized fun restart(candidate: Any, owner: Owner?, frame: Any?, witness: Any?, foreground: Boolean): Any? {
        if (!canRetry(candidate, owner, frame, witness, foreground)) return null
        retired = false
        return Any().also { ticket = it }
    }
}

internal data class FluencyLocalItem(
    val entryId: Long,
    val headword: String,
    val correctMeaning: String,
    val distractorMeaning: String,
    val correctOnRight: Boolean,
)

/** Local stored-vocabulary drill only. No dictionary ID lookup or mastery write. */
internal object FluencyLocalDeck {
    private const val MAX_CARDS = 50
    private val spaces = Regex("\\s+")

    private fun key(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)
            .replace(spaces, " ")

    private fun meaningKeys(value: String): Set<String> =
        value.split(',', ';', '\n').map(::key).filter { it.isNotEmpty() }.toSet() + key(value)

    fun build(rows: List<FlashcardEntity>, mode: DictionaryMode, random: Random = Random.Default): List<FluencyLocalItem> {
        // A legacy card preserves its displayed meaning; it has no package or
        // target-language fingerprint. Do not consult a reused numeric ID.
        if (rows.any { it.entryId <= 0L } || rows.map { it.entryId }.distinct().size != rows.size) return emptyList()
        val candidates = rows.filter { card ->
            card.lang == mode.base.code && card.isSuspended == 0 &&
                card.headword.isNotBlank() && card.preview.isNotBlank() &&
                (card.vocabState == VocabState.KNOWN.code ||
                    (card.vocabState == VocabState.REVIEW.code &&
                        (card.isKnownSkipped || (card.stabilityDays.isFinite() &&
                            card.stabilityDays >= 7.0 && card.repetitions > 0 && (card.lastReviewedAt ?: 0L) > 0L))))
        }
        // Ambiguous same-spelling cards are not fair two-option questions.
        val unique = candidates.groupBy { key(it.headword) }.values
            .filter { it.size == 1 }.map { it.single() }
            .shuffled(random).take(MAX_CARDS)
        val meanings = unique.associate { it.entryId to meaningKeys(it.preview) }
        val items = unique.mapNotNull { card ->
            val answerKeys = meanings.getValue(card.entryId)
            val other = unique.firstOrNull { candidate ->
                candidate.entryId != card.entryId &&
                    meanings.getValue(candidate.entryId).intersect(answerKeys).isEmpty()
            } ?: return@mapNotNull null
            FluencyLocalItem(card.entryId, card.headword, card.preview, other.preview, random.nextBoolean())
        }
        return items.takeIf { it.size >= 4 } ?: emptyList()
    }
}

/** Immutable in-memory session. Elapsed realtime, not a decrementing wall timer. */
internal data class FluencyLocalRound private constructor(
    val id: UUID,
    val deck: List<FluencyLocalItem>,
    val startedMs: Long,
    val deadlineMs: Long,
    val observedMs: Long,
    val answered: Int = 0,
    val correct: Int = 0,
    val finishedMs: Long? = null,
) {
    val done: Boolean get() = finishedMs != null
    val current: FluencyLocalItem? get() = if (done) null else deck.getOrNull(answered)
    val secondsLeft: Int get() = ((deadlineMs - observedMs).coerceAtLeast(0L) + 999L).div(1000L).toInt()
    val cardsPerMinute: Int get() {
        val duration = ((finishedMs ?: observedMs) - startedMs).coerceAtLeast(1000L)
        return ((answered * 60_000L) / duration).toInt()
    }

    fun observe(now: Long): FluencyLocalRound? {
        if (now < observedMs || now < startedMs) return null
        if (done) return this
        val bounded = now.coerceAtMost(deadlineMs)
        return copy(observedMs = bounded, finishedMs = if (now >= deadlineMs) deadlineMs else null)
    }

    fun answer(runId: UUID, stage: Int, right: Boolean, now: Long): FluencyLocalRound? {
        if (id != runId || answered != stage || done) return this
        val at = observe(now) ?: return null
        val item = at.current ?: return at // expired before admission
        val next = answered + 1
        return at.copy(answered = next, correct = correct + if (right == item.correctOnRight) 1 else 0,
            finishedMs = if (next == deck.size) at.observedMs else null)
    }

    companion object {
        const val DURATION_MS = 45_000L
        fun start(deck: List<FluencyLocalItem>, now: Long): FluencyLocalRound? {
            if (deck.size !in 4..50 || deck.map { it.entryId }.distinct().size != deck.size ||
                deck.any { it.entryId <= 0L || it.headword.isBlank() || it.correctMeaning.isBlank() ||
                    it.distractorMeaning.isBlank() || it.correctMeaning.trim().equals(it.distractorMeaning.trim(), ignoreCase = true) } ||
                now < 0L || now > Long.MAX_VALUE - DURATION_MS) return null
            return FluencyLocalRound(UUID.randomUUID(), deck.toList(), now, now + DURATION_MS, now)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("UNUSED_PARAMETER") // legacy checkpointStore retained for existing callers; never consulted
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
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val observedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val observedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val latestOwner by rememberUpdatedState(observedOwner)
    val latestObservedWitness by rememberUpdatedState(observedWitness)
    val latestOwnerId by rememberUpdatedState(ownerId)
    val latestIncarnation by rememberUpdatedState(storeIncarnation)
    val latestPracticeAvailable by rememberUpdatedState(normalPracticeAvailable)
    val recovery = remember(userData, settings, lifecycle) { FluencyRouteRecoveryFence<PracticeOwnership>() }
    var activeMount by remember(recovery) { mutableStateOf(recovery.ticket()) }
    val mount = activeMount
    val scope = key(mount) { rememberCoroutineScope() }
    var disposed by remember(mount) { mutableStateOf(false) }
    var foreground by remember(mount) { mutableStateOf(lifecycle.currentState == Lifecycle.State.RESUMED) }
    var retired by remember(mount) { mutableStateOf(false) }
    var captureAttempted by remember(mount) { mutableStateOf(false) }
    var frozenOwner by remember(mount) { mutableStateOf<PracticeOwnership?>(null) }
    var frozenFrame by remember(mount) { mutableStateOf<PracticePresentation?>(null) }
    var frozenWitness by remember(mount) { mutableStateOf<Any?>(null) }
    var frozenReceipt by remember(mount) { mutableStateOf<LearnOwnerReceipt?>(null) }
    var snapshot by remember(mount) { mutableStateOf<WordGameLaunchSnapshot?>(null) }
    var sprintDeck by remember(mount) { mutableStateOf<List<FluencyLocalItem>>(emptyList()) }
    var round by remember(mount) { mutableStateOf<FluencyLocalRound?>(null) }
    var busy by remember(mount) { mutableStateOf(false) }

    // Fresh explicit Start is the first opportunity to capture a current
    // physical witness; today's parent passes owner/epoch hints, not an
    // original pre-navigation receipt. Never read private rows on arrival.
    fun canOffer(owner: PracticeOwnership?, frame: PracticePresentation, witness: Any?): Boolean {
        return owner != null && (owner.registered || owner.admitsAdultFeature) && witness != null && !captureAttempted &&
            !disposed && !retired && activeMount === mount && recovery.permitsOffer(mount, owner, frame, witness) &&
            foreground && lifecycle.currentState == Lifecycle.State.RESUMED &&
            settings.practicePresentation.value === frame && frame.allows(owner) && latestOwner == owner &&
            latestOwnerId == owner.learner.profileId && latestIncarnation == owner.learner.epoch &&
            fluencyExactPhysicalWitness(witness, latestObservedWitness, userData.currentLearnStoreWitness())
    }

    fun currentMount(): Boolean {
        val owner = frozenOwner ?: return false
        val frame = frozenFrame ?: return false
        val witness = frozenWitness ?: return false
        if (disposed || retired || activeMount !== mount || !recovery.isActive(mount) ||
            !foreground || lifecycle.currentState != Lifecycle.State.RESUMED ||
            settings.practicePresentation.value !== frame || !frame.allows(owner) || latestOwner != owner ||
            latestOwnerId != owner.learner.profileId || latestIncarnation != owner.learner.epoch ||
            !fluencyExactPhysicalWitness(witness, latestObservedWitness, userData.currentLearnStoreWitness())) return false
        val receipt = frozenReceipt
        // No private rows, navigation or completed summary before receipt.
        if (receipt == null) return snapshot == null && round == null
        return receipt.settingsOwner == owner && receipt.settingsAttachment.settings === settings &&
            receipt.settingsAttachment.isCurrent.value && receipt.mountedStore.witness === witness &&
            userData.isCurrentReaderLibraryMount(receipt, frame, witness)
    }

    fun retire(recoverable: Boolean = true) {
        val attached = frozenReceipt?.settingsAttachment?.isCurrent?.value != false
        // The physical source must remain exact, even if the route is no longer
        // foreground. No retry if the owner/store or its attachment changed.
        val physical = userData.currentLearnStoreWitness()
        recovery.retire(mount, latestOwner, settings.practicePresentation.value, physical,
            recoverable && attached && physical === latestObservedWitness)
        retired = true
        busy = false
        snapshot = null
        sprintDeck = emptyList()
        round = null
        frozenReceipt = null
    }

    fun canRetry(): Boolean {
        val owner = latestOwner ?: return false
        val frame = settings.practicePresentation.value
        val witness = userData.currentLearnStoreWitness() ?: return false
        return !disposed && activeMount === mount && retired && !busy && foreground &&
            lifecycle.currentState == Lifecycle.State.RESUMED && frame.allows(owner) &&
            latestOwnerId == owner.learner.profileId && latestIncarnation == owner.learner.epoch &&
            fluencyExactPhysicalWitness(witness, latestObservedWitness, userData.currentLearnStoreWitness()) &&
            recovery.canRetry(mount, owner, frame, witness, foreground = true)
    }

    fun restart() {
        if (!canRetry()) return
        val owner = latestOwner ?: return
        val frame = settings.practicePresentation.value
        val witness = userData.currentLearnStoreWitness() ?: return
        val successor = recovery.restart(mount, owner, frame, witness,
            foreground = lifecycle.currentState == Lifecycle.State.RESUMED) ?: return
        // Retire the old key synchronously. Its canceled work cannot publish
        // into the fresh mounted state, which still needs an explicit Start.
        activeMount = successor
    }

    fun back() {
        if (disposed || activeMount !== mount || lifecycle.currentState != Lifecycle.State.RESUMED) return
        retire(recoverable = false)
        onBack()
    }
    BackHandler { back() }

    DisposableEffect(mount) {
        val observer = LifecycleEventObserver { _, event ->
            foreground = lifecycle.currentState == Lifecycle.State.RESUMED
            if (event == Lifecycle.Event.ON_DESTROY) retire(recoverable = false)
            else if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) retire()
        }
        lifecycle.addObserver(observer)
        onDispose {
            disposed = true
            retire(recoverable = false)
            lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(mount, observedOwner, observedFrame, observedWitness, ownerId, storeIncarnation, foreground) {
        // Even while a retry is offered, a changed or lost original source
        // closes the route. A later observation cannot remint that authority.
        val actualFrame = settings.practicePresentation.value
        val physical = userData.currentLearnStoreWitness()
        val coherent = observedFrame === actualFrame && observedWitness === physical &&
            observedOwner?.let { ownerId == it.learner.profileId && storeIncarnation == it.learner.epoch } == true
        if (!recovery.observe(mount, observedOwner.takeIf { coherent }, actualFrame, physical)) {
            retire(recoverable = false)
        } else if (captureAttempted && !retired && !currentMount()) {
            retire()
        }
    }
    val admittedReceipt = frozenReceipt
    LaunchedEffect(mount, admittedReceipt) {
        if (admittedReceipt == null) return@LaunchedEffect
        admittedReceipt.settingsAttachment.isCurrent.collect { attached ->
            if (!attached && frozenReceipt === admittedReceipt) retire()
        }
    }

    fun freshStart(renderedOwner: PracticeOwnership?, renderedFrame: PracticePresentation, renderedWitness: Any?) {
        if (!canOffer(renderedOwner, renderedFrame, renderedWitness) || busy) return
        val owner = renderedOwner ?: return
        val witness = renderedWitness ?: return
        if (!recovery.pin(mount, owner, renderedFrame, witness)) return
        // Reserve this exact new explicit visit synchronously, before the
        // first asynchronous capture or read. No later owner can remint it.
        captureAttempted = true
        frozenOwner = owner
        frozenFrame = renderedFrame
        frozenWitness = witness
        busy = true
        scope.launch {
            try {
                if (!currentMount()) { retire(); return@launch }
                val receipt = userData.captureLearnOwnerReceipt(owner)
                if (receipt == null || !currentMount() || receipt.mountedStore.witness !== witness ||
                    receipt.settingsAttachment.settings !== settings || !receipt.settingsAttachment.isCurrent.value ||
                    !userData.isCurrentReaderLibraryMount(receipt, renderedFrame, witness)) {
                    retire()
                    return@launch
                }
                frozenReceipt = receipt
                if (!currentMount()) { retire(); return@launch }
                val captured = userData.readWordGameLaunchSnapshot(receipt, includeSaved = false)
                if (captured == null || !currentMount() || captured.receipt !== receipt ||
                    captured.settings.owner != owner) { retire(); return@launch }
                val deck = FluencyLocalDeck.build(captured.rows.flashcards, receipt.studyMode)
                val admitted = userData.withUnchangedWordGameLaunchSnapshot(captured, dictionaryOrigin = null) {
                    if (currentMount() && frozenReceipt === receipt) {
                        snapshot = captured
                        sprintDeck = deck
                        if (deck.isNotEmpty()) round = FluencyLocalRound.start(deck, SystemClock.elapsedRealtime())
                    }
                }
                if (!admitted || snapshot !== captured || !currentMount() ||
                    (deck.isNotEmpty() && round == null)) retire()
            } catch (cancelled: CancellationException) {
                retire()
                throw cancelled
            } catch (_: Exception) {
                retire()
            } finally {
                busy = false
            }
        }
    }

    fun start(rendered: FluencyLocalRound?) {
        val source = snapshot ?: return
        val deck = sprintDeck
        if (!currentMount() || busy || deck.isEmpty() || round !== rendered || rendered?.done == false) return
        busy = true // reserve before launching; repeated or stale taps cannot start a second round
        scope.launch {
            try {
                val admitted = userData.withUnchangedWordGameLaunchSnapshot(source, dictionaryOrigin = null) {
                    if (currentMount() && snapshot === source && sprintDeck === deck && round === rendered) {
                        round = FluencyLocalRound.start(deck, SystemClock.elapsedRealtime())
                    }
                }
                if (!admitted || !currentMount() || round?.done != false) retire()
            } catch (cancelled: CancellationException) {
                retire()
                throw cancelled
            } catch (_: Exception) {
                retire()
            } finally {
                busy = false
            }
        }
    }

    fun answer(rendered: FluencyLocalRound, right: Boolean) {
        val source = snapshot ?: return
        val shown = round ?: return
        if (!currentMount() || busy || shown.id != rendered.id || shown.answered != rendered.answered || shown.done) return
        busy = true // event-time stage reservation; actual action rechecks the frozen owner/store
        scope.launch {
            try {
                var applied = false
                val admitted = userData.withCurrentLearnOwnerReceipt(source.receipt) {
                    val live = round
                    if (currentMount() && snapshot === source && live != null &&
                        live.id == rendered.id && live.answered == rendered.answered && !live.done) {
                        val next = live.answer(rendered.id, rendered.answered, right, SystemClock.elapsedRealtime())
                        if (next == null) retire() else { round = next; applied = true }
                    }
                }
                // Expiry may have already completed this exact round while the
                // receipt was checked. Don't count an extra answer or erase its summary.
                if (!admitted || !currentMount() || (!applied && round?.id != rendered.id)) retire()
            } catch (cancelled: CancellationException) {
                retire()
                throw cancelled
            } catch (_: Exception) {
                retire()
            } finally {
                busy = false
            }
        }
    }

    fun regularPractice(renderedSource: WordGameLaunchSnapshot?) {
        val source = snapshot ?: return
        if (!currentMount() || busy || !latestPracticeAvailable || sprintDeck.isNotEmpty() || source !== renderedSource) return
        busy = true
        scope.launch {
            try {
                var ready = false
                val admitted = userData.withUnchangedWordGameLaunchSnapshot(source, dictionaryOrigin = null) {
                    ready = currentMount() && snapshot === source && sprintDeck.isEmpty() && latestPracticeAvailable
                }
                if (admitted && ready && currentMount() && latestPracticeAvailable) {
                    retire(recoverable = false)
                    onStartNormalPractice() // parent independently checks its own captured launch snapshot
                } else retire()
            } catch (cancelled: CancellationException) {
                retire()
                throw cancelled
            } catch (_: Exception) {
                retire()
            } finally {
                busy = false
            }
        }
    }

    val runningID = round?.takeUnless { it.done }?.id
    LaunchedEffect(mount, runningID) {
        val id = runningID ?: return@LaunchedEffect
        val source = snapshot ?: return@LaunchedEffect
        // A 45s UI clock, not persistent work. Owner and route are checked
        // every tick, and exact mounted receipt before a terminal summary.
        while (currentMount()) {
            val shown = round ?: return@LaunchedEffect
            if (shown.id != id || shown.done) return@LaunchedEffect
            val at = shown.observe(SystemClock.elapsedRealtime()) ?: run { retire(); return@LaunchedEffect }
            if (at.done) {
                try {
                    val confirmed = userData.withCurrentLearnOwnerReceipt(source.receipt) {
                        val live = round
                        if (currentMount() && snapshot === source && live != null && live.id == id && !live.done) {
                            val end = live.observe(SystemClock.elapsedRealtime())
                            if (end == null) retire() else round = end
                        }
                    }
                    if (!confirmed || !currentMount()) retire()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) { retire() }
                return@LaunchedEffect
            }
            round = at
            delay(1000L)
        }
        retire()
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        stringResource(R.string.fluency_local_saved_drill_title),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        // The unadmitted screen never reveals a private count, word or score.
        // It only offers a fresh explicit local drill; no old route resumes.
        if (!captureAttempted && !retired && recovery.isActive(mount)) {
            val renderedOwner = observedOwner
            val renderedFrame = observedFrame
            val renderedWitness = observedWitness
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .responsiveWidth(maxWidth = 560.dp)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                Text(stringResource(R.string.fluency_local_saved_drill_title), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(stringResource(R.string.fluency_local_saved_drill_body), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.fluency_saved_direction_notice), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { freshStart(renderedOwner, renderedFrame, renderedWitness) },
                    enabled = canOffer(renderedOwner, renderedFrame, renderedWitness) && !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.fluency_start))
                }
            }
            return@Scaffold
        }
        if (busy && currentMount() && snapshot == null) {
            Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator() }
            return@Scaffold
        }
        if (!currentMount() || frozenReceipt == null || sprintDeck.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .responsiveWidth(maxWidth = 560.dp)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                Text(
                    text = stringResource(R.string.fluency_local_saved_drill_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(when {
                        snapshot != null && currentMount() -> R.string.fluency_local_saved_unavailable
                        canRetry() -> R.string.fluency_restart_unavailable
                        else -> R.string.wordgame_session_unavailable
                    }),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                val renderedSource = snapshot
                if (canRetry()) {
                    Button(onClick = { restart() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.search_retry))
                    }
                } else if (currentMount() && renderedSource != null && latestPracticeAvailable) {
                    Button(onClick = { regularPractice(renderedSource) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.fluency_practice_deck))
                    }
                }
                OutlinedButton(onClick = { back() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.back))
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .responsiveWidth(maxWidth = 560.dp)
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val shown = round
            if (shown == null) {
                Spacer(Modifier.height(12.dp))
                AppCard {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                        Text(stringResource(R.string.fluency_local_saved_drill_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = stringResource(R.string.fluency_local_saved_drill_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Button(
                    onClick = { start(shown) },
                    enabled = !busy && snapshot != null && currentMount(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.fluency_start))
                }
            } else if (shown.done) {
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
                        Text(stringResource(R.string.fluency_local_saved_drill_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.fluency_local_saved_drill_body),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center)
                        Text(
                            text = stringResource(R.string.fluency_complete_stats, shown.correct, shown.answered, shown.cardsPerMinute),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { start(shown) },
                        enabled = !busy && currentMount(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.fluency_sprint_again))
                    }
                    OutlinedButton(
                        onClick = { back() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.fluency_done))
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.fluency_seconds_left, shown.secondsLeft),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            stringResource(R.string.fluency_correct_count, shown.correct),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { shown.secondsLeft / 45f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                val current = shown.current ?: return@Column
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
                            text = stringResource(R.string.fluency_local_saved_meaning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(stringResource(R.string.fluency_saved_direction_notice),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center)
                    }
                }

                val leftText = if (current.correctOnRight) current.distractorMeaning else current.correctMeaning
                val rightText = if (current.correctOnRight) current.correctMeaning else current.distractorMeaning
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    listOf(false to leftText, true to rightText).forEach { (isRightBtn, label) ->
                        Surface(
                            onClick = { answer(shown, isRightBtn) },
                            enabled = !busy && currentMount(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 60.dp),
                        ) {
                            androidx.compose.foundation.layout.Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
