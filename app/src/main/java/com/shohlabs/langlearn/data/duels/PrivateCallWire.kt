package com.shohlabs.langlearn.data.duels

import com.shohlabs.langlearn.core.PrivateChallengeCapability

/** Private challenge transport seam only. No default implementation or provider selector. */
internal enum class PrivateCallOperation(val wireName: String) {
    STATUS("reservationStatus"),
    JOIN("join"),
    CHECK_JOIN("lookupJoinReceipt"),
    DECLINE("decline"),
    CHECK_DECLINE("lookupDeclineReceipt"),
    START("startForParticipant"),
    CHECK_START("lookupParticipantStartReceipt"),
    ACCEPT("accept"),
    LOOKUP_ACCEPT("lookupAcceptReceipt"),
    CREATE("create"),
    LOOKUP_CREATE("lookupCreateReceipt"),
    CREATOR_STATUS("creatorStatus"),
    CANCEL("cancel"),
    LOOKUP_CANCEL("lookupCancelReceipt"),
}

internal sealed interface PrivateCallRequest {
    data class Create(val requestId: String, val lexiconVersion: String) : PrivateCallRequest
    data class Status(val callId: String) : PrivateCallRequest
    data class Cancel(val callId: String, val requestId: String) : PrivateCallRequest
}

/**
 * Future trusted provider must authenticate the real account/lease/foreground
 * independently, not treat the local learner receipt or these IDs as authority.
 * The callback is a fresh local dispatch check, not server authentication.
 * No production provider is installed by this source candidate. A returned
 * response byte array is transferred to the caller, which clears that copy.
 */
internal interface PrivateCallService {
    suspend fun exchange(
        operation: PrivateCallOperation,
        request: ByteArray,
        currentLocalAdmission: suspend () -> Boolean,
    ): ByteArray
}

internal sealed interface PrivateCallReply {
    data class Created(val callId: String, val capability: PrivateChallengeCapability, val expiresAtMs: Long) : PrivateCallReply {
        override fun toString() = "Created([redacted])"
    }
    data class Waiting(val callId: String, val expiresAtMs: Long) : PrivateCallReply
    data class Reserved(val matchId: String, val generation: Long, val readyDeadlineMs: Long) : PrivateCallReply
    data object Taken : PrivateCallReply
    data object Cancelled : PrivateCallReply
    data object Closed : PrivateCallReply
    data object Unavailable : PrivateCallReply
    data object Unknown : PrivateCallReply
}

/** Exact bounded flat ASCII JSON for the trusted private-call wire. */
internal object PrivateCallWire {
    private val idSyntax = Regex("[A-Za-z0-9._:-]{1,128}")
    private val uintSyntax = Regex("0|[1-9][0-9]{0,15}")
    private const val MAX_SAFE = 9_007_199_254_740_991L
    private const val MAX_REPLY_BYTES = 4096

    fun validId(value: String): Boolean = idSyntax.matches(value)

    fun encode(operation: PrivateCallOperation, request: PrivateCallRequest): ByteArray? {
        val text = when (request) {
            is PrivateCallRequest.Create -> {
                if (operation !in setOf(PrivateCallOperation.CREATE, PrivateCallOperation.LOOKUP_CREATE) ||
                    !validId(request.requestId) || !validId(request.lexiconVersion)) return null
                """{"requestId":"${request.requestId}","lexiconVersion":"${request.lexiconVersion}"}"""
            }
            is PrivateCallRequest.Status -> {
                if (operation != PrivateCallOperation.CREATOR_STATUS || !validId(request.callId)) return null
                """{"callId":"${request.callId}"}"""
            }
            is PrivateCallRequest.Cancel -> {
                if (operation !in setOf(PrivateCallOperation.CANCEL, PrivateCallOperation.LOOKUP_CANCEL) ||
                    !validId(request.callId) || !validId(request.requestId)) return null
                """{"callId":"${request.callId}","requestId":"${request.requestId}"}"""
            }
        }
        return text.toByteArray(Charsets.US_ASCII)
    }

    fun acceptance(capability: PrivateChallengeCapability, requestId: String, lexicon: String): ByteArray? {
        if (!validId(requestId) || !validId(lexicon)) return null
        return """{"token":"${capability.wireValue()}","requestId":"$requestId","lexiconVersion":"$lexicon"}"""
            .toByteArray(Charsets.US_ASCII)
    }

    private sealed interface Value {
        data class Flag(val value: Boolean) : Value
        data class Text(val text: String) : Value
        data class Number(val lexeme: String) : Value
    }

    // Backend DTO fields are all plain ASCII identifiers, status or unsigned
    // integers. Reject duplicate keys, escapes, nested values and trailing
    // input rather than allow a coercing/general JSON parser to reinterpret.
    private class Parser(private val input: String) {
        private var i = 0
        private fun ws() { while (i < input.length && input[i] in " \t\r\n") i++ }
        private fun take(ch: Char): Boolean { ws(); if (i >= input.length || input[i] != ch) return false; i++; return true }
        private fun string(): String? {
            if (!take('"')) return null
            val start = i
            while (i < input.length && input[i] != '"') {
                if (input[i] == '\\' || input[i].code !in 32..126) return null
                i++
            }
            if (i == input.length) return null
            return input.substring(start, i++)
        }
        fun parse(): Map<String, Value>? {
            if (!take('{')) return null
            val fields = mutableMapOf<String, Value>()
            while (true) {
                val key = string() ?: return null
                if (fields.containsKey(key) || !take(':')) return null
                ws()
                val value = if (input.startsWith("true", i)) {
                    i += 4
                    Value.Flag(true)
                } else if (input.startsWith("false", i)) {
                    i += 5
                    Value.Flag(false)
                } else if (i < input.length && input[i] == '"') Value.Text(string() ?: return null) else {
                    val start = i
                    while (i < input.length && input[i] in '0'..'9') i++
                    if (start == i) return null
                    Value.Number(input.substring(start, i))
                }
                fields[key] = value
                if (fields.size > 13) return null
                if (take('}')) { ws(); return fields.takeIf { i == input.length } }
                if (!take(',')) return null
            }
        }
    }

    sealed interface ParticipantReply {
        data class Status(val ready: Boolean, val otherReady: Boolean, val observed: Long,
                          val countdown: Long? = null, val expires: Long? = null) : ParticipantReply
        // Historical start only. Never use this receipt for a current turn or clock.
        data class Started(val firstSlot: String, val letter: Char, val started: Long, val deadline: Long) : ParticipantReply
        data object Closed : ParticipantReply
        data object Ready : ParticipantReply
        data object Unknown : ParticipantReply
        data object Unavailable : ParticipantReply
    }

    fun participantBody(r: PrivateCallReply.Reserved, requestId: String?): ByteArray? {
        if (!validId(r.matchId) || r.generation !in 0..MAX_SAFE || requestId != null && !validId(requestId)) return null
        val suffix = if (requestId == null) "" else ""","requestId":"$requestId""""
        return """{"matchId":"${r.matchId}","generation":${r.generation}$suffix}""".toByteArray(Charsets.US_ASCII)
    }

    fun participantReply(op: PrivateCallOperation, bytes: ByteArray, r: PrivateCallReply.Reserved,
                         slot: String, lexicon: String): ParticipantReply? {
        if (bytes.size !in 1..MAX_REPLY_BYTES || bytes.any { it.toInt() !in 0..127 } ||
            slot !in setOf("creator", "acceptor") || !validId(lexicon)) return null
        val f = Parser(bytes.toString(Charsets.US_ASCII)).parse() ?: return null
        fun str(k: String) = (f[k] as? Value.Text)?.text
        fun num(k: String) = (f[k] as? Value.Number)?.lexeme?.takeIf(uintSyntax::matches)
            ?.toLongOrNull()?.takeIf { it in 0..MAX_SAFE }
        val status = str("status") ?: return null
        if (f.size == 1) return when (op) {
            PrivateCallOperation.STATUS -> when (status) {
                "closed" -> ParticipantReply.Closed
                "unknown" -> ParticipantReply.Unknown
                else -> null
            }
            PrivateCallOperation.CHECK_JOIN, PrivateCallOperation.CHECK_DECLINE, PrivateCallOperation.CHECK_START ->
                when {
                    status == "unknown" -> ParticipantReply.Unknown
                    op == PrivateCallOperation.CHECK_DECLINE && status == "declined" -> ParticipantReply.Closed
                    else -> null
                }
            PrivateCallOperation.JOIN, PrivateCallOperation.DECLINE, PrivateCallOperation.START -> when {
                status == "unavailable" -> ParticipantReply.Unavailable
                op == PrivateCallOperation.DECLINE && status == "declined" -> ParticipantReply.Closed
                else -> null
            }
            else -> null
        }
        if (str("matchId") != r.matchId || num("generation") != r.generation) return null
        if (op == PrivateCallOperation.JOIN || op == PrivateCallOperation.CHECK_JOIN) {
            return if (f.size == 3 && status == "ready") ParticipantReply.Ready else null
        }
        if (str("participantSlot") != slot) return null
        if (op == PrivateCallOperation.STATUS) {
            val ready = (f["selfReady"] as? Value.Flag)?.value ?: return null
            val other = (f["otherReady"] as? Value.Flag)?.value ?: return null
            val observed = num("observedAtMs") ?: return null
            if (num("readyDeadlineMs") != r.readyDeadlineMs) return null
            if (status == "reserved" && f.size == 8 && !(ready && other) && observed < r.readyDeadlineMs)
                return ParticipantReply.Status(ready, other, observed)
            val countdown = num("countdownDeadlineMs") ?: return null
            val expiry = num("reservationExpiresAtMs") ?: return null
            if (status == "countdown" && f.size == 10 && ready && other && expiry - countdown in 1L..30_000L &&
                countdown - observed <= 10_000L && observed < expiry)
                return ParticipantReply.Status(true, true, observed, countdown, expiry)
            return null
        }
        if (op != PrivateCallOperation.START && op != PrivateCallOperation.CHECK_START) return null
        val first = str("firstSlot") ?: return null
        val letter = str("firstLetter")?.singleOrNull() ?: return null
        val started = num("startedAtMs") ?: return null
        val deadline = num("deadlineMs") ?: return null
        val turnDurationMs = num("turnDurationMs") ?: return null
        if (f.size != 13 || status != "started" || first !in setOf("creator", "acceptor") || letter !in 'A'..'Z' ||
            turnDurationMs !in PrivateMatchWire.ALLOWED_TURN_DURATIONS_MS ||
            deadline - started != turnDurationMs || str("language") != "en" ||
            str("format") != "classic" || str("timing") != "fixed-live" || str("lexiconVersion") != lexicon) return null
        return ParticipantReply.Started(first, letter, started, deadline)
    }

    fun decode(operation: PrivateCallOperation, bytes: ByteArray): PrivateCallReply? {
        if (bytes.isEmpty() || bytes.size > MAX_REPLY_BYTES || bytes.any { it.toInt() !in 0..127 }) return null
        val fields = Parser(bytes.toString(Charsets.US_ASCII)).parse() ?: return null
        fun text(key: String) = (fields[key] as? Value.Text)?.text
        fun id(key: String) = text(key)?.takeIf(::validId)
        fun uint(key: String) = (fields[key] as? Value.Number)?.lexeme
            ?.takeIf(uintSyntax::matches)?.toLongOrNull()?.takeIf { it in 0..MAX_SAFE }
        fun exact(vararg names: String) = fields.keys == setOf("status", *names)
        return when (text("status")) {
            "waiting" -> when (operation) {
                PrivateCallOperation.CREATE, PrivateCallOperation.LOOKUP_CREATE -> {
                    if (!exact("callId", "token", "expiresAtMs")) return null
                    PrivateCallReply.Created(id("callId") ?: return null,
                        PrivateChallengeCapability.parse(text("token") ?: return null) ?: return null,
                        uint("expiresAtMs") ?: return null)
                }
                PrivateCallOperation.CREATOR_STATUS -> {
                    if (!exact("callId", "expiresAtMs")) return null
                    PrivateCallReply.Waiting(id("callId") ?: return null, uint("expiresAtMs") ?: return null)
                }
                else -> null
            }
            "taken" -> if (operation == PrivateCallOperation.ACCEPT && exact()) PrivateCallReply.Taken else null
            "reserved" -> if (operation in setOf(PrivateCallOperation.CREATOR_STATUS,
                PrivateCallOperation.ACCEPT, PrivateCallOperation.LOOKUP_ACCEPT) && exact("matchId", "generation", "readyDeadlineMs"))
                PrivateCallReply.Reserved(id("matchId") ?: return null, uint("generation") ?: return null,
                    uint("readyDeadlineMs") ?: return null) else null
            "cancelled" -> if (operation in setOf(PrivateCallOperation.CANCEL, PrivateCallOperation.LOOKUP_CANCEL) && exact())
                PrivateCallReply.Cancelled else null
            "closed" -> if (operation == PrivateCallOperation.CREATOR_STATUS && exact()) PrivateCallReply.Closed else null
            "unavailable" -> if (operation in setOf(PrivateCallOperation.CREATE, PrivateCallOperation.CANCEL, PrivateCallOperation.ACCEPT) && exact())
                PrivateCallReply.Unavailable else null
            "unknown" -> if (operation in setOf(PrivateCallOperation.LOOKUP_CREATE, PrivateCallOperation.LOOKUP_CANCEL, PrivateCallOperation.CREATOR_STATUS, PrivateCallOperation.LOOKUP_ACCEPT) && exact())
                PrivateCallReply.Unknown else null
            else -> null
        }
    }
}
