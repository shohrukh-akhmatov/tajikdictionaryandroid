package com.shohlabs.langlearn.ambient

import android.Manifest
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.TajikDictionaryApp
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import java.time.ZoneId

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
            Intent.ACTION_TIME_CHANGED,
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
        if (action == AmbientLessonScheduler.ACTION_SHOW_LESSON &&
            AmbientLessonScheduler.alarmOccurrence(intent) == null) return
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

/** Neutral reminder admission only; no learner state or delivery receipt is inferred. */
internal fun canPostNeutralLesson(
    enabled: Boolean,
    hour: Int,
    appNotificationsEnabled: Boolean,
    runtimePermissionGranted: Boolean,
    channelImportance: Int?,
): Boolean =
    enabled &&
        hour in 0..23 && !ZeroWillpowerEngine.isQuietHour(hour) &&
        appNotificationsEnabled && runtimePermissionGranted &&
        channelImportance != null && channelImportance > NotificationManager.IMPORTANCE_NONE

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
            // A neutral local alarm needs only the shared preferences/fence.
            // Do not mount the interactive Room/dictionary container on a cold wake.
            val settings = app.reminderSettings

            when (intent.action) {
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_TIME_CHANGED -> {
                    if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                        AmbientLessonScheduler.retireLegacyLessonNotification(context)
                    }
                    AmbientLessonScheduler.reconcile(context, settings)
                    // Clock changes only re-arm the local engagement alarm; do not
                    // expand the existing trial-reminder behavior.
                    if (intent.action == Intent.ACTION_TIME_CHANGED) return@launch
                    val trialStart = settings.trialStartEpochMs.first()
                    if (com.shohlabs.langlearn.BuildConfig.PLAY_BILLING_ENABLED && trialStart > 0L && !settings.plusActive.first()) {
                        AmbientLessonScheduler.scheduleTrialReminder(
                            context,
                            trialStart + 5L * AmbientLessonScheduler.DAY_MS,
                        )
                    }
                }

                AmbientLessonScheduler.ACTION_SHOW_LESSON -> {
                    val occurrence = AmbientLessonScheduler.alarmOccurrence(intent) ?: return@launch
                    AmbientLessonScheduler.reconcile(context, settings, occurrence) {
                        // The exact neutral occurrence is already admitted and
                        // consumed under the same local Settings fence. Recheck
                        // current system permission/quiet hour immediately before
                        // posting; the OS can still revoke asynchronously.
                        runCatching {
                            val manager = context.getSystemService(NotificationManager::class.java)
                                ?: return@runCatching false
                            val runtimePermissionGranted =
                                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                                    PackageManager.PERMISSION_GRANTED
                            val zone = ZoneId.systemDefault()
                            val now = System.currentTimeMillis()
                            zone.id == occurrence.zoneId && now >= occurrence.atMs &&
                                java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate() ==
                                java.time.Instant.ofEpochMilli(occurrence.atMs).atZone(zone).toLocalDate() &&
                                canPostNeutralLesson(
                                    enabled = true,
                                    hour = java.time.Instant.ofEpochMilli(now).atZone(zone).hour,
                                    appNotificationsEnabled = manager.areNotificationsEnabled(),
                                    runtimePermissionGranted = runtimePermissionGranted,
                                    channelImportance = manager.getNotificationChannel(
                                        AmbientLessonScheduler.CHANNEL_ID,
                                    )?.importance,
                                )
                        }.getOrDefault(false)
                    }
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
