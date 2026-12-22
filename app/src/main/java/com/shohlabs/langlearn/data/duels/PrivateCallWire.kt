package com.shohlabs.langlearn.data.duels

import com.shohlabs.langlearn.core.PrivateChallengeCapability

/** Private creator transport seam only. No default implementation or provider selector. */
internal enum class PrivateCallOperation(val wireName: String) {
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
    data object Cancelled : PrivateCallReply
    data object Closed : PrivateCallReply
    data object Unavailable : PrivateCallReply
    data object Unknown : PrivateCallReply
}

/** Exact bounded flat ASCII JSON for the creator-only trusted private-call wire. */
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

    private sealed interface Value {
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
                val value = if (i < input.length && input[i] == '"') Value.Text(string() ?: return null) else {
                    val start = i
                    while (i < input.length && input[i] in '0'..'9') i++
                    if (start == i) return null
                    Value.Number(input.substring(start, i))
                }
                fields[key] = value
                if (fields.size > 5) return null
                if (take('}')) { ws(); return fields.takeIf { i == input.length } }
                if (!take(',')) return null
            }
        }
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
            "reserved" -> if (operation == PrivateCallOperation.CREATOR_STATUS && exact("matchId", "generation", "readyDeadlineMs"))
                PrivateCallReply.Reserved(id("matchId") ?: return null, uint("generation") ?: return null,
                    uint("readyDeadlineMs") ?: return null) else null
            "cancelled" -> if (operation in setOf(PrivateCallOperation.CANCEL, PrivateCallOperation.LOOKUP_CANCEL) && exact())
                PrivateCallReply.Cancelled else null
            "closed" -> if (operation == PrivateCallOperation.CREATOR_STATUS && exact()) PrivateCallReply.Closed else null
            "unavailable" -> if (operation in setOf(PrivateCallOperation.CREATE, PrivateCallOperation.CANCEL) && exact())
                PrivateCallReply.Unavailable else null
            "unknown" -> if (operation in setOf(PrivateCallOperation.LOOKUP_CREATE, PrivateCallOperation.LOOKUP_CANCEL, PrivateCallOperation.CREATOR_STATUS) && exact())
                PrivateCallReply.Unknown else null
            else -> null
        }
    }
}
