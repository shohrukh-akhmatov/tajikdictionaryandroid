package com.shohlabs.langlearn.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.MainActivity
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.TajikDictionaryApp
import com.shohlabs.langlearn.domain.model.LearningSkill

/** Interactive micro-flashcard home-screen widget (Reveal / I Know ✓ / Next ↻). */
class InteractiveFlashcardWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                renderWidgets(context, appWidgetManager, appWidgetIds, offsetDelta = 0, forceReveal = false)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action in listOf(ACTION_REVEAL, ACTION_KNOW, ACTION_NEXT)) {
            // Custom widget actions are delivered to the non-exported WidgetActionReceiver.
            return
        }
    }

    internal fun handleWidgetAction(
        context: Context,
        action: String,
        pending: BroadcastReceiver.PendingResult?,
    ) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as TajikDictionaryApp
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, InteractiveFlashcardWidget::class.java))
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                when (action) {
                    ACTION_REVEAL -> renderWidgets(context, mgr, ids, offsetDelta = 0, forceReveal = true)
                    ACTION_KNOW -> {
                        val mode = app.container.settings.studyMode.first()
                        val idx = prefs.getInt(KEY_OFFSET, 0)
                        val progress = app.container.userData.flashcards.first()
                        val excluded = progress
                            .filter { it.isKnownSkipped || it.isSuspended != 0 }
                            .map { it.entryId }
                            .toSet()
                        val cands = app.container.dictionary.learningCandidates(
                            mode = mode,
                            limit = 25,
                            excludingIds = excluded,
                        )
                        cands.getOrNull(idx % cands.size.coerceAtLeast(1))?.let { card ->
                            app.container.userData.recordAmbientReview(
                                entryId = card.entryId,
                                language = card.language,
                                headword = card.headword,
                                preview = card.preview,
                                knewIt = true,
                                skill = LearningSkill.RECOGNITION,
                            )
                        }
                        renderWidgets(context, mgr, ids, offsetDelta = 1, forceReveal = false)
                    }
                    ACTION_NEXT -> renderWidgets(context, mgr, ids, offsetDelta = 1, forceReveal = false)
                }
            } finally {
                pending?.finish()
            }
        }
    }

    private suspend fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        widgetIds: IntArray,
        offsetDelta: Int,
        forceReveal: Boolean,
    ) {
        if (widgetIds.isEmpty()) return
        val app = context.applicationContext as TajikDictionaryApp
        val mode = app.container.settings.studyMode.first()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextOffset = (prefs.getInt(KEY_OFFSET, 0) + offsetDelta).coerceAtLeast(0)
        prefs.edit().putInt(KEY_OFFSET, nextOffset).apply()

        val progress = app.container.userData.flashcards.first()
        val excluded = progress
            .filter { it.isKnownSkipped || it.isSuspended != 0 }
            .map { it.entryId }
            .toSet()
        val cands = app.container.dictionary.learningCandidates(
            mode = mode,
            limit = 25,
            excludingIds = excluded,
        )
        val card = cands.getOrNull(if (cands.isEmpty()) 0 else nextOffset % cands.size)

        for (id in widgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_interactive_flashcard).apply {
                setTextViewText(R.id.iw_headword, card?.headword ?: context.getString(R.string.app_name))
                setTextViewText(
                    R.id.iw_meaning,
                    if (forceReveal && card != null) card.preview else context.getString(R.string.study_reveal),
                )
                setOnClickPendingIntent(R.id.iw_btn_reveal, broadcastPi(context, ACTION_REVEAL, 1))
                setOnClickPendingIntent(R.id.iw_btn_know, broadcastPi(context, ACTION_KNOW, 2))
                setOnClickPendingIntent(R.id.iw_btn_next, broadcastPi(context, ACTION_NEXT, 3))

                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    if (card != null) putExtra(WordOfTheDayWidget.EXTRA_ENTRY_ID, card.entryId)
                }
                val openPi = PendingIntent.getActivity(
                    context,
                    id + 50,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                setOnClickPendingIntent(R.id.iw_headword, openPi)
            }
            manager.updateAppWidget(id, views)
        }
    }

    private fun broadcastPi(context: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, WidgetActionReceiver::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_REVEAL = "com.shohlabs.langlearn.widget.ACTION_REVEAL"
        const val ACTION_KNOW = "com.shohlabs.langlearn.widget.ACTION_KNOW"
        const val ACTION_NEXT = "com.shohlabs.langlearn.widget.ACTION_NEXT"
        private const val PREFS_NAME = "interactive_widget_state"
        private const val KEY_OFFSET = "card_offset"
    }
}

/** Non-exported receiver for interactive widget button actions. */
class WidgetActionReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in setOf(
                InteractiveFlashcardWidget.ACTION_REVEAL,
                InteractiveFlashcardWidget.ACTION_KNOW,
                InteractiveFlashcardWidget.ACTION_NEXT,
            )
        ) return
        InteractiveFlashcardWidget().handleWidgetAction(context, action, goAsync())
    }
}
