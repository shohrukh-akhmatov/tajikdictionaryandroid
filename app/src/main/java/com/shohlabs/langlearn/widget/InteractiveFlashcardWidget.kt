package com.shohlabs.langlearn.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.MainActivity
import com.shohlabs.langlearn.R

/**
 * Legacy queued actions have no learner, mounted store, card or attempt receipt.
 * Their only permitted effect is replacing the cached surface with a neutral one.
 */
internal fun isLegacyInteractiveWidgetAction(action: String): Boolean =
    action == InteractiveFlashcardWidget.ACTION_REVEAL ||
        action == InteractiveFlashcardWidget.ACTION_KNOW ||
        action == InteractiveFlashcardWidget.ACTION_NEXT

internal fun redactLegacyInteractiveWidgetAction(action: String, redrawNeutral: () -> Unit): Boolean {
    if (!isLegacyInteractiveWidgetAction(action)) return false
    redrawNeutral()
    return true
}

/** Unique activity action: never shares the null-action WOTD/legacy entry token. */
internal fun neutralInteractiveWidgetOpenIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java).apply {
        action = InteractiveFlashcardWidget.ACTION_OPEN_APP
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

/**
 * Neutral home-screen containment until Android launcher-cache revocation and
 * actual owner-bound inline review can be proven. No personal row is read here.
 */
class InteractiveFlashcardWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                renderNeutralWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        // Old private actions still arrive through the non-exported receiver.
        // They can never be interpreted as a reveal or grade for today's learner.
    }

    internal fun handleWidgetAction(
        context: Context,
        action: String,
        pending: BroadcastReceiver.PendingResult?,
    ) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                redactLegacyInteractiveWidgetAction(action) {
                    val manager = AppWidgetManager.getInstance(context)
                    val ids = manager.getAppWidgetIds(ComponentName(context, InteractiveFlashcardWidget::class.java))
                    renderNeutralWidgets(context, manager, ids)
                }
            } finally {
                pending?.finish()
            }
        }
    }

    private fun renderNeutralWidgets(
        context: Context,
        manager: AppWidgetManager,
        widgetIds: IntArray,
    ) = synchronized(renderLock) {
        // Cancel exact legacy broadcast tokens (shared across these widgets only).
        // A broadcast already queued is still safely refused by the receiver above.
        cancelLegacyAction(context, ACTION_REVEAL, 1)
        cancelLegacyAction(context, ACTION_KNOW, 2)
        cancelLegacyAction(context, ACTION_NEXT, 3)

        for (id in widgetIds) {
            // Legacy null-action entry tokens can overlap public WOTD request codes.
            // Do not cancel or update them. The distinct action isolates newly rendered
            // neutral clicks even when numerical request codes coincide.
            // Old cached text and clicks remain a device-level verification gate.
            val openIntent = neutralInteractiveWidgetOpenIntent(context)
            val openPi = PendingIntent.getActivity(
                context,
                id + 50,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val views = RemoteViews(context.packageName, R.layout.widget_interactive_flashcard).apply {
                setTextViewText(R.id.iw_headword, context.getString(R.string.app_name))
                setTextViewText(R.id.iw_meaning, "")
                setTextViewText(R.id.iw_btn_reveal, context.getString(R.string.widget_open_app))
                setViewVisibility(R.id.iw_btn_reveal, View.VISIBLE)
                setTextViewText(R.id.iw_btn_know, "")
                setTextViewText(R.id.iw_btn_next, "")
                setViewVisibility(R.id.iw_btn_know, View.GONE)
                setViewVisibility(R.id.iw_btn_next, View.GONE)
                setOnClickPendingIntent(R.id.iw_headword, openPi)
                setOnClickPendingIntent(R.id.iw_btn_reveal, openPi)
                // Replace any cached click bindings even on hidden views.
                setOnClickPendingIntent(R.id.iw_btn_know, openPi)
                setOnClickPendingIntent(R.id.iw_btn_next, openPi)
            }
            manager.updateAppWidget(id, views)
        }
    }

    private fun cancelLegacyAction(context: Context, action: String, requestCode: Int) {
        val intent = Intent(context, WidgetActionReceiver::class.java).apply { this.action = action }
        PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.cancel()
    }

    companion object {
        const val ACTION_REVEAL = "com.shohlabs.langlearn.widget.ACTION_REVEAL"
        const val ACTION_KNOW = "com.shohlabs.langlearn.widget.ACTION_KNOW"
        const val ACTION_NEXT = "com.shohlabs.langlearn.widget.ACTION_NEXT"
        const val ACTION_OPEN_APP = "com.shohlabs.langlearn.widget.INTERACTIVE_ACTION_OPEN_APP"
        private val renderLock = Any()
    }
}

/** Non-exported receiver for old interactive widget buttons; redraw only. */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (!isLegacyInteractiveWidgetAction(action)) return
        InteractiveFlashcardWidget().handleWidgetAction(context, action, goAsync())
    }
}
