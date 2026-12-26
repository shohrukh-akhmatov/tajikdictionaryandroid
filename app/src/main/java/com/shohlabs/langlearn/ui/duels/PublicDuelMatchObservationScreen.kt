package com.shohlabs.langlearn.ui.duels

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.chessBankMs
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile

private const val MAX_PUBLIC_DUEL_REVISION = 9_007_199_254_740_991L
private val publicDuelGenerationPattern =
    Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

/** In-process expected provider scope. Local profile/receipt must never be a wire credential. */
internal data class PublicDuelEventScope(
    val matchId: String,
    val generation: String,
    val participantUid: String,
    val player1Uid: String,
    val player2Uid: String,
    val language: String,
    val format: String,
    val timerPolicy: String,
    val topicFilter: String,
) {
    fun isValid(): Boolean = listOf(matchId, participantUid, player1Uid, player2Uid).all {
        it.isNotBlank() && it.length <= 128
    } && publicDuelGenerationPattern.matches(generation) && player1Uid != player2Uid &&
        participantUid in listOf(player1Uid, player2Uid) && language == "en" &&
        format in listOf("classic", "escalating", "three_lives") &&
        timerPolicy.isNotBlank() && timerPolicy.length <= 32 && topicFilter.length <= 64
}

/** Immutable in-process original Hub request. No credential or source row. */
internal class PublicDuelLaunchOrigin(
    val receipt: LearnOwnerReceipt,
    val frame: PracticePresentation,
    val requestVisit: Any,
    val mountedWitness: Any,
)

/** Exact intentional local route transition from that original request. */
internal class PublicDuelOriginalLaunch(
    val config: DuelLaunchConfig,
    val origin: PublicDuelLaunchOrigin,
    val routeVisit: Any,
)

/** Provider must establish authenticated Firebase participant and this exact mounted owner.
 * No production implementation exists: a local install ID, cached token or match header is not this authority. */
internal class PublicDuelMatchEventBinding(
    val scope: PublicDuelEventScope,
    val receipt: LearnOwnerReceipt,
)

/** Strict projection of one server-issued latest move, including its immutable g/r. */
internal data class PublicDuelLatestEvent(
    val generation: String,
    val revision: Long,
    val move: SupabaseSyncClient.RemoteDuelMove,
)

/** Coherent server header h + compact last. g/r are actual server generation/revision,
 * never arrival counters, local turnSeq, timestamps, inferred metadata, or polling results. */
internal data class PublicDuelMatchEvent(
    val generation: String,
    val revision: Long,
    val match: SupabaseSyncClient.RemoteDuelMatch,
    val latest: PublicDuelLatestEvent?,
)

/** Future provider contract only. binding becomes null/replaced whenever auth or scope changes.
 * Before attaching a listener the provider must invoke admit, and detach on cancellation.
 * No polling, room scans, command dispatch, or fallback is provided by this screen. */
internal interface PublicDuelMatchEventAdapter {
    val binding: StateFlow<PublicDuelMatchEventBinding?>
    fun events(binding: PublicDuelMatchEventBinding, admit: suspend () -> Boolean): Flow<PublicDuelMatchEvent>
}

internal enum class PublicDuelEventDecision { ACCEPT, DUPLICATE, HOLD }

/** Bounded coherent observation, not a history reconstruction, local word proof, or settlement. */
internal class PublicDuelEventGate(private val scope: PublicDuelEventScope) {
    private var last: PublicDuelMatchEvent? = null
    private var received = 0
    private var held = false

    fun consume(event: PublicDuelMatchEvent): PublicDuelEventDecision {
        fun reject(): PublicDuelEventDecision {
            held = true
            return PublicDuelEventDecision.HOLD
        }
        if (held || ++received > 512 || !scope.isValid() ||
            event.generation != scope.generation || event.revision !in 1L..MAX_PUBLIC_DUEL_REVISION
        ) return reject()
        val m = event.match
        val move = event.latest?.move
        if (m.id != scope.matchId || m.language != scope.language || m.matchFormat != scope.format ||
            m.timerPolicy != scope.timerPolicy || m.topicFilter != scope.topicFilter ||
            m.player1Id != scope.player1Uid || m.player2Id != scope.player2Uid ||
            m.turnSeq !in 0..512 || event.revision < m.turnSeq.toLong() + 1L ||
            m.minWordLength !in 2..5 || !asciiLetter(m.requiredLetter) ||
            m.p1Lives !in 0..3 || m.p2Lives !in 0..3 || m.p1BankMs < 0 || m.p2BankMs < 0 ||
            !SupabaseSyncClient.validChessHeader(m)
        ) return reject()
        val participants = listOf(scope.player1Uid, scope.player2Uid)
        if (m.currentTurnPlayer != null && m.currentTurnPlayer !in participants) return reject()
        when (m.status) {
            "waiting" -> if (m.turnSeq != 0 || m.winnerId != null || m.endReason != null) return reject()
            "active" -> if (m.currentTurnPlayer == null || m.currentTurnPlayer !in participants ||
                (m.turnDeadlineEpochMs ?: 0L) <= 0L || m.winnerId != null || m.endReason != null) return reject()
            "finished" -> if (m.winnerId == null || m.winnerId !in participants || m.endReason.isNullOrBlank()) return reject()
            "voided" -> if (m.winnerId != null || m.endReason.isNullOrBlank()) return reject()
            else -> return reject()
        }
        if (m.turnSeq == 0) {
            if (event.latest != null) return reject()
        } else {
            val latest = event.latest ?: return reject()
            if (latest.generation != event.generation ||
                latest.revision !in (m.turnSeq.toLong() + 1L)..event.revision
            ) return reject()
            val acceptedMove = latest.move
            val lemma = acceptedMove.lemmaEntryId ?: return reject()
            if (acceptedMove.turnSeq != m.turnSeq || acceptedMove.id != "${scope.matchId}:${m.turnSeq}" ||
                !acceptedMove.accepted || acceptedMove.playerId !in participants || lemma <= 0L ||
                (m.status == "active" && acceptedMove.playerId == m.currentTurnPlayer) ||
                acceptedMove.nextLetter != m.requiredLetter || acceptedMove.submittedText != acceptedMove.canonicalWord ||
                !isCompactForm(acceptedMove.submittedText, lemma)
            ) return reject()
        }
        val previous = last
        // A first latest-only event can prove at most the first accepted turn.
        // A later prefix requires an explicit verified recovery path, not a room scan.
        if (previous == null && m.turnSeq > 1) return reject()
        if (previous != null) {
            if (event == previous) return PublicDuelEventDecision.DUPLICATE
            val old = previous.match
            // Revisions describe server mutations, not client deliveries. A
            // coalesced metadata update cannot invent missing turns. Same-seq
            // observations must preserve the exact latest g/r/row; a one-turn
            // advance requires its distinct committed move revision above the
            // prior header and equal to the observed new header. Missing
            // move-coupled state or two or more turns is held, never backfilled.
            if (event.revision <= previous.revision || m.mode != old.mode ||
                old.status in listOf("finished", "voided") ||
                (old.status == "active" && m.status == "waiting") ||
                m.turnSeq < old.turnSeq || m.turnSeq > old.turnSeq + 1 ||
                (m.turnSeq == old.turnSeq && event.latest != previous.latest) ||
                (m.turnSeq == old.turnSeq && old.status == "active" &&
                    (m.requiredLetter != old.requiredLetter || m.minWordLength != old.minWordLength ||
                        m.p1Lives != old.p1Lives || m.p2Lives != old.p2Lives ||
                        (if (chessBankMs(m.timerPolicy) != null)
                            !validChessBankTransition(old, m)
                         else m.p1BankMs != old.p1BankMs || m.p2BankMs != old.p2BankMs) ||
                        (if (m.status == "active")
                            m.currentTurnPlayer != old.currentTurnPlayer || m.turnDeadlineEpochMs != old.turnDeadlineEpochMs
                         else
                            (m.currentTurnPlayer != null && m.currentTurnPlayer != old.currentTurnPlayer) ||
                                (m.turnDeadlineEpochMs != null && m.turnDeadlineEpochMs != old.turnDeadlineEpochMs)))) ||
                (m.turnSeq > old.turnSeq &&
                    (old.status != "active" || move?.playerId != old.currentTurnPlayer ||
                        (chessBankMs(m.timerPolicy) != null && !validChessBankTransition(old, m)) ||
                        (event.latest?.revision ?: 0L) <= previous.revision ||
                        event.latest?.revision != event.revision))
            ) return reject()
        }
        last = event
        return PublicDuelEventDecision.ACCEPT
    }

    private fun validChessBankTransition(old: SupabaseSyncClient.RemoteDuelMatch,
                                         next: SupabaseSyncClient.RemoteDuelMatch): Boolean {
        val oldActive = old.currentTurnPlayer ?: return false
        val player1Active = oldActive == old.player1Id
        val oldBank = if (player1Active) old.p1BankMs else old.p2BankMs
        val nextBank = if (player1Active) next.p1BankMs else next.p2BankMs
        val oldInactive = if (player1Active) old.p2BankMs else old.p1BankMs
        val nextInactive = if (player1Active) next.p2BankMs else next.p1BankMs
        val oldDeadline = old.turnDeadlineEpochMs ?: return false
        if (nextInactive != oldInactive || nextBank > oldBank) return false
        if (next.turnSeq == old.turnSeq) {
            if (next.status == "finished" && next.endReason in setOf("timeout", "resign")) {
                return next.currentTurnPlayer == oldActive && next.turnDeadlineEpochMs == oldDeadline &&
                    (if (next.endReason == "timeout") nextBank == 0 else nextBank > 0)
            }
            return nextBank == oldBank
        }
        // New active deadline encodes the accepted move's server timestamp.
        val nextDeadline = next.turnDeadlineEpochMs ?: return false
        if (next.status != "active" || next.currentTurnPlayer == oldActive || nextInactive <= 0) return false
        val acceptedAt = nextDeadline - nextInactive.toLong()
        return acceptedAt >= oldDeadline - oldBank.toLong() && acceptedAt < oldDeadline &&
            oldDeadline - acceptedAt == nextBank.toLong()
    }

    private fun asciiLetter(value: String): Boolean = value.length == 1 && value[0] in 'a'..'z'

    private fun isCompactForm(value: String, lemma: Long): Boolean {
        if (value.length > 64) return false
        if (value == "en:w:$lemma") return true
        val prefix = "en:i:$lemma:"
        if (!value.startsWith(prefix)) return false
        val index = value.removePrefix(prefix)
        return index.length in 1..9 && index.all { it in '0'..'9' } &&
            (index.length == 1 || index[0] != '0')
    }
}

private enum class PublicDuelObservationState { UNAVAILABLE, CONNECTING, OBSERVED, TERMINAL }

@Composable
internal fun PublicDuelMatchObservationScreen(
    config: DuelLaunchConfig,
    adapter: PublicDuelMatchEventAdapter?,
    originalLaunch: PublicDuelOriginalLaunch?,
    originalLaunchCurrent: (PublicDuelOriginalLaunch) -> Boolean,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentAdapter by rememberUpdatedState(adapter)
    val currentLaunch by rememberUpdatedState(originalLaunch)
    val currentLaunchCheck by rememberUpdatedState(originalLaunchCurrent)
    // A mounted screen has no authority to sample a new learner/frame.
    // It may only use the exact originally admitted Hub launch and provider.
    val original = remember(config, settings, userData) { originalLaunch }
    val routeAdapter = remember(config, settings, userData) { adapter }
    val routeBinding = remember(config, settings, userData) {
        routeAdapter?.binding?.value?.takeIf { it.receipt === original?.origin?.receipt }
    }
    val observedBinding = if (adapter != null) adapter.binding.collectAsStateWithLifecycle().value else null
    val observedOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val observedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val observedAttachmentLive = if (original != null)
        original.origin.receipt.settingsAttachment.isCurrent.collectAsStateWithLifecycle().value else false

    fun originalSignalsCurrent(): Boolean {
        val launch = original ?: return false
        val origin = launch.origin
        val expected = origin.receipt.settingsOwner
        return currentLaunch === launch && launch.config === config && currentLaunchCheck(launch) &&
            expected.admitsAdultFeature && observedOwner == expected &&
            frame === origin.frame && settings.practicePresentation.value === origin.frame &&
            origin.frame.allows(expected) && observedWitness === origin.mountedWitness &&
            origin.receipt.mountedStore.witness === origin.mountedWitness &&
            observedAttachmentLive && origin.receipt.settingsAttachment.isCurrent.value &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }

    fun originalMountCurrent(): Boolean {
        val origin = original?.origin ?: return false
        return originalSignalsCurrent() &&
            userData.isCurrentAdMount(origin.receipt, origin.frame, origin.mountedWitness)
    }
    var visit by remember(lifecycle, config, adapter, settings, userData) { mutableStateOf<Any?>(null) }
    BackHandler { visit = null; onBack() }

    DisposableEffect(lifecycle, config, adapter, settings, userData) {
        fun mount() {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && visit == null) visit = Any()
        }
        fun retire() { visit = null }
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
    val renderedVisit = visit
    var startedVisit by remember(config, adapter, routeBinding) { mutableStateOf<Any?>(null) }
    var state by remember(config, original, originalLaunch, adapter, routeBinding, observedBinding,
        observedOwner, frame, observedWitness, observedAttachmentLive, renderedVisit) {
        mutableStateOf(PublicDuelObservationState.UNAVAILABLE)
    }

    var observedMatch by remember(config, original, originalLaunch, adapter, routeBinding, observedBinding,
        observedOwner, frame, observedWitness, observedAttachmentLive, renderedVisit) {
        mutableStateOf<SupabaseSyncClient.RemoteDuelMatch?>(null)
    }

    LaunchedEffect(config, original, originalLaunch, adapter, routeBinding, observedBinding,
        observedOwner, frame, observedWitness, observedAttachmentLive, renderedVisit) {
        val launch = original ?: return@LaunchedEffect
        val source = adapter ?: return@LaunchedEffect
        val binding = routeBinding ?: return@LaunchedEffect
        val scope = binding.scope
        if (source !== routeAdapter || renderedVisit == null || !scope.isValid() ||
            !config.isOnline || scope.matchId != config.initialMatch?.id ||
            scope.language != config.language || scope.format != config.matchFormat ||
            scope.timerPolicy != config.timerPolicy || scope.topicFilter != config.topicFilter ||
            binding.receipt !== launch.origin.receipt || observedBinding !== binding ||
            !originalMountCurrent() || startedVisit === renderedVisit
        ) return@LaunchedEffect

        fun currentUi(): Boolean = currentAdapter === source && source === routeAdapter &&
            source.binding.value === binding && binding.receipt === launch.origin.receipt &&
            visit === renderedVisit && originalSignalsCurrent()

        fun current(): Boolean = currentUi() && originalMountCurrent()

        // A future provider may execute its pre-attach callback on an IO
        // dispatcher. Inspect UI/visit and physical receipt on Main only.
        suspend fun admit(): Boolean = withContext(Dispatchers.Main.immediate) {
            try {
                var allowed = false
                if (current()) userData.withCurrentLearnOwnerReceipt(launch.origin.receipt) {
                    // This callback already holds the exact physical receipt.
                    allowed = currentUi()
                }
                allowed
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }

        // Consume this visit before admission; failures do not auto-retry.
        startedVisit = renderedVisit
        if (!admit()) return@LaunchedEffect
        state = PublicDuelObservationState.CONNECTING
        val gate = PublicDuelEventGate(scope)
        try {
            // Exactly one collection for the authorized route/foreground visit.
            // The adapter must re-admit immediately before its own listener attach.
            coroutineScope {
                val collection = launch {
                    source.events(binding, ::admit).takeWhile { event ->
                        if (!current()) return@takeWhile false
                        var keep = false
                        userData.withCurrentLearnOwnerReceipt(launch.origin.receipt) {
                            if (currentUi()) {
                                when (gate.consume(event)) {
                                    PublicDuelEventDecision.ACCEPT -> {
                                        val terminal = event.match.status in listOf("finished", "voided")
                                        observedMatch = event.match
                                        state = if (terminal) PublicDuelObservationState.TERMINAL else PublicDuelObservationState.OBSERVED
                                        keep = !terminal
                                    }
                                    PublicDuelEventDecision.DUPLICATE -> keep = true
                                    PublicDuelEventDecision.HOLD -> state = PublicDuelObservationState.UNAVAILABLE
                                }
                            }
                        }
                        keep
                    }.collect()
                }
                // One initial observation deadline, not a refresh/poll loop.
                // A failed/stalled provider is unavailable until a new foreground visit.
                val firstEventDeadline = launch {
                    delay(15_000L)
                    if (state == PublicDuelObservationState.CONNECTING) {
                        if (current()) state = PublicDuelObservationState.UNAVAILABLE
                        collection.cancel()
                    }
                }
                try {
                    collection.join()
                } finally {
                    firstEventDeadline.cancel()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Do not expose credentials/provider errors or retry automatically.
        } finally {
            if (current() && state != PublicDuelObservationState.TERMINAL) {
                state = PublicDuelObservationState.UNAVAILABLE
            }
        }
    }

    // Read-only, explicitly held. No gameplay or result credit is unlocked by
    // even a coherent observation. The current Hub supplies a null adapter.
    // Do not display an old observed status when the physical activation or
    // attachment changes between events. Both revocation signals recompose;
    // the synchronous exact mount check also closes a lagging observer.
    @Suppress("StateFlowValueCalledInComposition")
    val adapterBindingMatches = adapter?.binding?.value === routeBinding
    val visibleState = if (!originalMountCurrent() || routeBinding == null || adapter !== routeAdapter ||
        !adapterBindingMatches || routeBinding.receipt !== original?.origin?.receipt ||
        renderedVisit == null
    ) PublicDuelObservationState.UNAVAILABLE else state
    androidx.compose.material3.Surface(
        color = androidx.compose.material3.MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize(),
    ) {
        com.shohlabs.langlearn.ui.responsive.ResponsiveContentBox(
            maxWidth = 560.dp,
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(24.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Text(
                    stringResource(when (visibleState) {
                        PublicDuelObservationState.CONNECTING -> R.string.duel_event_connecting
                        PublicDuelObservationState.OBSERVED -> R.string.duel_event_observed
                        PublicDuelObservationState.TERMINAL -> R.string.duel_event_terminal
                        PublicDuelObservationState.UNAVAILABLE -> R.string.duels_online_unavailable_try_bot
                    }),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                if (visibleState in listOf(PublicDuelObservationState.OBSERVED, PublicDuelObservationState.TERMINAL)) {
                    observedMatch?.takeIf { chessBankMs(it.timerPolicy) != null }?.let { match ->
                        ReadOnlyChessBanks(match, routeBinding?.scope?.participantUid.orEmpty())
                    }
                }
                TextButton(onClick = { visit = null; onBack() }) { Text(stringResource(R.string.back)) }
            }
        }
    }
}

/** Only the last admitted server header drives this informational countdown;
 * no tick can authorize a move, settle a result, or request Firebase. */
@Composable
private fun ReadOnlyChessBanks(match: SupabaseSyncClient.RemoteDuelMatch, participant: String) {
    var now by remember(match) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(match) {
        while (match.status == "active") {
            now = System.currentTimeMillis()
            if (now >= (match.turnDeadlineEpochMs ?: 0L)) break
            delay(250L)
        }
    }
    fun seconds(uid: String?, bank: Int): Int {
        val remaining = if (match.status == "active" && uid != null && uid == match.currentTurnPlayer)
            minOf(bank.toLong(), ((match.turnDeadlineEpochMs ?: 0L) - now).coerceAtLeast(0L))
            else bank.toLong()
        return ((remaining + 999L) / 1000L).toInt()
    }
    val selfP1 = participant == match.player1Id
    if (!selfP1 && participant != match.player2Id) return
    val player = seconds(participant, if (selfP1) match.p1BankMs else match.p2BankMs)
    val opponent = seconds(if (selfP1) match.player2Id else match.player1Id, if (selfP1) match.p2BankMs else match.p1BankMs)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.duel_chess_you_time, player))
        Text(stringResource(R.string.duel_chess_opponent_time, opponent))
    }
}
