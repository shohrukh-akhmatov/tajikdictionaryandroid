package com.shohlabs.langlearn.ui.duels

import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import org.junit.Assert.assertEquals
import org.junit.Test

class PublicDuelEventGateTest {
    private val generation = "123e4567-e89b-42d3-a456-426614174000"
    private val otherGeneration = "123e4567-e89b-42d3-b456-426614174001"
    private val scope = PublicDuelEventScope("match", generation, "p1", "p1", "p2", "en", "classic", "per_turn_45s", "")
    private val start = SupabaseSyncClient.RemoteDuelMatch(
        id = "match", language = "en", mode = "ranked_classic", timerPolicy = "per_turn_45s",
        matchFormat = "classic", topicFilter = "", player1Id = "p1", player2Id = "p2",
        status = "active", currentTurnPlayer = "p1", requiredLetter = "a", turnSeq = 0,
        turnDeadlineEpochMs = 1000L, p1BankMs = 180000, p2BankMs = 180000, p1Lives = 3,
        p2Lives = 3, minWordLength = 2, winnerId = null, endReason = null, disputeReason = null,
        p1Reaction = null, p2Reaction = null,
    )
    private val move = SupabaseSyncClient.RemoteDuelMove(
        id = "match:1", turnSeq = 1, playerId = "p1", submittedText = "en:w:42",
        canonicalWord = "en:w:42", lemmaEntryId = 42L, nextLetter = "e", accepted = true,
    )
    private val latest = PublicDuelLatestEvent(generation, 11L, move)
    private val initial = PublicDuelMatchEvent(generation, 10L, start, null)
    private val next = PublicDuelMatchEvent(generation, 11L, start.copy(
        turnSeq = 1, requiredLetter = "e", currentTurnPlayer = "p2", turnDeadlineEpochMs = 2000L,
    ), latest)

    @Test fun exactDuplicateAndCoherentAdvanceThenTerminalObservation() {
        val gate = PublicDuelEventGate(scope)
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(initial))
        assertEquals(PublicDuelEventDecision.DUPLICATE, gate.consume(initial))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(next))
        val ended = next.copy(revision = 12L, match = next.match.copy(
            status = "finished", winnerId = "p1", endReason = "resign",
        ))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(ended))
        assertEquals(PublicDuelEventDecision.DUPLICATE, gate.consume(ended))
        assertEquals(PublicDuelEventDecision.HOLD, gate.consume(next.copy(revision = 13L)))
    }

    @Test fun revisionRollbackAndTornEventsLockInsteadOfFetchingOrGuessing() {
        val invalid = listOf(
            next.copy(revision = 10L),
            next.copy(revision = 15L), // new move's committed header not directly observed
            next.copy(revision = 1L),
            next.copy(revision = 0L),
            next.copy(revision = 9_007_199_254_740_992L),
            next.copy(generation = otherGeneration),
            next.copy(latest = null),
            next.copy(latest = latest.copy(generation = otherGeneration)),
            next.copy(latest = latest.copy(revision = 1L)),
            next.copy(latest = latest.copy(revision = 10L)),
            next.copy(latest = latest.copy(revision = 12L)),
            next.copy(latest = latest.copy(move = move.copy(id = "different"))),
            next.copy(latest = latest.copy(move = move.copy(playerId = "p2"))),
            next.copy(latest = latest.copy(move = move.copy(accepted = false))),
            next.copy(latest = latest.copy(move = move.copy(submittedText = "en:w:43", canonicalWord = "en:w:43"))),
            next.copy(match = next.match.copy(turnSeq = 2)),
            next.copy(match = next.match.copy(player2Id = "stranger")),
            next.copy(match = next.match.copy(winnerId = "p1")),
            next.copy(match = next.match.copy(id = "other")),
            next.copy(match = next.match.copy(currentTurnPlayer = "p1")),
        )
        invalid.forEach { event ->
            val gate = PublicDuelEventGate(scope)
            assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(initial))
            assertEquals(PublicDuelEventDecision.HOLD, gate.consume(event))
            assertEquals(PublicDuelEventDecision.HOLD, gate.consume(next))
        }
    }

    @Test fun sameTurnMayObserveReactionButNotRewriteAcceptedMoveOrTiming() {
        val gate = PublicDuelEventGate(scope)
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(initial))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(next))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(next.copy(
            revision = 12L, match = next.match.copy(p1Reaction = "hello"),
        )))
        assertEquals(PublicDuelEventDecision.HOLD, gate.consume(next.copy(
            revision = 13L, match = next.match.copy(turnDeadlineEpochMs = 4000L),
        )))
        val altered = PublicDuelEventGate(scope)
        assertEquals(PublicDuelEventDecision.ACCEPT, altered.consume(next))
        assertEquals(PublicDuelEventDecision.HOLD, altered.consume(next.copy(
            revision = 12L, latest = latest.copy(move = move.copy(lemmaEntryId = 43L,
                submittedText = "en:w:43", canonicalWord = "en:w:43")),
        )))
    }

    @Test fun coalescedMetadataPreservesRealLatestRevisionWithoutInventingMissingTurns() {
        val gate = PublicDuelEventGate(scope)
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(initial))
        // The next move may follow unobserved metadata, but its committed
        // new h/last revision must agree. Same-seq metadata may then coalesce.
        val advanced = next.copy(revision = 15L, latest = latest.copy(revision = 15L))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(advanced))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(advanced.copy(
            revision = 19L, match = advanced.match.copy(p1Reaction = "ok"),
        )))
        assertEquals(PublicDuelEventDecision.HOLD, gate.consume(advanced.copy(
            revision = 20L, latest = latest.copy(revision = 19L),
        )))

        val missed = PublicDuelEventGate(scope)
        assertEquals(PublicDuelEventDecision.ACCEPT, missed.consume(initial))
        val two = next.copy(revision = 13L, match = next.match.copy(turnSeq = 2),
            latest = latest.copy(revision = 13L, move = move.copy(id = "match:2", turnSeq = 2)))
        assertEquals(PublicDuelEventDecision.HOLD, missed.consume(two))
        assertEquals(PublicDuelEventDecision.HOLD, PublicDuelEventGate(scope).consume(two))
    }

    @Test fun malformedGenerationAndTerminalTimingRewriteAreHeld() {
        listOf("missing", generation.uppercase(), generation.replace("-42d3-", "-12d3-"),
            generation.replace("-a456-", "-7456-")).forEach { invalid ->
            assertEquals(PublicDuelEventDecision.HOLD, PublicDuelEventGate(
                scope.copy(generation = invalid)
            ).consume(initial.copy(generation = invalid)))
        }
        val gate = PublicDuelEventGate(scope)
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(next))
        assertEquals(PublicDuelEventDecision.HOLD, gate.consume(next.copy(
            revision = 12L, match = next.match.copy(status = "finished", winnerId = "p1",
                endReason = "resign", turnDeadlineEpochMs = 9000L),
        )))
        val clean = PublicDuelEventGate(scope)
        assertEquals(PublicDuelEventDecision.ACCEPT, clean.consume(next))
        assertEquals(PublicDuelEventDecision.ACCEPT, clean.consume(next.copy(
            revision = 12L, match = next.match.copy(status = "finished", winnerId = "p1",
                endReason = "resign", turnDeadlineEpochMs = null, currentTurnPlayer = null),
        )))
    }

    @Test fun unknownParticipantWrongLanguageAndUnboundedStreamAreHeld() {
        assertEquals(PublicDuelEventDecision.HOLD, PublicDuelEventGate(
            scope.copy(participantUid = "legacy-install-id")
        ).consume(initial))
        assertEquals(PublicDuelEventDecision.HOLD, PublicDuelEventGate(
            scope.copy(language = "ru")
        ).consume(initial))
        val gate = PublicDuelEventGate(scope)
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(initial))
        repeat(511) { assertEquals(PublicDuelEventDecision.DUPLICATE, gate.consume(initial)) }
        assertEquals(PublicDuelEventDecision.HOLD, gate.consume(initial))
    }

    @Test fun chessBanksNeverResetAndExactTimeoutCanSettleOnSameSequence() {
        val setup = initial.copy(match = initial.match.copy(timerPolicy = "chess_45s",
            turnDeadlineEpochMs = 45_000L, p1BankMs = 45_000, p2BankMs = 45_000))
        val gate = PublicDuelEventGate(scope.copy(timerPolicy = "chess_45s"))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(setup))
        val first = next.copy(match = next.match.copy(timerPolicy = "chess_45s",
            turnDeadlineEpochMs = 55_000L, p1BankMs = 35_000, p2BankMs = 45_000))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(first))
        val timeout = first.copy(revision = 12L, match = first.match.copy(
            status = "finished", endReason = "timeout", winnerId = "p1", p2BankMs = 0))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(timeout))
        for (bad in listOf(first.copy(match = first.match.copy(p1BankMs = 45_000)),
            first.copy(match = first.match.copy(p2BankMs = 44_000)),
            first.copy(match = first.match.copy(turnDeadlineEpochMs = 60_000L)))) {
            val rejected = PublicDuelEventGate(scope.copy(timerPolicy = "chess_45s"))
            assertEquals(PublicDuelEventDecision.ACCEPT, rejected.consume(setup))
            assertEquals(PublicDuelEventDecision.HOLD, rejected.consume(bad))
        }
    }

    @Test fun initialChessEventCannotBypassStatusAndBankShape() {
        val good = initial.copy(match = initial.match.copy(timerPolicy = "chess_45s",
            turnDeadlineEpochMs = 45_000L, p1BankMs = 45_000, p2BankMs = 45_000))
        val chessScope = scope.copy(timerPolicy = "chess_45s")
        assertEquals(PublicDuelEventDecision.ACCEPT, PublicDuelEventGate(chessScope).consume(good))
        val m = good.match
        for (bad in listOf(
            m.copy(status = "waiting", winnerId = null, endReason = null),
            m.copy(winnerId = "p2"),
            m.copy(endReason = "resign"),
            m.copy(status = "finished", p1BankMs = 0, winnerId = "p2", endReason = "resign"),
            m.copy(status = "finished", p1BankMs = 0, p2BankMs = 0, winnerId = "p2", endReason = "timeout"),
            m.copy(status = "finished", p1BankMs = 0, winnerId = "p1", endReason = "timeout"),
            m.copy(status = "voided", p2BankMs = 0, endReason = "cancelled")
        )) assertEquals(PublicDuelEventDecision.HOLD, PublicDuelEventGate(chessScope).consume(good.copy(match = bad)))
    }

    @Test fun thirtySecondChessUsesSameStrictTransitionButCannotAdoptFortyFiveBank() {
        val setup = initial.copy(match = initial.match.copy(timerPolicy = "chess_30s",
            turnDeadlineEpochMs = 30_000L, p1BankMs = 30_000, p2BankMs = 30_000))
        val chessScope = scope.copy(timerPolicy = "chess_30s")
        val gate = PublicDuelEventGate(chessScope)
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(setup))
        val first = next.copy(match = next.match.copy(timerPolicy = "chess_30s",
            turnDeadlineEpochMs = 38_000L, p1BankMs = 22_000, p2BankMs = 30_000))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(first))
        val timeout = first.copy(revision = 12L, match = first.match.copy(
            status = "finished", endReason = "timeout", winnerId = "p1", p2BankMs = 0))
        assertEquals(PublicDuelEventDecision.ACCEPT, gate.consume(timeout))
        assertEquals(PublicDuelEventDecision.HOLD, PublicDuelEventGate(chessScope).consume(
            setup.copy(match = setup.match.copy(p1BankMs = 45_000, p2BankMs = 45_000))))
    }
}
