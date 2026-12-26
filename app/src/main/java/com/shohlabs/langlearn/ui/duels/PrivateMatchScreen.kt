package com.shohlabs.langlearn.ui.duels

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.duels.PrivateMatchEvent
import com.shohlabs.langlearn.data.duels.PrivateMatchOperation
import com.shohlabs.langlearn.data.duels.PrivateMatchRejectReason
import com.shohlabs.langlearn.data.duels.PrivateMatchReply
import com.shohlabs.langlearn.data.duels.PrivateMatchRequest
import com.shohlabs.langlearn.data.duels.PrivateMatchService
import com.shohlabs.langlearn.data.duels.PrivateMatchSnapshot
import com.shohlabs.langlearn.data.duels.PrivateMatchWire
import com.shohlabs.langlearn.domain.model.DuelValidationResult
import com.shohlabs.langlearn.domain.model.DuelWordEngine
import com.shohlabs.langlearn.domain.model.stripSingleTrailingAsciiSpace
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.bringIntoViewOnKeyboard
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import com.shohlabs.langlearn.ui.responsive.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Opaque launch receipt issued only from a trusted ParticipantReply.Started.
 * Never carries a bearer token, raw URL, or reservation clock. */
internal class PrivateMatchLaunch(
    val matchId: String,
    val generation: Long,
    val slot: String,
    val lexiconVersion: String,
    val visit: Any,
)

/** ID-only approved word resolver seam backed by local DuelWordEngine.
 * Raw typed/rejected text never leaves the device or appears in match history. */
internal interface PrivateMatchWordResolver {
    val lexiconVersion: String
    fun resolveByInput(rawInput: String, requiredLetter: Char, usedWordIds: Set<String>): ApprovedWord?
    fun resolveById(wordId: String): ApprovedWord?

    data class ApprovedWord(
        val wordId: String,
        val displayWord: String,
        val startLetter: Char,
        val nextLetter: Char,
        val published: Boolean = true,
    )
}

internal class DuelWordEngineMatchResolver(private val engine: DuelWordEngine) : PrivateMatchWordResolver {
    override val lexiconVersion: String get() = engine.lexiconVersion

    override fun resolveByInput(
        rawInput: String,
        requiredLetter: Char,
        usedWordIds: Set<String>,
    ): PrivateMatchWordResolver.ApprovedWord? {
        if (!engine.supportsLanguage("en")) return null
        val usedLongIds = usedWordIds.mapNotNullTo(HashSet()) { it.toLongOrNull() }
        val check = engine.validateLocalMove(
            lang = "en",
            rawInput = rawInput,
            requiredLetter = requiredLetter.toString(),
            usedLemmaIds = usedLongIds,
            minLength = 2,
            topicFilter = "",
        )
        if (check !is DuelValidationResult.Accepted) return null
        val wordId = check.lemmaEntryId.toString()
        if (!PrivateMatchWire.validId(wordId) || wordId in usedWordIds) return null
        val nextLetter = check.nextLetter.singleOrNull()?.uppercaseChar() ?: return null
        if (nextLetter !in 'A'..'Z') return null
        return PrivateMatchWordResolver.ApprovedWord(
            wordId = wordId,
            displayWord = check.displayWord,
            startLetter = requiredLetter.uppercaseChar(),
            nextLetter = nextLetter,
            published = true,
        )
    }

    override fun resolveById(wordId: String): PrivateMatchWordResolver.ApprovedWord? {
        if (!engine.supportsLanguage("en")) return null
        val entryId = wordId.toLongOrNull() ?: return null
        val entry = engine.findById("en", entryId) ?: return null
        val startLetter = entry.start.singleOrNull()?.uppercaseChar() ?: return null
        val nextLetter = entry.next.singleOrNull()?.uppercaseChar() ?: return null
        if (startLetter !in 'A'..'Z' || nextLetter !in 'A'..'Z') return null
        return PrivateMatchWordResolver.ApprovedWord(
            wordId = wordId,
            displayWord = entry.display.ifBlank { entry.norm },
            startLetter = startLetter,
            nextLetter = nextLetter,
            published = true,
        )
    }
}

internal enum class PrivateMatchNotice {
    UNAVAILABLE,
    WORD_NOT_ELIGIBLE,
    WORD_NOT_PUBLISHED,
    MOVE_REJECTED,
    MOVE_UNKNOWN,
    TIMEOUT_NOT_READY,
    TIMEOUT_UNKNOWN,
    OPERATION_CONFLICT,
    NOT_CURRENT_TURN,
    TURN_CLOSED,
    LEXICON_VERSION,
}

internal data class PrivateMatchOutcome(
    val winnerSlot: String,
    val timedOutSlot: String,
    val expectedTurn: Long,
)

internal data class PrivateMatchHistoryRow(
    val turn: Long,
    val moverSlot: String,
    val wordId: String,
    val approvedDisplay: String?, // null when revoked/unpublished; never render raw wordId
)

/**
 * Single-flight, identity-fenced controller for A3 live private matches.
 * Enforces ID-only word resolution, immutable opId lookup-only recovery after lost ACK,
 * server-anchored clock bounds (30s turn + 750ms grace), contiguous history, and single settlement.
 */
internal class PrivateMatchController(
    val matchId: String,
    val generation: Long,
    val slot: String,
    val lexiconVersion: String,
    private val service: PrivateMatchService,
    private val wordResolver: PrivateMatchWordResolver,
    private val nowElapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val newOpId: () -> String = { UUID.randomUUID().toString() },
) {
    private var retired = false
    private var serverObservedAnchorMs: Long? = null
    private var localElapsedAnchorMs: Long? = null
    private val usedWordIds = linkedSetOf<String>()
    private val recordedEvents = mutableListOf<PrivateMatchEvent>()

    var revision by mutableStateOf(Any())
        private set
    var busy by mutableStateOf(false)
        private set
    var snapshot by mutableStateOf<PrivateMatchSnapshot?>(null)
        private set
    var history by mutableStateOf<List<PrivateMatchHistoryRow>>(emptyList())
        private set
    var pendingMove by mutableStateOf<PrivateMatchRequest.SubmitMove?>(null)
        private set
    var pendingTimeoutTurn by mutableStateOf<Long?>(null)
        private set
    var outcome by mutableStateOf<PrivateMatchOutcome?>(null)
        private set
    var notice by mutableStateOf<PrivateMatchNotice?>(null)
        private set
    var verified by mutableStateOf(false)
        private set

    fun retire() {
        retired = true
        busy = false
        revision = Any()
    }

    fun isSettled(): Boolean = outcome != null

    fun isMyTurn(): Boolean {
        val snap = snapshot ?: return false
        return verified && !retired && outcome == null && snap.currentSlot == slot
    }

    fun remainingSeconds(currentElapsedMs: Long = nowElapsedMs()): Int? {
        val snap = snapshot ?: return null
        if (outcome != null) return null
        val estimatedServerNow = estimateServerNow(currentElapsedMs) ?: return null
        val remainingMs = (snap.deadlineMs - estimatedServerNow).coerceAtLeast(0L)
        return ((remainingMs + 999L) / 1000L).toInt()
    }

    fun canRequestTimeout(currentElapsedMs: Long = nowElapsedMs()): Boolean {
        val snap = snapshot ?: return false
        if (!verified || retired || busy || outcome != null || pendingMove != null) return false
        if (pendingTimeoutTurn != null) return true
        val estimatedServerNow = estimateServerNow(currentElapsedMs) ?: return false
        return snap.deadlineMs <= PrivateMatchWire.MAX_SAFE - PrivateMatchWire.TIMEOUT_GRACE_MS &&
            estimatedServerNow >= snap.deadlineMs + PrivateMatchWire.TIMEOUT_GRACE_MS
    }

    private fun estimateServerNow(currentElapsedMs: Long): Long? {
        val serverAnchor = serverObservedAnchorMs ?: return null
        val localAnchor = localElapsedAnchorMs ?: return null
        val delta = (currentElapsedMs - localAnchor).coerceAtLeast(0L)
        return if (serverAnchor <= PrivateMatchWire.MAX_SAFE - delta) serverAnchor + delta else PrivateMatchWire.MAX_SAFE
    }

    suspend fun refresh(admit: suspend (() -> Unit) -> Unit = { it() }): Boolean {
        if (retired || busy) return false
        if (!PrivateMatchWire.validId(matchId) || !PrivateMatchWire.validSlot(slot) ||
            !PrivateMatchWire.validId(lexiconVersion) || wordResolver.lexiconVersion != lexiconVersion
        ) {
            notice = PrivateMatchNotice.LEXICON_VERSION
            return false
        }
        val afterTurn = recordedEvents.size.toLong()
        val request = PrivateMatchRequest.CurrentMatch(matchId, generation, afterTurn)
        return execute(PrivateMatchOperation.CURRENT_MATCH, request, admit) { reply ->
            when (reply) {
                is PrivateMatchReply.Match -> applySnapshot(reply.snapshot)
                PrivateMatchReply.Unknown, PrivateMatchReply.Unavailable, is PrivateMatchReply.Rejected -> {
                    if (!verified) notice = PrivateMatchNotice.UNAVAILABLE
                }
                else -> if (!verified) notice = PrivateMatchNotice.UNAVAILABLE
            }
        }
    }

    suspend fun submitMove(rawInput: String, admit: suspend (() -> Unit) -> Unit = { it() }): Boolean {
        if (retired || busy || outcome != null || pendingMove != null || pendingTimeoutTurn != null) return false
        val snap = snapshot ?: return false
        if (!verified || snap.currentSlot != slot) {
            notice = PrivateMatchNotice.NOT_CURRENT_TURN
            return false
        }
        if (wordResolver.lexiconVersion != lexiconVersion) {
            notice = PrivateMatchNotice.LEXICON_VERSION
            return false
        }
        // Resolve locally to an ID-only approved word BEFORE touching transport.
        // Never transmit or store raw typed/rejected text.
        val approved = wordResolver.resolveByInput(rawInput, snap.requiredLetter, usedWordIds)
        if (approved == null || !approved.published || approved.startLetter != snap.requiredLetter) {
            notice = PrivateMatchNotice.WORD_NOT_ELIGIBLE
            return false
        }
        val opId = newOpId()
        if (!PrivateMatchWire.validId(opId) || !PrivateMatchWire.validId(approved.wordId)) {
            notice = PrivateMatchNotice.WORD_NOT_ELIGIBLE
            return false
        }
        val request = PrivateMatchRequest.SubmitMove(
            matchId = matchId,
            generation = generation,
            expectedTurn = snap.turn,
            opId = opId,
            wordId = approved.wordId,
            lexiconVersion = lexiconVersion,
        )
        return execute(
            operation = PrivateMatchOperation.SUBMIT_MOVE,
            request = request,
            admit = admit,
            onAdmitted = {
                pendingMove = request
                notice = null
            },
            onUndispatched = {
                if (pendingMove === request) pendingMove = null
            },
        ) { reply ->
            handleMoveReply(request, reply)
        }
    }

    suspend fun lookupPendingMove(admit: suspend (() -> Unit) -> Unit = { it() }): Boolean {
        val pending = pendingMove ?: return false
        if (retired || busy || outcome != null) return false
        return execute(PrivateMatchOperation.LOOKUP_MOVE_RECEIPT, pending, admit) { reply ->
            handleMoveReply(pending, reply)
        }
    }

    suspend fun settleTimeout(admit: suspend (() -> Unit) -> Unit = { it() }): Boolean {
        if (retired || busy || outcome != null) return false
        val snap = snapshot ?: return false
        val lockedTurn = pendingTimeoutTurn
        val op = if (lockedTurn != null) PrivateMatchOperation.LOOKUP_TIMEOUT_RECEIPT else PrivateMatchOperation.SETTLE_TIMEOUT
        val targetTurn = lockedTurn ?: snap.turn
        val request = PrivateMatchRequest.SettleTimeout(matchId, generation, targetTurn)
        if (lockedTurn == null && !canRequestTimeout()) {
            notice = PrivateMatchNotice.TIMEOUT_NOT_READY
            return false
        }
        return execute(
            operation = op,
            request = request,
            admit = admit,
            onAdmitted = {
                if (lockedTurn == null) pendingTimeoutTurn = targetTurn
            },
            onUndispatched = {
                if (lockedTurn == null && pendingTimeoutTurn == targetTurn) pendingTimeoutTurn = null
            },
        ) { reply ->
            handleTimeoutReply(request, reply)
        }
    }

    private suspend fun execute(
        operation: PrivateMatchOperation,
        request: PrivateMatchRequest,
        admit: suspend (() -> Unit) -> Unit,
        onAdmitted: () -> Unit = {},
        onUndispatched: () -> Unit = {},
        onReply: (PrivateMatchReply) -> Unit,
    ): Boolean {
        val attempt = Any()
        var started = false
        admit {
            if (!retired && !busy) {
                busy = true
                revision = attempt
                onAdmitted()
                started = true
            }
        }
        if (!started || revision !== attempt) return false
        var dispatched = false
        var applied = false
        try {
            val body = PrivateMatchWire.encode(operation, request) ?: run {
                onUndispatched()
                return false
            }
            val bytes = try {
                service.exchange(operation, body) {
                    withMainImmediateOrCurrent {
                        var allowed = false
                        admit {
                            if (!retired && revision === attempt && !dispatched) {
                                dispatched = true
                                allowed = true
                            }
                        }
                        allowed
                    }
                }
            } finally {
                body.fill(0)
            }
            if (!dispatched) {
                admit {
                    if (!retired && revision === attempt) onUndispatched()
                }
                return false
            }
            val decoded = try {
                PrivateMatchWire.decode(operation, bytes, request, slot, lexiconVersion)
            } finally {
                bytes.fill(0)
            }
            admit {
                if (!retired && dispatched && revision === attempt) {
                    if (decoded == null) {
                        if (operation == PrivateMatchOperation.SUBMIT_MOVE || operation == PrivateMatchOperation.LOOKUP_MOVE_RECEIPT) {
                            notice = PrivateMatchNotice.MOVE_UNKNOWN
                        } else if (operation == PrivateMatchOperation.SETTLE_TIMEOUT || operation == PrivateMatchOperation.LOOKUP_TIMEOUT_RECEIPT) {
                            notice = PrivateMatchNotice.TIMEOUT_UNKNOWN
                        } else if (!verified) {
                            notice = PrivateMatchNotice.UNAVAILABLE
                        }
                    } else {
                        onReply(decoded)
                        applied = true
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            admit {
                if (!retired && revision === attempt) {
                    if (!dispatched) {
                        onUndispatched()
                    } else if (operation == PrivateMatchOperation.SUBMIT_MOVE || operation == PrivateMatchOperation.LOOKUP_MOVE_RECEIPT) {
                        notice = PrivateMatchNotice.MOVE_UNKNOWN
                    } else if (operation == PrivateMatchOperation.SETTLE_TIMEOUT || operation == PrivateMatchOperation.LOOKUP_TIMEOUT_RECEIPT) {
                        notice = PrivateMatchNotice.TIMEOUT_UNKNOWN
                    } else if (!verified) {
                        notice = PrivateMatchNotice.UNAVAILABLE
                    }
                }
            }
        } finally {
            if (revision === attempt) {
                busy = false
                revision = Any()
            }
        }
        return applied
    }

    private fun applySnapshot(next: PrivateMatchSnapshot) {
        if (next.matchId != matchId || next.generation != generation ||
            next.participantSlot != slot || next.lexiconVersion != lexiconVersion
        ) {
            if (!verified) notice = PrivateMatchNotice.UNAVAILABLE
            return
        }
        // Never overwrite an already latched single settlement with conflicting state.
        val existingOutcome = outcome
        if (existingOutcome != null) {
            if (!next.settled || next.winnerSlot != existingOutcome.winnerSlot ||
                next.timedOutSlot != existingOutcome.timedOutSlot
            ) return
        }
        // Validate contiguous append from recordedEvents.size.
        if (next.fromTurn != recordedEvents.size.toLong()) {
            if (!verified) notice = PrivateMatchNotice.UNAVAILABLE
            return
        }
        val prevTurn = snapshot?.turn
        if (prevTurn != null && next.turn < prevTurn) return
        // Validate each new event locally for uniqueness & required letter transition before accepting.
        val stagedUsed = HashSet(usedWordIds)
        val stagedRows = ArrayList<PrivateMatchHistoryRow>(next.events.size)
        for (ev in next.events) {
            if (!stagedUsed.add(ev.wordId)) {
                if (!verified) notice = PrivateMatchNotice.UNAVAILABLE
                return
            }
            val resolved = wordResolver.resolveById(ev.wordId)?.takeIf { it.published }
            stagedRows.add(
                PrivateMatchHistoryRow(
                    turn = ev.expectedTurn,
                    moverSlot = ev.moverSlot,
                    wordId = ev.wordId,
                    approvedDisplay = resolved?.displayWord,
                ),
            )
        }
        usedWordIds.addAll(stagedUsed)
        recordedEvents.addAll(next.events)
        history = history + stagedRows
        snapshot = next
        serverObservedAnchorMs = next.observedAtMs
        localElapsedAnchorMs = nowElapsedMs()
        verified = true
        notice = null

        val pending = pendingMove
        if (pending != null && next.turn > pending.expectedTurn) {
            val matched = recordedEvents.any {
                it.expectedTurn == pending.expectedTurn && it.wordId == pending.wordId && it.moverSlot == slot
            }
            if (matched) pendingMove = null
        }

        if (next.settled && next.winnerSlot != null && next.timedOutSlot != null) {
            if (outcome == null) {
                outcome = PrivateMatchOutcome(next.winnerSlot, next.timedOutSlot, next.turn)
            }
            pendingMove = null
            pendingTimeoutTurn = null
        }
    }

    private fun handleMoveReply(request: PrivateMatchRequest.SubmitMove, reply: PrivateMatchReply) {
        when (reply) {
            is PrivateMatchReply.MoveAccepted -> {
                if (reply.matchId != request.matchId || reply.generation != request.generation ||
                    reply.expectedTurn != request.expectedTurn || reply.opId != request.opId ||
                    reply.wordId != request.wordId || reply.lexiconVersion != request.lexiconVersion
                ) {
                    notice = PrivateMatchNotice.MOVE_UNKNOWN
                    return
                }
                pendingMove = null
                notice = null
                val snap = snapshot
                if (snap != null && snap.turn == request.expectedTurn && outcome == null) {
                    // MoveAccepted carries no server clock; clear anchors until next currentMatch refresh.
                    serverObservedAnchorMs = null
                    localElapsedAnchorMs = null
                    snapshot = snap.copy(
                        turn = reply.nextTurn,
                        currentSlot = reply.nextSlot,
                        requiredLetter = reply.nextLetter,
                    )
                    if (recordedEvents.size.toLong() == request.expectedTurn && usedWordIds.add(request.wordId)) {
                        val ev = PrivateMatchEvent(request.expectedTurn, request.wordId, slot, reply.nextLetter)
                        recordedEvents.add(ev)
                        val resolved = wordResolver.resolveById(request.wordId)?.takeIf { it.published }
                        history = history + PrivateMatchHistoryRow(
                            turn = ev.expectedTurn,
                            moverSlot = ev.moverSlot,
                            wordId = ev.wordId,
                            approvedDisplay = resolved?.displayWord,
                        )
                    }
                }
            }
            is PrivateMatchReply.Rejected -> {
                pendingMove = null
                notice = reply.reason.toNotice()
            }
            PrivateMatchReply.Unknown, PrivateMatchReply.Unavailable -> {
                // Keep pendingMove locked with original opId for lookup-only recovery.
                notice = PrivateMatchNotice.MOVE_UNKNOWN
            }
            else -> notice = PrivateMatchNotice.MOVE_UNKNOWN
        }
    }

    private fun handleTimeoutReply(request: PrivateMatchRequest.SettleTimeout, reply: PrivateMatchReply) {
        when (reply) {
            is PrivateMatchReply.TimeoutSettled -> {
                if (reply.matchId != request.matchId || reply.generation != request.generation ||
                    reply.expectedTurn != request.expectedTurn
                ) {
                    notice = PrivateMatchNotice.TIMEOUT_UNKNOWN
                    return
                }
                pendingTimeoutTurn = null
                pendingMove = null
                notice = null
                if (outcome == null) {
                    outcome = PrivateMatchOutcome(reply.winnerSlot, reply.timedOutSlot, reply.expectedTurn)
                }
            }
            is PrivateMatchReply.Rejected -> {
                pendingTimeoutTurn = null
                notice = if (reply.reason == PrivateMatchRejectReason.NOT_TIMED_OUT) {
                    PrivateMatchNotice.TIMEOUT_NOT_READY
                } else {
                    reply.reason.toNotice()
                }
            }
            PrivateMatchReply.Unknown, PrivateMatchReply.Unavailable -> {
                // Keep pendingTimeoutTurn locked for lookup-only recovery.
                notice = PrivateMatchNotice.TIMEOUT_UNKNOWN
            }
            else -> notice = PrivateMatchNotice.TIMEOUT_UNKNOWN
        }
    }
}

private fun PrivateMatchRejectReason.toNotice(): PrivateMatchNotice = when (this) {
    PrivateMatchRejectReason.OPERATION_CONFLICT -> PrivateMatchNotice.OPERATION_CONFLICT
    PrivateMatchRejectReason.NOT_CURRENT_TURN -> PrivateMatchNotice.NOT_CURRENT_TURN
    PrivateMatchRejectReason.TURN_CLOSED -> PrivateMatchNotice.TURN_CLOSED
    PrivateMatchRejectReason.LEXICON_VERSION -> PrivateMatchNotice.LEXICON_VERSION
    PrivateMatchRejectReason.WORD_NOT_PUBLISHED -> PrivateMatchNotice.WORD_NOT_PUBLISHED
    PrivateMatchRejectReason.WORD_NOT_ELIGIBLE -> PrivateMatchNotice.WORD_NOT_ELIGIBLE
    PrivateMatchRejectReason.NOT_TIMED_OUT -> PrivateMatchNotice.TIMEOUT_NOT_READY
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrivateMatchScreen(
    launch: PrivateMatchLaunch,
    service: PrivateMatchService,
    duelEngine: DuelWordEngine,
    admit: suspend (() -> Unit) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolver = remember(duelEngine) { DuelWordEngineMatchResolver(duelEngine) }
    val controller = remember(launch, service, resolver) {
        PrivateMatchController(
            matchId = launch.matchId,
            generation = launch.generation,
            slot = launch.slot,
            lexiconVersion = launch.lexiconVersion,
            service = service,
            wordResolver = resolver,
        )
    }
    DisposableEffect(controller) {
        onDispose { controller.retire() }
    }
    val scope = rememberCoroutineScope()
    var input by remember(controller) { mutableStateOf("") }
    var nowMs by remember(controller) { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    LaunchedEffect(controller) {
        controller.refresh(admit)
    }
    LaunchedEffect(controller, controller.verified, controller.outcome) {
        while (controller.verified && controller.outcome == null) {
            nowMs = SystemClock.elapsedRealtime()
            delay(500L)
        }
    }

    BackHandler {
        controller.retire()
        onBack()
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        stringResource(R.string.private_match_title),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        controller.retire()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .responsiveWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.private_match_rules_badge),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!controller.verified) {
                AppCard {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.Start,
                    ) {
                        if (controller.busy) {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.private_match_verifying))
                        } else {
                            Text(stringResource(R.string.private_match_unavailable))
                            OutlinedButton(onClick = { scope.launch { controller.refresh(admit) } }) {
                                Text(stringResource(R.string.private_match_refresh))
                            }
                        }
                    }
                }
                return@Column
            }

            val snap = controller.snapshot
            val outcome = controller.outcome
            if (outcome != null) {
                AppCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val won = outcome.winnerSlot == controller.slot
                        Text(
                            stringResource(if (won) R.string.private_match_won_timeout else R.string.private_match_lost_timeout),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Button(onClick = { controller.retire(); onBack() }) {
                            Text(stringResource(R.string.back))
                        }
                    }
                }
            } else if (snap != null) {
                val secsLeft = controller.remainingSeconds(nowMs)
                AppCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(
                                if (controller.isMyTurn()) R.string.private_match_your_turn else R.string.private_match_opponent_turn,
                                snap.requiredLetter.toString(),
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (secsLeft != null) {
                            Text(
                                if (secsLeft > 0) stringResource(R.string.private_match_seconds_left, secsLeft)
                                else stringResource(R.string.private_match_grace_wait),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (controller.pendingMove != null) {
                            Text(stringResource(R.string.private_match_move_unknown))
                            Button(
                                onClick = { scope.launch { controller.lookupPendingMove(admit) } },
                                enabled = !controller.busy,
                            ) {
                                Text(stringResource(R.string.private_match_check_move))
                            }
                        } else if (controller.isMyTurn()) {
                            OutlinedTextField(
                                value = input,
                                onValueChange = { input = it },
                                label = { Text(stringResource(R.string.private_match_word_label)) },
                                singleLine = true,
                                enabled = !controller.busy,
                                keyboardOptions = KeyboardOptions(
                                    autoCorrectEnabled = false,
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Send,
                                ),
                                keyboardActions = KeyboardActions(onSend = {
                                    val candidate = stripSingleTrailingAsciiSpace(input)
                                    if (candidate.isNotBlank() && !controller.busy) {
                                        input = ""
                                        scope.launch { controller.submitMove(candidate, admit) }
                                    }
                                }),
                                modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 72.dp),
                            )
                            Button(
                                onClick = {
                                    val candidate = stripSingleTrailingAsciiSpace(input)
                                    if (candidate.isNotBlank()) {
                                        input = ""
                                        scope.launch { controller.submitMove(candidate, admit) }
                                    }
                                },
                                enabled = !controller.busy && input.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.private_match_submit))
                            }
                        }
                        if (controller.canRequestTimeout(nowMs)) {
                            com.shohlabs.langlearn.ui.responsive.AdaptiveButtonPair(
                                spacing = 8.dp,
                                first = { mod ->
                                    OutlinedButton(
                                        onClick = { scope.launch { controller.refresh(admit) } },
                                        enabled = !controller.busy,
                                        modifier = mod,
                                    ) {
                                        Text(stringResource(R.string.private_match_refresh))
                                    }
                                },
                                second = { mod ->
                                    OutlinedButton(
                                        onClick = { scope.launch { controller.settleTimeout(admit) } },
                                        enabled = !controller.busy,
                                        modifier = mod,
                                    ) {
                                        Text(stringResource(R.string.private_match_check_timeout))
                                    }
                                },
                            )
                        } else {
                            OutlinedButton(
                                onClick = { scope.launch { controller.refresh(admit) } },
                                enabled = !controller.busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.private_match_refresh))
                            }
                        }
                    }
                }
            }

            controller.notice?.let { notice ->
                Text(
                    stringResource(notice.toStringRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (controller.history.isNotEmpty()) {
                Text(stringResource(R.string.private_match_history_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    controller.history.forEach { row ->
                        AppCard {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    row.approvedDisplay ?: stringResource(R.string.private_match_word_unavailable),
                                    modifier = Modifier.weight(1f),
                                )
                                Text("#${row.turn + 1}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun PrivateMatchNotice.toStringRes(): Int = when (this) {
    PrivateMatchNotice.UNAVAILABLE -> R.string.private_match_unavailable
    PrivateMatchNotice.WORD_NOT_ELIGIBLE -> R.string.private_match_word_not_eligible
    PrivateMatchNotice.WORD_NOT_PUBLISHED -> R.string.private_match_word_not_published
    PrivateMatchNotice.MOVE_REJECTED -> R.string.private_match_move_rejected
    PrivateMatchNotice.MOVE_UNKNOWN -> R.string.private_match_move_unknown
    PrivateMatchNotice.TIMEOUT_NOT_READY -> R.string.private_match_timeout_not_ready
    PrivateMatchNotice.TIMEOUT_UNKNOWN -> R.string.private_match_timeout_unknown
    PrivateMatchNotice.OPERATION_CONFLICT -> R.string.private_match_operation_conflict
    PrivateMatchNotice.NOT_CURRENT_TURN -> R.string.private_match_not_current_turn
    PrivateMatchNotice.TURN_CLOSED -> R.string.private_match_turn_closed
    PrivateMatchNotice.LEXICON_VERSION -> R.string.private_match_lexicon_version
}
