package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.ui.duels.localPlayerDeadlineTickerEligible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDuelPlayerDeadlineTest {
    private fun adjudicate(
        now: Long,
        deadline: Long = 1_000L,
        isOnline: Boolean = false,
        openingReady: Boolean = true,
        isMyTurn: Boolean = true,
        isBotThinking: Boolean = false,
        ended: Boolean = false,
        format: String = "three_lives",
        duration: Long = 35_000L,
        lives: Int = 3,
    ) = adjudicateLocalPlayerDeadline(now, deadline, isOnline, openingReady, isMyTurn,
        isBotThinking, ended, format, duration, lives)

    @Test fun graceBoundaryIsInclusiveAndExpiredTapConsumesExactlyOneLife() {
        assertNull(adjudicate(1_000L))
        assertNull(adjudicate(1_850L))
        val next = LocalPlayerTimeout(2, 36_851L, ended = false)
        assertEquals(next, adjudicate(1_851L))
        // Tick after the expired submission sees the freshly replaced deadline.
        assertNull(adjudicate(1_851L, deadline = next.nextDeadlineMs, lives = next.remainingLives))
        assertNull(adjudicate(37_701L, deadline = next.nextDeadlineMs, lives = next.remainingLives))
        assertEquals(LocalPlayerTimeout(1, 72_702L, false),
            adjudicate(37_702L, deadline = next.nextDeadlineMs, lives = next.remainingLives))
    }

    @Test fun lastLifeAndClassicTimeoutAreTerminalAndNeverChargeAgain() {
        assertEquals(LocalPlayerTimeout(0, 0L, true), adjudicate(1_851L, lives = 1))
        assertEquals(LocalPlayerTimeout(3, 0L, true), adjudicate(1_851L, format = "classic"))
        assertNull(adjudicate(9_000L, ended = true))
    }

    @Test fun nonlocalBotUntimedAndUnopenedPathsDoNotExpire() {
        assertNull(adjudicate(9_000L, isOnline = true))
        assertNull(adjudicate(9_000L, openingReady = false))
        assertNull(adjudicate(9_000L, isMyTurn = false))
        assertNull(adjudicate(9_000L, isBotThinking = true))
        assertNull(adjudicate(9_000L, deadline = 0L))
        assertNull(adjudicate(9_000L, duration = 0L))
    }

    @Test fun tickerOnlyRunsForActiveTimedLocalPlayerTurn() {
        fun eligible(online: Boolean = false, opening: Boolean = true, mine: Boolean = true,
                     bot: Boolean = false, ended: Boolean = false, deadline: Long = 1_000L,
                     duration: Long = 35_000L) =
            localPlayerDeadlineTickerEligible(online, opening, mine, bot, ended, deadline, duration)

        assertTrue(eligible())
        assertFalse(eligible(online = true))
        assertFalse(eligible(opening = false))
        assertFalse(eligible(mine = false))
        assertFalse(eligible(bot = true))
        assertFalse(eligible(ended = true))
        assertFalse(eligible(deadline = 0L))
        assertFalse(eligible(deadline = -1L))
        assertFalse(eligible(duration = 0L))
        assertFalse(eligible(duration = -1L))

        // Bot reply returns control and arms a real deadline; a renewed life
        // remains eligible in the same player turn, while terminal loss stops.
        assertTrue(eligible(deadline = 36_851L))
        assertFalse(eligible(ended = true, deadline = 0L))
    }

    @Test fun deadlineArithmeticDoesNotOverflow() {
        assertNull(adjudicate(Long.MAX_VALUE, deadline = Long.MAX_VALUE - 850L))
        assertEquals(LocalPlayerTimeout(2, Long.MAX_VALUE, false),
            adjudicate(Long.MAX_VALUE, deadline = Long.MAX_VALUE - 851L))
    }
}
