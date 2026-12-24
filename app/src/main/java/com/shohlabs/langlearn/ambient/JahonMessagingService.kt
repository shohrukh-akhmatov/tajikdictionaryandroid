package com.shohlabs.langlearn.ambient

import android.content.Context
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Remote FCM is unavailable until the current authorized owner, explicit push consent,
 * server-issued recipient/expiry, quiet hours and runtime delivery are independently verified.
 * This unregistered service is an inert backstop, not a remote notification implementation.
 */
class JahonMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = Unit

    override fun onMessageReceived(message: RemoteMessage) = Unit
}

/**
 * Preserve existing callers while the remote capability is held.
 * Local reminder scheduling remains separate and is not changed here.
 */
@Suppress("UNUSED_PARAMETER")
object FcmRegistration {
    const val CHANNEL_ID = "jahon_push"

    fun ensureChannel(context: Context) = Unit

    fun saveToken(context: Context, token: String) = Unit

    fun isOptedIn(context: Context): Boolean = false

    fun syncPreferences(
        context: Context,
        notificationsOptIn: Boolean,
        quietStartHour: Int = 22,
        quietEndHour: Int = 8,
    ) = Unit

    suspend fun uploadToken(
        context: Context,
        token: String,
        notificationsOptIn: Boolean,
    ): Boolean = false
}
