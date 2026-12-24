package com.shohlabs.langlearn.ads

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.RequestConfiguration
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.yandex.mobile.ads.common.AdError
import com.yandex.mobile.ads.common.AdRequest
import com.yandex.mobile.ads.common.AdRequestError
import com.yandex.mobile.ads.common.ImpressionData
import com.yandex.mobile.ads.common.YandexAds
import com.yandex.mobile.ads.interstitial.InterstitialAdEventListener
import com.yandex.mobile.ads.interstitial.InterstitialAdLoadListener
import com.yandex.mobile.ads.interstitial.InterstitialAdLoader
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
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest as GoogleAdRequest
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd as GoogleInterstitial
import com.yandex.mobile.ads.interstitial.InterstitialAd as YandexInterstitial

/**
 * UMP consent, then both ad SDKs, then a Yandex -> Google interstitial (same mechanics as Somoni).
 * Nothing ad-related happens before [start], which the UI calls once onboarding (and the optional
 * placement test) is over. Banners ([PinnedBanner]) render nothing until [canShowAds] is true.
 *
 * Kept free of side effects at class-init time so JVM unit tests can touch [isInterstitialDue].
 */
object AdsManager {
    private const val TAG = "Ads"
    private const val SDK_INIT_TIMEOUT_MILLIS = 15_000L
    private const val INTERSTITIAL_LEG_TIMEOUT_MILLIS = 30_000L
    /** Loaded interstitials go stale (Google: 1 hour); drop them a little before that. */
    private const val INTERSTITIAL_MAX_AGE_MILLIS = 55 * 60_000L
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
    private val sdkInitComplete get() = googleInit.ready && yandexInit.ready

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

    /** Process-local, exact mounted adult owner. The predicate must synchronously fence role,
     * active learner/incarnation, mount and lifecycle at every SDK boundary. Default is denied. */
    internal class AdultAuthority(val stillCurrent: () -> Boolean, val mayDispatch: () -> Boolean) {
        constructor(stillCurrent: () -> Boolean) : this(stillCurrent, stillCurrent)
        internal var retired = false
    }
    private var adultAuthority: AdultAuthority? = null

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
        consentUpdateStarted = false
        confirmedConsent = null
        privacyFormShowing = false
        // The pending physical UMP operation/watchdog retains its own identity until completion.
        _canShowAds.value = false
        _isPrivacyOptionsRequired.value = false
        interstitial = null
        deferredGoogleFallback.clear()
        interstitialAttempt++
        isLoadingInterstitial = false
        yandexLoader = null
        cancelInterstitialTimeouts()
    }

    private val _canShowAds = MutableStateFlow(false)
    /** True once consent allows ad requests and both SDKs are initialised. */
    val canShowAds: StateFlow<Boolean> = _canShowAds.asStateFlow()

    private val _isPrivacyOptionsRequired = MutableStateFlow(false)
    /** Drives the "Ad privacy settings" row in Settings. */
    val isPrivacyOptionsRequired: StateFlow<Boolean> = _isPrivacyOptionsRequired.asStateFlow()

    /** True when the active learner profile is a child profile (no banners, no interstitials, no preloads). */
    @Volatile
    var isChildProfileActive: Boolean = false
        set(value) {
            field = value
            if (value) revokeAdultWork()
        }

    /** True when Plus or Remove Ads is active (no banners, no interstitials, no preloads). */
    @Volatile
    var isAdsSuppressed: Boolean = false
        set(value) {
            field = value
            if (value) {
                interstitial = null
                deferredGoogleFallback.clear()
                interstitialAttempt++
                isLoadingInterstitial = false
                cancelInterstitialTimeouts()
            }
        }

    @Volatile
    var lifetimeCompletedRounds: Int = AdConfig.newUserGraceRounds
    @Volatile
    var installTimestampMs: Long = 0L

    // ---- Consent -------------------------------------------------------------------------------

    /** Requests fresh consent information once per process. Safe to call on every recomposition. */
    @MainThread
    internal fun start(activity: Activity, authority: AdultAuthority? = null) {
        authority ?: return
        if (!BuildConfig.ADS_ENABLED || !admitsAdSdkStart(authority) || consentAttempt != null) return
        val proof = confirmedConsent
        if (proof != null && proof.authority === authority) {
            if (!_canShowAds.value) finishConsentFlow(proof)
            else loadInterstitial() // fresh eligible foreground may resume an undispatched fallback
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
                if (!admitsAdSdkStart(authority) || presenter == null || !presenter.hasWindowFocus()) {
                    completeConsentAttempt(attempt, ConsentPhase.UPDATE, false)
                } else {
                    attempt.phase = ConsentPhase.FORM
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(presenter) { error ->
                        if (error != null) Log.w(TAG, "Consent form could not complete: ${error.message}")
                        completeConsentAttempt(attempt, ConsentPhase.FORM, error == null)
                    }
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
        interstitial = null
        deferredGoogleFallback.clear()
        interstitialAttempt++
        isLoadingInterstitial = false
        cancelInterstitialTimeouts()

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
        if (consentAllowsSdk(proof)) initializeSdksOnce(proof)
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
        if (sdkInitComplete) MobileAds.setRequestConfiguration(config)
        YandexAds.setUserConsent(signals.allowsYandex(consentNotRequired))
        YandexAds.setLocationTracking(false)
    }

    // ---- SDK initialisation ---------------------------------------------------------------------

    @MainThread
    private fun consentAllowsSdk(proof: ConsentAttempt): Boolean {
        if (!admitsAdSdkStart(proof.authority) || confirmedConsent !== proof || privacyFormShowing ||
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
    private fun initializeSdksOnce(proof: ConsentAttempt) {
        if (!consentAllowsSdk(proof) || activeSdkFlow === proof) return
        activeSdkFlow = proof
        scope.launch {
            try {
                if (!consentAllowsSdk(proof)) return@launch
                applyPrivacySignals()
                // Await process-wide actual acknowledgements; only fresh current consent can
                // launch an as-yet undispatched leg or publish readiness.
                if (BuildConfig.ADMOB_APP_ID.isBlank() || BuildConfig.ADMOB_APP_ID.contains("0000000000000000")) {
                    googleInit.skipIfUndispatched() // intentionally configured out, no SDK dispatch
                }
                if (!awaitSdkLeg(googleInit, proof) {
                    val builder = InitializationConfig.Builder(BuildConfig.ADMOB_APP_ID)
                    googleRequestConfig?.let { builder.setRequestConfiguration(it) }
                    MobileAds.initialize(appContext, builder.build()) {
                        scope.launch { googleInit.finish(true) }
                    }
                }) return@launch
                if (!awaitSdkLeg(yandexInit, proof) {
                    YandexAds.initialize(appContext) { scope.launch { yandexInit.finish(true) } }
                }) return@launch
                publishAdsAvailable(proof)
            } finally {
                if (activeSdkFlow === proof) activeSdkFlow = null
            }
        }
    }

    @MainThread
    private suspend fun awaitSdkLeg(leg: SdkInitLeg, proof: ConsentAttempt, dispatch: () -> Unit): Boolean {
        if (!consentAllowsSdk(proof)) return false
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
        return acknowledged == true && leg.ready && consentAllowsSdk(proof)
    }

    @MainThread
    private fun publishAdsAvailable(proof: ConsentAttempt) {
        if (!sdkInitComplete || !consentAllowsSdk(proof)) return
        // Consent was freshly confirmed for this mounted owner. A stale owner's callback
        // can only complete the process-wide leg, never publish or start another leg.
        _canShowAds.value = true
        loadInterstitial()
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

    // ---- Interstitial (Yandex first, Google fallback) -------------------------------------------

    private sealed interface ReadyInterstitial {
        val loadedAtMs: Long
        class Yandex(val ad: YandexInterstitial, override val loadedAtMs: Long) : ReadyInterstitial
        class Google(val ad: GoogleInterstitial, override val loadedAtMs: Long) : ReadyInterstitial
    }

    /** One undispatched fallback, bound to the exact current consent generation.
     * Retain it while a stable adult temporarily lacks foreground admission. */
    internal class DeferredGoogleFallback {
        private var proof: Any? = null
        fun deferFor(currentProof: Any) { proof = currentProof }
        fun pendingFor(currentProof: Any?): Boolean = currentProof != null && proof === currentProof
        fun takeFor(currentProof: Any?): Boolean {
            if (!pendingFor(currentProof)) return false
            clear()
            return true
        }
        fun clear() { proof = null }
    }
    private val deferredGoogleFallback = DeferredGoogleFallback()
    private var interstitial: ReadyInterstitial? = null
    private var yandexLoader: InterstitialAdLoader? = null
    /** Bumped per load leg; callbacks and timeouts from an older leg are ignored. */
    private var interstitialAttempt = 0
    private var isLoadingInterstitial = false
    private var interstitialShowing = false
    private var yandexTimeoutJob: Job? = null
    private var googleTimeoutJob: Job? = null
    private var roundsSinceLastInterstitial = 0
    private var lastInterstitialAtMs: Long? = null
    private var interstitialsShownToday = 0
    private var lastShownDayIndex: Long = -1L

    private fun cancelInterstitialTimeouts() {
        yandexTimeoutJob?.cancel()
        yandexTimeoutJob = null
        googleTimeoutJob?.cancel()
        googleTimeoutJob = null
    }

    private fun pacingPrefs(): SharedPreferences? =
        if (::appContext.isInitialized) appContext.getSharedPreferences("ads_pacing", Context.MODE_PRIVATE) else null

    private fun loadDailyShownCount(dayIndex: Long): Int {
        val prefs = pacingPrefs() ?: return if (lastShownDayIndex == dayIndex) interstitialsShownToday else 0
        val savedDay = prefs.getLong("shown_day", -1L)
        return if (savedDay == dayIndex) prefs.getInt("shown_count", 0) else 0
    }

    private fun saveDailyShownCount(dayIndex: Long, count: Int) {
        interstitialsShownToday = count
        lastShownDayIndex = dayIndex
        pacingPrefs()?.edit()?.putLong("shown_day", dayIndex)?.putInt("shown_count", count)?.apply()
    }

    @MainThread
    private fun loadInterstitial() {
        val ids = AdPlacement.INTERSTITIAL.ids() ?: return
        if (captureAdLoadTicket() == null || isLoadingInterstitial) return
        interstitial?.let { if (SystemClock.elapsedRealtime() - it.loadedAtMs < INTERSTITIAL_MAX_AGE_MILLIS) return }
        interstitial = null
        if (!appContext.isCurrentlyOnline() || !AdsAvailability.shouldTryAds()) return
        val hasYandex = ids.yandex.isNotBlank()
        val hasGoogle = ids.google.isNotBlank()
        if (!hasYandex && !hasGoogle) return
        isLoadingInterstitial = true
        if (hasGoogle && deferredGoogleFallback.pendingFor(confirmedConsent)) {
            loadGoogleInterstitial(ids)
        } else if (hasYandex && AdsAvailability.shouldTryYandex()) {
            loadYandexInterstitial(ids)
        } else if (hasGoogle) {
            loadGoogleInterstitial(ids)
        } else {
            isLoadingInterstitial = false
        }
    }

    @MainThread
    private fun loadYandexInterstitial(ids: AdPlacement.Ids) {
        val authority = captureAdLoadTicket() ?: run {
            isLoadingInterstitial = false
            return
        }
        val attempt = ++interstitialAttempt
        cancelInterstitialTimeouts()
        val onFailed = {
            if (attempt == interstitialAttempt && isAdLoadCurrent(authority)) {
                // Retire this exact failed leg before attempting anything else;
                // a late success or duplicate failure cannot re-open it.
                interstitialAttempt++
                isLoadingInterstitial = false
                yandexLoader = null
                cancelInterstitialTimeouts()
                AdsAvailability.recordYandexFailure(isOnline = appContext.isCurrentlyOnline())
                val proof = confirmedConsent
                if (ids.google.isNotBlank() && proof != null && proof.authority === authority) {
                    deferredGoogleFallback.deferFor(proof)
                    // loadInterstitial rechecks foreground, fresh consent, suppression and connectivity.
                    // Without eligibility the one fallback stays undispatched and loading remains false.
                    loadInterstitial()
                }
            }
        }
        yandexTimeoutJob = scope.launch {
            delay(INTERSTITIAL_LEG_TIMEOUT_MILLIS)
            onFailed()
        }
        val loader = yandexLoader ?: InterstitialAdLoader(appContext).also { yandexLoader = it }
        loader.loadAd(
            AdRequest.Builder(ids.yandex).build(),
            object : InterstitialAdLoadListener {
                override fun onAdLoaded(ad: YandexInterstitial) {
                    if (attempt != interstitialAttempt || !isAdLoadCurrent(authority)) return
                    interstitialAttempt++
                    cancelInterstitialTimeouts()
                    AdsAvailability.recordYandexSuccess()
                    interstitial = ReadyInterstitial.Yandex(ad, SystemClock.elapsedRealtime())
                    isLoadingInterstitial = false
                }

                override fun onAdFailedToLoad(error: AdRequestError) {
                    Log.w(TAG, "Yandex interstitial failed: ${error.description}")
                    onFailed()
                }
            },
        )
    }

    @MainThread
    private fun loadGoogleInterstitial(ids: AdPlacement.Ids) {
        val authority = captureAdLoadTicket() ?: run {
            isLoadingInterstitial = false
            return // keep a still-current deferred fallback until actual admission
        }
        if (ids.google.isBlank()) {
            isLoadingInterstitial = false
            return
        }
        deferredGoogleFallback.takeFor(confirmedConsent)
        val attempt = ++interstitialAttempt
        cancelInterstitialTimeouts()
        val onFailed = {
            if (attempt == interstitialAttempt && isAdLoadCurrent(authority)) {
                cancelInterstitialTimeouts()
                interstitialAttempt++
                AdsAvailability.recordAdsFailure(isOnline = appContext.isCurrentlyOnline())
                isLoadingInterstitial = false
            }
        }
        googleTimeoutJob = scope.launch {
            delay(INTERSTITIAL_LEG_TIMEOUT_MILLIS)
            onFailed()
        }
        // Next-Gen SDK callbacks arrive on a background thread.
        GoogleInterstitial.load(
            GoogleAdRequest.Builder(ids.google).build(),
            object : AdLoadCallback<GoogleInterstitial> {
                override fun onAdLoaded(ad: GoogleInterstitial) {
                    scope.launch {
                        if (attempt != interstitialAttempt || !isAdLoadCurrent(authority)) return@launch
                        interstitialAttempt++
                        cancelInterstitialTimeouts()
                        AdsAvailability.recordAdsSuccess()
                        interstitial = ReadyInterstitial.Google(ad, SystemClock.elapsedRealtime())
                        isLoadingInterstitial = false
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(TAG, "Google interstitial failed: ${adError.message}")
                    scope.launch { onFailed() }
                }
            },
        )
    }

    @MainThread
    fun preloadInterstitial() {
        if (::appContext.isInitialized) loadInterstitial()
    }

    /** Call once per finished game round. */
    fun recordFinishedRound() {
        lifetimeCompletedRounds += 1
        if (captureAdLoadTicket() == null) return
        roundsSinceLastInterstitial += 1
        if (::appContext.isInitialized) loadInterstitial()
    }

    /**
     * Shows an interstitial when one is due and loaded, then calls [onDone] once it is dismissed
     * (or fails to show). Calls [onDone] right away otherwise -- the user is never kept waiting.
     */
    @MainThread
    fun showInterstitialIfDue(activity: Activity?, onDone: () -> Unit) {
        if (interstitialShowing) return
        val ready = interstitial
        val now = SystemClock.elapsedRealtime()
        val wallNow = System.currentTimeMillis()
        val dayIndex = java.time.LocalDate.now().toEpochDay()
        val shownToday = loadDailyShownCount(dayIndex)
        val remoteConfig = com.shohlabs.langlearn.data.cloud.SupabaseSyncClient.cachedConfig
        val graceDays = remoteConfig.newUserAdGraceDays.coerceAtLeast(0)
        val maxPerDay = remoteConfig.interstitialMaxPerDay.coerceAtLeast(0)
        val daysSinceInstall = if (installTimestampMs > 0L) {
            ((wallNow - installTimestampMs) / 86_400_000L).toInt().coerceAtLeast(0)
        } else {
            graceDays
        }
        val due = isInterstitialDue(
            roundsSinceLast = roundsSinceLastInterstitial,
            lastShownAtMs = lastInterstitialAtMs,
            nowMs = now,
            daysSinceInstall = daysSinceInstall,
            lifetimeRounds = lifetimeCompletedRounds,
            interstitialsShownToday = shownToday,
            adsSuppressed = isAdsSuppressed,
            graceDays = graceDays,
            maxPerDay = maxPerDay,
        )
        val fresh = ready != null && now - ready.loadedAtMs < INTERSTITIAL_MAX_AGE_MILLIS
        if (activity == null || captureAdLoadTicket() == null || !fresh || !due) {
            onDone()
            return
        }
        interstitial = null
        presentReadyInterstitial(activity, ready!!, onDone)
    }

    /**
     * Shows a transition interstitial when the user explicitly continues past a daily limit or
     * enters an ad-supported feature gate. Never traps offline/no-fill users and always respects
     * child profiles, ad suppression, the daily cap, and the minimum cooldown.
     */
    @MainThread
    fun showInterstitialForTransition(activity: Activity?, onContinue: () -> Unit) {
        if (interstitialShowing) return
        if (activity == null || captureAdLoadTicket() == null) {
            onContinue()
            return
        }
        val ready = interstitial
        val now = SystemClock.elapsedRealtime()
        val dayIndex = java.time.LocalDate.now().toEpochDay()
        val shownToday = loadDailyShownCount(dayIndex)
        val maxPerDay = com.shohlabs.langlearn.data.cloud.SupabaseSyncClient.cachedConfig.interstitialMaxPerDay.coerceAtLeast(0)
        val eligible = isTransitionInterstitialEligible(
            lastShownAtMs = lastInterstitialAtMs,
            nowMs = now,
            interstitialsShownToday = shownToday,
            adsSuppressed = isAdsSuppressed,
            isChildProfile = isChildProfileActive,
            maxPerDay = maxPerDay,
        )
        val fresh = ready != null && now - ready.loadedAtMs < INTERSTITIAL_MAX_AGE_MILLIS
        if (!eligible || !fresh) {
            if (::appContext.isInitialized && !fresh) loadInterstitial()
            onContinue()
            return
        }
        interstitial = null
        presentReadyInterstitial(activity, ready!!, onContinue)
    }

    @MainThread
    private fun presentReadyInterstitial(activity: Activity, ready: ReadyInterstitial, onDone: () -> Unit) {
        val authority = captureAdLoadTicket() ?: run { onDone(); return }
        if (activity.isFinishing || activity.isDestroyed || !activity.hasWindowFocus()) {
            onDone()
            return
        }
        interstitialShowing = true
        var finished = false
        val finish = {
            if (!finished) {
                finished = true
                interstitialShowing = false
                if (current(authority)) {
                    loadInterstitial()
                    onDone()
                }
            }
        }
        val markShown = {
            if (isAdLoadCurrent(authority)) {
                roundsSinceLastInterstitial = 0
                lastInterstitialAtMs = SystemClock.elapsedRealtime()
                val curDay = java.time.LocalDate.now().toEpochDay()
                val count = loadDailyShownCount(curDay)
                saveDailyShownCount(curDay, count + 1)
            }
        }
        when (ready) {
            is ReadyInterstitial.Yandex -> {
                ready.ad.setAdEventListener(object : InterstitialAdEventListener {
                    override fun onAdShown() = markShown()
                    override fun onAdFailedToShow(error: AdError) = finish()
                    override fun onAdDismissed() = finish()
                    override fun onAdClicked() = Unit
                    override fun onAdImpression(data: ImpressionData?) = Unit
                })
                ready.ad.show(activity)
            }
            is ReadyInterstitial.Google -> {
                ready.ad.adEventCallback = object : InterstitialAdEventCallback {
                    override fun onAdShowedFullScreenContent() {
                        scope.launch { markShown() }
                    }
                    override fun onAdDismissedFullScreenContent() {
                        scope.launch { finish() }
                    }
                    override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                        scope.launch { finish() }
                    }
                }
                ready.ad.show(activity)
            }
        }
    }

    internal fun isTransitionInterstitialEligible(
        lastShownAtMs: Long?,
        nowMs: Long,
        interstitialsShownToday: Int,
        adsSuppressed: Boolean = false,
        isChildProfile: Boolean = false,
        maxPerDay: Int = AdConfig.maxInterstitialsPerDay,
    ): Boolean {
        if (adsSuppressed || isChildProfile) return false
        if (interstitialsShownToday >= maxPerDay) return false
        val last = lastShownAtMs ?: return true
        return nowMs - last >= AdConfig.minSecondsBetweenInterstitials * 1000L
    }

    /** Every [AdConfig.roundsPerInterstitial] rounds, after grace period and within daily cap. */
    internal fun isInterstitialDue(
        roundsSinceLast: Int,
        lastShownAtMs: Long?,
        nowMs: Long,
        daysSinceInstall: Int = AdConfig.newUserGraceDays,
        lifetimeRounds: Int = AdConfig.newUserGraceRounds,
        interstitialsShownToday: Int = 0,
        adsSuppressed: Boolean = false,
        graceDays: Int = AdConfig.newUserGraceDays,
        maxPerDay: Int = AdConfig.maxInterstitialsPerDay,
    ): Boolean {
        if (adsSuppressed) return false
        if (daysSinceInstall < graceDays || lifetimeRounds < AdConfig.newUserGraceRounds) return false
        if (interstitialsShownToday >= maxPerDay) return false
        if (roundsSinceLast < AdConfig.roundsPerInterstitial) return false
        val last = lastShownAtMs ?: return true
        return nowMs - last >= AdConfig.minSecondsBetweenInterstitials * 1000
    }
}

private fun SharedPreferences.intOrNull(key: String): Int? = when (val value = all[key]) {
    is Int -> value
    is String -> value.toIntOrNull()
    else -> null
}
