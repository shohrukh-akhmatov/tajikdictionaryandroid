package com.shohlabs.langlearn.ui.duels

import com.shohlabs.langlearn.core.json.MiniJson
import com.shohlabs.langlearn.data.cloud.FirebaseAuthSession
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import java.io.StringReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Frozen by the future trusted, registered owner provider. Not an authority mint. */
internal data class RankedQueuePrincipal(val uid: String, val ownerEpoch: String, val installId: String)

/** A single authenticated callable exchange. Implementations must re-admit at dispatch and receipt. */
internal interface RankedQueueTransport {
    val principal: RankedQueuePrincipal
    fun current(): Boolean
    suspend fun exchange(fields: Map<String, Any>, admits: suspend () -> Boolean): String?
}

/** Existing secure callable transport; deliberately never constructed by app navigation yet. */
internal class FirebaseRankedQueueTransport(
    override val principal: RankedQueuePrincipal,
    private val originalOwnerCurrent: () -> Boolean,
) : RankedQueueTransport {
    override fun current(): Boolean =
        FirebaseAuthSession.trustedMountedUid() == principal.uid &&
            FirebaseAuthSession.trustedOwnerEpoch() == principal.ownerEpoch && originalOwnerCurrent()

    override suspend fun exchange(fields: Map<String, Any>, admits: suspend () -> Boolean): String? =
        SupabaseSyncClient.postRankedQueueCommand(principal.uid, principal.ownerEpoch, fields) {
            withContext(Dispatchers.Main.immediate) { current() && admits() }
        }
}

internal sealed interface RankedServerReceipt {
    val ticket: String
    val expiresAtMs: Long
    data class Queued(override val ticket: String, override val expiresAtMs: Long) : RankedServerReceipt
    data class Terminal(override val ticket: String, override val expiresAtMs: Long, val status: String) : RankedServerReceipt
    data class Reservation(
        override val ticket: String, override val expiresAtMs: Long, val reservationId: String,
        val yourReady: Boolean, val opponentReady: Boolean, val opponentAlias: String,
        val startAuthorized: Boolean,
    ) : RankedServerReceipt
}

internal object RankedQueueWire {
    private val generation = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
    private val id = Regex("[A-Za-z0-9._:-]{1,128}")
    private const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L
    private fun identifier(value: String): Boolean = id.matches(value) && value != "." && value != ".." &&
        !(value.startsWith("__") && value.endsWith("__"))

    fun enqueue(principal: RankedQueuePrincipal, key: RankedQueueKey): Map<String, Any>? {
        if (!identifier(principal.uid) || !identifier(principal.installId) ||
            principal.ownerEpoch.isBlank() || !generation.matches(key.generation) ||
            key.language != "en" || key.topicFilter.isNotEmpty() ||
            key.timerPolicy != "per_turn_30s" ||
            key.matchFormat !in setOf("classic", "escalating", "three_lives") ||
            key.championship) return null
        // Only the current casual EN/30s materializer contract is eligible.
        // Longer timers and championship are held, not guessed by this client.
        // Local generation is the idempotent OPERATION ID, not a server ticket generation.
        return mapOf("action" to "enqueue", "installId" to principal.installId, "opId" to key.generation,
            "language" to "en", "timerPolicy" to key.timerPolicy, "matchFormat" to key.matchFormat,
            "championship" to key.championship)
    }

    fun action(principal: RankedQueuePrincipal, name: String, ticket: String, reservation: String? = null): Map<String, Any>? {
        if (!identifier(principal.installId) || !generation.matches(ticket)) return null
        val fields = mapOf("action" to name, "installId" to principal.installId, "ticketGeneration" to ticket)
        return when (name) {
            "status", "cancel" -> fields.takeIf { reservation == null }
            "preview", "ready", "decline" -> if (reservation != null && generation.matches(reservation))
                fields + ("reservationId" to reservation) else null
            else -> null
        }
    }

    /** Exact Firebase callable envelope and flat response shape. No lossy JSONObject
     * normalization, duplicate keys, coerced booleans/numbers, nested server fields,
     * arbitrary IDs, or conversion of an error/unknown response into a success. */
    fun decode(raw: String): RankedServerReceipt? {
        if (raw.length > 4096 || raw.toByteArray(Charsets.UTF_8).size > 4096) return null
        return runCatching {
            val scan = MiniJson.Scanner(StringReader(raw), strict = true)
            scan.expect('{')
            require(scan.parseString() == "result")
            scan.expect(':')
            scan.expect('{')
            val fields = linkedMapOf<String, Any?>()
            if (!scan.tryConsume('}')) {
                do {
                    val name = scan.parseString()
                    require(name !in fields && fields.size < 8)
                    scan.expect(':')
                    scan.skipWhitespace()
                    require(scan.peek() != '{'.code && scan.peek() != '['.code)
                    fields[name] = scan.parseValue()
                } while (scan.tryConsume(','))
                scan.expect('}')
            }
            scan.expect('}')
            scan.skipWhitespace()
            require(scan.peek() == -1)
            val status = fields["status"] as? String ?: return null
            val ticket = (fields["ticketGeneration"] as? String)?.takeIf(generation::matches) ?: return null
            val expiry = (fields["expiresAtMs"] as? Long)?.takeIf { it in 1..MAX_SAFE_INTEGER } ?: return null
            val base = setOf("status", "ticketGeneration", "expiresAtMs")
            when (status) {
                "queued" -> if (fields.keys == base) RankedServerReceipt.Queued(ticket, expiry) else null
                "cancelled", "declined" -> if (fields.keys == base) RankedServerReceipt.Terminal(ticket, expiry, status) else null
                "reservation", "both_ready" -> {
                    if (fields.keys != base + setOf("reservationId", "yourReady", "opponentReady", "opponentAlias", "startAuthorized")) return null
                    val reservation = (fields["reservationId"] as? String)?.takeIf { generation.matches(it) && it != ticket } ?: return null
                    val your = fields["yourReady"] as? Boolean ?: return null
                    val other = fields["opponentReady"] as? Boolean ?: return null
                    val start = fields["startAuthorized"] as? Boolean ?: return null
                    val alias = fields["opponentAlias"] as? String ?: return null
                    if (alias.length !in 2..16 || !alias.matches(Regex("[\\p{L}\\p{N} _-]+")) ||
                        (status == "both_ready") != (your && other) || (start && status != "both_ready")) return null
                    RankedServerReceipt.Reservation(ticket, expiry, reservation, your, other, alias, start)
                }
                else -> null
            }
        }.getOrNull()
    }
}

/** Concrete one-operation adapter, unmounted until the registered transport,
 * durable lookup-by-opId and explicit reservation/live-room UX are available.
 * The current backend does not return a materialized match. Never fabricate one.
 * No background polling, automatic re-enqueue, or automatic ready. */
internal class FirebaseRankedQueueService(private val transport: RankedQueueTransport) : RankedQueueService {
    private val principal = transport.principal
    private val gate = Mutex()
    private class Entry(val key: RankedQueueKey) {
        var ticket: String? = null
        var ticketExpiry: Long? = null
        var reservation: RankedServerReceipt.Reservation? = null
        var preview: RankedServerReceipt.Reservation? = null
    }
    private var retained: Entry? = null

    private fun current(admits: () -> Boolean): Boolean =
        transport.principal === principal && transport.current() && admits()

    private suspend fun call(fields: Map<String, Any>, admits: () -> Boolean): RankedServerReceipt? {
        if (!current(admits)) return null
        currentCoroutineContext().ensureActive()
        val response = try { transport.exchange(fields) { current(admits) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        currentCoroutineContext().ensureActive()
        if (!current(admits)) return null
        return response?.let(RankedQueueWire::decode)
    }

    private fun admitReceipt(entry: Entry, value: RankedServerReceipt): Boolean {
        if (entry.ticket != null && entry.ticket != value.ticket) return false
        if (value !is RankedServerReceipt.Reservation && entry.ticketExpiry != null &&
            entry.ticketExpiry != value.expiresAtMs) return false
        val previous = entry.reservation
        if (previous != null && value is RankedServerReceipt.Queued) return false
        if (previous != null && value is RankedServerReceipt.Terminal && value.status != "declined") return false
        if (previous != null && value is RankedServerReceipt.Reservation &&
            (previous.reservationId != value.reservationId || previous.expiresAtMs != value.expiresAtMs ||
                previous.opponentAlias != value.opponentAlias || (previous.yourReady && !value.yourReady) ||
                (previous.opponentReady && !value.opponentReady))) return false
        entry.ticket = value.ticket
        if (value is RankedServerReceipt.Reservation) entry.reservation = value
        else entry.ticketExpiry = value.expiresAtMs
        return true
    }

    private fun reply(entry: Entry, value: RankedServerReceipt?): RankedQueueReply {
        if (value == null || !admitReceipt(entry, value)) return RankedQueueReply.Unconfirmed
        return when (value) {
            is RankedServerReceipt.Queued -> RankedQueueReply.Waiting(entry.key)
            is RankedServerReceipt.Terminal -> {
                retained = null
                RankedQueueReply.Cleared(entry.key)
            }
            // Reservation/both_ready is not the live room expected by the existing UI.
            is RankedServerReceipt.Reservation -> RankedQueueReply.Unconfirmed
        }
    }

    override suspend fun enqueue(key: RankedQueueKey, admits: () -> Boolean): RankedQueueReply = gate.withLock {
        if (retained != null || !current(admits)) return@withLock RankedQueueReply.Unconfirmed
        val fields = RankedQueueWire.enqueue(principal, key) ?: return@withLock RankedQueueReply.Unconfirmed
        val entry = Entry(key)
        // Freeze before dispatch: an unknown ACK cannot authorize replacement.
        retained = entry
        reply(entry, call(fields, admits))
    }

    override suspend fun observe(key: RankedQueueKey, admits: () -> Boolean): RankedQueueReply =
        knownAction(key, "status", admits)

    override suspend fun cancel(key: RankedQueueKey, admits: () -> Boolean): RankedQueueReply =
        knownAction(key, "cancel", admits)

    // Recover only by exact known ticket cancellation. A missing generation is
    // not absence; a retry of enqueue could create a new queue after Stop.
    override suspend fun recover(key: RankedQueueKey, admits: () -> Boolean): RankedQueueReply =
        knownAction(key, "cancel", admits)

    private suspend fun knownAction(key: RankedQueueKey, action: String, admits: () -> Boolean): RankedQueueReply =
        gate.withLock {
            if (!current(admits)) return@withLock RankedQueueReply.Unconfirmed
            val entry = retained?.takeIf { it.key == key } ?: return@withLock RankedQueueReply.Unconfirmed
            val ticket = entry.ticket ?: return@withLock RankedQueueReply.Unconfirmed
            val fields = RankedQueueWire.action(principal, action, ticket) ?: return@withLock RankedQueueReply.Unconfirmed
            entry.preview = null
            val value = call(fields, admits)
            if (action == "cancel" && value !is RankedServerReceipt.Terminal) return@withLock RankedQueueReply.Unconfirmed
            reply(entry, value)
        }

    /** Separate explicit decline for the retained exact reservation; cancellation
     * can still use the exact ticket even if the reservation was not rendered. */
    suspend fun declineExplicitly(key: RankedQueueKey, admits: () -> Boolean): RankedQueueReply = gate.withLock {
        if (!current(admits)) return@withLock RankedQueueReply.Unconfirmed
        val entry = retained?.takeIf { it.key == key } ?: return@withLock RankedQueueReply.Unconfirmed
        val reservation = entry.reservation ?: return@withLock RankedQueueReply.Unconfirmed
        entry.preview = null
        val fields = RankedQueueWire.action(principal, "decline", reservation.ticket, reservation.reservationId)
            ?: return@withLock RankedQueueReply.Unconfirmed
        val value = call(fields, admits) as? RankedServerReceipt.Terminal ?: return@withLock RankedQueueReply.Unconfirmed
        if (value.status != "declined") return@withLock RankedQueueReply.Unconfirmed
        reply(entry, value)
    }

    /** Caller must present this exact fresh preview, then obtain a separate explicit Ready tap. */
    suspend fun previewReservation(key: RankedQueueKey, admits: () -> Boolean): RankedServerReceipt.Reservation? =
        gate.withLock {
            if (!current(admits)) return@withLock null
            val entry = retained?.takeIf { it.key == key } ?: return@withLock null
            val reservation = entry.reservation ?: return@withLock null
            entry.preview = null
            val fields = RankedQueueWire.action(principal, "preview", reservation.ticket, reservation.reservationId)
                ?: return@withLock null
            val value = call(fields, admits) as? RankedServerReceipt.Reservation ?: return@withLock null
            if (!admitReceipt(entry, value)) return@withLock null
            entry.preview = value
            value
        }

    suspend fun readyExplicitly(key: RankedQueueKey, preview: RankedServerReceipt.Reservation,
        admits: () -> Boolean): RankedServerReceipt.Reservation? = gate.withLock {
        if (!current(admits)) return@withLock null
        val entry = retained?.takeIf { it.key == key && it.preview === preview } ?: return@withLock null
        entry.preview = null // consume one explicit tap, including ambiguous dispatch
        if (preview.yourReady) return@withLock null
        val fields = RankedQueueWire.action(principal, "ready", preview.ticket, preview.reservationId)
            ?: return@withLock null
        val value = call(fields, admits) as? RankedServerReceipt.Reservation ?: return@withLock null
        if (!value.yourReady || !admitReceipt(entry, value)) return@withLock null
        value
    }
}
