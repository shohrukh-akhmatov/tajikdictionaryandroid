package com.shohlabs.langlearn.ambient

import android.app.NotificationManager
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientNotificationActionAdmissionTest {
    @Test
    fun onlyScheduledReminderAndTrialActionsAreAdmitted() {
        assertEquals(
            setOf(AmbientLessonScheduler.ACTION_SHOW_LESSON, AmbientLessonScheduler.ACTION_TRIAL_REMINDER),
            AmbientActionReceiver.CUSTOM_ACTIONS,
        )
        assertTrue(AmbientActionReceiver.acceptsCustomAction(AmbientLessonScheduler.ACTION_SHOW_LESSON))
        assertTrue(AmbientActionReceiver.acceptsCustomAction(AmbientLessonScheduler.ACTION_TRIAL_REMINDER))
        for (action in listOf(
            null, "", "unknown",
            AmbientLessonScheduler.ACTION_KNOW, AmbientLessonScheduler.ACTION_REVEAL,
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
        )) {
            assertFalse(AmbientActionReceiver.acceptsCustomAction(action))
        }
    }

    @Test
    fun neutralReminderRequiresExplicitChoiceAndAllActualNotificationAdmission() {
        val openChannel = NotificationManager.IMPORTANCE_DEFAULT
        assertTrue(canPostNeutralLesson(true, 8, true, true, openChannel))
        assertTrue(canPostNeutralLesson(true, 21, true, true, openChannel))
        assertFalse(canPostNeutralLesson(false, 12, true, true, openChannel))
        assertFalse(canPostNeutralLesson(true, 12, false, true, openChannel))
        assertFalse(canPostNeutralLesson(true, 12, true, false, openChannel))
        assertFalse(canPostNeutralLesson(true, 12, true, true, null))
        assertFalse(canPostNeutralLesson(true, 12, true, true, NotificationManager.IMPORTANCE_NONE))
    }

    @Test
    fun neutralReminderNeverPostsInsideQuietHoursOrWithInvalidHour() {
        for (hour in listOf(-1, 0, 7, 22, 23, 24)) {
            assertFalse(canPostNeutralLesson(true, hour, true, true, NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    @Test
    fun systemReceiverKeepsOnlyBootPackageReplacementTimezoneAndClockTriggers() {
        assertEquals(
            setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_TIME_CHANGED),
            NotificationLessonReceiver.SYSTEM_ACTIONS,
        )
        assertFalse(AmbientLessonScheduler.ACTION_KNOW in NotificationLessonReceiver.SYSTEM_ACTIONS)
        assertFalse(AmbientLessonScheduler.ACTION_REVEAL in NotificationLessonReceiver.SYSTEM_ACTIONS)
    }
}
