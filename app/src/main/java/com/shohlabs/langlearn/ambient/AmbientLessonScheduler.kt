package com.shohlabs.langlearn.ambient

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.shohlabs.langlearn.MainActivity
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.domain.model.NotificationCadence
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import java.util.Calendar

/**
 * Schedules 3-second micro-lesson notifications aligned with the user's [RoutineAnchor],
 * respecting quiet hours (22:00-08:00), lock-screen privacy, and adaptive back-off.
 */
object AmbientLessonScheduler {
    const val CHANNEL_ID = "zabonomuz_micro_lesson"
    const val TRIAL_CHANNEL_ID = "zabonomuz_trial_reminder"
    const val NOTIFICATION_ID = 7001
    const val TRIAL_NOTIFICATION_ID = 7002
    const val DAY_MS = 86_400_000L

    const val ACTION_SHOW_LESSON = "com.shohlabs.langlearn.ACTION_SHOW_MICRO_LESSON"
    const val ACTION_KNOW = "com.shohlabs.langlearn.ACTION_AMBIENT_KNOW"
    const val ACTION_REVEAL = "com.shohlabs.langlearn.ACTION_AMBIENT_REVEAL"
    const val ACTION_TRIAL_REMINDER = "com.shohlabs.langlearn.ACTION_TRIAL_REMINDER"
    // Different PendingIntent identity from pre-containment entry-specific opens.
    private const val ACTION_OPEN_REMINDER_APP = "com.shohlabs.langlearn.ACTION_OPEN_REMINDER_APP"

    const val EXTRA_ENTRY_ID = "extra_entry_id"
    const val EXTRA_LANG = "extra_lang"
    const val EXTRA_HEADWORD = "extra_headword"
    const val EXTRA_PREVIEW = "extra_preview"
    const val EXTRA_PRIVATE = "extra_private"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.app_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.ambient_channel_desc)
                },
            )
        }
        if (nm.getNotificationChannel(TRIAL_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    TRIAL_CHANNEL_ID,
                    context.getString(R.string.trial_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.trial_channel_desc)
                },
            )
        }
    }

    fun schedule(
        context: Context,
        enabled: Boolean,
        anchor: RoutineAnchor,
        cadence: NotificationCadence,
    ) {
        ensureChannel(context)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, AmbientActionReceiver::class.java).apply {
            action = ACTION_SHOW_LESSON
        }
        val pi = PendingIntent.getBroadcast(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarm.cancel(pi)
        if (!enabled) return

        var targetHour = anchor.defaultHour
        if (ZeroWillpowerEngine.isQuietHour(targetHour)) {
            targetHour = ZeroWillpowerEngine.QUIET_END_HOUR + 1
        }
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, targetHour)
            set(Calendar.MINUTE, anchor.defaultMinute)
            set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, cadence.intervalDays)
            }
        }
        val intervalMs = cadence.intervalDays * AlarmManager.INTERVAL_DAY
        alarm.setInexactRepeating(AlarmManager.RTC_WAKEUP, cal.timeInMillis, intervalMs, pi)
    }

    /**
     * The old action PendingIntents can outlive a package update. Revoke only
     * the exact lesson notification and its two action-specific old broadcast
     * handles; leave alarms, trial reminders, cadence and preferences untouched.
     * Do not cancel the old null-action MainActivity token: a public Word of
     * the Day widget whose widget ID is 7011 can share that PendingIntent identity.
     */
    fun retireLegacyLessonNotification(context: Context) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
        }
        val lookupFlags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        for ((requestCode, action) in listOf(NOTIFICATION_ID + 1 to ACTION_KNOW, NOTIFICATION_ID + 2 to ACTION_REVEAL)) {
            runCatching {
                val legacy = Intent(context, AmbientActionReceiver::class.java).apply { this.action = action }
                PendingIntent.getBroadcast(context, requestCode, legacy, lookupFlags)?.cancel()
            }
        }
    }

    // Personalized words and inline grading require an admitted, durable
    // occurrence receipt. Until then, issue neutral reminders only.
    fun postLessonNotification(context: Context, lockScreenPrivate: Boolean) {
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_REMINDER_APP
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID + 10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val visibility = if (lockScreenPrivate) {
            NotificationCompat.VISIBILITY_PRIVATE
        } else {
            NotificationCompat.VISIBILITY_PUBLIC
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.ambient_notif_open_app))
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .setVisibility(visibility)

        runCatching { nm.notify(NOTIFICATION_ID, builder.build()) }
    }

    /** Schedules a local reminder 2 days before a 7-day trial converts (honest monetization policy). */
    fun scheduleTrialReminder(context: Context, triggerAtMs: Long = System.currentTimeMillis() + 5L * DAY_MS) {
        ensureChannel(context)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, AmbientActionReceiver::class.java).apply {
            action = ACTION_TRIAL_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            TRIAL_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarm.cancel(pi)
        // Never schedule a reminder in the past (e.g. boot after the trial already started).
        if (triggerAtMs <= System.currentTimeMillis()) return
        alarm.set(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
    }

    fun postTrialReminderNotification(context: Context) {
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            TRIAL_NOTIFICATION_ID + 10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, TRIAL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.trial_reminder_title, context.getString(R.string.app_name)))
            .setContentText(context.getString(R.string.trial_reminder_body))
            .setContentIntent(openPi)
            .setAutoCancel(true)
        runCatching { nm.notify(TRIAL_NOTIFICATION_ID, builder.build()) }
    }
}
