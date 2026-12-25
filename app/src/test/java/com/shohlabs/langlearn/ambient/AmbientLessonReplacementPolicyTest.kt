package com.shohlabs.langlearn.ambient

import com.shohlabs.langlearn.data.settings.AmbientReminderOccurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmbientLessonReplacementPolicyTest {
    private val previous = AmbientReminderOccurrence(
        generation = "11111111-1111-4111-8111-111111111111",
        occurrence = "22222222-2222-4222-8222-222222222222",
        atMs = 1_800_000_000_000L,
        zoneId = "Asia/Dushanbe",
    )

    @Test fun exactReusedReceiptDoesNotPreCancelItsPendingIntent() {
        assertNull(previousLessonAlarmToRetire(previous, previous))
        assertNull(previousLessonAlarmToRetire(previous, previous.copy()))
    }

    @Test fun removedOrSupersededReceiptStillCancelsOriginalIdentity() {
        assertEquals(previous, previousLessonAlarmToRetire(previous, null))
        val changed = listOf(
            previous.copy(generation = "33333333-3333-4333-8333-333333333333"),
            previous.copy(occurrence = "44444444-4444-4444-8444-444444444444"),
            previous.copy(atMs = previous.atMs + 1L),
            previous.copy(zoneId = "UTC"),
        )
        for (next in changed) assertEquals(previous, previousLessonAlarmToRetire(previous, next))
    }

    @Test fun noPriorReceiptDoesNotInventAnAlarmToCancel() {
        assertNull(previousLessonAlarmToRetire(null, previous))
        assertNull(previousLessonAlarmToRetire(null, null))
    }
}
