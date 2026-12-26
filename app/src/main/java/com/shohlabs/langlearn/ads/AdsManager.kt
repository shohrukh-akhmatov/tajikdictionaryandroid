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
    private var googleInitRestricted = false
    private val yandexInit = SdkInitLeg()
    private val sdkInitComplete get() = googleInit.acknowledged || yandexInit.acknowledged

    @MainThread internal fun providerReady(provider: BannerProvider): Boolean {
        val proof = confirmedConsent ?: return false
        if (!consentAllowsSdk(proof)) return false
        return when (provider) {
            BannerProvider.GOOGLE -> googleInit.acknowledged && proof.googlePrivacyApplied
            BannerProvider.YANDEX -> yandexInit.acknowledged && currentSignalsAllowYandex()
            BannerProvider.EXHAUSTED -> false
        }
    }

    private enum class ConsentPhase { UPDATE, FORM, PRIVACY_UPDATE, PRIVACY_LOAD, PRIVACY_SHOW }
    private class ConsentAttempt(val authority: AdultAuthority, var phase: ConsentPhase) {
        var timedOut = false
        var adConsent: AdConsentSnapshot? = null
        var googlePrivacyApplied = false
        var googleCookieRestriction: Int? = null
    }
    // Do not start another UMP operation while a prior physical callback is outstanding.
    private var consentAttempt: ConsentAttempt? = null
    private val _adConsentGeneration = MutableStateFlow(0L)
    internal val adConsentGeneration = _adConsentGeneration.asStateFlow()
    internal fun isConsentGenerationCurrent(generation: Long): Boolean =
        _adConsentGeneration.value == generation
    private var confirmedConsent: ConsentAttempt? = null
        set(value) {
            if (field !== value) {
                field = value
                _adConsentGeneration.value++
            }
        }
    private var activeSdkFlow: ConsentAttempt? = null
    private val _consentDrainGeneration = MutableStateFlow(0L)
    /** A stale physical consent operation returned. Root may re-evaluate the fresh mounted adult. */
    internal val consentDrainGeneration = _consentDrainGeneration.asStateFlow()
    private var privacyFormShowing = false
    private var privacyFormWatchdog: Job? = null
    private var googleRequestConfig: RequestConfiguration? = null
    private var yandexStartupDefaultsApplied = false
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
        adultAuthority?.takeIf { admitsAdSdkStart(it) && _canShowAds.value && !isAdsSuppressed &&
            confirmedConsent?.let(::consentAllowsSdk) == true
        }

    @MainThread
    internal fun isAdLoadCurrent(ticket: AdultAuthority): Boolean =
        current(ticket) && _canShowAds.value && !isAdsSuppressed &&
            confirmedConsent?.let { it.authority === ticket && consentAllowsSdk(it) } == true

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
        if (!::appContext.isInitialized) appContext = activity.applicationContext
        if (!yandexStartupDefaultsApplied) {
            // Explicit privacy-only management may already have set appContext without
            // touching either ad SDK. Conservative defaults still precede browse startup.
            YandexAds.setUserConsent(false)
            YandexAds.setLocationTracking(false)
            yandexStartupDefaultsApplied = true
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
        val snapshot = currentConsentSnapshot()
        if (snapshot == null || snapshot.mode() == AdConsentSnapshot.Mode.DENIED) {
            confirmedConsent = null
            consentUpdateStarted = false
            _canShowAds.value = false
            revokeYandexConsentIfGranted()
            updatePrivacyRequirement()
            return
        }
        if (snapshot.mode() == AdConsentSnapshot.Mode.LIMITED && !enforceLimitedRestriction(snapshot)) {
            // Keep the logical gate closed even if an SDK configuration call
            // had an ambiguous outcome. The restrictive cookie value is never erased.
            confirmedConsent = null
            consentUpdateStarted = false
            _canShowAds.value = false
            updatePrivacyRequirement()
            return
        }
        attempt.adConsent = snapshot
        consentUpdateStarted = true
        confirmedConsent = attempt
        finishConsentFlow(attempt)
    }

    internal enum class PrivacyOnlyResult { SHOWN, NOT_REQUIRED, UNAVAILABLE, FAILED }

    /**
     * Explicit Settings-only UMP flow. It may refresh/show privacy forms, but it
     * must never authorize SDK startup or a banner request, even on success.
     * The next admitted browse slot obtains its own fresh proof.
     */
    @MainThread
    internal fun presentPrivacyOptions(
        activity: Activity,
        stillRequested: () -> Boolean,
        onResult: (PrivacyOnlyResult) -> Unit,
    ) {
        val authority = adultAuthority ?: run { onResult(PrivacyOnlyResult.FAILED); return }
        fun requestCurrent(): Boolean = admitsAdSdkStart(authority) &&
            runCatching(stillRequested).getOrDefault(false)
        if (!requestCurrent() || activity.isDestroyed || activity.isFinishing || !activity.hasWindowFocus()) {
            onResult(PrivacyOnlyResult.FAILED)
            return
        }
        if (BuildConfig.ADMOB_APP_ID.isBlank() || BuildConfig.ADMOB_APP_ID.contains("0000000000000000")) {
            onResult(PrivacyOnlyResult.UNAVAILABLE)
            return
        }
        if (consentAttempt != null) {
            onResult(PrivacyOnlyResult.FAILED)
            return
        }
        // Preparing UMP's local configuration is not a physical request. A
        // failure here must never reserve a fence waiting for a nonexistent callback.
        val prepared = try {
            if (!::appContext.isInitialized) appContext = activity.applicationContext
            val info = consentInfo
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
            info to params
        } catch (_: Exception) {
            Log.w(TAG, "Privacy-only request preparation failed")
            if (requestCurrent()) onResult(PrivacyOnlyResult.FAILED)
            return
        }
        if (!requestCurrent() || consentAttempt != null) {
            if (requestCurrent()) onResult(PrivacyOnlyResult.FAILED)
            return
        }
        val (privacyInfo, params) = prepared
        val attempt = ConsentAttempt(authority, ConsentPhase.PRIVACY_UPDATE)
        consentAttempt = attempt
        confirmedConsent = null
        consentUpdateStarted = false
        startupAdmission = null
        privacyFormShowing = true
        _canShowAds.value = false
        revokeYandexConsentIfGranted()

        val activityRef = WeakReference(activity)
        fun presenter(): Activity? = activityRef.get()?.takeUnless {
            it.isDestroyed || it.isFinishing || !it.hasWindowFocus()
        }?.takeIf { requestCurrent() && !attempt.timedOut }

        fun finish(phase: ConsentPhase, result: PrivacyOnlyResult) {
            if (consentAttempt !== attempt || attempt.phase != phase) return
            consentAttempt = null
            privacyFormWatchdog?.cancel()
            privacyFormWatchdog = null
            if (current(authority)) {
                privacyFormShowing = false
                // No confirmedConsent or SDK readiness publication from Settings.
                val reportedResult = try {
                    // A successful exact current form may change the process-global
                    // CMP before another browse slot mounts. Restrict already started
                    // SDKs now; this never starts a provider or publishes ad readiness.
                    val snapshot = if (!attempt.timedOut && result == PrivacyOnlyResult.SHOWN &&
                        consentInfo.canRequestAds()) currentConsentSnapshot() else null
                    val restricted = snapshot == null || snapshot.mode() != AdConsentSnapshot.Mode.LIMITED ||
                        enforceLimitedRestriction(snapshot)
                    updatePrivacyRequirement()
                    if (restricted) result else PrivacyOnlyResult.FAILED
                } catch (_: Exception) {
                    // The physical callback has drained; status-read failure is
                    // not an ambiguous dispatch. No proof/readiness is published.
                    _isPrivacyOptionsRequired.value = false
                    Log.w(TAG, "Privacy-only completion status unavailable")
                    PrivacyOnlyResult.FAILED
                }
                if (!attempt.timedOut && requestCurrent()) onResult(reportedResult)
            }
            // A stale physical operation has drained; wake a genuinely admitted
            // browse slot later, never a Settings/ad-free caller.
            _consentDrainGeneration.value++
        }

        fun dispatchBoundary(phase: ConsentPhase, dispatch: () -> Unit) {
            if (consentAttempt !== attempt || attempt.phase != phase || attempt.timedOut) return
            if (!requestCurrent()) {
                finish(phase, PrivacyOnlyResult.FAILED)
                return
            }
            try { dispatch() } catch (_: Exception) {
                // The SDK might have started physical work before throwing. Keep its
                // fence until the exact callback drains; never grant or retry it.
                if (consentAttempt === attempt && attempt.phase == phase) {
                    attempt.timedOut = true
                    Log.w(TAG, "Privacy-only dispatch outcome unknown")
                    if (requestCurrent()) onResult(PrivacyOnlyResult.FAILED)
                }
            }
        }
        privacyFormWatchdog?.cancel()
        privacyFormWatchdog = scope.launch {
            delay(PRIVACY_FORM_TIMEOUT_MILLIS)
            if (consentAttempt === attempt && !attempt.timedOut) {
                attempt.timedOut = true
                if (requestCurrent()) onResult(PrivacyOnlyResult.FAILED)
                // Physical callback ownership remains fenced until its real return.
            }
        }
        dispatchBoundary(ConsentPhase.PRIVACY_UPDATE) {
        privacyInfo.requestConsentInfoUpdate(activity, params, {
            if (consentAttempt !== attempt || attempt.phase != ConsentPhase.PRIVACY_UPDATE) return@requestConsentInfoUpdate
            val currentPresenter = presenter()
            if (currentPresenter == null) {
                finish(ConsentPhase.PRIVACY_UPDATE, PrivacyOnlyResult.FAILED)
                return@requestConsentInfoUpdate
            }
            // A successful update callback has definitely drained. If local
            // status inspection throws, finish that exact phase rather than leave
            // a phantom physical fence or try to present an unclassified form.
            val nextAction = try {
                val consentStatus = privacyInfo.consentStatus
                privacyOnlyNextAction(
                    consentStatus == ConsentInformation.ConsentStatus.REQUIRED,
                    consentStatus != ConsentInformation.ConsentStatus.UNKNOWN,
                    when (privacyInfo.privacyOptionsRequirementStatus) {
                        ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED -> PrivacyOptionsStatus.REQUIRED
                        ConsentInformation.PrivacyOptionsRequirementStatus.NOT_REQUIRED -> PrivacyOptionsStatus.NOT_REQUIRED
                        else -> PrivacyOptionsStatus.UNKNOWN
                    },
                )
            } catch (_: Exception) {
                Log.w(TAG, "Privacy-only update status unavailable")
                finish(ConsentPhase.PRIVACY_UPDATE, PrivacyOnlyResult.FAILED)
                return@requestConsentInfoUpdate
            }
            when (nextAction) {
                PrivacyOnlyAction.CONSENT_FORM -> {
                    attempt.phase = ConsentPhase.PRIVACY_LOAD
                    dispatchBoundary(ConsentPhase.PRIVACY_LOAD) {
                    UserMessagingPlatform.loadConsentForm(currentPresenter, { form ->
                        if (consentAttempt === attempt && attempt.phase == ConsentPhase.PRIVACY_LOAD) {
                            val livePresenter = presenter()
                            if (livePresenter == null) {
                                finish(ConsentPhase.PRIVACY_LOAD, PrivacyOnlyResult.FAILED)
                            } else {
                                attempt.phase = ConsentPhase.PRIVACY_SHOW
                                dispatchBoundary(ConsentPhase.PRIVACY_SHOW) {
                                form.show(livePresenter) { error ->
                                    finish(ConsentPhase.PRIVACY_SHOW,
                                        if (error == null) PrivacyOnlyResult.SHOWN else PrivacyOnlyResult.FAILED)
                                }
                                }
                            }
                        }
                    }, {
                        finish(ConsentPhase.PRIVACY_LOAD, PrivacyOnlyResult.FAILED)
                    })
                    }
                }
                PrivacyOnlyAction.PRIVACY_OPTIONS -> {
                    attempt.phase = ConsentPhase.PRIVACY_SHOW
                    dispatchBoundary(ConsentPhase.PRIVACY_SHOW) {
                    UserMessagingPlatform.showPrivacyOptionsForm(currentPresenter) { error ->
                        finish(ConsentPhase.PRIVACY_SHOW,
                            if (error == null) PrivacyOnlyResult.SHOWN else PrivacyOnlyResult.FAILED)
                    }
                    }
                }
                PrivacyOnlyAction.UNAVAILABLE -> finish(ConsentPhase.PRIVACY_UPDATE, PrivacyOnlyResult.UNAVAILABLE)
                PrivacyOnlyAction.NOT_REQUIRED -> finish(ConsentPhase.PRIVACY_UPDATE, PrivacyOnlyResult.NOT_REQUIRED)
            }
        }, {
            finish(ConsentPhase.PRIVACY_UPDATE, PrivacyOnlyResult.FAILED)
        })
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

    private const val GOOGLE_COOKIE_RESTRICTION_KEY = "gad_has_consent_for_cookies"

    @MainThread
    private fun currentConsentSnapshot(): AdConsentSnapshot? = runCatching {
        val values = tcfPrefs.all
        val status = consentInfo.consentStatus
        val privacyStatus = consentInfo.privacyOptionsRequirementStatus
        AdConsentSnapshot(
            TcfConsentSignals.fromStoredValues(values),
            values["IABTCF_TCString"] as? String,
            status == ConsentInformation.ConsentStatus.OBTAINED,
            status == ConsentInformation.ConsentStatus.NOT_REQUIRED,
            privacyOptionsNotRequired = privacyStatus ==
                ConsentInformation.PrivacyOptionsRequirementStatus.NOT_REQUIRED,
            privacyOptionsRequired = privacyStatus ==
                ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED,
        )
    }.getOrNull()

    /**
     * A restriction-only change for an exact accepted current CMP refusal.
     * Never clear the flag or start an SDK here. A dispatched/unknown leg may
     * have started physical work, so apply disabled PPT even before acknowledgement.
     */
    @MainThread
    private fun enforceLimitedRestriction(snapshot: AdConsentSnapshot): Boolean = runCatching {
        if (snapshot.mode() != AdConsentSnapshot.Mode.LIMITED ||
            snapshot != currentConsentSnapshot() || !consentInfo.canRequestAds()) return false
        revokeYandexConsentIfGranted()
        tcfPrefs.edit().putInt(GOOGLE_COOKIE_RESTRICTION_KEY, 0).apply()
        if (tcfPrefs.all[GOOGLE_COOKIE_RESTRICTION_KEY] != 0) return false
        val restrictedConfig = requestConfigurationFor(false)
        googleRequestConfig = restrictedConfig
        when (googleInit.state) {
            SdkInitLeg.State.DISPATCHED, SdkInitLeg.State.ACKNOWLEDGED, SdkInitLeg.State.UNKNOWN ->
                MobileAds.setRequestConfiguration(restrictedConfig)
            SdkInitLeg.State.UNDISPATCHED, SdkInitLeg.State.SKIPPED -> Unit
        }
        true
    }.getOrElse {
        Log.w(TAG, "Limited ad restriction unavailable")
        false
    }

    @MainThread
    private fun applyPrivacySignals(proof: ConsentAttempt): Boolean {
        val snapshot = proof.adConsent ?: return false
        if (!consentAllowsStartup(proof)) return false
        val limited = snapshot.mode() == AdConsentSnapshot.Mode.LIMITED
        // Google's documented publisher restriction. Never write a grant (1) or
        // remove a zero that could belong to the CMP or another owner. A later
        // storage grant may therefore leave Google conservatively restricted
        // until SDK/CMP ownership and clearing behavior have been verified.
        return runCatching {
            if (limited && !enforceLimitedRestriction(snapshot)) return false
            val values = tcfPrefs.all
            val cookieRestriction = values[GOOGLE_COOKIE_RESTRICTION_KEY]
            if (values.containsKey(GOOGLE_COOKIE_RESTRICTION_KEY) &&
                (cookieRestriction !is Int || cookieRestriction !in 0..1)) return false
            if (limited && cookieRestriction != 0) return false
            val config = requestConfigurationFor(
                !limited && cookieRestriction != 0 &&
                    snapshot.signals.allowsPersonalization(
                        snapshot.notRequired,
                        snapshot.privacyOptionsNotRequired,
                        snapshot.privacyOptionsRequired,
                    ),
            )
            googleRequestConfig = config
            // Before initialisation the config goes in through InitializationConfig instead.
            if (!limited && googleInit.acknowledged) MobileAds.setRequestConfiguration(config)
            if (limited && googleInit.state != SdkInitLeg.State.UNDISPATCHED && !googleInitRestricted) {
                // A previously started unrestricted process may have cached or
                // preloaded requests. Do not resume Google until a clean process.
                return false
            }
            if (!limited) {
                yandexConsent.applyConsent(
                    snapshot.signals.allowsYandex(
                        snapshot.notRequired,
                        snapshot.privacyOptionsNotRequired,
                        snapshot.privacyOptionsRequired,
                    ) &&
                        snapshot.signals.allowsPersonalization(
                            snapshot.notRequired,
                            snapshot.privacyOptionsNotRequired,
                            snapshot.privacyOptionsRequired,
                        ),
                    YandexAds::setUserConsent,
                )
                YandexAds.setLocationTracking(false)
            }
            proof.googleCookieRestriction = cookieRestriction as? Int
            proof.googlePrivacyApplied = true
            true
        }.getOrElse {
            Log.w(TAG, "Ad privacy configuration unavailable")
            false
        }
    }

    /** Revoke process-global consent synchronously, but never touch the SDK for an
     * owner/form transition that did not previously attempt a grant. */
    @MainThread
    private fun revokeYandexConsentIfGranted() {
        runCatching { yandexConsent.revokeIfGranted(YandexAds::setUserConsent) }
            .onFailure { Log.w(TAG, "Yandex consent revocation not confirmed") }
    }

    private fun currentSignalsAllowYandex(): Boolean {
        val snapshot = currentConsentSnapshot() ?: return false
        return snapshot.mode() == AdConsentSnapshot.Mode.STANDARD &&
            snapshot.signals.allowsYandex(
                snapshot.notRequired,
                snapshot.privacyOptionsNotRequired,
                snapshot.privacyOptionsRequired,
            )
    }

    // ---- SDK initialisation ---------------------------------------------------------------------

    @MainThread
    private fun consentAllowsSdk(proof: ConsentAttempt): Boolean {
        if (isAdsSuppressed || !admitsAdSdkStart(proof.authority) || confirmedConsent !== proof || privacyFormShowing ||
            consentAttempt != null) return false
        val snapshot = proof.adConsent ?: return false
        val flagStillCurrent = !proof.googlePrivacyApplied || runCatching {
            val values = tcfPrefs.all
            if (proof.googleCookieRestriction == null) !values.containsKey(GOOGLE_COOKIE_RESTRICTION_KEY)
            else values[GOOGLE_COOKIE_RESTRICTION_KEY] == proof.googleCookieRestriction
        }.getOrDefault(false)
        if (!runCatching { consentInfo.canRequestAds() }.getOrDefault(false) ||
            snapshot != currentConsentSnapshot() || !flagStillCurrent) {
            // A changed CMP/flag state invalidates the logical receipt immediately.
            // The physical SDK initialization retains its own process-level fence.
            confirmedConsent = null
            consentUpdateStarted = false
            _canShowAds.value = false
            revokeYandexConsentIfGranted()
            _consentDrainGeneration.value++
            return false
        }
        return snapshot.mode() != AdConsentSnapshot.Mode.DENIED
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
                if (!applyPrivacySignals(proof) || !consentAllowsStartup(proof)) return@launch
                // Await process-wide actual acknowledgements; only fresh current consent can
                // launch an as-yet undispatched leg or publish readiness.
                if (BuildConfig.ADMOB_APP_ID.isBlank() || BuildConfig.ADMOB_APP_ID.contains("0000000000000000") ||
                    AdPlacement.entries.none { it.ids()?.google?.isNotBlank() == true }) {
                    googleInit.skipIfUndispatched() // intentionally configured out, no SDK dispatch
                }
                awaitSdkLeg(googleInit, proof) {
                    val builder = InitializationConfig.Builder(BuildConfig.ADMOB_APP_ID)
                    googleRequestConfig?.let { builder.setRequestConfiguration(it) }
                    googleInitRestricted = proof.googleCookieRestriction == 0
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
