package com.shohlabs.langlearn.ambient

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
        )) {
            assertFalse(AmbientActionReceiver.acceptsCustomAction(action))
        }
    }

    @Test
    fun systemReceiverKeepsOnlyBootPackageReplacementAndTimezoneTriggers() {
        assertEquals(
            setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIMEZONE_CHANGED),
            NotificationLessonReceiver.SYSTEM_ACTIONS,
        )
        assertFalse(AmbientLessonScheduler.ACTION_KNOW in NotificationLessonReceiver.SYSTEM_ACTIONS)
        assertFalse(AmbientLessonScheduler.ACTION_REVEAL in NotificationLessonReceiver.SYSTEM_ACTIONS)
    }
}
