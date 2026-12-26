package com.shohlabs.langlearn.ui.share

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChessClockShareCopyTest {
    @Test fun chessBankUsesPerPlayerCopyAndLegacyUsesPerTurnCopy() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val chess = ShareCardsContent.duelResult(context, true, "timeout", "Rival", "en",
            45, 5, "example", 3, usesChessBank = true)
        assertEquals(context.getString(R.string.duel_share_time_per_player), chess.stats.last().label)
        assertEquals(context.getString(R.string.share_chess_duel_subtitle, "Rival", 45, "EN"), chess.subtitle)
        assertEquals(context.getString(R.string.share_chess_duel_badge, 45), chess.badge)
        val legacy = ShareCardsContent.duelResult(context, true, "timeout", "Rival", "en",
            45, 5, "example", 3)
        assertEquals(context.getString(R.string.duel_share_turn_time), legacy.stats.last().label)
        assertEquals(context.getString(R.string.share_duel_subtitle, "Rival", 45, "EN"), legacy.subtitle)
    }
}
