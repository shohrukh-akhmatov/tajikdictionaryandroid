package com.shohlabs.langlearn.ambient

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.TajikDictionaryApp
import com.shohlabs.langlearn.domain.model.NotificationCadence
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import java.util.Calendar

/**
 * Handles system broadcasts (boot / package replaced / timezone changed) for ambient lessons.
 * Custom in-app actions are handled by the non-exported [AmbientActionReceiver].
 */
open class NotificationLessonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in SYSTEM_ACTIONS) return
        handleAmbientIntent(context, intent, goAsync())
    }

    companion object {
        val SYSTEM_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}

/** Non-exported receiver for notification/widget actions created by this app's PendingIntents. */
class AmbientActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        // Old KNOW/REVEAL handles are not authorization. Ignore before any
        // asynchronous work, preferences, learner storage, or notification mutation.
        if (!acceptsCustomAction(action)) return
        handleAmbientIntent(context, intent, goAsync())
    }

    companion object {
        val CUSTOM_ACTIONS = setOf(
            AmbientLessonScheduler.ACTION_SHOW_LESSON,
            AmbientLessonScheduler.ACTION_TRIAL_REMINDER,
        )

        internal fun acceptsCustomAction(action: String?): Boolean =
            action != null && action in CUSTOM_ACTIONS
    }
}

private fun handleAmbientIntent(
    context: Context,
    intent: Intent,
    pendingResult: BroadcastReceiver.PendingResult?,
) {
    val app = context.applicationContext as? TajikDictionaryApp
    if (app == null) {
        pendingResult?.finish()
        return
    }

    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        try {
            val container = app.container
            val settings = container.settings
            val userData = container.userData

            when (intent.action) {
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIMEZONE_CHANGED -> {
                    if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                        AmbientLessonScheduler.retireLegacyLessonNotification(context)
                    }
                    val enabled = settings.notificationsEnabled.first()
                    val anchor = com.shohlabs.langlearn.domain.model.RoutineAnchor.fromCode(settings.routineAnchor.first())
                    val cadence = NotificationCadence.fromCode(settings.notificationCadence.first())
                    AmbientLessonScheduler.schedule(context, enabled, anchor, cadence)
                    val trialStart = settings.trialStartEpochMs.first()
                    if (com.shohlabs.langlearn.BuildConfig.PLAY_BILLING_ENABLED && trialStart > 0L && !settings.plusActive.first()) {
                        AmbientLessonScheduler.scheduleTrialReminder(
                            context,
                            trialStart + 5L * AmbientLessonScheduler.DAY_MS,
                        )
                    }
                }

                AmbientLessonScheduler.ACTION_SHOW_LESSON -> {
                    val enabled = settings.notificationsEnabled.first()
                    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                    if (!enabled || ZeroWillpowerEngine.isQuietHour(hour)) return@launch

                    val ignored = settings.ignoredNotificationCount.first() + 1
                    val currentCadence = NotificationCadence.fromCode(settings.notificationCadence.first())
                    val nextCadence = ZeroWillpowerEngine.nextNotificationCadence(currentCadence, ignored, hadPositiveEngagement = false)
                    settings.setNotificationCadence(nextCadence.code, ignored)
                    if (currentCadence != nextCadence) {
                        AmbientLessonScheduler.schedule(
                            context = context,
                            enabled = true,
                            anchor = com.shohlabs.langlearn.domain.model.RoutineAnchor.fromCode(settings.routineAnchor.first()),
                            cadence = nextCadence
                        )
                    }

                    val mode = settings.studyMode.first()
                    val progress = userData.flashcards.first()
                    val excluded = progress
                        .filter { it.isKnownSkipped || it.isSuspended != 0 }
                        .map { it.entryId }
                        .toSet()
                    // Keep the prior candidate eligibility check; no entry identity
                    // or content is passed to the reminder or its PendingIntent.
                    if (container.dictionary.learningCandidates(
                            mode = mode,
                            limit = 25,
                            excludingIds = excluded,
                        ).isEmpty()) return@launch
                    AmbientLessonScheduler.postLessonNotification(
                        context = context,
                        lockScreenPrivate = settings.lockScreenPrivate.first(),
                    )
                }

                AmbientLessonScheduler.ACTION_TRIAL_REMINDER -> {
                    if (!com.shohlabs.langlearn.BuildConfig.PLAY_BILLING_ENABLED) return@launch
                    if (settings.plusActive.first()) return@launch
                    val trialStart = settings.trialStartEpochMs.first()
                    if (trialStart > 0L && System.currentTimeMillis() > trialStart + 7L * AmbientLessonScheduler.DAY_MS) {
                        return@launch
                    }
                    AmbientLessonScheduler.postTrialReminderNotification(context)
                }
            }
        } finally {
            pendingResult?.finish()
        }
    }
}
