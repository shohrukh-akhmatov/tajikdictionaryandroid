package com.shohlabs.langlearn.data.duels

/** Dedicated transport seam for A3 live private match gameplay. No default implementation or Supabase fallback. */
internal enum class PrivateMatchOperation(val wireName: String) {
    CURRENT_MATCH("currentMatch"),
    SUBMIT_MOVE("submitMove"),
    LOOKUP_MOVE_RECEIPT("lookupMoveReceipt"),
    SETTLE_TIMEOUT("settleTimeout"),
    LOOKUP_TIMEOUT_RECEIPT("lookupTimeoutReceipt"),
}

internal interface PrivateMatchService {
    suspend fun exchange(
        operation: PrivateMatchOperation,
        request: ByteArray,
        currentLocalAdmission: suspend () -> Boolean,
    ): ByteArray
}

internal sealed interface PrivateMatchRequest {
    val matchId: String
    val generation: Long

    data class CurrentMatch(
        override val matchId: String,
        override val generation: Long,
        val afterTurn: Long,
    ) : PrivateMatchRequest

    data class SubmitMove(
        override val matchId: String,
        override val generation: Long,
        val expectedTurn: Long,
        val opId: String,
        val wordId: String,
        val lexiconVersion: String,
    ) : PrivateMatchRequest

    data class SettleTimeout(
        override val matchId: String,
        override val generation: Long,
        val expectedTurn: Long,
    ) : PrivateMatchRequest
}

internal enum class PrivateMatchRejectReason(val wireName: String) {
    OPERATION_CONFLICT("operation_conflict"),
    NOT_CURRENT_TURN("not_current_turn"),
    TURN_CLOSED("turn_closed"),
    LEXICON_VERSION("lexicon_version"),
    WORD_NOT_PUBLISHED("word_not_published"),
    WORD_NOT_ELIGIBLE("word_not_eligible"),
    NOT_TIMED_OUT("not_timed_out");

    companion object {
        private val byWire = entries.associateBy { it.wireName }
        fun fromWire(value: String): PrivateMatchRejectReason? = byWire[value]
    }
}

internal data class PrivateMatchEvent(
    val expectedTurn: Long,
    val wordId: String,
    val moverSlot: String,
    val nextLetter: Char,
)

internal data class PrivateMatchSnapshot(
    val settled: Boolean,
    val matchId: String,
    val generation: Long,
    val participantSlot: String,
    val currentSlot: String,
    val turn: Long,
    val requiredLetter: Char,
    val deadlineMs: Long,
    val observedAtMs: Long,
    val lexiconVersion: String,
    val fromTurn: Long,
    val nextCursor: Long,
    val events: List<PrivateMatchEvent>,
    val winnerSlot: String? = null,
    val timedOutSlot: String? = null,
    val reason: String? = null,
)

internal sealed interface PrivateMatchReply {
    data class Match(val snapshot: PrivateMatchSnapshot) : PrivateMatchReply

    data class MoveAccepted(
        val matchId: String,
        val generation: Long,
        val expectedTurn: Long,
        val opId: String,
        val wordId: String,
        val lexiconVersion: String,
        val nextTurn: Long,
        val nextSlot: String,
        val nextLetter: Char,
    ) : PrivateMatchReply

    data class TimeoutSettled(
        val matchId: String,
        val generation: Long,
        val expectedTurn: Long,
        val winnerSlot: String,
        val timedOutSlot: String,
    ) : PrivateMatchReply

    data class Rejected(val reason: PrivateMatchRejectReason) : PrivateMatchReply
    data object Unavailable : PrivateMatchReply
    data object Unknown : PrivateMatchReply
}

/** Exact bounded ASCII flat-JSON codec matching private-challenge-gameplay-wire-fixture.json. */
internal object PrivateMatchWire {
    val ALLOWED_TURN_DURATIONS_MS = setOf(30_000L, 45_000L, 60_000L)
    const val TURN_DURATION_MS = 30_000L
    const val TIMEOUT_GRACE_MS = 750L
    const val MAX_EVENTS_PER_PAGE = 32
    const val MAX_PAGE_BYTES = 16_384
    const val MAX_SAFE = 9_007_199_254_740_991L

    private val idSyntax = Regex("[A-Za-z0-9._:-]{1,128}")
    private val uintSyntax = Regex("0|[1-9][0-9]{0,15}")
    private val validSlots = setOf("creator", "acceptor")
    private val moveRejectReasons = setOf(
        PrivateMatchRejectReason.OPERATION_CONFLICT,
        PrivateMatchRejectReason.NOT_CURRENT_TURN,
        PrivateMatchRejectReason.TURN_CLOSED,
        PrivateMatchRejectReason.LEXICON_VERSION,
        PrivateMatchRejectReason.WORD_NOT_PUBLISHED,
        PrivateMatchRejectReason.WORD_NOT_ELIGIBLE,
    )
    private val activeMatchKeys = setOf(
        "status", "matchId", "generation", "participantSlot", "currentSlot",
        "turn", "requiredLetter", "deadlineMs", "observedAtMs", "lexiconVersion",
        "language", "format", "timing", "turnDurationMs", "fromTurn", "nextCursor", "events",
    )
    private val settledMatchKeys = activeMatchKeys + setOf("winnerSlot", "timedOutSlot", "reason")
    private val eventKeys = setOf("expectedTurn", "wordId", "moverSlot", "nextLetter")
    private val acceptedMoveKeys = setOf(
        "status", "matchId", "generation", "expectedTurn", "opId",
        "wordId", "lexiconVersion", "nextTurn", "nextSlot", "nextLetter",
    )
    private val settledTimeoutKeys = setOf(
        "status", "reason", "matchId", "generation", "expectedTurn", "winnerSlot", "timedOutSlot",
    )

    fun validId(value: String): Boolean = idSyntax.matches(value)
    fun validSlot(value: String): Boolean = value in validSlots

    fun encode(operation: PrivateMatchOperation, request: PrivateMatchRequest): ByteArray? {
        if (!validId(request.matchId) || request.generation !in 0..MAX_SAFE) return null
        val text = when (request) {
            is PrivateMatchRequest.CurrentMatch -> {
                if (operation != PrivateMatchOperation.CURRENT_MATCH || request.afterTurn !in 0..MAX_SAFE) return null
                """{"matchId":"${request.matchId}","generation":${request.generation},"afterTurn":${request.afterTurn}}"""
            }
            is PrivateMatchRequest.SubmitMove -> {
                if (operation != PrivateMatchOperation.SUBMIT_MOVE &&
                    operation != PrivateMatchOperation.LOOKUP_MOVE_RECEIPT
                ) return null
                if (request.expectedTurn !in 0..MAX_SAFE || !validId(request.opId) ||
                    !validId(request.wordId) || !validId(request.lexiconVersion)
                ) return null
                """{"matchId":"${request.matchId}","generation":${request.generation},"expectedTurn":${request.expectedTurn},"opId":"${request.opId}","wordId":"${request.wordId}","lexiconVersion":"${request.lexiconVersion}"}"""
            }
            is PrivateMatchRequest.SettleTimeout -> {
                if (operation != PrivateMatchOperation.SETTLE_TIMEOUT &&
                    operation != PrivateMatchOperation.LOOKUP_TIMEOUT_RECEIPT
                ) return null
                if (request.expectedTurn !in 0..MAX_SAFE) return null
                """{"matchId":"${request.matchId}","generation":${request.generation},"expectedTurn":${request.expectedTurn}}"""
            }
        }
        return text.toByteArray(Charsets.US_ASCII)
    }

    private sealed interface Value {
        data class Text(val text: String) : Value
        data class Number(val lexeme: String) : Value
        data class Objects(val items: List<Map<String, Value>>) : Value
    }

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

        private fun number(): String? {
            ws()
            val start = i
            while (i < input.length && input[i] in '0'..'9') i++
            if (start == i) return null
            return input.substring(start, i)
        }

        private fun parseObject(maxFields: Int, allowEventsArray: Boolean): Map<String, Value>? {
            if (!take('{')) return null
            val fields = mutableMapOf<String, Value>()
            ws()
            if (i < input.length && input[i] == '}') return null // empty object invalid in all DTOs
            while (true) {
                val key = string() ?: return null
                if (fields.containsKey(key) || !take(':')) return null
                ws()
                val value = when {
                    i < input.length && input[i] == '"' -> Value.Text(string() ?: return null)
                    allowEventsArray && key == "events" && i < input.length && input[i] == '[' -> {
                        Value.Objects(parseEventsArray() ?: return null)
                    }
                    else -> Value.Number(number() ?: return null)
                }
                fields[key] = value
                if (fields.size > maxFields) return null
                if (take('}')) return fields
                if (!take(',')) return null
            }
        }

        private fun parseEventsArray(): List<Map<String, Value>>? {
            if (!take('[')) return null
            val items = mutableListOf<Map<String, Value>>()
            ws()
            if (take(']')) return items
            while (true) {
                if (items.size >= MAX_EVENTS_PER_PAGE) return null
                items.add(parseObject(maxFields = 4, allowEventsArray = false) ?: return null)
                if (take(']')) return items
                if (!take(',')) return null
            }
        }

        fun parseRoot(): Map<String, Value>? {
            val obj = parseObject(maxFields = 20, allowEventsArray = true) ?: return null
            ws()
            return obj.takeIf { i == input.length }
        }
    }

    private fun Map<String, Value>.str(key: String): String? = (this[key] as? Value.Text)?.text
    private fun Map<String, Value>.id(key: String): String? = str(key)?.takeIf(PrivateMatchWire::validId)
    private fun Map<String, Value>.uint(key: String): Long? =
        (this[key] as? Value.Number)?.lexeme?.takeIf(uintSyntax::matches)?.toLongOrNull()?.takeIf { it in 0..MAX_SAFE }
    private fun Map<String, Value>.letter(key: String): Char? = str(key)?.singleOrNull()?.takeIf { it in 'A'..'Z' }

    fun decode(
        operation: PrivateMatchOperation,
        bytes: ByteArray,
        request: PrivateMatchRequest,
        expectedSlot: String,
        expectedLexiconVersion: String,
    ): PrivateMatchReply? {
        if (bytes.size !in 1..MAX_PAGE_BYTES || bytes.any { it.toInt() !in 0..127 } ||
            !validSlot(expectedSlot) || !validId(expectedLexiconVersion)
        ) return null
        val fields = Parser(bytes.toString(Charsets.US_ASCII)).parseRoot() ?: return null
        val status = fields.str("status") ?: return null
        return when (operation) {
            PrivateMatchOperation.CURRENT_MATCH -> {
                val req = request as? PrivateMatchRequest.CurrentMatch ?: return null
                decodeCurrentMatch(fields, status, req, expectedSlot, expectedLexiconVersion)
            }
            PrivateMatchOperation.SUBMIT_MOVE, PrivateMatchOperation.LOOKUP_MOVE_RECEIPT -> {
                val req = request as? PrivateMatchRequest.SubmitMove ?: return null
                decodeMoveReply(operation, fields, status, req, expectedSlot, expectedLexiconVersion)
            }
            PrivateMatchOperation.SETTLE_TIMEOUT, PrivateMatchOperation.LOOKUP_TIMEOUT_RECEIPT -> {
                val req = request as? PrivateMatchRequest.SettleTimeout ?: return null
                decodeTimeoutReply(operation, fields, status, req)
            }
        }
    }

    private fun decodeCurrentMatch(
        f: Map<String, Value>,
        status: String,
        req: PrivateMatchRequest.CurrentMatch,
        expectedSlot: String,
        expectedLexiconVersion: String,
    ): PrivateMatchReply? {
        if (status == "unknown") return if (f.keys == setOf("status")) PrivateMatchReply.Unknown else null
        val settled = when (status) {
            "active" -> {
                if (f.keys != activeMatchKeys) return null
                false
            }
            "settled" -> {
                if (f.keys != settledMatchKeys) return null
                true
            }
            else -> return null
        }
        val matchId = f.id("matchId") ?: return null
        val generation = f.uint("generation") ?: return null
        val participantSlot = f.str("participantSlot") ?: return null
        val currentSlot = f.str("currentSlot") ?: return null
        val turn = f.uint("turn") ?: return null
        val requiredLetter = f.letter("requiredLetter") ?: return null
        val deadlineMs = f.uint("deadlineMs") ?: return null
        val observedAtMs = f.uint("observedAtMs") ?: return null
        val lexiconVersion = f.id("lexiconVersion") ?: return null
        val fromTurn = f.uint("fromTurn") ?: return null
        val nextCursor = f.uint("nextCursor") ?: return null
        val rawEvents = (f["events"] as? Value.Objects)?.items ?: return null

        if (matchId != req.matchId || generation != req.generation) return null
        if (participantSlot != expectedSlot || !validSlot(currentSlot)) return null
        if (lexiconVersion != expectedLexiconVersion) return null
        val turnDurationMs = f.uint("turnDurationMs") ?: return null
        if (f.str("language") != "en" || f.str("format") != "classic" ||
            f.str("timing") != "fixed-live" || turnDurationMs !in ALLOWED_TURN_DURATIONS_MS
        ) return null
        // Reject impossible future deadlines (> observedAtMs + turnDurationMs) without Long overflow.
        if (deadlineMs > observedAtMs && deadlineMs - observedAtMs > turnDurationMs) return null
        // Validate strict history contiguity and page bounds.
        if (fromTurn != req.afterTurn || rawEvents.size > MAX_EVENTS_PER_PAGE) return null
        if (fromTurn > MAX_SAFE - rawEvents.size || nextCursor != fromTurn + rawEvents.size || nextCursor > turn) return null

        val events = ArrayList<PrivateMatchEvent>(rawEvents.size)
        for ((idx, item) in rawEvents.withIndex()) {
            if (item.keys != eventKeys) return null
            val evTurn = item.uint("expectedTurn") ?: return null
            val wordId = item.id("wordId") ?: return null
            val moverSlot = item.str("moverSlot") ?: return null
            val nextLetter = item.letter("nextLetter") ?: return null
            if (evTurn != fromTurn + idx || !validSlot(moverSlot)) return null
            if (events.isNotEmpty() && events.last().moverSlot == moverSlot) return null
            events.add(PrivateMatchEvent(evTurn, wordId, moverSlot, nextLetter))
        }
        if (events.isNotEmpty() && nextCursor == turn) {
            if (events.last().moverSlot == currentSlot || events.last().nextLetter != requiredLetter) return null
        }

        val winnerSlot: String?
        val timedOutSlot: String?
        val reason: String?
        if (settled) {
            winnerSlot = f.str("winnerSlot") ?: return null
            timedOutSlot = f.str("timedOutSlot") ?: return null
            reason = f.str("reason") ?: return null
            if (reason != "timeout" || !validSlot(winnerSlot) || !validSlot(timedOutSlot) ||
                winnerSlot == timedOutSlot || timedOutSlot != currentSlot
            ) return null
            // Settled timeout cannot occur before deadline + 750ms grace.
            if (deadlineMs > MAX_SAFE - TIMEOUT_GRACE_MS || observedAtMs < deadlineMs + TIMEOUT_GRACE_MS) return null
        } else {
            winnerSlot = null
            timedOutSlot = null
            reason = null
        }
        return PrivateMatchReply.Match(
            PrivateMatchSnapshot(
                settled = settled,
                matchId = matchId,
                generation = generation,
                participantSlot = participantSlot,
                currentSlot = currentSlot,
                turn = turn,
                requiredLetter = requiredLetter,
                deadlineMs = deadlineMs,
                observedAtMs = observedAtMs,
                lexiconVersion = lexiconVersion,
                fromTurn = fromTurn,
                nextCursor = nextCursor,
                events = events,
                winnerSlot = winnerSlot,
                timedOutSlot = timedOutSlot,
                reason = reason,
            ),
        )
    }

    private fun decodeMoveReply(
        operation: PrivateMatchOperation,
        f: Map<String, Value>,
        status: String,
        req: PrivateMatchRequest.SubmitMove,
        expectedSlot: String,
        expectedLexiconVersion: String,
    ): PrivateMatchReply? = when (status) {
        "accepted" -> {
            if (f.keys != acceptedMoveKeys) return null
            val matchId = f.id("matchId") ?: return null
            val generation = f.uint("generation") ?: return null
            val expectedTurn = f.uint("expectedTurn") ?: return null
            val opId = f.id("opId") ?: return null
            val wordId = f.id("wordId") ?: return null
            val lexiconVersion = f.id("lexiconVersion") ?: return null
            val nextTurn = f.uint("nextTurn") ?: return null
            val nextSlot = f.str("nextSlot") ?: return null
            val nextLetter = f.letter("nextLetter") ?: return null
            if (matchId != req.matchId || generation != req.generation || expectedTurn != req.expectedTurn ||
                opId != req.opId || wordId != req.wordId || lexiconVersion != req.lexiconVersion ||
                lexiconVersion != expectedLexiconVersion ||
                req.expectedTurn == MAX_SAFE || nextTurn != req.expectedTurn + 1 ||
                !validSlot(nextSlot) || nextSlot == expectedSlot
            ) return null
            PrivateMatchReply.MoveAccepted(
                matchId, generation, expectedTurn, opId, wordId, lexiconVersion, nextTurn, nextSlot, nextLetter,
            )
        }
        "rejected" -> {
            if (operation != PrivateMatchOperation.SUBMIT_MOVE || f.keys != setOf("status", "reason")) return null
            val reason = f.str("reason")?.let(PrivateMatchRejectReason::fromWire) ?: return null
            if (reason !in moveRejectReasons) return null
            PrivateMatchReply.Rejected(reason)
        }
        "unavailable" -> {
            if (operation == PrivateMatchOperation.SUBMIT_MOVE && f.keys == setOf("status")) {
                PrivateMatchReply.Unavailable
            } else null
        }
        "unknown" -> {
            if (operation == PrivateMatchOperation.LOOKUP_MOVE_RECEIPT && f.keys == setOf("status")) {
                PrivateMatchReply.Unknown
            } else null
        }
        else -> null
    }

    private fun decodeTimeoutReply(
        operation: PrivateMatchOperation,
        f: Map<String, Value>,
        status: String,
        req: PrivateMatchRequest.SettleTimeout,
    ): PrivateMatchReply? = when (status) {
        "settled" -> {
            if (f.keys != settledTimeoutKeys) return null
            val reason = f.str("reason") ?: return null
            val matchId = f.id("matchId") ?: return null
            val generation = f.uint("generation") ?: return null
            val expectedTurn = f.uint("expectedTurn") ?: return null
            val winnerSlot = f.str("winnerSlot") ?: return null
            val timedOutSlot = f.str("timedOutSlot") ?: return null
            if (reason != "timeout" || matchId != req.matchId || generation != req.generation ||
                expectedTurn != req.expectedTurn || !validSlot(winnerSlot) || !validSlot(timedOutSlot) ||
                winnerSlot == timedOutSlot
            ) return null
            PrivateMatchReply.TimeoutSettled(matchId, generation, expectedTurn, winnerSlot, timedOutSlot)
        }
        "rejected" -> {
            if (operation != PrivateMatchOperation.SETTLE_TIMEOUT || f.keys != setOf("status", "reason")) return null
            val reason = f.str("reason")?.let(PrivateMatchRejectReason::fromWire) ?: return null
            if (reason != PrivateMatchRejectReason.NOT_TIMED_OUT) return null
            PrivateMatchReply.Rejected(reason)
        }
        "unavailable" -> {
            if (operation == PrivateMatchOperation.SETTLE_TIMEOUT && f.keys == setOf("status")) {
                PrivateMatchReply.Unavailable
            } else null
        }
        "unknown" -> {
            if (operation == PrivateMatchOperation.LOOKUP_TIMEOUT_RECEIPT && f.keys == setOf("status")) {
                PrivateMatchReply.Unknown
            } else null
        }
        else -> null
    }
}
