package com.shohlabs.langlearn.ui.duels

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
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
)

internal fun privateCallLease(owner: PracticeOwnership?, frame: PracticePresentation, currentFrame: PracticePresentation,
                              hubVisit: Any, lexiconVersion: String, service: PrivateCallService?): PrivateCallLease? {
    if (owner == null || !owner.registered || owner.kind != ProfileKind.ADULT || frame !== currentFrame ||
        !frame.allows(owner) || service == null || !PrivateCallWire.validId(lexiconVersion)) return null
    return PrivateCallLease(owner, frame, hubVisit, lexiconVersion, service)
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
    private var lease: PrivateCallLease? = null
    private var original: PrivateCallLease? = null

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
        sameAuthority(a, b) && a.frame === b.frame && a.hubVisit === b.hubVisit

    fun fits(next: PrivateCallLease): Boolean = original?.let { sameAuthority(it, next) } ?: true

    fun synchronize(next: PrivateCallLease?) {
        val current = lease
        if (current != null && (next == null || !sameVisit(current, next))) retire()
        val first = original
        if (next != null && first != null && !sameAuthority(first, next)) {
            // Do not remint across profile/mode/restore or provider replacement.
            phase = PrivateCallPhase.Unavailable
            lease = null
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
        if (revision !== renderedRevision) return null
        synchronize(expected)
        if (revision !== renderedRevision) return null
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

    fun isCurrent(pending: Pending): Boolean =
        active === pending && lease?.let { sameVisit(it, pending.lease) } == true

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
): PrivateCallPanel {
    val service = LocalPrivateCallService.current
    val activeService by rememberUpdatedState(service)
    val currentHub by rememberUpdatedState(hubCurrent)
    val controller = remember(settings) { PrivateCallController() }
    val rendered = privateCallLease(owner, frame, settings.practicePresentation.value, hubVisit, lexiconVersion, service)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    fun current(expected: PrivateCallLease): Boolean =
        activeService === expected.service && currentHub(expected.hubVisit) &&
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

    LaunchedEffect(owner, frame, hubVisit, service, lexiconVersion) {
        controller.synchronize(rendered?.takeIf { current(it) })
    }
    DisposableEffect(controller) { onDispose { controller.retire() } }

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
                        withContext(Dispatchers.Main.immediate) {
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
                        if (url != null) sendPrivateCallShare(context, url)
                    }
                }
            } finally { controller.abandon(request) }
        }
    }

    val available = rendered != null && controller.fits(rendered) && current(rendered)
    return PrivateCallPanel(available, controller.phase.display(), controller.busy, ::perform)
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
    val perform: (PrivateCallAction) -> Unit,
)

@Composable
internal fun PrivateCallSection(panel: PrivateCallPanel) {
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.private_call_title), style = MaterialTheme.typography.titleMedium)
            if (!panel.available) {
                Text(stringResource(R.string.private_call_unavailable), style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            Text(stringResource(R.string.private_call_description), style = MaterialTheme.typography.bodySmall)
            if (panel.busy) CircularProgressIndicator()
            fun enabled() = !panel.busy
            when (panel.phase) {
                PrivateCallDisplay.IDLE -> Button(onClick = { panel.perform(PrivateCallAction.CREATE) }, enabled = enabled()) {
                    Text(stringResource(R.string.private_call_create))
                }
                PrivateCallDisplay.CREATE_UNKNOWN -> {
                    Text(stringResource(R.string.private_call_create_unknown))
                    Button(onClick = { panel.perform(PrivateCallAction.LOOKUP_CREATE) }, enabled = enabled()) {
                        Text(stringResource(R.string.private_call_check_create))
                    }
                }
                PrivateCallDisplay.KNOWN_CALL_RECOVERY, PrivateCallDisplay.KNOWN_CALL_LOOKUP -> {
                    Text(stringResource(if (panel.phase == PrivateCallDisplay.KNOWN_CALL_LOOKUP)
                        R.string.private_call_waiting else R.string.private_call_status_unknown))
                    Button(onClick = { panel.perform(PrivateCallAction.CHECK) }, enabled = enabled()) {
                        Text(stringResource(R.string.private_call_check_status))
                    }
                    if (panel.phase == PrivateCallDisplay.KNOWN_CALL_LOOKUP) {
                        Button(onClick = { panel.perform(PrivateCallAction.LOOKUP_CREATE) }, enabled = enabled()) {
                            Text(stringResource(R.string.private_call_check_create))
                        }
                    }
                }
                PrivateCallDisplay.WAITING, PrivateCallDisplay.WAITING_UNCONFIRMED -> {
                    Text(stringResource(if (panel.phase == PrivateCallDisplay.WAITING) R.string.private_call_waiting else R.string.private_call_status_unknown))
                    Button(onClick = { panel.perform(PrivateCallAction.SHARE) }, enabled = enabled()) {
                        Text(stringResource(R.string.private_call_share))
                    }
                    Button(onClick = { panel.perform(PrivateCallAction.CHECK) }, enabled = enabled()) {
                        Text(stringResource(R.string.private_call_check_status))
                    }
                    Button(onClick = { panel.perform(PrivateCallAction.CANCEL) }, enabled = enabled()) {
                        Text(stringResource(R.string.private_call_cancel))
                    }
                }
                PrivateCallDisplay.STATUS_UNKNOWN -> {
                    Text(stringResource(R.string.private_call_status_unknown))
                    Button(onClick = { panel.perform(PrivateCallAction.CHECK) }, enabled = enabled()) {
                        Text(stringResource(R.string.private_call_check_status))
                    }
                }
                PrivateCallDisplay.CANCEL_UNKNOWN -> {
                    Text(stringResource(R.string.private_call_cancel_unknown))
                    Button(onClick = { panel.perform(PrivateCallAction.LOOKUP_CANCEL) }, enabled = enabled()) {
                        Text(stringResource(R.string.private_call_check_cancel))
                    }
                }
                PrivateCallDisplay.RESERVED, PrivateCallDisplay.RESERVED_UNKNOWN -> {
                    Text(stringResource(if (panel.phase == PrivateCallDisplay.RESERVED) R.string.private_call_reserved else R.string.private_call_status_unknown))
                    Button(onClick = { panel.perform(PrivateCallAction.CHECK) }, enabled = enabled()) {
                        Text(stringResource(R.string.private_call_check_status))
                    }
                }
                PrivateCallDisplay.CLOSED -> {
                    Text(stringResource(R.string.private_call_closed))
                    Button(onClick = { panel.perform(PrivateCallAction.CREATE) }, enabled = enabled()) {
                        Text(stringResource(R.string.private_call_create))
                    }
                }
                PrivateCallDisplay.UNAVAILABLE -> Text(stringResource(R.string.private_call_unavailable))
            }
        }
    }
}
