package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AchievementStateLabelTest {
    @Test
    fun earnedAndUnearnedBadgesExposeDifferentLocalizedStates() {
        assertEquals(R.string.achievement_state_earned, achievementStateLabel(true))
        assertEquals(R.string.achievement_state_not_yet_earned, achievementStateLabel(false))
        assertNotEquals(achievementStateLabel(true), achievementStateLabel(false))
    }
}
