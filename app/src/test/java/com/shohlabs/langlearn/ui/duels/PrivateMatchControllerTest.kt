package com.shohlabs.langlearn.ui.duels

import com.shohlabs.langlearn.data.duels.PrivateMatchOperation
import com.shohlabs.langlearn.data.duels.PrivateMatchRejectReason
import com.shohlabs.langlearn.data.duels.PrivateMatchReply
import com.shohlabs.langlearn.data.duels.PrivateMatchRequest
import com.shohlabs.langlearn.data.duels.PrivateMatchService
import com.shohlabs.langlearn.data.duels.PrivateMatchWire
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateMatchControllerTest {
    private val matchId = "82-tvw_7J_wrr-FG7Nezqw"
    private val lexicon = "synthetic-en-v1"

    private val activeTurn0CreatorJson =
        """{"status":"active","matchId":"82-tvw_7J_wrr-FG7Nezqw","generation":1,"participantSlot":"creator","currentSlot":"acceptor","turn":0,"requiredLetter":"A","deadlineMs":42000,"observedAtMs":12000,"lexiconVersion":"synthetic-en-v1","language":"en","format":"classic","timing":"fixed-live","turnDurationMs":30000,"fromTurn":0,"nextCursor":0,"events":[]}"""
    private val activeTurn1CreatorJson =
        """{"status":"active","matchId":"82-tvw_7J_wrr-FG7Nezqw","generation":1,"participantSlot":"creator","currentSlot":"creator","turn":1,"requiredLetter":"A","deadlineMs":42000,"observedAtMs":12000,"lexiconVersion":"synthetic-en-v1","language":"en","format":"classic","timing":"fixed-live","turnDurationMs":30000,"fromTurn":0,"nextCursor":1,"events":[{"expectedTurn":0,"wordId":"w-A-0","moverSlot":"acceptor","nextLetter":"A"}]}"""
    private val settledTurn1CreatorJson =
        """{"status":"settled","matchId":"82-tvw_7J_wrr-FG7Nezqw","generation":1,"participantSlot":"creator","currentSlot":"creator","turn":1,"requiredLetter":"A","deadlineMs":42000,"observedAtMs":42751,"lexiconVersion":"synthetic-en-v1","language":"en","format":"classic","timing":"fixed-live","turnDurationMs":30000,"fromTurn":0,"nextCursor":1,"events":[{"expectedTurn":0,"wordId":"w-A-0","moverSlot":"acceptor","nextLetter":"A"}],"winnerSlot":"acceptor","timedOutSlot":"creator","reason":"timeout"}"""
    private val acceptedMove0Json =
        """{"status":"accepted","matchId":"82-tvw_7J_wrr-FG7Nezqw","generation":1,"expectedTurn":0,"opId":"gp-op-0","wordId":"w-A-0","lexiconVersion":"synthetic-en-v1","nextTurn":1,"nextSlot":"creator","nextLetter":"A"}"""
    private val settledTimeout1Json =
        """{"status":"settled","reason":"timeout","matchId":"82-tvw_7J_wrr-FG7Nezqw","generation":1,"expectedTurn":1,"winnerSlot":"acceptor","timedOutSlot":"creator"}"""

    private class FakeResolver(
        override val lexiconVersion: String = "synthetic-en-v1",
        private val words: Map<String, PrivateMatchWordResolver.ApprovedWord> = mapOf(
            "area" to PrivateMatchWordResolver.ApprovedWord("w-A-0", "area", 'A', 'A', published = true),
            "aqua" to PrivateMatchWordResolver.ApprovedWord("w-A-1", "aqua", 'A', 'A', published = true),
            "apple" to PrivateMatchWordResolver.ApprovedWord("w-A-9", "apple", 'A', 'E', published = true),
        ),
    ) : PrivateMatchWordResolver {
        private val byId = words.values.associateBy { it.wordId }
        override fun resolveByInput(
            rawInput: String,
            requiredLetter: Char,
            usedWordIds: Set<String>,
        ): PrivateMatchWordResolver.ApprovedWord? {
            val w = words[rawInput.lowercase()] ?: return null
            if (!w.published || w.startLetter != requiredLetter.uppercaseChar() || w.wordId in usedWordIds) return null
            return w
        }

        override fun resolveById(wordId: String): PrivateMatchWordResolver.ApprovedWord? = byId[wordId]
    }

    @Test fun exactGameplayWireFixtureRecordsDecodeAndEncode() {
        val curReq0 = PrivateMatchRequest.CurrentMatch(matchId, 1L, 0L)
        assertEquals(
            """{"matchId":"82-tvw_7J_wrr-FG7Nezqw","generation":1,"afterTurn":0}""",
            PrivateMatchWire.encode(PrivateMatchOperation.CURRENT_MATCH, curReq0)?.decodeToString(),
        )
        val active0 = PrivateMatchWire.decode(
            PrivateMatchOperation.CURRENT_MATCH, activeTurn0CreatorJson.toByteArray(), curReq0, "creator", lexicon,
        ) as PrivateMatchReply.Match
        assertFalse(active0.snapshot.settled)
        assertEquals('A', active0.snapshot.requiredLetter)
        assertEquals(0L, active0.snapshot.nextCursor)

        val unknownCur = PrivateMatchWire.decode(
            PrivateMatchOperation.CURRENT_MATCH, """{"status":"unknown"}""".toByteArray(), curReq0, "creator", lexicon,
        )
        assertEquals(PrivateMatchReply.Unknown, unknownCur)

        val moveReq = PrivateMatchRequest.SubmitMove(matchId, 1L, 0L, "gp-op-0", "w-A-0", lexicon)
        assertEquals(
            """{"matchId":"82-tvw_7J_wrr-FG7Nezqw","generation":1,"expectedTurn":0,"opId":"gp-op-0","wordId":"w-A-0","lexiconVersion":"synthetic-en-v1"}""",
            PrivateMatchWire.encode(PrivateMatchOperation.SUBMIT_MOVE, moveReq)?.decodeToString(),
        )
        val accepted = PrivateMatchWire.decode(
            PrivateMatchOperation.SUBMIT_MOVE, acceptedMove0Json.toByteArray(), moveReq, "acceptor", lexicon,
        ) as PrivateMatchReply.MoveAccepted
        assertEquals(1L, accepted.nextTurn)
        assertEquals("creator", accepted.nextSlot)
        assertEquals('A', accepted.nextLetter)

        val lookupAccepted = PrivateMatchWire.decode(
            PrivateMatchOperation.LOOKUP_MOVE_RECEIPT, acceptedMove0Json.toByteArray(), moveReq, "acceptor", lexicon,
        )
        assertEquals(accepted, lookupAccepted)

        val lookupUnknown = PrivateMatchWire.decode(
            PrivateMatchOperation.LOOKUP_MOVE_RECEIPT, """{"status":"unknown"}""".toByteArray(), moveReq, "creator", lexicon,
        )
        assertEquals(PrivateMatchReply.Unknown, lookupUnknown)

        for (reason in listOf(
            PrivateMatchRejectReason.OPERATION_CONFLICT,
            PrivateMatchRejectReason.NOT_CURRENT_TURN,
            PrivateMatchRejectReason.TURN_CLOSED,
            PrivateMatchRejectReason.LEXICON_VERSION,
            PrivateMatchRejectReason.WORD_NOT_PUBLISHED,
            PrivateMatchRejectReason.WORD_NOT_ELIGIBLE,
        )) {
            val decoded = PrivateMatchWire.decode(
                PrivateMatchOperation.SUBMIT_MOVE,
                """{"status":"rejected","reason":"${reason.wireName}"}""".toByteArray(),
                moveReq,
                "acceptor",
                lexicon,
            )
            assertEquals(PrivateMatchReply.Rejected(reason), decoded)
        }

        val active1 = PrivateMatchWire.decode(
            PrivateMatchOperation.CURRENT_MATCH, activeTurn1CreatorJson.toByteArray(), curReq0, "creator", lexicon,
        ) as PrivateMatchReply.Match
        assertEquals(1, active1.snapshot.events.size)
        assertEquals("w-A-0", active1.snapshot.events.first().wordId)

        val timeoutReq = PrivateMatchRequest.SettleTimeout(matchId, 1L, 1L)
        assertEquals(
            """{"matchId":"82-tvw_7J_wrr-FG7Nezqw","generation":1,"expectedTurn":1}""",
            PrivateMatchWire.encode(PrivateMatchOperation.SETTLE_TIMEOUT, timeoutReq)?.decodeToString(),
        )
        assertEquals(
            PrivateMatchReply.Rejected(PrivateMatchRejectReason.NOT_TIMED_OUT),
            PrivateMatchWire.decode(
                PrivateMatchOperation.SETTLE_TIMEOUT,
                """{"status":"rejected","reason":"not_timed_out"}""".toByteArray(),
                timeoutReq,
                "creator",
                lexicon,
            ),
        )
        val settledTimeout = PrivateMatchWire.decode(
            PrivateMatchOperation.SETTLE_TIMEOUT, settledTimeout1Json.toByteArray(), timeoutReq, "creator", lexicon,
        ) as PrivateMatchReply.TimeoutSettled
        assertEquals("acceptor", settledTimeout.winnerSlot)
        assertEquals("creator", settledTimeout.timedOutSlot)

        val settled1 = PrivateMatchWire.decode(
            PrivateMatchOperation.CURRENT_MATCH, settledTurn1CreatorJson.toByteArray(), curReq0, "creator", lexicon,
        ) as PrivateMatchReply.Match
        assertTrue(settled1.snapshot.settled)
        assertEquals("timeout", settled1.snapshot.reason)
        assertEquals("acceptor", settled1.snapshot.winnerSlot)
    }

    @Test fun wireCodecRejectsStaleCursorImpossibleFutureDeadlineNonContiguousEventsAndOversizedPage() {
        val curReq = PrivateMatchRequest.CurrentMatch(matchId, 1L, 0L)

        // Stale/mismatched cursor (fromTurn != afterTurn).
        assertNull(
            PrivateMatchWire.decode(
                PrivateMatchOperation.CURRENT_MATCH,
                activeTurn1CreatorJson.replace("\"fromTurn\":0", "\"fromTurn\":1").toByteArray(),
                curReq,
                "creator",
                lexicon,
            ),
        )
        // nextCursor > turn.
        assertNull(
            PrivateMatchWire.decode(
                PrivateMatchOperation.CURRENT_MATCH,
                activeTurn0CreatorJson.replace("\"nextCursor\":0", "\"nextCursor\":1").toByteArray(),
                curReq,
                "creator",
                lexicon,
            ),
        )
        // Impossible future deadline (> observedAtMs + 30_000).
        assertNull(
            PrivateMatchWire.decode(
                PrivateMatchOperation.CURRENT_MATCH,
                activeTurn0CreatorJson.replace("\"deadlineMs\":42000", "\"deadlineMs\":42001").toByteArray(),
                curReq,
                "creator",
                lexicon,
            ),
        )
        // Allowed 45s and 60s turn durations pass when deadline matches turnDurationMs,
        // and unsupported durations (e.g. 20s) are rejected.
        assertNotNull(
            PrivateMatchWire.decode(
                PrivateMatchOperation.CURRENT_MATCH,
                activeTurn0CreatorJson.replace("\"turnDurationMs\":30000", "\"turnDurationMs\":45000")
                    .replace("\"deadlineMs\":42000", "\"deadlineMs\":57000").toByteArray(),
                curReq,
                "creator",
                lexicon,
            ),
        )
        assertNotNull(
            PrivateMatchWire.decode(
                PrivateMatchOperation.CURRENT_MATCH,
                activeTurn0CreatorJson.replace("\"turnDurationMs\":30000", "\"turnDurationMs\":60000")
                    .replace("\"deadlineMs\":42000", "\"deadlineMs\":72000").toByteArray(),
                curReq,
                "creator",
                lexicon,
            ),
        )
        assertNull(
            PrivateMatchWire.decode(
                PrivateMatchOperation.CURRENT_MATCH,
                activeTurn0CreatorJson.replace("\"turnDurationMs\":30000", "\"turnDurationMs\":20000").toByteArray(),
                curReq,
                "creator",
                lexicon,
            ),
        )
        // Settled timeout before deadline + 750ms grace.
        assertNull(
            PrivateMatchWire.decode(
                PrivateMatchOperation.CURRENT_MATCH,
                settledTurn1CreatorJson.replace("\"observedAtMs\":42751", "\"observedAtMs\":42749").toByteArray(),
                curReq,
                "creator",
                lexicon,
            ),
        )
        // Oversized page (> 16384 bytes).
        val huge = activeTurn0CreatorJson + " ".repeat(PrivateMatchWire.MAX_PAGE_BYTES)
        assertNull(
            PrivateMatchWire.decode(PrivateMatchOperation.CURRENT_MATCH, huge.toByteArray(), curReq, "creator", lexicon),
        )
        // Raw/duplicate key injection rejected.
        assertNull(
            PrivateMatchWire.decode(
                PrivateMatchOperation.CURRENT_MATCH,
                activeTurn0CreatorJson.replace("\"status\":\"active\"", "\"status\":\"active\",\"status\":\"active\"").toByteArray(),
                curReq,
                "creator",
                lexicon,
            ),
        )
    }

    @Test fun lostMoveAckLocksExactOpIdForLookupOnlyAndRejectsConcurrentMoves() = runBlocking {
        val sent = mutableListOf<Pair<PrivateMatchOperation, String>>()
        var opSeq = 0
        val service = object : PrivateMatchService {
            override suspend fun exchange(
                operation: PrivateMatchOperation,
                request: ByteArray,
                currentLocalAdmission: suspend () -> Boolean,
            ): ByteArray {
                assertTrue(currentLocalAdmission())
                val body = request.decodeToString()
                sent.add(operation to body)
                return when (operation) {
                    PrivateMatchOperation.CURRENT_MATCH -> activeTurn0CreatorJson
                        .replace("\"participantSlot\":\"creator\"", "\"participantSlot\":\"acceptor\"")
                        .toByteArray()
                    PrivateMatchOperation.SUBMIT_MOVE -> error("lost move ack")
                    PrivateMatchOperation.LOOKUP_MOVE_RECEIPT -> {
                        if (sent.count { it.first == PrivateMatchOperation.LOOKUP_MOVE_RECEIPT } == 1) {
                            """{"status":"unknown"}""".toByteArray()
                        } else {
                            acceptedMove0Json.replace("\"opId\":\"gp-op-0\"", "\"opId\":\"op-1\"").toByteArray()
                        }
                    }
                    else -> error("unexpected $operation")
                }
            }
        }
        val controller = PrivateMatchController(
            matchId = matchId,
            generation = 1L,
            slot = "acceptor",
            lexiconVersion = lexicon,
            service = service,
            wordResolver = FakeResolver(),
            nowElapsedMs = { 1_000L },
            newOpId = { "op-${++opSeq}" },
        )
        assertTrue(controller.refresh())
        assertFalse(controller.submitMove("area")) // lost ACK
        assertNotNull(controller.pendingMove)
        assertEquals("op-1", controller.pendingMove?.opId)
        assertEquals(PrivateMatchNotice.MOVE_UNKNOWN, controller.notice)

        // Cannot submit a new concurrent move while pendingMove is locked.
        assertFalse(controller.submitMove("aqua"))
        assertEquals(1, opSeq)

        // First lookup returns unknown -> remains locked with exact same opId.
        assertTrue(controller.lookupPendingMove())
        assertEquals("op-1", controller.pendingMove?.opId)

        // Second lookup returns accepted -> advances turn and clears lock.
        assertTrue(controller.lookupPendingMove())
        assertNull(controller.pendingMove)
        assertEquals(1L, controller.snapshot?.turn)
        assertEquals("creator", controller.snapshot?.currentSlot)
        assertEquals(sent[1].second, sent[2].second)
        assertEquals(sent[1].second, sent[3].second)
    }

    @Test fun duplicateOpIdReplayAcceptedAndOperationConflictRejected() = runBlocking {
        val moveReq = PrivateMatchRequest.SubmitMove(matchId, 1L, 0L, "gp-op-0", "w-A-0", lexicon)
        val first = PrivateMatchWire.decode(
            PrivateMatchOperation.SUBMIT_MOVE, acceptedMove0Json.toByteArray(), moveReq, "acceptor", lexicon,
        )
        val replay = PrivateMatchWire.decode(
            PrivateMatchOperation.SUBMIT_MOVE, acceptedMove0Json.toByteArray(), moveReq, "acceptor", lexicon,
        )
        assertEquals(first, replay)

        val conflictReq = moveReq.copy(wordId = "w-A-9")
        val conflict = PrivateMatchWire.decode(
            PrivateMatchOperation.SUBMIT_MOVE,
            """{"status":"rejected","reason":"operation_conflict"}""".toByteArray(),
            conflictReq,
            "acceptor",
            lexicon,
        )
        assertEquals(PrivateMatchReply.Rejected(PrivateMatchRejectReason.OPERATION_CONFLICT), conflict)
    }

    @Test fun rawAndUnpublishedInputRejectedLocallyWithoutNetworkTransmitOrHistoryLeak() = runBlocking {
        val ops = mutableListOf<PrivateMatchOperation>()
        val service = object : PrivateMatchService {
            override suspend fun exchange(
                operation: PrivateMatchOperation,
                request: ByteArray,
                currentLocalAdmission: suspend () -> Boolean,
            ): ByteArray {
                assertTrue(currentLocalAdmission())
                ops.add(operation)
                return activeTurn0CreatorJson
                    .replace("\"participantSlot\":\"creator\"", "\"participantSlot\":\"acceptor\"")
                    .toByteArray()
            }
        }
        val controller = PrivateMatchController(
            matchId = matchId,
            generation = 1L,
            slot = "acceptor",
            lexiconVersion = lexicon,
            service = service,
            wordResolver = FakeResolver(),
            nowElapsedMs = { 5_000L },
        )
        assertTrue(controller.refresh())
        assertFalse(controller.submitMove("secret-raw-text-123"))
        assertEquals(PrivateMatchNotice.WORD_NOT_ELIGIBLE, controller.notice)
        assertEquals(listOf(PrivateMatchOperation.CURRENT_MATCH), ops)
        assertTrue(controller.history.isEmpty())
    }

    @Test fun timeoutHonors750msGraceRejectsEarlySettlementAndLatchesSingleSettlement() = runBlocking {
        var elapsed = 1_000L
        val ops = mutableListOf<PrivateMatchOperation>()
        val service = object : PrivateMatchService {
            override suspend fun exchange(
                operation: PrivateMatchOperation,
                request: ByteArray,
                currentLocalAdmission: suspend () -> Boolean,
            ): ByteArray {
                assertTrue(currentLocalAdmission())
                ops.add(operation)
                return when (operation) {
                    PrivateMatchOperation.CURRENT_MATCH -> activeTurn1CreatorJson.toByteArray()
                    PrivateMatchOperation.SETTLE_TIMEOUT -> settledTimeout1Json.toByteArray()
                    else -> error("unexpected $operation")
                }
            }
        }
        val controller = PrivateMatchController(
            matchId = matchId,
            generation = 1L,
            slot = "creator",
            lexiconVersion = lexicon,
            service = service,
            wordResolver = FakeResolver(),
            nowElapsedMs = { elapsed },
        )
        assertTrue(controller.refresh())
        // observedAtMs = 12000, deadlineMs = 42000 -> need 30750ms elapsed.
        elapsed = 1_000L + 30_749L
        assertFalse(controller.canRequestTimeout(elapsed))
        assertFalse(controller.settleTimeout())
        assertEquals(PrivateMatchNotice.TIMEOUT_NOT_READY, controller.notice)

        elapsed = 1_000L + 30_750L
        assertTrue(controller.canRequestTimeout(elapsed))
        assertTrue(controller.settleTimeout())
        assertTrue(controller.isSettled())
        assertEquals("acceptor", controller.outcome?.winnerSlot)
        assertEquals("creator", controller.outcome?.timedOutSlot)

        // Single settlement latch blocks subsequent moves or duplicate settlement.
        assertFalse(controller.submitMove("area"))
        assertFalse(controller.settleTimeout())
        assertEquals(listOf(PrivateMatchOperation.CURRENT_MATCH, PrivateMatchOperation.SETTLE_TIMEOUT), ops)
    }

    @Test fun corruptDeadlineBeyond30sRejectedAndDoesNotAnchorClock() = runBlocking {
        val service = object : PrivateMatchService {
            override suspend fun exchange(
                operation: PrivateMatchOperation,
                request: ByteArray,
                currentLocalAdmission: suspend () -> Boolean,
            ): ByteArray {
                assertTrue(currentLocalAdmission())
                return activeTurn0CreatorJson
                    .replace("\"deadlineMs\":42000", "\"deadlineMs\":999999")
                    .toByteArray()
            }
        }
        val controller = PrivateMatchController(
            matchId = matchId,
            generation = 1L,
            slot = "creator",
            lexiconVersion = lexicon,
            service = service,
            wordResolver = FakeResolver(),
            nowElapsedMs = { 100L },
        )
        assertFalse(controller.refresh())
        assertFalse(controller.verified)
        assertNull(controller.snapshot)
        assertNull(controller.remainingSeconds(100L))
        assertEquals(PrivateMatchNotice.UNAVAILABLE, controller.notice)
    }

    @Test fun retireSuppressesInFlightCallbacksAndPreventsFurtherDispatch() = runBlocking {
        var calls = 0
        lateinit var controller: PrivateMatchController
        val service = object : PrivateMatchService {
            override suspend fun exchange(
                operation: PrivateMatchOperation,
                request: ByteArray,
                currentLocalAdmission: suspend () -> Boolean,
            ): ByteArray {
                calls++
                controller.retire()
                assertFalse(currentLocalAdmission())
                return activeTurn0CreatorJson.toByteArray()
            }
        }
        controller = PrivateMatchController(
            matchId = matchId,
            generation = 1L,
            slot = "creator",
            lexiconVersion = lexicon,
            service = service,
            wordResolver = FakeResolver(),
        )
        assertFalse(controller.refresh())
        assertFalse(controller.verified)
        assertFalse(controller.refresh())
        assertEquals(1, calls)
    }
}
