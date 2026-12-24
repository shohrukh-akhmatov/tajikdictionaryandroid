package com.shohlabs.langlearn.ui.study

import android.os.SystemClock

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
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val observedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val observedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val latestOwner by rememberUpdatedState(observedOwner)
    val latestObservedWitness by rememberUpdatedState(observedWitness)
    val latestOwnerId by rememberUpdatedState(ownerId)
    val latestIncarnation by rememberUpdatedState(storeIncarnation)
    val latestPracticeAvailable by rememberUpdatedState(normalPracticeAvailable)
    val mount = remember(userData, settings, lifecycle) { Any() }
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
            !disposed && !retired && foreground && lifecycle.currentState == Lifecycle.State.RESUMED &&
            settings.practicePresentation.value === frame && frame.allows(owner) && latestOwner == owner &&
            latestOwnerId == owner.learner.profileId && latestIncarnation == owner.learner.epoch &&
            fluencyExactPhysicalWitness(witness, latestObservedWitness, userData.currentLearnStoreWitness())
    }

    fun currentMount(): Boolean {
        val owner = frozenOwner ?: return false
        val frame = frozenFrame ?: return false
        val witness = frozenWitness ?: return false
        if (disposed || retired || !foreground || lifecycle.currentState != Lifecycle.State.RESUMED ||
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

    fun retire() {
        retired = true
        busy = false
        snapshot = null
        sprintDeck = emptyList()
        round = null
        frozenReceipt = null
    }

    fun back() {
        if (disposed || lifecycle.currentState != Lifecycle.State.RESUMED) return
        retire()
        onBack()
    }

    DisposableEffect(mount) {
        val observer = LifecycleEventObserver { _, event ->
            foreground = lifecycle.currentState == Lifecycle.State.RESUMED
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) retire()
        }
        lifecycle.addObserver(observer)
        onDispose {
            disposed = true
            retire()
            lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(mount, observedOwner, observedFrame, observedWitness, ownerId, storeIncarnation, foreground) {
        if (captureAttempted && !retired && !currentMount()) retire()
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
                    retire()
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
                title = { Text(stringResource(R.string.fluency_title), fontWeight = FontWeight.Bold) },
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
        if (!captureAttempted && !retired) {
            val renderedOwner = observedOwner
            val renderedFrame = observedFrame
            val renderedWitness = observedWitness
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.fluency_local_saved_drill_title), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.fluency_local_saved_drill_body), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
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
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.fluency_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(if (snapshot != null && currentMount()) R.string.fluency_local_saved_unavailable
                        else R.string.fluency_local_saved_drill_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                val renderedSource = snapshot
                Button(onClick = { regularPractice(renderedSource) }, enabled = currentMount() && snapshot != null && !busy && latestPracticeAvailable, modifier = Modifier.fillMaxWidth()) {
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
                        Text(stringResource(R.string.fluency_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stringResource(R.string.fluency_seconds_left, shown.secondsLeft), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.fluency_correct_count, shown.correct), style = MaterialTheme.typography.titleMedium)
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
                            onClick = { answer(shown, isRightBtn) },
                            enabled = !busy && currentMount(),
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
