package com.shohlabs.langlearn.ambient

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.shohlabs.langlearn.MainActivity
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles Firebase Cloud Messaging token refreshes and incoming push notifications
 * (e.g. generic, privacy-safe Word Duel challenges from `zabonomuz`).
 */
class JahonMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        FcmRegistration.saveToken(applicationContext, token)
        if (FcmRegistration.isOptedIn(applicationContext)) {
            serviceScope.launch {
                FcmRegistration.uploadToken(applicationContext, token, notificationsOptIn = true)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        FcmRegistration.ensureChannel(applicationContext)
        val title = message.notification?.title
            ?: message.data["title"]
            ?: getString(R.string.app_name)
        val body = message.notification?.body
            ?: message.data["body"]
            ?: return

        if (ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            message.data["callId"]?.let { putExtra("fcm_call_id", it) }
            message.data["lang"]?.let { putExtra("fcm_lang", it) }
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            message.messageId?.hashCode() ?: 7101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(applicationContext, FcmRegistration.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pi)
            .build()

        NotificationManagerCompat.from(applicationContext)
            .notify(message.messageId?.hashCode() ?: 7101, notification)
    }
}

/**
 * Coordinates FCM registration token caching and syncing to the `upsertFcmToken` Cloud Function.
 * Performs no network calls unless notifications are explicitly opted in.
 */
object FcmRegistration {
    const val CHANNEL_ID = "jahon_push"
    private const val PREFS_NAME = "jahon_fcm_v1"
    private const val KEY_TOKEN = "token"
    private const val KEY_OPT_IN = "opt_in"
    private const val KEY_QUIET_START = "quiet_start"
    private const val KEY_QUIET_END = "quiet_end"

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
    }

    fun saveToken(context: Context, token: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TOKEN, token)
            .apply()
    }

    fun isOptedIn(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_OPT_IN, false)

    fun syncPreferences(
        context: Context,
        notificationsOptIn: Boolean,
        quietStartHour: Int = 22,
        quietEndHour: Int = 8,
    ) {
        val appContext = context.applicationContext
        ensureChannel(appContext)
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OPT_IN, notificationsOptIn)
            .putInt(KEY_QUIET_START, quietStartHour.coerceIn(0, 23))
            .putInt(KEY_QUIET_END, quietEndHour.coerceIn(0, 23))
            .apply()

        if (!notificationsOptIn) return

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (!task.isSuccessful) return@addOnCompleteListener
            val token = task.result?.trim().orEmpty()
            if (token.isEmpty()) return@addOnCompleteListener
            saveToken(appContext, token)
            scope.launch {
                uploadToken(appContext, token, notificationsOptIn = true)
            }
        }
    }

    suspend fun uploadToken(
        context: Context,
        token: String,
        notificationsOptIn: Boolean,
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val quietStart = prefs.getInt(KEY_QUIET_START, 22)
        val quietEnd = prefs.getInt(KEY_QUIET_END, 8)
        return SupabaseSyncClient.upsertFcmToken(
            token = token,
            platform = "android",
            quietStartHour = quietStart,
            quietEndHour = quietEnd,
            notificationsOptIn = notificationsOptIn,
        )
    }
}
