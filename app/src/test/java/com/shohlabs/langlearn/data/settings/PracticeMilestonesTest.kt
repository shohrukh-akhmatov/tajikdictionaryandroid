package com.shohlabs.langlearn.data.settings

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PracticeMilestonesTest {
    private val monday = LocalDate.of(2026, 12, 21)
    private val dayMs = PracticeMilestones.DAY_MS

    @Test fun thirdActiveDayAndFiftiethItemAreEachAppliedOnceAcrossRestart() {
        var state = PracticeMilestones.empty(monday, 5)
        for (day in listOf(0L, 2L, 4L)) {
            for (id in 1L..5L) {
                state = state.record(monday.plusDays(day), day * dayMs + id, id, id <= 4, 5)
            }
            state = requireNotNull(PracticeMilestones.decode(state.encode()))
            if (day < 4) assertEquals(0L, state.untilMs)
        }
        val friday = monday.plusDays(4)
        assertEquals(5 * dayMs + 1, state.untilMs)
        assertNull(state.suggestion(friday, 5)) // Weekly habit allows gaps. Goal increase requires consecutive days.
        var consecutive = PracticeMilestones.empty(monday, 5)
        repeat(3) { day ->
            for (id in 1L..5L) consecutive = consecutive.record(monday.plusDays(day.toLong()), day * dayMs + id, id, id <= 4, 5)
        }
        assertEquals(10, consecutive.suggestion(monday.plusDays(2), 5))
        assertNull(state.suggestion(friday, 10))
        assertEquals(state, state.record(friday, 4 * dayMs + 100, 5, true, 5))
        assertEquals(state, state.record(monday, 5 * dayMs, 6, true, 5))
        for (id in 6L..49L) state = state.record(friday, 4 * dayMs + id, id, true, 5)
        assertEquals(5 * dayMs + 1, state.untilMs)
        state = state.record(friday, 4 * dayMs + 50, 50, true, 5)
        assertEquals(5 * dayMs + 50, state.untilMs)
        assertEquals(state, state.record(friday, 4 * dayMs + 51, 51, true, 5))
        val next = state.record(monday.plusWeeks(1), 7 * dayMs, 1, true, 5)
        assertEquals(1, next.weekDays)
        assertEquals(state.untilMs, next.untilMs)
        assertNull(PracticeMilestones.decode(state.encode() + ",50"))
    }

    @Test fun missesOfferLowerGoalWithoutResetOrAutomaticChange() {
        var state = PracticeMilestones.empty(monday, 15)
        repeat(3) { state = state.record(monday.plusDays(it.toLong()), it * dayMs + 1, 1, true, 15) }
        assertEquals(10, state.suggestion(monday.plusDays(2), 15))
        assertEquals(15, state.goal)
        assertNull(state.suggestion(monday.plusDays(3), 15))
    }
}
