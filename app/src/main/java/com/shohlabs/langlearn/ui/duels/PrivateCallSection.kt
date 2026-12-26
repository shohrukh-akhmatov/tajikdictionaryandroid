package com.shohlabs.langlearn.ui.duels

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.ui.PrivateCallIngress
import com.shohlabs.langlearn.ui.PrivateCallMountedOwner
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.duels.PrivateCallWire.ParticipantReply
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.AppLinks
import com.shohlabs.langlearn.core.PrivateChallengeCapability
import com.shohlabs.langlearn.data.duels.PrivateCallOperation
import com.shohlabs.langlearn.data.duels.PrivateCallReply
import com.shohlabs.langlearn.data.duels.PrivateCallRequest
import com.shohlabs.langlearn.data.duels.PrivateCallService
import com.shohlabs.langlearn.data.duels.PrivateCallWire
import com.shohlabs.langlearn.data.duels.PrivateMatchService
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.util.UUID

/** No provider is registered in the app. An authorized later integration owns this seam. */
internal val LocalPrivateCallService = staticCompositionLocalOf<PrivateCallService?> { null }
internal val LocalPrivateMatchService = staticCompositionLocalOf<PrivateMatchService?> { null }

internal enum class PrivateCallAction { CREATE, LOOKUP_CREATE, CHECK, SHARE, CANCEL, LOOKUP_CANCEL }

internal sealed interface PrivateCallPhase {
    data object Idle : PrivateCallPhase
    data class CreateUnknown(
        val request: PrivateCallRequest.Create, val knownCallId: String? = null, val knownExpiry: Long? = null,
        // A prior create receipt is historical. Returning to a known call
        // requires fresh creatorStatus before re-fetching its bearer.
        val waitingConfirmed: Boolean = false,
    ) : PrivateCallPhase
    data class Waiting(val request: PrivateCallRequest.Create, val receipt: PrivateCallReply.Created, val confirmed: Boolean = true) : PrivateCallPhase
    data class StatusOnly(val callId: String, val expiresAtMs: Long, val request: PrivateCallRequest.Create) : PrivateCallPhase
    data class CancelUnknown(val request: PrivateCallRequest.Cancel) : PrivateCallPhase
    data class Reserved(val callId: String, val receipt: PrivateCallReply.Reserved, val confirmed: Boolean = true) : PrivateCallPhase
    data object Closed : PrivateCallPhase
    data object Unavailable : PrivateCallPhase
}

/** Exact mounted creator visit. Never a server principal or a persisted token. */
internal class PrivateCallLease(
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    val hubVisit: Any,
    val lexiconVersion: String,
    val service: PrivateCallService,
    val creatorEpoch: Any = hubVisit,
)

internal fun privateCallLease(owner: PracticeOwnership?, frame: PracticePresentation, currentFrame: PracticePresentation,
                              hubVisit: Any, lexiconVersion: String, service: PrivateCallService?,
                              creatorEpoch: Any = hubVisit): PrivateCallLease? {
    if (owner == null || !owner.admitsAdultFeature || frame !== currentFrame ||
        !frame.allows(owner) || service == null || !PrivateCallWire.validId(lexiconVersion)) return null
    return PrivateCallLease(owner, frame, hubVisit, lexiconVersion, service, creatorEpoch)
}

/**
 * Stored at the mounted Hub, not in a lazily recycled row. Raw capability is
 * kept only in a current Waiting visit. Losing it retains only the same
 * nonsecret request identity for explicit read-only lookup, never a new ID.
 */
internal class PrivateCallController(private val newRequestId: () -> String = { UUID.randomUUID().toString() }) {
    var phase by mutableStateOf<PrivateCallPhase>(PrivateCallPhase.Idle)
        private set
    var busy by mutableStateOf(false)
        private set
    var revision by mutableStateOf(Any())
        private set
    private var active: Pending? = null
    private var lease by mutableStateOf<PrivateCallLease?>(null)
    private var original: PrivateCallLease? = null
    private var authorityBroken = false

    internal class Pending(
        val lease: PrivateCallLease,
        val operation: PrivateCallOperation,
        val request: PrivateCallRequest,
        var prior: PrivateCallPhase,
        val share: Boolean,
    )

    private fun sameAuthority(a: PrivateCallLease, b: PrivateCallLease): Boolean =
        a.owner == b.owner && a.service === b.service && a.lexiconVersion == b.lexiconVersion

    private fun sameVisit(a: PrivateCallLease, b: PrivateCallLease): Boolean =
        sameAuthority(a, b) && a.frame === b.frame && a.hubVisit === b.hubVisit &&
            a.creatorEpoch === b.creatorEpoch

    fun fits(next: PrivateCallLease): Boolean =
        !authorityBroken && (original?.let { sameAuthority(it, next) } ?: true)

    fun synchronize(next: PrivateCallLease?) {
        if (authorityBroken) {
            phase = PrivateCallPhase.Unavailable
            active = null
            busy = false
            lease = null
            return
        }
        val current = lease
        if (current != null && (next == null || !sameVisit(current, next))) retire()
        val first = original
        if (next != null && first != null && !sameAuthority(first, next)) {
            // Permanent latch across profile A->B->A, mode/restore, lexicon or provider replacement.
            authorityBroken = true
            discardPendingCapability()
            phase = PrivateCallPhase.Unavailable
            active = null
            busy = false
            lease = null
            revision = Any()
            return
        }
        lease = next
    }

    private fun discardPendingCapability() {
        val pending = active ?: return
        val waiting = pending.prior as? PrivateCallPhase.Waiting ?: return
        pending.prior = PrivateCallPhase.CreateUnknown(waiting.request, waiting.receipt.callId, waiting.receipt.expiresAtMs)
    }

    fun retire() {
        discardPendingCapability()
        // Busy create/cancel already moved to their receipt-lookup state.
        // Other pending checks must never leave an old raw capability cached.
        if (phase is PrivateCallPhase.Waiting) {
            val waiting = phase as PrivateCallPhase.Waiting
            phase = PrivateCallPhase.CreateUnknown(waiting.request, waiting.receipt.callId, waiting.receipt.expiresAtMs)
        }
        if (phase is PrivateCallPhase.CreateUnknown) phase = (phase as PrivateCallPhase.CreateUnknown).copy(waitingConfirmed = false)
        if (phase is PrivateCallPhase.Reserved) phase = (phase as PrivateCallPhase.Reserved).copy(confirmed = false)
        active = null
        busy = false
        lease = null
        revision = Any()
    }

    fun begin(expected: PrivateCallLease, action: PrivateCallAction, renderedRevision: Any): Pending? {
        if (authorityBroken || revision !== renderedRevision) return null
        synchronize(expected)
        if (authorityBroken || revision !== renderedRevision) return null
        val current = lease ?: return null
        if (!sameVisit(current, expected) || !fits(expected) || busy ||
            !PrivateCallWire.validId(expected.lexiconVersion)) return null
        if (original == null) original = expected
        val previous = phase
        val pair: Pair<PrivateCallOperation, PrivateCallRequest> = when (action) {
            PrivateCallAction.CREATE -> {
                if (previous != PrivateCallPhase.Idle && previous != PrivateCallPhase.Closed) return null
                val request = PrivateCallRequest.Create(newRequestId(), expected.lexiconVersion)
                if (!PrivateCallWire.validId(request.requestId)) return null
                phase = PrivateCallPhase.CreateUnknown(request)
                PrivateCallOperation.CREATE to request
            }
            PrivateCallAction.LOOKUP_CREATE -> {
                val recovery = previous as? PrivateCallPhase.CreateUnknown ?: return null
                if (recovery.knownCallId != null && !recovery.waitingConfirmed) return null
                // Consume the status proof before dispatch, even if this lookup is cancelled.
                phase = recovery.copy(waitingConfirmed = false)
                PrivateCallOperation.LOOKUP_CREATE to recovery.request
            }
            PrivateCallAction.CHECK, PrivateCallAction.SHARE -> {
                val callId = when (previous) {
                    is PrivateCallPhase.Waiting -> previous.receipt.callId
                    is PrivateCallPhase.CreateUnknown -> if (action == PrivateCallAction.CHECK && previous.knownExpiry != null)
                        previous.knownCallId ?: return null else return null
                    is PrivateCallPhase.StatusOnly -> if (action == PrivateCallAction.CHECK) previous.callId else return null
                    is PrivateCallPhase.Reserved -> if (action == PrivateCallAction.CHECK) previous.callId else return null
                    else -> return null
                }
                PrivateCallOperation.CREATOR_STATUS to PrivateCallRequest.Status(callId)
            }
            PrivateCallAction.CANCEL -> {
                val waiting = previous as? PrivateCallPhase.Waiting ?: return null
                val request = PrivateCallRequest.Cancel(waiting.receipt.callId, newRequestId())
                if (!PrivateCallWire.validId(request.requestId)) return null
                phase = PrivateCallPhase.CancelUnknown(request)
                PrivateCallOperation.CANCEL to request
            }
            PrivateCallAction.LOOKUP_CANCEL -> {
                val recovery = previous as? PrivateCallPhase.CancelUnknown ?: return null
                PrivateCallOperation.LOOKUP_CANCEL to recovery.request
            }
        }
        return Pending(expected, pair.first, pair.second, previous, action == PrivateCallAction.SHARE).also {
            active = it
            busy = true
            revision = Any()
        }
    }

    fun ownsVisit(expected: PrivateCallLease): Boolean =
        lease?.let { sameVisit(it, expected) } == true

    fun isCurrent(pending: Pending): Boolean =
        !authorityBroken && active === pending && lease?.let { sameVisit(it, pending.lease) } == true

    fun abandon(pending: Pending) {
        if (!isCurrent(pending)) return
        if (pending.operation == PrivateCallOperation.CREATOR_STATUS) {
            when (val current = phase) {
                is PrivateCallPhase.Waiting -> phase = PrivateCallPhase.CreateUnknown(current.request, current.receipt.callId, current.receipt.expiresAtMs)
                is PrivateCallPhase.Reserved -> phase = current.copy(confirmed = false)
                is PrivateCallPhase.CreateUnknown -> phase = current.copy(waitingConfirmed = false)
                else -> Unit
            }
        }
        discardPendingCapability()
        active = null
        busy = false
        revision = Any()
    }

    /** Only called in an exact synchronous owner/visit admission. */
    fun finish(pending: Pending, reply: PrivateCallReply?, share: (PrivateChallengeCapability) -> Unit) {
        if (!isCurrent(pending)) return
        active = null
        busy = false
        revision = Any()
        val prior = pending.prior
        if (prior is PrivateCallPhase.Waiting) pending.prior = PrivateCallPhase.CreateUnknown(prior.request, prior.receipt.callId, prior.receipt.expiresAtMs)
        when (pending.operation) {
            PrivateCallOperation.STATUS, PrivateCallOperation.JOIN, PrivateCallOperation.CHECK_JOIN,
            PrivateCallOperation.DECLINE, PrivateCallOperation.CHECK_DECLINE, PrivateCallOperation.START,
            PrivateCallOperation.CHECK_START, PrivateCallOperation.ACCEPT, PrivateCallOperation.LOOKUP_ACCEPT -> return
            PrivateCallOperation.CREATE, PrivateCallOperation.LOOKUP_CREATE -> {
                val request = pending.request as PrivateCallRequest.Create
                phase = when (reply) {
                    is PrivateCallReply.Created -> {
                        val known = prior as? PrivateCallPhase.CreateUnknown
                        if (known?.knownCallId != null && (known.knownCallId != reply.callId || known.knownExpiry != reply.expiresAtMs))
                            known.copy(waitingConfirmed = false) else PrivateCallPhase.Waiting(request, reply, confirmed = pending.operation == PrivateCallOperation.CREATE)
                    }
                    PrivateCallReply.Unavailable -> PrivateCallPhase.Unavailable
                    else -> (prior as? PrivateCallPhase.CreateUnknown)?.copy(waitingConfirmed = false)
                        ?: PrivateCallPhase.CreateUnknown(request)
                }
            }
            PrivateCallOperation.CANCEL, PrivateCallOperation.LOOKUP_CANCEL -> {
                val request = pending.request as PrivateCallRequest.Cancel
                phase = when (reply) {
                    PrivateCallReply.Cancelled -> PrivateCallPhase.Closed
                    PrivateCallReply.Unavailable -> {
                        val waiting = prior as? PrivateCallPhase.Waiting
                        if (waiting != null) PrivateCallPhase.StatusOnly(request.callId, waiting.receipt.expiresAtMs, waiting.request)
                        else PrivateCallPhase.CancelUnknown(request)
                    }
                    else -> PrivateCallPhase.CancelUnknown(request)
                }
            }
            PrivateCallOperation.CREATOR_STATUS -> {
                val request = pending.request as PrivateCallRequest.Status
                val earlier = prior
                phase = when (reply) {
                    PrivateCallReply.Closed -> PrivateCallPhase.Closed
                    is PrivateCallReply.Reserved -> {
                        val previous = earlier as? PrivateCallPhase.Reserved
                        if (previous != null && previous.receipt != reply) PrivateCallPhase.Unavailable
                        else PrivateCallPhase.Reserved(request.callId, reply)
                    }
                    is PrivateCallReply.Waiting -> {
                        when (earlier) {
                            is PrivateCallPhase.Waiting -> if (reply.callId == earlier.receipt.callId &&
                                reply.expiresAtMs == earlier.receipt.expiresAtMs) earlier.copy(confirmed = true)
                                else PrivateCallPhase.CreateUnknown(earlier.request, earlier.receipt.callId, earlier.receipt.expiresAtMs)
                            is PrivateCallPhase.CreateUnknown -> earlier.copy(waitingConfirmed =
                                reply.callId == earlier.knownCallId && reply.expiresAtMs == earlier.knownExpiry)
                            is PrivateCallPhase.StatusOnly -> if (reply.callId == earlier.callId && reply.expiresAtMs == earlier.expiresAtMs)
                                PrivateCallPhase.CreateUnknown(earlier.request, earlier.callId, earlier.expiresAtMs,
                                    waitingConfirmed = true) else earlier
                            else -> PrivateCallPhase.Unavailable // no reopen after reservation
                        }
                    }
                    else -> when (earlier) {
                        is PrivateCallPhase.Waiting -> PrivateCallPhase.CreateUnknown(earlier.request, earlier.receipt.callId, earlier.receipt.expiresAtMs)
                        is PrivateCallPhase.CreateUnknown -> earlier.copy(waitingConfirmed = false)
                        is PrivateCallPhase.Reserved -> earlier.copy(confirmed = false)
                        else -> earlier
                    }
                }
                // A prior create/lookup receipt alone cannot authorize sharing.
                // The explicit status check must confirm the SAME waiting call.
                val confirmed = phase as? PrivateCallPhase.Waiting
                if (pending.share && reply is PrivateCallReply.Waiting && confirmed != null) {
                    share(confirmed.receipt.capability)
                }
            }
        }
    }
}

/** Mounted Hub state outside the lazy row, keeping exact recovery on scroll. */
@Composable
internal fun PrivateCallHubState(
    settings: SettingsRepository,
    owner: PracticeOwnership?,
    frame: PracticePresentation,
    hubVisit: Any,
    lexiconVersion: String,
    hubCurrent: (Any) -> Boolean,
    creatorEpoch: Any?,
    creatorCurrent: (Any) -> Boolean,
    onOpenPrivateMatch: (PrivateMatchLaunch) -> Unit = {},
): PrivateCallPanel {
    val service = LocalPrivateCallService.current
    val activeService by rememberUpdatedState(service)
    val currentHub by rememberUpdatedState(hubCurrent)
    val currentCreator by rememberUpdatedState(creatorCurrent)
    val controller = remember(settings) { PrivateCallController() }
    @Suppress("StateFlowValueCalledInComposition")
    val livePrivateCallFrame = settings.practicePresentation.value
    val rendered = creatorEpoch?.takeIf { currentCreator(it) }?.let {
        privateCallLease(owner, frame, livePrivateCallFrame, hubVisit, lexiconVersion, service, it)
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    fun current(expected: PrivateCallLease): Boolean =
        activeService === expected.service && currentHub(expected.hubVisit) && currentCreator(expected.creatorEpoch) &&
            settings.practicePresentation.value === expected.frame && expected.frame.allows(expected.owner)

    suspend fun admit(expected: PrivateCallLease, action: () -> Unit): Boolean {
        var admitted = false
        settings.withCurrentGeneralLearningOwnership(expected.owner) {
            if (current(expected) && controller.fits(expected)) {
                action()
                admitted = true
            }
        }
        return admitted
    }

    LaunchedEffect(owner, frame, hubVisit, service, lexiconVersion, creatorEpoch) {
        controller.synchronize(rendered?.takeIf { current(it) })
    }
    DisposableEffect(controller, hubVisit) { onDispose { controller.retire() } }

    val renderedRevision = controller.revision
    fun perform(action: PrivateCallAction) {
        val expected = rendered ?: return
        scope.launch {
            var pending: PrivateCallController.Pending? = null
            if (!admit(expected) { pending = controller.begin(expected, action, renderedRevision) }) return@launch
            val request = pending ?: return@launch
            try {
                val bytes = PrivateCallWire.encode(request.operation, request.request) ?: return@launch
                if (!admit(expected) {} || !controller.isCurrent(request)) return@launch
                // Never hold the Settings fence across any service suspension.
                // Future real provider must enforce its own trusted principal.
                var dispatchAdmitted = false
                val response = try {
                    expected.service.exchange(request.operation, bytes) {
                        withMainImmediateOrCurrent {
                            var granted = false
                            admit(expected) {
                                if (!dispatchAdmitted && controller.isCurrent(request)) {
                                    dispatchAdmitted = true
                                    granted = true
                                }
                            }
                            granted
                        }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
                // Minimize raw response lifetime; typed capability has redacted display.
                val reply = response?.let { try { if (dispatchAdmitted) PrivateCallWire.decode(request.operation, it) else null } finally { it.fill(0) } }
                admit(expected) {
                    controller.finish(request, reply) { capability ->
                        val url = AppLinks.canonicalPrivateChallengeUrl(capability, isAdult = true)
                        if (url != null) {
                            sendPrivateCallShare(context, url)
                            // Sender return after sharing must re-verify creatorStatus before token recovery.
                            controller.retire()
                        }
                    }
                }
            } finally { controller.abandon(request) }
        }
    }

    val available = rendered != null && controller.fits(rendered) && current(rendered) &&
        (controller.ownsVisit(rendered) || controller.phase == PrivateCallPhase.Idle)
    val phase = controller.phase as? PrivateCallPhase.Reserved
    val participant = if (available && rendered != null && phase?.confirmed == true) {
        rememberParticipant(phase.receipt, "creator", hubVisit, lexiconVersion, rendered.service, onOpenPrivateMatch) { action ->
            admit(rendered) {
                if (controller.ownsVisit(rendered) && controller.phase === phase && !controller.busy) action()
            }
        }
    } else null
    return PrivateCallPanel(available, controller.phase.display(), controller.busy, participant, ::perform) {
        !controller.busy && (controller.phase == PrivateCallPhase.Idle || controller.phase == PrivateCallPhase.Closed)
    }
}

internal suspend fun <T> withMainImmediateOrCurrent(block: suspend () -> T): T {
    val main = try {
        Dispatchers.Main.immediate.also { it.isDispatchNeeded(kotlin.coroutines.EmptyCoroutineContext) }
    } catch (_: Throwable) {
        null
    }
    return if (main != null) withContext(main) { block() } else block()
}

private fun sendPrivateCallShare(context: Context, url: String) {
    // Explicit Android OS chooser only; no app-owned clipboard/persistence/logs.
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    val chooser = Intent.createChooser(send, null)
    try { context.startActivity(chooser) } catch (_: Exception) { /* no share success claim */ }
}

internal enum class PrivateCallDisplay { IDLE, CREATE_UNKNOWN, KNOWN_CALL_RECOVERY, KNOWN_CALL_LOOKUP, WAITING, WAITING_UNCONFIRMED, STATUS_UNKNOWN, CANCEL_UNKNOWN, RESERVED, RESERVED_UNKNOWN, CLOSED, UNAVAILABLE }

private fun PrivateCallPhase.display(): PrivateCallDisplay = when (this) {
    PrivateCallPhase.Idle -> PrivateCallDisplay.IDLE
    is PrivateCallPhase.CreateUnknown -> when {
        knownCallId == null -> PrivateCallDisplay.CREATE_UNKNOWN
        waitingConfirmed -> PrivateCallDisplay.KNOWN_CALL_LOOKUP
        else -> PrivateCallDisplay.KNOWN_CALL_RECOVERY
    }
    is PrivateCallPhase.Waiting -> if (confirmed) PrivateCallDisplay.WAITING else PrivateCallDisplay.WAITING_UNCONFIRMED
    is PrivateCallPhase.StatusOnly -> PrivateCallDisplay.STATUS_UNKNOWN
    is PrivateCallPhase.CancelUnknown -> PrivateCallDisplay.CANCEL_UNKNOWN
    is PrivateCallPhase.Reserved -> if (confirmed) PrivateCallDisplay.RESERVED else PrivateCallDisplay.RESERVED_UNKNOWN
    PrivateCallPhase.Closed -> PrivateCallDisplay.CLOSED
    PrivateCallPhase.Unavailable -> PrivateCallDisplay.UNAVAILABLE
}

/** Lazy row snapshots carry display enums only, never a capability or raw receipt. */
internal class PrivateCallPanel(
    val available: Boolean,
    val phase: PrivateCallDisplay,
    val busy: Boolean,
    val participant: ParticipantPanel?,
    val perform: (PrivateCallAction) -> Unit,
    val idleNow: () -> Boolean,
)

@Composable
internal fun PrivateCallSection(panel: PrivateCallPanel, compactIdle: Boolean = false) {
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (compactIdle && panel.idleNow() && panel.available) {
                Button(onClick = { panel.perform(PrivateCallAction.CREATE) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.duels_challenge_friend))
                }
                return@Column
            }
            Text(stringResource(R.string.private_call_title), style = MaterialTheme.typography.titleMedium)
            if (!panel.available) {
                Text(stringResource(R.string.private_call_unavailable), style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            Text(stringResource(R.string.private_call_description), style = MaterialTheme.typography.bodySmall)
            if (panel.participant != null) {
                ParticipantControls(panel.participant)
                return@Column
            }
            if (panel.busy) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            fun enabled() = !panel.busy
            when (panel.phase) {
                PrivateCallDisplay.IDLE -> Button(
                    onClick = { panel.perform(PrivateCallAction.CREATE) },
                    enabled = enabled(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.private_call_create))
                }
                PrivateCallDisplay.CREATE_UNKNOWN -> {
                    Text(stringResource(R.string.private_call_create_unknown))
                    Button(
                        onClick = { panel.perform(PrivateCallAction.LOOKUP_CREATE) },
                        enabled = enabled(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.private_call_check_create))
                    }
                }
                PrivateCallDisplay.KNOWN_CALL_RECOVERY, PrivateCallDisplay.KNOWN_CALL_LOOKUP -> {
                    Text(stringResource(if (panel.phase == PrivateCallDisplay.KNOWN_CALL_LOOKUP)
                        R.string.private_call_waiting else R.string.private_call_status_unknown))
                    Button(
                        onClick = { panel.perform(PrivateCallAction.CHECK) },
                        enabled = enabled(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.private_call_check_status))
                    }
                    if (panel.phase == PrivateCallDisplay.KNOWN_CALL_LOOKUP) {
                        Button(
                            onClick = { panel.perform(PrivateCallAction.LOOKUP_CREATE) },
                            enabled = enabled(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.private_call_check_create))
                        }
                    }
                }
                PrivateCallDisplay.WAITING, PrivateCallDisplay.WAITING_UNCONFIRMED -> {
                    Text(stringResource(if (panel.phase == PrivateCallDisplay.WAITING) R.string.private_call_waiting else R.string.private_call_status_unknown))
                    Button(
                        onClick = { panel.perform(PrivateCallAction.SHARE) },
                        enabled = enabled(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.private_call_share))
                    }
                    Button(
                        onClick = { panel.perform(PrivateCallAction.CHECK) },
                        enabled = enabled(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.private_call_check_status))
                    }
                    OutlinedButton(
                        onClick = { panel.perform(PrivateCallAction.CANCEL) },
                        enabled = enabled(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.private_call_cancel))
                    }
                }
                PrivateCallDisplay.STATUS_UNKNOWN -> {
                    Text(stringResource(R.string.private_call_status_unknown))
                    Button(
                        onClick = { panel.perform(PrivateCallAction.CHECK) },
                        enabled = enabled(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.private_call_check_status))
                    }
                }
                PrivateCallDisplay.CANCEL_UNKNOWN -> {
                    Text(stringResource(R.string.private_call_cancel_unknown))
                    Button(
                        onClick = { panel.perform(PrivateCallAction.LOOKUP_CANCEL) },
                        enabled = enabled(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.private_call_check_cancel))
                    }
                }
                PrivateCallDisplay.RESERVED, PrivateCallDisplay.RESERVED_UNKNOWN -> {
                    Text(stringResource(if (panel.phase == PrivateCallDisplay.RESERVED) R.string.private_call_reserved else R.string.private_call_status_unknown))
                    Button(
                        onClick = { panel.perform(PrivateCallAction.CHECK) },
                        enabled = enabled(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.private_call_check_status))
                    }
                }
                PrivateCallDisplay.CLOSED -> {
                    Text(stringResource(R.string.private_call_closed))
                    Button(
                        onClick = { panel.perform(PrivateCallAction.CREATE) },
                        enabled = enabled(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.private_call_create))
                    }
                }
                PrivateCallDisplay.UNAVAILABLE -> Text(stringResource(R.string.private_call_unavailable))
            }
        }
    }
}

/** Process-local, one invitation per rendered visit. A lost response is lookup-only. */
internal class Invitation(val version: String) {
    private val requestId = UUID.randomUUID().toString()
    private var token: PrivateChallengeCapability? = null
    private var retired = false
    var busy by mutableStateOf(false)
        private set
    var result by mutableStateOf<PrivateCallReply?>(null)
        private set
    var revision by mutableStateOf(Any())
        private set

    fun retire() {
        retired = true
        token = null
        result = PrivateCallReply.Unavailable
        busy = false
        revision = Any()
    }

    suspend fun submit(rendered: Any, service: PrivateCallService, take: () -> PrivateChallengeCapability?,
                       admit: suspend (() -> Unit) -> Unit) {
        if (retired) return
        val attempt = Any()
        var operation = PrivateCallOperation.ACCEPT
        admit {
            if (!retired && !busy && revision === rendered && (result == null || result == PrivateCallReply.Unknown)) {
                if (result == null) token = take() else operation = PrivateCallOperation.LOOKUP_ACCEPT
                if (token == null) retire() else {
                    revision = attempt
                    busy = true
                    result = PrivateCallReply.Unknown
                }
            }
        }
        if (retired || revision !== attempt) return
        var dispatched = false
        try {
            val body = PrivateCallWire.acceptance(token ?: return, requestId, version) ?: return
            val bytes = try {
                service.exchange(operation, body) {
                    withMainImmediateOrCurrent {
                        var allowed = false
                        admit {
                            if (!retired && revision === attempt && busy && !dispatched) {
                                dispatched = true
                                allowed = true
                            }
                        }
                        allowed
                    }
                }
            } finally { body.fill(0) }
            val reply = try { if (dispatched) PrivateCallWire.decode(operation, bytes) else null }
                finally { bytes.fill(0) }
            admit {
                if (!retired && revision === attempt && reply != null) {
                    result = reply
                    if (reply != PrivateCallReply.Unknown) token = null
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) {
            // No transport error text or blind second acceptance.
        } finally {
            if (revision === attempt) {
                busy = false
                revision = Any()
            }
        }
    }
}

internal class InvitationPanel(val reply: PrivateCallReply?, val busy: Boolean,
                               val participant: ParticipantPanel? = null, val dismiss: (() -> Unit)? = null,
                               val click: () -> Unit)

@Composable
internal fun rememberInvitation(
    ingress: PrivateCallIngress<PrivateCallMountedOwner>?, owner: PrivateCallMountedOwner?,
    route: Any, userData: UserDataRepository, visit: Any, version: String,
    onOpenPrivateMatch: (PrivateMatchLaunch) -> Unit = {},
    current: (PrivateCallMountedOwner) -> Boolean,
): InvitationPanel? {
    if (ingress == null || owner == null) return null
    val preview = ingress.destinationPreview.collectAsStateWithLifecycle().value ?: return null
    if (preview.offer.owner !== owner || preview.destination !== route) return null
    val service = LocalPrivateCallService.current
    val liveService by rememberUpdatedState(service)
    val live by rememberUpdatedState(current)
    val state = remember(preview, visit, version, service) { Invitation(version) }
    val scope = rememberCoroutineScope()
    DisposableEffect(state) {
        onDispose {
            state.retire()
            ingress.discardPreview(preview)
        }
    }
    if (service == null || !current(owner) || !PrivateCallWire.validId(version)) {
        // Only an unsubmitted preview may be dismissed; never hide an unknown acceptance.
        val dismiss: (() -> Unit)? = if (state.result == null && !state.busy) {
            { if (state.result == null && !state.busy) ingress.discardPreview(preview) }
        } else null
        return InvitationPanel(PrivateCallReply.Unavailable, false, dismiss = dismiss) {}
    }
    val revision = state.revision
    val reservation = state.result as? PrivateCallReply.Reserved
    val participant = if (reservation != null) {
        rememberParticipant(reservation, "acceptor", visit, version, service, onOpenPrivateMatch) { action ->
            userData.withCurrentLearnOwnerReceipt(owner.receipt) {
                if (liveService === service && live(owner) && ingress.previewFor(owner, route) === preview &&
                    state.result === reservation && !state.busy) action()
            }
        }
    } else null
    return InvitationPanel(state.result, state.busy, participant) {
        scope.launch {
            state.submit(revision, service, { ingress.claimForAcceptance(preview, owner, route) }) { action ->
                userData.withCurrentLearnOwnerReceipt(owner.receipt) {
                    if (liveService === service && live(owner) && ingress.previewFor(owner, route) === preview) action()
                }
            }
        }
    }
}

@Composable
internal fun InvitationSection(panel: InvitationPanel) {
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.private_call_title), style = MaterialTheme.typography.titleMedium)
            when (panel.reply) {
                null -> {
                    Text(stringResource(R.string.invitation_terms))
                    Button(onClick = panel.click) { Text(stringResource(R.string.invitation_accept)) }
                }
                PrivateCallReply.Unknown -> {
                    if (panel.busy) CircularProgressIndicator() else {
                        Text(stringResource(R.string.private_call_status_unknown))
                        Button(onClick = panel.click) { Text(stringResource(R.string.invitation_lookup)) }
                    }
                }
                PrivateCallReply.Taken -> Text(stringResource(R.string.invitation_taken))
                is PrivateCallReply.Reserved -> panel.participant?.let { ParticipantControls(it) }
                else -> {
                    Text(stringResource(R.string.private_call_unavailable))
                    panel.dismiss?.let { dismiss ->
                        Button(onClick = dismiss) { Text(stringResource(R.string.cancel)) }
                    }
                }
            }
        }
    }
}

/** A pending mutation is consumed before transport. Only its exact lookup can follow
 * an ambiguous acknowledgement. A ready receipt requires a new status observation. */
internal class ParticipantSession(private val newRequestId: () -> String = { UUID.randomUUID().toString() }) {
    private class Binding(
        val matchId: String,
        val generation: Long,
        val slot: String,
        val version: String,
        val service: PrivateCallService,
    )

    private var binding: Binding? = null
    private var pending: Pair<PrivateCallOperation, String?>? = null
    private var observed = -1L
    private var countdown: Pair<Long, Long>? = null
    private var retired = false
    var revision by mutableStateOf(Any())
        private set
    var reply by mutableStateOf<ParticipantReply?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun retire() {
        retired = true
        busy = false
        revision = Any()
    }

    private fun matchesBinding(r: PrivateCallReply.Reserved, slot: String, version: String, service: PrivateCallService): Boolean {
        val b = binding ?: return true
        return b.matchId == r.matchId && b.generation == r.generation && b.slot == slot &&
            b.version == version && b.service === service
    }

    fun actions(): List<PrivateCallOperation> {
        if (retired || busy || reply == ParticipantReply.Closed || reply is ParticipantReply.Started) return emptyList()
        pending?.let { return listOf(it.first) }
        val status = reply as? ParticipantReply.Status
        return buildList {
            add(PrivateCallOperation.STATUS)
            if (status != null) {
                if (!status.ready) add(PrivateCallOperation.JOIN)
                if (status.countdown != null) add(PrivateCallOperation.START)
                add(PrivateCallOperation.DECLINE)
            } else if (reply == ParticipantReply.Unknown) add(PrivateCallOperation.CHECK_START)
        }
    }

    suspend fun send(rendered: Any, op: PrivateCallOperation, r: PrivateCallReply.Reserved, slot: String,
                     version: String, service: PrivateCallService, admit: suspend (() -> Unit) -> Unit) {
        if (retired) return
        val attempt = Any()
        admit {
            if (!retired && revision === rendered && op in actions()) {
                if (!matchesBinding(r, slot, version, service)) {
                    retire()
                    return@admit
                }
                if (binding == null) binding = Binding(r.matchId, r.generation, slot, version, service)
                val nextPending = when (op) {
                    PrivateCallOperation.JOIN -> {
                        val reqId = newRequestId()
                        if (!PrivateCallWire.validId(reqId)) return@admit
                        PrivateCallOperation.CHECK_JOIN to reqId
                    }
                    PrivateCallOperation.DECLINE -> {
                        val reqId = newRequestId()
                        if (!PrivateCallWire.validId(reqId)) return@admit
                        PrivateCallOperation.CHECK_DECLINE to reqId
                    }
                    PrivateCallOperation.START -> PrivateCallOperation.CHECK_START to null
                    else -> pending
                }
                pending = nextPending
                busy = true
                reply = ParticipantReply.Unknown
                revision = attempt
            }
        }
        if (retired || revision !== attempt) return
        var dispatched = false
        try {
            val body = PrivateCallWire.participantBody(r, pending?.second) ?: return
            val bytes = service.exchange(op, body) {
                withMainImmediateOrCurrent {
                    var allowed = false
                    admit {
                        if (!retired && revision === attempt && !dispatched) {
                            allowed = true
                            dispatched = true
                        }
                    }
                    allowed
                }
            }
            val result = PrivateCallWire.participantReply(op, bytes, r, slot, version) ?: return
            admit {
                if (!retired && dispatched && revision === attempt && result != ParticipantReply.Unknown) {
                    val window = countdown
                    if (result is ParticipantReply.Status) {
                        if (result.observed < observed || window != null &&
                            (result.countdown != window.first || result.expires != window.second)) return@admit
                        observed = result.observed
                        if (result.countdown != null && result.expires != null) countdown = result.countdown to result.expires
                    }
                    if (result is ParticipantReply.Started && window != null &&
                        result.started !in window.first until window.second) return@admit
                    pending = null
                    reply = result
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Retain lookup only.
        } finally {
            if (revision === attempt) {
                busy = false
                revision = Any()
            }
        }
    }
}

internal class ParticipantPanel(
    val reply: ParticipantReply?,
    val busy: Boolean,
    val actions: List<PrivateCallOperation>,
    val click: (PrivateCallOperation) -> Unit,
    val startedMatch: PrivateMatchLaunch? = null,
    val onOpenMatch: (PrivateMatchLaunch) -> Unit = {},
)

@Composable
private fun rememberParticipant(
    r: PrivateCallReply.Reserved,
    slot: String,
    visit: Any,
    version: String,
    service: PrivateCallService,
    onOpenPrivateMatch: (PrivateMatchLaunch) -> Unit = {},
    admit: suspend (() -> Unit) -> Unit,
): ParticipantPanel {
    val session = remember(r, slot, visit, version, service) { ParticipantSession() }
    DisposableEffect(session) { onDispose { session.retire() } }
    val scope = rememberCoroutineScope()
    val revision = session.revision
    val startedMatch = if (session.reply is ParticipantReply.Started) {
        remember(r.matchId, r.generation, slot, version, visit, session.reply) {
            PrivateMatchLaunch(r.matchId, r.generation, slot, version, visit)
        }
    } else null
    return ParticipantPanel(
        reply = session.reply,
        busy = session.busy,
        actions = session.actions(),
        click = { op -> scope.launch { session.send(revision, op, r, slot, version, service, admit) } },
        startedMatch = startedMatch,
        onOpenMatch = onOpenPrivateMatch,
    )
}

@Composable
private fun ParticipantControls(panel: ParticipantPanel) {
    if (panel.busy) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        return
    }
    val matchService = LocalPrivateMatchService.current
    val launch = panel.startedMatch
    if (panel.reply is ParticipantReply.Started && launch != null && matchService != null) {
        Button(onClick = { panel.onOpenMatch(launch) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.private_match_open))
        }
        return
    }
    Text(stringResource(when (val value = panel.reply) {
        ParticipantReply.Closed -> R.string.private_call_closed
        is ParticipantReply.Started -> R.string.participant_history
        ParticipantReply.Unknown, ParticipantReply.Unavailable -> R.string.private_call_status_unknown
        is ParticipantReply.Status -> when {
            value.countdown != null -> R.string.participant_both
            value.ready -> R.string.participant_wait
            else -> R.string.private_call_reserved
        }
        else -> R.string.private_call_reserved
    }))
    for (op in panel.actions) {
        val label = stringResource(when (op) {
            PrivateCallOperation.JOIN -> R.string.participant_join
            PrivateCallOperation.DECLINE -> R.string.participant_decline
            PrivateCallOperation.START -> R.string.participant_start
            PrivateCallOperation.CHECK_START -> R.string.participant_lookup
            else -> R.string.private_call_check_status
        })
        if (op == PrivateCallOperation.DECLINE) {
            OutlinedButton(onClick = { panel.click(op) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
        } else {
            Button(onClick = { panel.click(op) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
        }
    }
}
