package com.shohlabs.langlearn.data.cloud

import android.content.Context
import com.shohlabs.langlearn.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Coordinates explicit adult (18+) consent, Anonymous Firebase Auth,
 * App Check readiness, account registration, and deletion on Android.
 */
object FirebaseOnlineIdentityCoordinator {
    private const val PREFS_NAME = "online_adult_consent_v1"

    private fun consentKey(profileId: String): String = "consent_$profileId"

    fun hasConfirmedAdultConsent(context: Context, profileId: String): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(consentKey(profileId), false)

    fun setConfirmedAdultConsent(context: Context, profileId: String, confirmed: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(consentKey(profileId), confirmed)
            .apply()
    }

    fun hasStoredAccount(): Boolean = FirebaseAuthSession.hasStoredAccount()

    // A local consent flag or anonymous UID is not a verified participant receipt.
    // Online gameplay remains held until the live server event/current owner provider is bound.
    internal fun onlineGameplayAvailable(): Boolean = false

    suspend fun ensureReadyForOnline(
        context: Context,
        settings: SettingsRepository,
        profileId: String,
        isChildProfile: Boolean,
        appLang: String,
    ): String? = withContext(Dispatchers.IO) {
        if (!onlineGameplayAvailable() || isChildProfile || FirebaseAuthSession.deletionPending()) return@withContext null
        // 1. Ensure fresh remote config with approved Firebase URLs
        SupabaseSyncClient.fetchRemoteConfigCached(settings)
        // 2. Ensure App Check token is available
        if (FirebaseAuthSession.currentAppCheckToken().isNullOrBlank()) return@withContext null
        // 3. Establish or restore anonymous Firebase identity
        val installId = settings.getOrCreateInstallId()
        val (uid, existingEpoch) = FirebaseAuthSession.establishOrRestoreAdultAccount(installId)
            ?: return@withContext null
        // 4. Register user account if ownerEpoch is missing
        val currentEpoch = existingEpoch.ifBlank { FirebaseAuthSession.trustedOwnerEpoch().orEmpty() }
        if (currentEpoch.isBlank()) {
            val lang = appLang.ifBlank { settings.appLanguage.first() }.trim().ifBlank { "en" }
            val ok = SupabaseSyncClient.registerUserAccount(installId, appLang = lang, isChild = false)
            if (!ok) return@withContext null
        }
        uid.takeUnless { FirebaseAuthSession.deletionPending() }
    }

    internal fun hasPendingDeletion(): Boolean = FirebaseAuthSession.deletionPending()

    internal suspend fun deleteOnlineAccount(
        settings: SettingsRepository,
        target: FirebaseAuthSession.DeletionTarget,
        admitOriginalMount: suspend () -> Boolean,
        dispatchCurrent: () -> Boolean,
    ): SupabaseSyncClient.AccountDeletionResult = withContext(Dispatchers.IO) {
        fun unavailable() = if (FirebaseAuthSession.deletionPending()) SupabaseSyncClient.AccountDeletionResult.UNCONFIRMED
            else SupabaseSyncClient.AccountDeletionResult.FAILED
        val installId = settings.installId.first().takeIf { it.isNotBlank() }
            ?: return@withContext unavailable()
        if (installId != target.installId || !admitOriginalMount() || !dispatchCurrent()) return@withContext unavailable()
        val owner = FirebaseAuthSession.beginDeletion(target, dispatchCurrent)
            ?: return@withContext unavailable()
        // Never establish or register a new anonymous identity during deletion.
        SupabaseSyncClient.fetchRemoteConfigCached(settings)
        if (settings.installId.first() != owner.installId || !admitOriginalMount() || !dispatchCurrent())
            return@withContext SupabaseSyncClient.AccountDeletionResult.UNCONFIRMED
        SupabaseSyncClient.requestAccountDeletion(owner, dispatchCurrent)
    }
}
