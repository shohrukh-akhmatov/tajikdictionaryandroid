package com.shohlabs.langlearn.ui

import com.shohlabs.langlearn.core.PrivateChallengeCapability
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Exact previously mounted, locally registered learner observation. Not a
 * backend principal, eligibility, claim or match receipt. Identity is referential. */
internal class PrivateCallMountedOwner(
    val receipt: LearnOwnerReceipt,
    val frame: PracticePresentation,
    val rootVisit: Any,
)

/** Activity-instance only. All methods are used on the main thread. The raw
 * capability never enters a route, LaunchRequest, Bundle, Saveable or log. */
internal class PrivateCallIngress<O : Any>(private val nowMs: () -> Long) {
    companion object { const val OFFER_LIFETIME_MS = 60_000L }

    private class Observation<O : Any>(val owner: O, val route: Any)

    internal class ColdOffer internal constructor(
        internal val generation: Any,
        internal val deadlineMs: Long,
    ) {
        override fun toString() = "PrivateCallColdOffer([redacted])"
    }

    internal class Offer<O : Any> internal constructor(
        internal val owner: O, internal val originRoute: Any,
        internal val generation: Any, internal val deadlineMs: Long,
    ) {
        override fun toString() = "PrivateCallOffer([redacted])"
    }

    internal class Preview<O : Any> internal constructor(
        internal val offer: Offer<O>,
    ) {
        internal var destination: Any? = null
        internal var navigating = false
        override fun toString() = "PrivateCallPreview([redacted])"
    }

    private var observed: Observation<O>? = null
    // A creator callback is valid only for the exact surface epoch that it rendered.
    private val _creatorEpoch = MutableStateFlow<Any>(Any())
    val creatorEpoch: StateFlow<Any> = _creatorEpoch
    private fun retireCreator() { _creatorEpoch.value = Any() }
    private var creatorObservationActive = false
    private fun setCreatorObservation(active: Boolean) {
        if (creatorObservationActive != active) retireCreator()
        creatorObservationActive = active
    }

    fun canCreatorAct(expected: Any, owner: O, route: Any): Boolean =
        _creatorEpoch.value === expected && _foreground.value && creatorObservationActive && observed?.owner === owner && observed?.route === route &&
            _coldOffer.value == null && _offer.value == null && preview == null && claimed == null && heldCapability == null

    private val incoming = MutableStateFlow<Preview<O>?>(null)
    val destinationPreview: StateFlow<Preview<O>?> = incoming
    private var preview: Preview<O>?
        get() = incoming.value
        set(value) {
            if (incoming.value !== value) retireCreator()
            incoming.value = value
        }
    private var heldCapability: PrivateChallengeCapability? = null
    private val _coldOffer = MutableStateFlow<ColdOffer?>(null)
    val coldOffer: StateFlow<ColdOffer?> = _coldOffer
    private var coldCapability: PrivateChallengeCapability? = null
    private var coldBound = false
    private val _offer = MutableStateFlow<Offer<O>?>(null)
    val offer: StateFlow<Offer<O>?> = _offer
    private val _foreground = MutableStateFlow(false)
    val foreground: StateFlow<Boolean> = _foreground

    fun resume() {
        if (!_foreground.value) retireCreator()
        _foreground.value = true
    }

    fun pause() {
        setCreatorObservation(false)
        _foreground.value = false
        // A subsequent onNewIntent may be delivered while merely paused. Keep
        // only the prior exact owner observation, not an earlier bearer.
        clearIncoming()
    }

    fun stop() {
        pause()
        observed = null
    }

    fun competingIntent() { clearIncoming() }

    private fun clearColdOffer() {
        if (_coldOffer.value != null || coldCapability != null) retireCreator()
        _coldOffer.value = null
        coldCapability = null
    }

    private fun clearIncoming() {
        retireCreator()
        clearColdOffer()
        _offer.value = null
        preview = null
        claimed = null
        heldCapability = null
    }

    fun observe(owner: O?, route: Any?, canObserve: Boolean) {
        val old = observed
        if (owner == null || route == null) {
            setCreatorObservation(false)
            if (old != null) {
                observed = null
                clearIncoming()
            } else {
                _offer.value = null
                preview = null
                claimed = null
                heldCapability = null
                _coldOffer.value?.let { cold ->
                    if (nowMs() >= cold.deadlineMs) clearColdOffer()
                }
            }
            return
        }
        if (old != null && (old.owner !== owner || old.route !== route)) {
            _offer.value = null
            clearColdOffer()
            val p = preview
            if (p == null || p.offer.owner !== owner || p.destination !== route) {
                clearIncoming()
            }
            observed = null
        }
        if (_foreground.value && canObserve) {
            if (observed?.owner !== owner || observed?.route !== route) retireCreator()
            observed = Observation(owner, route)
            setCreatorObservation(true)
        } else setCreatorObservation(false)
    }

    /** Process-only single-slot unbound cold offer captured before startup/owner
     * resolution. Never persisted, logged, or bound without simultaneous proofs. */
    fun receiveCold(capability: PrivateChallengeCapability): ColdOffer? {
        if (_foreground.value || _offer.value != null || preview != null ||
            claimed != null || _coldOffer.value != null || observed != null
        ) return null
        val now = nowMs()
        val deadline = if (now <= Long.MAX_VALUE - OFFER_LIFETIME_MS) now + OFFER_LIFETIME_MS else Long.MAX_VALUE
        coldBound = false
        coldCapability = capability
        retireCreator()
        return ColdOffer(Any(), deadline).also { _coldOffer.value = it }
    }

    /** Bind an unbound cold offer ONCE only when ALL proofs hold simultaneously.
     * Produces a standard neutral Offer requiring separate explicit Open + Accept. */
    fun bindColdOffer(
        owner: O?,
        route: Any?,
        startupResolved: Boolean,
        adultRegistered: Boolean,
        noCompetingModal: Boolean,
    ): Offer<O>? {
        val cold = _coldOffer.value ?: return null
        val cap = coldCapability ?: run { clearColdOffer(); return null }
        if (nowMs() >= cold.deadlineMs) {
            clearColdOffer()
            return null
        }
        if (startupResolved && (!adultRegistered || !noCompetingModal)) {
            clearColdOffer()
            return null
        }
        if (!_foreground.value || !startupResolved || !adultRegistered || !noCompetingModal ||
            owner == null || route == null || observed?.owner !== owner || observed?.route !== route ||
            _offer.value != null || preview != null || claimed != null || coldBound
        ) return null
        coldBound = true
        clearColdOffer()
        heldCapability = cap
        return Offer(owner, route, cold.generation, cold.deadlineMs).also { _offer.value = it }
    }

    fun retireObservation() {
        setCreatorObservation(false)
        observed = null
        clearIncoming()
    }

    /** Android delivers onNewIntent while paused. This is opaque custody of a
     * public URI fragment, not binding/accepting a challenge. Unknown prior
     * owner/cold/stopped routes deliberately fail closed instead of reminting. */
    fun receive(capability: PrivateChallengeCapability): Offer<O>? {
        clearIncoming()
        if (_foreground.value) return null // actual onNewIntent must be unresumed
        val old = observed ?: return null
        val now = nowMs()
        val deadline = if (now <= Long.MAX_VALUE - OFFER_LIFETIME_MS) now + OFFER_LIFETIME_MS else Long.MAX_VALUE
        heldCapability = capability
        return Offer(old.owner, old.route, Any(), deadline).also { _offer.value = it }
    }

    fun canOffer(expected: Offer<O>, owner: O, route: Any): Boolean =
        _foreground.value && _offer.value === expected && heldCapability != null && expected.owner === owner &&
            expected.originRoute === route && observed?.owner === owner &&
            observed?.route === route && nowMs() < expected.deadlineMs

    fun dismiss(expected: Offer<O>) {
        if (_offer.value === expected) clearIncoming()
    }

    /** Called only inside the actual owner admission at an explicit current tap. */
    fun consume(expected: Offer<O>, owner: O, route: Any): Preview<O>? {
        if (!canOffer(expected, owner, route)) return null
        _offer.value = null
        return Preview(expected).also { preview = it }
    }

    fun beginDestination(expected: Preview<O>, currentOwner: O, route: Any): Boolean {
        if (!_foreground.value || preview !== expected || expected.offer.owner !== currentOwner ||
            expected.offer.originRoute !== route || observed?.owner !== currentOwner ||
            observed?.route !== route || expected.navigating || expected.destination != null ||
            nowMs() >= expected.offer.deadlineMs
        ) return false
        expected.navigating = true
        return true
    }

    /** The actual NavController listener invalidates arbitrary route departures.
     * Only the single explicit local navigation can hand off to generic Duels. */
    fun routeChanged(route: Any?, isPlainDuels: Boolean) {
        val old = observed
        if (old?.route !== route) {
            setCreatorObservation(false)
            if (old != null) retireCreator()
            observed = null
            _offer.value = null
        }
        val p = preview ?: run { if (_offer.value == null) heldCapability = null; return }
        if (p.navigating && isPlainDuels && route != null && nowMs() < p.offer.deadlineMs) {
            p.destination = route
            p.navigating = false
        } else if (p.destination !== route) clearIncoming()
    }

    fun finishDestination(expected: Preview<O>, route: Any?, isPlainDuels: Boolean): Boolean {
        if (preview !== expected) return false
        if (expected.navigating) routeChanged(route, isPlainDuels)
        val valid = preview === expected && expected.destination === route && isPlainDuels &&
            route != null && nowMs() < expected.offer.deadlineMs
        if (!valid) clearIncoming()
        return valid
    }

    fun discardPreview(expected: Preview<O>) {
        if (preview === expected) clearIncoming()
    }

    fun previewFor(owner: O, route: Any): Preview<O>? = preview?.takeIf {
        _foreground.value && it.offer.owner === owner && it.destination === route &&
            observed?.owner === owner && observed?.route === route && nowMs() < it.offer.deadlineMs
    }

    private var claimed: Preview<O>? = null

    /** Transfer custody once, keeping the original route revocation and expiry checks. */
    fun claimForAcceptance(expected: Preview<O>, owner: O, route: Any): PrivateChallengeCapability? {
        if (previewFor(owner, route) !== expected || claimed === expected) return null
        val capability = heldCapability ?: return null
        heldCapability = null
        claimed = expected
        return capability
    }

    /** Consume a preview without retaining the destination (test-only).
     * Requires the already-admitted destination and original owner; no claim. */
    fun takePreview(expected: Preview<O>, owner: O, route: Any): PrivateChallengeCapability? {
        if (!_foreground.value || preview !== expected || expected.offer.owner !== owner ||
            expected.destination !== route || observed?.owner !== owner || observed?.route !== route ||
            nowMs() >= expected.offer.deadlineMs
        ) return null
        val capability = heldCapability ?: return null
        clearIncoming()
        return capability
    }

    fun expire(generation: Any) {
        val cold = _coldOffer.value?.takeIf { it.generation === generation }
        if (cold != null && nowMs() >= cold.deadlineMs) {
            clearColdOffer()
            return
        }
        val deadline = _offer.value?.takeIf { it.generation === generation }?.deadlineMs
            ?: preview?.offer?.takeIf { it.generation === generation }?.deadlineMs
        if (deadline != null && nowMs() >= deadline) clearIncoming()
    }
}

internal fun privateCallOpenLabel(language: String): String = when (language) {
    "ru" -> "Открыть личный вызов"
    "tg" -> "Кушодани даъвати хусусӣ"
    "uz" -> "Shaxsiy chaqiruvni ochish"
    else -> "Open private challenge"
}
