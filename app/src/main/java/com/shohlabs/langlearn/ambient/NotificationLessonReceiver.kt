package com.shohlabs.langlearn.ambient

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.TajikDictionaryApp
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.NotificationCadence
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import java.util.Calendar

/** Handles micro-lesson notification alarm triggers and background inline button actions without opening UI. */
class NotificationLessonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext as? TajikDictionaryApp
        if (app == null) {
            pendingResult.finish()
            return
        }

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val container = app.container
                val settings = container.settings
                val userData = container.userData
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    Intent.ACTION_TIMEZONE_CHANGED -> {
                        val enabled = settings.notificationsEnabled.first()
                        val anchor = com.shohlabs.langlearn.domain.model.RoutineAnchor.fromCode(settings.routineAnchor.first())
                        val cadence = NotificationCadence.fromCode(settings.notificationCadence.first())
                        AmbientLessonScheduler.schedule(context, enabled, anchor, cadence)
                        val trialStart = settings.trialStartEpochMs.first()
                        if (trialStart > 0L) {
                            AmbientLessonScheduler.scheduleTrialReminder(context, trialStart)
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
                        val cand = container.dictionary.learningCandidates(mode = mode, limit = 10).firstOrNull()
                            ?: return@launch
                        val isPriv = settings.lockScreenPrivate.first()
                        AmbientLessonScheduler.postLessonNotification(
                            context = context,
                            entryId = cand.entryId,
                            langCode = cand.language.code,
                            headword = cand.headword,
                            preview = cand.preview,
                            revealImmediately = false,
                            lockScreenPrivate = isPriv,
                        )
                    }

                    AmbientLessonScheduler.ACTION_KNOW -> {
                        val id = intent.getLongExtra(AmbientLessonScheduler.EXTRA_ENTRY_ID, -1L)
                        val langCode = intent.getStringExtra(AmbientLessonScheduler.EXTRA_LANG) ?: "tg"
                        val headword = intent.getStringExtra(AmbientLessonScheduler.EXTRA_HEADWORD).orEmpty()
                        val preview = intent.getStringExtra(AmbientLessonScheduler.EXTRA_PREVIEW).orEmpty()
                        if (id > 0L && headword.isNotBlank()) {
                            userData.recordAmbientReview(
                                entryId = id,
                                language = Language.fromCode(langCode),
                                headword = headword,
                                preview = preview,
                                knewIt = true,
                                skill = LearningSkill.RECOGNITION,
                            )
                            settings.setNotificationCadence(NotificationCadence.DAILY.code, 0)
                        }
                        nm.cancel(AmbientLessonScheduler.NOTIFICATION_ID)
                    }

                    AmbientLessonScheduler.ACTION_TRIAL_REMINDER -> {
                        AmbientLessonScheduler.postTrialReminderNotification(context)
                    }

                    AmbientLessonScheduler.ACTION_REVEAL -> {
                        val id = intent.getLongExtra(AmbientLessonScheduler.EXTRA_ENTRY_ID, -1L)
                        val langCode = intent.getStringExtra(AmbientLessonScheduler.EXTRA_LANG) ?: "tg"
                        val headword = intent.getStringExtra(AmbientLessonScheduler.EXTRA_HEADWORD).orEmpty()
                        val preview = intent.getStringExtra(AmbientLessonScheduler.EXTRA_PREVIEW).orEmpty()
                        val isPriv = intent.getBooleanExtra(AmbientLessonScheduler.EXTRA_PRIVATE, true)
                        if (id > 0L && headword.isNotBlank()) {
                            userData.recordAmbientReview(
                                entryId = id,
                                language = Language.fromCode(langCode),
                                headword = headword,
                                preview = preview,
                                knewIt = false,
                                skill = LearningSkill.RECOGNITION,
                            )
                            settings.setNotificationCadence(NotificationCadence.DAILY.code, 0)
                            AmbientLessonScheduler.postLessonNotification(
                                context = context,
                                entryId = id,
                                langCode = langCode,
                                headword = headword,
                                preview = preview,
                                revealImmediately = true,
                                lockScreenPrivate = isPriv,
                            )
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
