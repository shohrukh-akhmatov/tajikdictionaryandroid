package com.shohlabs.langlearn.ambient

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.shohlabs.langlearn.MainActivity
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.AmbientReminderOccurrence
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.isAmbientReminderUuid
import java.time.ZoneId

/**
 * The Settings planner reuses an exact occurrence only for an unconsumed future
 * reminder. Re-arming that same PendingIntent replaces its alarm on Android;
 * pre-canceling it would unnecessarily lose the existing alarm if re-arm fails
 * before AlarmManager.set. Never assume that a reused receipt has a scheduled alarm.
 */
internal fun previousLessonAlarmToRetire(
    previous: AmbientReminderOccurrence?,
    next: AmbientReminderOccurrence?,
): AmbientReminderOccurrence? = previous?.takeUnless { it == next }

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

    private const val EXTRA_ALARM_GENERATION = "ambient_alarm_generation_v1"
    private const val EXTRA_ALARM_ID = "ambient_alarm_id_v1"
    private const val EXTRA_ALARM_AT = "ambient_alarm_at_v1"
    private const val EXTRA_ALARM_ZONE = "ambient_alarm_zone_v1"

    private fun alarmData(id: String): Uri = Uri.parse("zabonomuz-ambient://lesson/$id")

    private fun lessonAlarmIntent(context: Context, occurrence: AmbientReminderOccurrence): Intent =
        Intent(context, AmbientActionReceiver::class.java).apply {
            action = ACTION_SHOW_LESSON
            data = alarmData(occurrence.occurrence)
            putExtra(EXTRA_ALARM_GENERATION, occurrence.generation)
            putExtra(EXTRA_ALARM_ID, occurrence.occurrence)
            putExtra(EXTRA_ALARM_AT, occurrence.atMs)
            putExtra(EXTRA_ALARM_ZONE, occurrence.zoneId)
        }

    internal fun alarmOccurrence(intent: Intent): AmbientReminderOccurrence? = runCatching {
        if (intent.action != ACTION_SHOW_LESSON) return@runCatching null
        val generation = intent.getStringExtra(EXTRA_ALARM_GENERATION) ?: return@runCatching null
        val occurrence = intent.getStringExtra(EXTRA_ALARM_ID) ?: return@runCatching null
        val atMs = intent.getLongExtra(EXTRA_ALARM_AT, -1L)
        val zone = intent.getStringExtra(EXTRA_ALARM_ZONE) ?: return@runCatching null
        if (!isAmbientReminderUuid(generation) || !isAmbientReminderUuid(occurrence) ||
            atMs <= 0L || intent.data != alarmData(occurrence) || ZoneId.of(zone).id != zone)
            return@runCatching null
        AmbientReminderOccurrence(generation, occurrence, atMs, zone)
    }.getOrNull()

    // The previous exact alarm ID and the old generation-less lesson alarm are
    // the only alarm identities retired here; no trial/widget PendingIntent.
    private fun cancelLessonAlarms(context: Context, previous: AmbientReminderOccurrence?) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        val intents = listOfNotNull(
            Intent(context, AmbientActionReceiver::class.java).apply { action = ACTION_SHOW_LESSON },
            previous?.let { lessonAlarmIntent(context, it) },
        )
        for (intent in intents) runCatching {
            PendingIntent.getBroadcast(context, NOTIFICATION_ID, intent, flags)?.let { pending ->
                alarm?.cancel(pending)
                pending.cancel()
            }
        }
    }

    internal fun cancelCurrentLesson(context: Context, previous: AmbientReminderOccurrence?) {
        cancelLessonAlarms(context, previous)
        retireLegacyLessonNotification(context)
    }

    internal suspend fun reconcile(
        context: Context,
        settings: SettingsRepository,
        delivered: AmbientReminderOccurrence? = null,
        post: (() -> Boolean)? = null,
    ) {
        settings.withAmbientReminderSchedule(
            System.currentTimeMillis(), ZoneId.systemDefault(), delivered,
        ) { plan ->
            // Retire the generation-less legacy alarm and any superseded
            // occurrence, but leave an exact reused PendingIntent alone before
            // set(). Even on boot, set() is still attempted below.
            cancelLessonAlarms(context, previousLessonAlarmToRetire(plan.previous, plan.next))
            if (plan.retireDelivered) retireLegacyLessonNotification(context)
            plan.next?.let { next ->
                runCatching {
                    ensureChannel(context)
                    val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                        ?: return@runCatching
                    val pending = PendingIntent.getBroadcast(
                        context, NOTIFICATION_ID, lessonAlarmIntent(context, next),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    // A local-calendar one-shot, not a fixed 24-hour repetition.
                    alarm.set(AlarmManager.RTC_WAKEUP, next.atMs, pending)
                }
            }
            // Only the receiver's final synchronous OS/quiet-hour admission
            // can post a consumed current occurrence. No cadence inference.
            if (plan.deliver && post?.invoke() == true) {
                postLessonNotification(context, plan.lockScreenPrivate, plan.suggestionIndex)
            }
        }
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
            if (nm.activeNotifications.any { it.id == NOTIFICATION_ID }) {
                nm.cancel(NOTIFICATION_ID)
            }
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
    fun postLessonNotification(context: Context, lockScreenPrivate: Boolean, suggestionIndex: Int = 0) {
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
            .setContentText(context.getString(when (suggestionIndex) {
                1 -> R.string.ambient_local_lesson
                2 -> R.string.ambient_local_bot_duel
                else -> R.string.ambient_local_word_practice
            }))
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
