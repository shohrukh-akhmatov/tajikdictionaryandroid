package com.shohlabs.langlearn.ads

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.annotation.MainThread
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.common.RequestConfiguration
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.yandex.mobile.ads.common.YandexAds
import java.lang.ref.WeakReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.shohlabs.langlearn.BuildConfig

/**
 * UMP consent, then both ad SDKs, only inline banners may request creatives.
 * Nothing ad-related happens before [start]; [InlineBanner] independently validates the
 * exact mounted adult, eligible route, surface and current consent before loading.
 */
object AdsManager {
    private const val TAG = "Ads"
    private const val SDK_INIT_TIMEOUT_MILLIS = 15_000L
    /** Only fires if the privacy form's callback is genuinely lost (the user is reading a form). */
    private const val PRIVACY_FORM_TIMEOUT_MILLIS = 5 * 60_000L

    private val scope by lazy {
        // Everything here runs from SDK callbacks and timers with no caller to catch a throw.
        CoroutineScope(
            SupervisorJob() + Dispatchers.Main.immediate +
                CoroutineExceptionHandler { _, e -> Log.w(TAG, "Ads coroutine failed", e) },
        )
    }

    private lateinit var appContext: Context
    private val consentInfo: ConsentInformation by lazy { UserMessagingPlatform.getConsentInformation(appContext) }
    private val tcfPrefs: SharedPreferences by lazy {
        // UMP writes the TCF strings to the default SharedPreferences ("<package>_preferences").
        appContext.getSharedPreferences("${appContext.packageName}_preferences", Context.MODE_PRIVATE)
    }

    private var consentUpdateStarted = false
    // Each physical initialization can be dispatched at most once. Null means not dispatched;
    // a completed false result means unknown/failure, never permission to repeat that SDK call.
    internal class SdkInitLeg {
        enum class State { UNDISPATCHED, DISPATCHED, ACKNOWLEDGED, UNKNOWN, SKIPPED }
        var state = State.UNDISPATCHED
            private set
        var result: CompletableDeferred<Boolean>? = null
            private set
        fun begin(): CompletableDeferred<Boolean> {
            check(state == State.UNDISPATCHED)
            state = State.DISPATCHED
            return CompletableDeferred<Boolean>().also { result = it }
        }
        val acknowledged: Boolean get() = state == State.ACKNOWLEDGED
        val ready: Boolean get() = acknowledged || state == State.SKIPPED
        fun skipIfUndispatched() {
            if (state != State.UNDISPATCHED) return
            state = State.SKIPPED
            result = CompletableDeferred(true)
        }
        fun finish(acknowledged: Boolean) {
            if (state != State.DISPATCHED) return
            state = if (acknowledged) State.ACKNOWLEDGED else State.UNKNOWN
            result?.complete(acknowledged)
        }
    }
    private val googleInit = SdkInitLeg()
    private val yandexInit = SdkInitLeg()
    private val sdkInitComplete get() = googleInit.acknowledged || yandexInit.acknowledged

    @MainThread internal fun providerReady(provider: BannerProvider): Boolean {
        val proof = confirmedConsent ?: return false
        if (!consentAllowsSdk(proof)) return false
        return when (provider) {
            BannerProvider.GOOGLE -> googleInit.acknowledged
            BannerProvider.YANDEX -> yandexInit.acknowledged && currentSignalsAllowYandex()
            BannerProvider.EXHAUSTED -> false
        }
    }

    private enum class ConsentPhase { UPDATE, FORM, PRIVACY }
    private class ConsentAttempt(val authority: AdultAuthority, var phase: ConsentPhase) {
        var timedOut = false
    }
    // Do not start another UMP operation while a prior physical callback is outstanding.
    private var consentAttempt: ConsentAttempt? = null
    private var confirmedConsent: ConsentAttempt? = null
    private var activeSdkFlow: ConsentAttempt? = null
    private val _consentDrainGeneration = MutableStateFlow(0L)
    /** A stale physical consent operation returned. Root may re-evaluate the fresh mounted adult. */
    internal val consentDrainGeneration = _consentDrainGeneration.asStateFlow()
    private var privacyFormShowing = false
    private var privacyFormWatchdog: Job? = null
    private var googleRequestConfig: RequestConfiguration? = null
    private val yandexConsent = YandexConsentLatch()

    /** Process-local, exact mounted adult owner. The predicate must synchronously fence role,
     * active learner/incarnation, mount and lifecycle at every SDK boundary. Default is denied. */
    internal class AdultAuthority(val stillCurrent: () -> Boolean, val mayDispatch: () -> Boolean) {
        constructor(stillCurrent: () -> Boolean) : this(stillCurrent, stillCurrent)
        internal var retired = false
    }
    private var adultAuthority: AdultAuthority? = null
    private var startupAdmission: (() -> Boolean)? = null

    @MainThread
    internal fun bindAdultAuthority(authority: AdultAuthority) {
        if (adultAuthority === authority) {
            current(authority)
            return
        }
        if (authority.retired || isChildProfileActive || !runCatching(authority.stillCurrent).getOrDefault(false)) {
            authority.retired = true
            return // A stale incoming proof must not evict an unrelated valid adult.
        }
        revokeAdultWork()
        adultAuthority = authority
    }

    @MainThread
    internal fun releaseAdultAuthority(authority: AdultAuthority) {
        if (adultAuthority === authority) revokeAdultWork()
    }

    @MainThread
    private fun current(authority: AdultAuthority?): Boolean {
        if (authority == null || authority.retired || adultAuthority !== authority) return false
        if (isChildProfileActive || !runCatching(authority.stillCurrent).getOrDefault(false)) {
            revokeAdultWork()
            return false
        }
        return true
    }

    @MainThread
    internal fun admitsAdSdkStart(authority: AdultAuthority): Boolean =
        current(authority) && runCatching(authority.mayDispatch).getOrDefault(false)

    /** A mounted eligible slot may initiate consent even before SDK readiness. */
    @MainThread internal fun captureAdStartTicket(): AdultAuthority? =
        adultAuthority?.takeIf { BuildConfig.ADS_ENABLED && !isAdsSuppressed && admitsAdSdkStart(it) }

    /** Banner factories use the exact captured adult ticket, not a cached Boolean. */
    @MainThread
    internal fun captureAdLoadTicket(): AdultAuthority? =
        adultAuthority?.takeIf { admitsAdSdkStart(it) && _canShowAds.value && !isAdsSuppressed }

    @MainThread
    internal fun isAdLoadCurrent(ticket: AdultAuthority): Boolean =
        current(ticket) && _canShowAds.value && !isAdsSuppressed

    @MainThread
    internal fun mayDispatchAdLoad(ticket: AdultAuthority): Boolean =
        isAdLoadCurrent(ticket) && admitsAdSdkStart(ticket)

    @MainThread
    private fun revokeAdultWork() {
        adultAuthority?.retired = true
        adultAuthority = null
        startupAdmission = null
        consentUpdateStarted = false
        confirmedConsent = null
        privacyFormShowing = false
        // The pending physical UMP operation/watchdog retains its own identity until completion.
        _canShowAds.value = false
        _isPrivacyOptionsRequired.value = false
        revokeYandexConsentIfGranted()
    }

    private val _canShowAds = MutableStateFlow(false)
    /** True once consent permits ads and at least one SDK acknowledged initialization. */
    val canShowAds: StateFlow<Boolean> = _canShowAds.asStateFlow()

    private val _isPrivacyOptionsRequired = MutableStateFlow(false)
    /** Drives the "Ad privacy settings" row in Settings. */
    val isPrivacyOptionsRequired: StateFlow<Boolean> = _isPrivacyOptionsRequired.asStateFlow()

    /** Legacy child profiles remain protected even while new child creation is retired. */
    @Volatile
    var isChildProfileActive: Boolean = false
        set(value) {
            field = value
            if (value) revokeAdultWork()
        }

    /** Default deny until the mounted root confirms that neither entitlement suppresses ads. */
    private val _suppressed = MutableStateFlow(true)
    internal val suppression = _suppressed.asStateFlow()
    var isAdsSuppressed: Boolean
        get() = _suppressed.value
        set(value) { _suppressed.value = value }

    // ---- Consent -------------------------------------------------------------------------------

    @MainThread
    internal fun releaseStartupAdmission(admitsSlot: () -> Boolean) {
        if (startupAdmission === admitsSlot) startupAdmission = null
    }

    private fun admittedStartupSlot(): Boolean =
        runCatching { startupAdmission?.invoke() == true }.getOrDefault(false)

    /** Requests fresh consent information once per process. Safe to call on every recomposition. */
    @MainThread
    internal fun start(activity: Activity, authority: AdultAuthority, admitsSlot: () -> Boolean) {
        if (!BuildConfig.ADS_ENABLED || isAdsSuppressed || !admitsAdSdkStart(authority) ||
            !runCatching(admitsSlot).getOrDefault(false)) return
        startupAdmission = admitsSlot
        if (consentAttempt != null) return
        val proof = confirmedConsent
        if (proof != null && proof.authority === authority) {
            if (!_canShowAds.value) finishConsentFlow(proof)
            return
        }
        if (consentUpdateStarted) return
        consentUpdateStarted = true
        confirmedConsent = null
        val attempt = ConsentAttempt(authority, ConsentPhase.UPDATE)
        consentAttempt = attempt
        if (!::appContext.isInitialized) {
            appContext = activity.applicationContext
            // Conservative defaults before either SDK can start.
            YandexAds.setUserConsent(false)
            YandexAds.setLocationTracking(false)
        }

        // Held weakly: UMP may call back after a rotation, and this object outlives every Activity.
        val activityRef = WeakReference(activity)
        val params = ConsentRequestParameters.Builder().apply {
            val debuggable = appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            if (debuggable && AdConfig.forceEeaGeography) {
                setConsentDebugSettings(
                    ConsentDebugSettings.Builder(activity)
                        .setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA)
                        .build(),
                )
            }
        }.build()

        consentInfo.requestConsentInfoUpdate(
            activity,
            params,
            {
                if (consentAttempt !== attempt || attempt.phase != ConsentPhase.UPDATE) return@requestConsentInfoUpdate
                val presenter = activityRef.get()?.takeUnless { it.isDestroyed || it.isFinishing }
                if (!admitsAdSdkStart(authority) || !admittedStartupSlot() ||
                    presenter == null || !presenter.hasWindowFocus()) {
                    completeConsentAttempt(attempt, ConsentPhase.UPDATE, false)
                } else if (consentInfo.consentStatus != ConsentInformation.ConsentStatus.REQUIRED) {
                    completeConsentAttempt(attempt, ConsentPhase.UPDATE, true)
                } else {
                    attempt.phase = ConsentPhase.FORM
                    // Separate physical loading from presenting. The convenience API could
                    // show a modal after the learner moved into an ad-excluded activity.
                    UserMessagingPlatform.loadConsentForm(presenter,
                        { form ->
                            val currentPresenter = activityRef.get()?.takeUnless { it.isDestroyed || it.isFinishing }
                            if (consentAttempt === attempt && attempt.phase == ConsentPhase.FORM) {
                                if (!admitsAdSdkStart(authority) || !admittedStartupSlot() ||
                                    currentPresenter == null || !currentPresenter.hasWindowFocus()) {
                                    completeConsentAttempt(attempt, ConsentPhase.FORM, false)
                                } else {
                                    form.show(currentPresenter) { error ->
                                        if (error != null) Log.w(TAG, "Consent form could not complete: ${error.message}")
                                        completeConsentAttempt(attempt, ConsentPhase.FORM, error == null)
                                    }
                                }
                            }
                        },
                        { error ->
                            Log.w(TAG, "Consent form could not load: ${error.message}")
                            completeConsentAttempt(attempt, ConsentPhase.FORM, false)
                        },
                    )
                }
            },
            { error ->
                Log.w(TAG, "Consent info update failed: ${error.message}")
                completeConsentAttempt(attempt, ConsentPhase.UPDATE, false)
            },
        )
    }

    @MainThread
    private fun completeConsentAttempt(attempt: ConsentAttempt, phase: ConsentPhase, success: Boolean) {
        if (consentAttempt !== attempt || attempt.phase != phase) return
        consentAttempt = null
        if (phase == ConsentPhase.PRIVACY) {
            privacyFormWatchdog?.cancel()
            privacyFormWatchdog = null
        }
        if (!current(attempt.authority)) {
            // Do not publish stale consent. Signal the current owner's own fresh admission path.
            if (adultAuthority?.let { current(it) } == true) _consentDrainGeneration.value++
            return
        }
        privacyFormShowing = false
        if (!success || attempt.timedOut || !consentInfo.canRequestAds()) {
            confirmedConsent = null
            consentUpdateStarted = false
            _canShowAds.value = false
            updatePrivacyRequirement()
            return
        }
        consentUpdateStarted = true
        confirmedConsent = attempt
        finishConsentFlow(attempt)
    }

    /** Opens the UMP privacy options form; every banner is torn down while it is up. */
    @MainThread
    fun presentPrivacyOptions(activity: Activity) {
        val authority = adultAuthority ?: return
        if (!BuildConfig.ADS_ENABLED || !admitsAdSdkStart(authority) || !::appContext.isInitialized ||
            consentAttempt != null || activity.isDestroyed || activity.isFinishing || !activity.hasWindowFocus()) return
        val attempt = ConsentAttempt(authority, ConsentPhase.PRIVACY)
        consentAttempt = attempt
        confirmedConsent = null
        privacyFormShowing = true
        _canShowAds.value = false
        revokeYandexConsentIfGranted()

        privacyFormWatchdog?.cancel()
        privacyFormWatchdog = scope.launch {
            delay(PRIVACY_FORM_TIMEOUT_MILLIS)
            if (consentAttempt === attempt && attempt.phase == ConsentPhase.PRIVACY) {
                attempt.timedOut = true
                // No fresh consent proof: retain the physical operation fence and do not publish.
                if (current(authority)) _canShowAds.value = false
            }
        }
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (error != null) Log.w(TAG, "Privacy options form could not complete: ${error.message}")
            completeConsentAttempt(attempt, ConsentPhase.PRIVACY, error == null)
        }
    }

    @MainThread
    private fun finishConsentFlow(proof: ConsentAttempt) {
        if (!current(proof.authority) || confirmedConsent !== proof) return
        updatePrivacyRequirement()
        if (consentAllowsStartup(proof)) initializeSdksOnce(proof)
    }

    @MainThread
    private fun updatePrivacyRequirement() {
        _isPrivacyOptionsRequired.value = consentInfo.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    @MainThread
    private fun applyPrivacySignals() {
        val consentNotRequired = consentInfo.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED
        val signals = TcfConsentSignals(
            gdprApplies = tcfPrefs.intOrNull("IABTCF_gdprApplies"),
            purposeConsents = tcfPrefs.getString("IABTCF_PurposeConsents", null),
            additionalConsent = tcfPrefs.getString("IABTCF_AddtlConsent", null),
        )
        val config = requestConfigurationFor(signals.allowsPersonalization(consentNotRequired))
        googleRequestConfig = config
        // Before initialisation the config goes in through InitializationConfig instead.
        if (googleInit.acknowledged) MobileAds.setRequestConfiguration(config)
        yandexConsent.applyConsent(
            signals.allowsYandex(consentNotRequired) && signals.allowsPersonalization(consentNotRequired),
            YandexAds::setUserConsent,
        )
        YandexAds.setLocationTracking(false)
    }

    /** Revoke process-global consent synchronously, but never touch the SDK for an
     * owner/form transition that did not previously attempt a grant. */
    @MainThread
    private fun revokeYandexConsentIfGranted() {
        runCatching { yandexConsent.revokeIfGranted(YandexAds::setUserConsent) }
            .onFailure { Log.w(TAG, "Yandex consent revocation not confirmed") }
    }

    private fun currentSignalsAllowYandex(): Boolean {
        val signals = TcfConsentSignals(
            gdprApplies = tcfPrefs.intOrNull("IABTCF_gdprApplies"),
            purposeConsents = tcfPrefs.getString("IABTCF_PurposeConsents", null),
            additionalConsent = tcfPrefs.getString("IABTCF_AddtlConsent", null),
        )
        return signals.allowsYandex(consentInfo.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED)
    }

    // ---- SDK initialisation ---------------------------------------------------------------------

    @MainThread
    private fun consentAllowsSdk(proof: ConsentAttempt): Boolean {
        if (isAdsSuppressed || !admitsAdSdkStart(proof.authority) || confirmedConsent !== proof || privacyFormShowing ||
            consentAttempt != null || !consentInfo.canRequestAds()) return false
        val consentNotRequired = consentInfo.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED
        val signals = TcfConsentSignals(
            gdprApplies = tcfPrefs.intOrNull("IABTCF_gdprApplies"),
            purposeConsents = tcfPrefs.getString("IABTCF_PurposeConsents", null),
            additionalConsent = tcfPrefs.getString("IABTCF_AddtlConsent", null),
        )
        return signals.allowsStorage(consentNotRequired)
    }

    @MainThread
    private fun consentAllowsStartup(proof: ConsentAttempt): Boolean =
        consentAllowsSdk(proof) && admittedStartupSlot()

    @MainThread
    private fun initializeSdksOnce(proof: ConsentAttempt) {
        if (!consentAllowsStartup(proof) || activeSdkFlow === proof) return
        activeSdkFlow = proof
        scope.launch {
            try {
                if (!consentAllowsStartup(proof)) return@launch
                applyPrivacySignals()
                // Await process-wide actual acknowledgements; only fresh current consent can
                // launch an as-yet undispatched leg or publish readiness.
                if (BuildConfig.ADMOB_APP_ID.isBlank() || BuildConfig.ADMOB_APP_ID.contains("0000000000000000") ||
                    AdPlacement.entries.none { it.ids()?.google?.isNotBlank() == true }) {
                    googleInit.skipIfUndispatched() // intentionally configured out, no SDK dispatch
                }
                awaitSdkLeg(googleInit, proof) {
                    val builder = InitializationConfig.Builder(BuildConfig.ADMOB_APP_ID)
                    googleRequestConfig?.let { builder.setRequestConfiguration(it) }
                    MobileAds.initialize(appContext, builder.build()) {
                        scope.launch { googleInit.finish(true) }
                    }
                }
                // An unavailable Google SDK must not suppress an independently healthy
                // Yandex SDK, and vice versa. Never retry ambiguous initialization.
                if (!consentAllowsStartup(proof)) return@launch
                if (AdPlacement.entries.none { it.ids()?.yandex?.isNotBlank() == true }) yandexInit.skipIfUndispatched()
                // A missing TCF vendor consent is not a provider failure. Do not
                // initialize or request Yandex until a genuine fresh consent grants it.
                if (currentSignalsAllowYandex()) {
                    awaitSdkLeg(yandexInit, proof) {
                        YandexAds.initialize(appContext) { scope.launch { yandexInit.finish(true) } }
                    }
                }
                publishAdsAvailable(proof)
            } finally {
                if (activeSdkFlow === proof) activeSdkFlow = null
            }
        }
    }

    @MainThread
    private suspend fun awaitSdkLeg(leg: SdkInitLeg, proof: ConsentAttempt, dispatch: () -> Unit): Boolean {
        if (!consentAllowsStartup(proof)) return false
        val pending = leg.result ?: leg.begin().also {
            try {
                dispatch()
            } catch (e: Exception) {
                leg.finish(false)
                if (e is CancellationException) throw e
                Log.w(TAG, "Ad SDK dispatch outcome unknown", e)
            }
        }
        // This is not a retry timer: timeout irreversibly retires the ambiguous leg.
        val acknowledged = withTimeoutOrNull(SDK_INIT_TIMEOUT_MILLIS) { pending.await() }
        if (acknowledged == null) leg.finish(false)
        return acknowledged == true && leg.ready && consentAllowsStartup(proof)
    }

    @MainThread
    private fun publishAdsAvailable(proof: ConsentAttempt) {
        if (!sdkInitComplete || !consentAllowsStartup(proof)) return
        if (!providerReady(BannerProvider.GOOGLE) && !providerReady(BannerProvider.YANDEX)) return
        // Consent was freshly confirmed for this mounted owner. A stale owner's callback
        // can only complete the process-wide leg, never publish or start another leg.
        _canShowAds.value = true
    }

    /** DISABLED marks every Google request non-personalized; DEFAULT lets AdMob apply consent. */
    private fun requestConfigurationFor(personalizedAllowed: Boolean): RequestConfiguration {
        val builder = RequestConfiguration.Builder().setPublisherPrivacyPersonalizationState(
            if (personalizedAllowed) {
                RequestConfiguration.PublisherPrivacyPersonalizationState.DEFAULT
            } else {
                RequestConfiguration.PublisherPrivacyPersonalizationState.DISABLED
            },
        )
        if (BuildConfig.DEBUG) {
            val testDevices = BuildConfig.ADMOB_TEST_DEVICE_IDS.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
            if (testDevices.isNotEmpty()) builder.setTestDeviceIds(testDevices)
        }
        return builder.build()
    }

}

private fun SharedPreferences.intOrNull(key: String): Int? = when (val value = all[key]) {
    is Int -> value
    is String -> value.toIntOrNull()
    else -> null
}
