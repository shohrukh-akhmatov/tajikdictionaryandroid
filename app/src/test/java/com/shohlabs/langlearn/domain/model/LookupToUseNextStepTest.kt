package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.domain.model.LookupToUseNextStep.Action
import com.shohlabs.langlearn.domain.model.LookupToUseNextStep.Snapshot
import com.shohlabs.langlearn.domain.model.LookupToUseNextStep.Source
import com.shohlabs.langlearn.domain.model.LookupToUseNextStep.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LookupToUseNextStepTest {
    private val saved = Target("saved:1", Source.SAVED, approved = true)
    private val starter = Target("starter:1", Source.REVIEWED_STARTER, approved = true)

    @Test fun prioritizesDueWorkThenAuthenticTask() {
        val input = Snapshot(saved, 100L, 100L, 99L, authenticTaskReady = true)
        val delayed = LookupToUseNextStep.select(input)
        assertEquals(Action.DELAYED_RECALL, delayed.action)
        assertEquals(saved.id, delayed.targetId)
        assertEquals(Action.RECALL, LookupToUseNextStep.select(input.copy(delayedDueAtMs = 101L)).action)
        assertEquals(Action.AUTHENTIC_TASK, LookupToUseNextStep.select(input.copy(delayedDueAtMs = 0L, recallDueAtMs = -1L)).action)
    }

    @Test fun noLaunchWithoutApprovedTargetAndValidClock() {
        val invalid = listOf(null, saved.copy(approved = false), saved.copy(id = " "))
        for (target in invalid) {
            val decision = LookupToUseNextStep.select(Snapshot(target, 100L, 1L, 1L, true))
            assertEquals(Action.NONE, decision.action)
            assertNull(decision.targetId)
        }
        assertEquals(Action.NONE, LookupToUseNextStep.select(Snapshot(saved, 0L, authenticTaskReady = true)).action)
    }

    @Test fun onlyReviewedStarterFallsBackAndStarterDoesNotInheritSavedDueWork() {
        assertEquals(Action.NONE, LookupToUseNextStep.select(Snapshot(saved, 100L)).action)
        assertEquals(Action.REVIEWED_STARTER, LookupToUseNextStep.select(Snapshot(starter, 100L, 1L, 1L)).action)
        assertEquals(Action.NONE, LookupToUseNextStep.select(Snapshot(starter.copy(approved = false), 100L)).action)
    }
}
