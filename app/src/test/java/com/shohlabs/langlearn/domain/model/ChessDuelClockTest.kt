package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class ChessDuelClockTest {
    @Test fun alternatingMovesSpendOnlyActiveBankAndExactExpiryLoses() {
        val initial = ChessDuelClock.start(0L, CHESS_DUEL_45_POLICY)
        val one = initial.accepted(ChessDuelSide.PLAYER, 10_000L)!!
        assertEquals(35_000L, one.playerMs)
        assertEquals(45_000L, one.botMs)
        val two = one.accepted(ChessDuelSide.BOT, 30_000L)!!
        assertEquals(35_000L, two.playerMs)
        assertEquals(25_000L, two.botMs)
        val three = two.accepted(ChessDuelSide.PLAYER, 64_999L)!!
        assertEquals(1L, three.playerMs)
        assertEquals(25_000L, three.botMs)
        assertSame(three, three.expire(89_998L))
        val expired = three.expire(89_999L)
        assertEquals(ChessDuelSide.BOT, expired.timedOut)
        assertEquals(0L, expired.botMs)
        assertEquals(1L, expired.playerMs)
        assertEquals(expired, three.accepted(ChessDuelSide.BOT, 89_999L))
        assertNull(expired.accepted(ChessDuelSide.BOT, 90_000L))
    }

    @Test fun invalidAndStaleMovesDoNotResetTheClock() {
        val start = ChessDuelClock.start(100L, CHESS_DUEL_45_POLICY)
        assertSame(start, start.expire(200L))
        assertNull(start.accepted(ChessDuelSide.BOT, 200L))
        assertNull(start.accepted(ChessDuelSide.PLAYER, 99L))
        val botTurn = start.accepted(ChessDuelSide.PLAYER, 1100L)!!
        assertEquals(44_000L, botTurn.playerMs)
        assertEquals(32_000L, botTurn.remaining(ChessDuelSide.BOT, 14_100L))
        assertNull(botTurn.accepted(ChessDuelSide.PLAYER, 14_100L))
        assertNull(acceptChessMove(botTurn, start, ChessDuelSide.PLAYER, 14_100L))
        assertNull(acceptChessMove(ChessDuelClock.start(0L), botTurn, ChessDuelSide.BOT, 14_100L))
        val expired = botTurn.expire(46_100L)
        assertEquals(ChessDuelSide.BOT, expired.timedOut)
        assertNull(expired.accepted(ChessDuelSide.BOT, 46_101L))
        assertEquals(45_000L, localPracticeTurnDurationMs("classic", "per_turn_45s", 1))
        assertEquals(0L, localPracticeTurnDurationMs("three_lives", CHESS_DUEL_POLICY, 1))
    }

    @Test fun oldVisitAndOwnerFrameCannotReopenAClock() {
        val first = Any()
        val second = Any()
        assertTrue(chessVisitAdmits(first, first, true, true))
        assertFalse(chessVisitAdmits(first, null, false, true))
        assertFalse(chessVisitAdmits(first, second, true, true))
        assertFalse(chessVisitAdmits(second, second, true, false))
    }

    @Test fun newDefaultThirtySecondBanksSpendAtMostSixtySecondsCombined() {
        val first = ChessDuelClock.start(0L)
        assertEquals(30_000L, first.playerMs)
        assertEquals(30_000L, first.botMs)
        val one = first.accepted(ChessDuelSide.PLAYER, 8_000L)!!
        assertEquals(22_000L, one.playerMs)
        assertEquals(30_000L, one.botMs)
        val two = one.accepted(ChessDuelSide.BOT, 20_000L)!!
        assertEquals(22_000L, two.playerMs)
        assertEquals(18_000L, two.botMs)
        val three = two.accepted(ChessDuelSide.PLAYER, 41_999L)!!
        assertEquals(1L, three.playerMs)
        assertSame(three, three.expire(59_998L))
        val timeout = three.expire(59_999L)
        assertEquals(ChessDuelSide.BOT, timeout.timedOut)
        assertEquals(0L, timeout.botMs)
        assertEquals(30, duelTurnSeconds(CHESS_DUEL_POLICY))
        assertEquals(45, duelTurnSeconds(CHESS_DUEL_45_POLICY))
        assertEquals(0L, localPracticeTurnDurationMs("classic", CHESS_DUEL_45_POLICY, 1))
    }
}
