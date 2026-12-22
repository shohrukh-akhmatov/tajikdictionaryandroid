package com.shohlabs.langlearn.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InteractiveWidgetLegacyActionTest {
    @Test
    fun eachLegacyActionOnlyRequestsNeutralRedraw() {
        val actions = listOf(
            InteractiveFlashcardWidget.ACTION_REVEAL,
            InteractiveFlashcardWidget.ACTION_KNOW,
            InteractiveFlashcardWidget.ACTION_NEXT,
        )
        val effects = mutableListOf<String>()
        for (action in actions) {
            assertTrue(isLegacyInteractiveWidgetAction(action))
            assertTrue(redactLegacyInteractiveWidgetAction(action) { effects += "neutral redraw" })
        }
        assertEquals(listOf("neutral redraw", "neutral redraw", "neutral redraw"), effects)
    }

    @Test
    fun unknownActionDoesNothingAndLegacyReplayNeverSelectsLearnerOrCard() {
        var redraws = 0
        assertFalse(redactLegacyInteractiveWidgetAction("unknown") { error("unknown action") })
        assertFalse(redactLegacyInteractiveWidgetAction("") { error("blank action") })
        repeat(5) {
            assertTrue(redactLegacyInteractiveWidgetAction(InteractiveFlashcardWidget.ACTION_KNOW) {
                redraws++
            })
        }
        assertEquals(5, redraws)
        // No mutable learner/card/grade callback exists in the legacy action API.
    }
}
