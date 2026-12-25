package com.shohlabs.langlearn.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shohlabs.langlearn.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.yandex.mobile.ads.banner.BannerAdEventListener
import com.yandex.mobile.ads.banner.BannerAdSize
import com.yandex.mobile.ads.banner.BannerAdView
import com.yandex.mobile.ads.common.AdRequest
import com.yandex.mobile.ads.common.AdRequestError
import com.yandex.mobile.ads.common.ImpressionData
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The root supplies an exact current route admission. Missing root means denied. */
internal val LocalInlineAdAdmission = staticCompositionLocalOf<(AdPlacement) -> Boolean> { { false } }

/** Process-local slot generation: disposal cannot be reversed by a late SDK callback. */
internal class InlineBannerMount(private val admits: () -> Boolean) {
    private var retired = false
    private var width: Int? = null
    fun admitWidth(available: Int): Boolean {
        val existing = width
        if (existing != null && existing != available) retire()
        if (!current() || available < MIN_BANNER_WIDTH_DP) return false
        width = available
        return true
    }
    fun current(): Boolean {
        if (!retired && !runCatching(admits).getOrDefault(false)) retire()
        return !retired
    }
    fun retire() { retired = true }
}

/**
 * Inline adaptive banner in content, with app-side bounded provider waterfall.
 *
 * - One provider view at a time; the previous view is destroyed before fallback.
 * - The slot takes no height until a creative has loaded, so an offline user (this is an
 *   offline-first dictionary) never sees an empty strip, and the content does not jump twice.
 * - A terminal failure (both networks) collapses the slot for the rest of this screen visit.
 */
@Composable
fun InlineBanner(
    placement: AdPlacement,
    modifier: Modifier = Modifier,
    admits: () -> Boolean = { true },
) {
    val rootAdmits = LocalInlineAdAdmission.current
    val surfaceAdmits by rememberUpdatedState(admits)
    val canShowAds by AdsManager.canShowAds.collectAsState()
    val suppressed by AdsManager.suppression.collectAsState()
    val drainGeneration by AdsManager.consentDrainGeneration.collectAsState()
    val consentGeneration = AdsManager.adConsentGeneration.collectAsState().value
    if (!runCatching { rootAdmits(placement) && surfaceAdmits() }.getOrDefault(false) ||
        suppressed) return
    val context = LocalContext.current
    if (!context.isCurrentlyOnline()) return
    val ids = remember(placement) { placement.ids() } ?: return
    val hasYandexUnit = ids.yandex.isNotBlank()
    val hasGoogleUnit = ids.google.isNotBlank()
    if (!hasYandexUnit && !hasGoogleUnit) return
    val startupActivity = remember(context) { context.findActivity() }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableWidth = floor(maxWidth.value).toInt()
        if (!canShowAds) {
            val startupAuthority = AdsManager.captureAdStartTicket()
            if (startupAuthority != null && startupActivity != null && availableWidth >= MIN_BANNER_WIDTH_DP) {
                val startupMount = remember(rootAdmits, placement, startupAuthority, availableWidth) {
                    InlineBannerMount {
                        rootAdmits(placement) && surfaceAdmits() && context.isCurrentlyOnline() &&
                            AdsManager.admitsAdSdkStart(startupAuthority)
                    }
                }
                val gate = remember(startupMount) { startupMount::current }
                DisposableEffect(startupMount, gate) {
                    onDispose {
                        startupMount.retire()
                        AdsManager.releaseStartupAdmission(gate)
                    }
                }
                LaunchedEffect(startupMount, drainGeneration) {
                    if (startupMount.current()) AdsManager.start(startupActivity, startupAuthority, gate)
                }
            }
            return@BoxWithConstraints
        }
        val authority = AdsManager.captureAdLoadTicket() ?: return@BoxWithConstraints
        // Only mint after eligibility is established. An observed denial permanently
        // retires this generation, even if the same surface becomes idle again.
        val mount = remember(rootAdmits, placement, authority, consentGeneration) {
            InlineBannerMount {
                AdsManager.isConsentGenerationCurrent(consentGeneration) &&
                    rootAdmits(placement) && surfaceAdmits() && AdsManager.mayDispatchAdLoad(authority)
            }
        }
        DisposableEffect(mount) { onDispose { mount.retire() } }
        if (!mount.current()) return@BoxWithConstraints
        // Keep one request sequence per mounted slot. A layout change must not
        // recreate an already-attempted provider; retire and collapse instead.
        if (!mount.admitWidth(availableWidth)) return@BoxWithConstraints
        val widthDp = availableWidth

        // Avoid thrashing native ad views when scrolling past or back to a LazyColumn slot.
        val pacingAllowed = remember(mount, placement) { BannerLoadPacing.shouldAllowLoad(placement) }
        if (!pacingAllowed) return@BoxWithConstraints
        var settled by remember(mount, placement) { mutableStateOf(false) }
        LaunchedEffect(mount, placement) {
            delay(BannerLoadPacing.MOUNT_DEBOUNCE_MILLIS)
            if (mount.current()) settled = true
        }
        if (!settled) return@BoxWithConstraints

        fun eligible(provider: BannerProvider): Boolean =
            AdsAvailability.shouldTryAds() && AdsAvailability.shouldTry(provider) &&
                AdsManager.providerReady(provider) &&
                when (provider) {
                    BannerProvider.YANDEX -> hasYandexUnit
                    BannerProvider.GOOGLE -> hasGoogleUnit
                    BannerProvider.EXHAUSTED -> false
                }

        var waterfall by remember(authority, mount, placement, hasYandexUnit, hasGoogleUnit) {
            mutableStateOf(initialBannerWaterfallState(
                tryYandex = eligible(BannerProvider.YANDEX),
                tryGoogle = eligible(BannerProvider.GOOGLE),
                hasYandexUnit = hasYandexUnit,
                hasGoogleUnit = hasGoogleUnit,
                preferred = AdsAvailability.preferredProvider(),
            ))
        }
        if (waterfall.provider == BannerProvider.EXHAUSTED) return@BoxWithConstraints

        val scope = rememberCoroutineScope()
        val eventReducer = rememberUpdatedState<(BannerWaterfallEvent) -> Unit> { event ->
            val previous = waterfall
            val effectiveEvent = if (!AdsManager.providerReady(previous.provider)) event.asSkip() else event
            val next = reduceBannerWaterfall(
                previous, effectiveEvent,
                hasGoogleUnit = eligible(BannerProvider.GOOGLE),
                hasYandexUnit = eligible(BannerProvider.YANDEX),
            )
            if (next == previous) {
                // Stale, duplicate or wrong-provider callback: no state or breaker change.
            } else if (!context.isCurrentlyOnline() && !previous.loaded) {
                // Never penalize a provider for connectivity loss; no fallback while offline.
                waterfall = previous.copy(provider = BannerProvider.EXHAUSTED)
            } else {
                if (next.loaded && !previous.loaded) AdsAvailability.recordSuccess(previous.provider)
                if (next.failedProviders != previous.failedProviders) {
                    AdsAvailability.recordFailure(previous.provider)
                    // Whole-slot backoff is proof of two actual failed requests. A
                    // cooled, absent, unauthorized or skipped provider never counts.
                    if (next.provider == BannerProvider.EXHAUSTED &&
                        next.failedProviders == setOf(BannerProvider.GOOGLE, BannerProvider.YANDEX)) {
                        AdsAvailability.recordAdsFailure()
                    }
                }
                waterfall = next
            }
        }
        // Next-Gen Google SDK callbacks arrive on a background thread.
        val dispatchEvent = remember(scope, eventReducer, authority, mount) {
            { event: BannerWaterfallEvent ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (mount.current() && AdsManager.mayDispatchAdLoad(authority)) eventReducer.value(event)
                }
                Unit
            }
        }

        val attemptId = waterfall.attemptId
        LaunchedEffect(mount, placement, widthDp, waterfall.provider, attemptId, waterfall.loaded, waterfall.dispatched) {
            if (waterfall.loaded || !waterfall.dispatched) return@LaunchedEffect
            when (waterfall.provider) {
                BannerProvider.YANDEX -> {
                    delay(YANDEX_BANNER_TIMEOUT_MILLIS)
                    Log.w(TAG, "Yandex banner timed out for $placement")
                    dispatchEvent(BannerWaterfallEvent.YandexTimedOut(attemptId))
                }
                BannerProvider.GOOGLE -> {
                    delay(GOOGLE_BANNER_TIMEOUT_MILLIS)
                    Log.w(TAG, "Google banner timed out for $placement")
                    dispatchEvent(BannerWaterfallEvent.GoogleTimedOut(attemptId))
                }
                BannerProvider.EXHAUSTED -> Unit
            }
        }

        val loaded = waterfall.loaded
        // Measured and attached at full size (so the SDKs load normally) but reports zero height
        // and is clipped until a creative is there.
        val bannerModifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0))
                val height = if (loaded) placeable.height else 0
                layout(placeable.width, height) { placeable.place(0, 0) }
            }

        key(authority, mount, placement, waterfall.provider, attemptId, widthDp) {
            Column(modifier = Modifier.fillMaxWidth().then(if (loaded) Modifier.padding(vertical = 16.dp) else Modifier)) {
                if (loaded) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Text(
                        text = stringResource(R.string.ad_badge_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    )
                }
                when (waterfall.provider) {
                    BannerProvider.GOOGLE -> GoogleInlineAdaptiveBanner(
                        authority = authority,
                        mount = mount,
                        adUnitId = ids.google,
                        widthDp = widthDp,
                        modifier = bannerModifier,
                        onDispatched = {
                            BannerLoadPacing.recordDispatched(placement)
                            dispatchEvent(BannerWaterfallEvent.GoogleDispatched(attemptId))
                        },
                        onSkipped = { dispatchEvent(BannerWaterfallEvent.GoogleSkipped(attemptId)) },
                        onLoaded = { dispatchEvent(BannerWaterfallEvent.GoogleLoaded(attemptId)) },
                        onFailed = { error ->
                            Log.w(TAG, "Google banner failed for $placement: $error")
                            dispatchEvent(BannerWaterfallEvent.GoogleFailed(attemptId))
                        },
                    )
                    BannerProvider.YANDEX -> YandexInlineAdaptiveBanner(
                        authority = authority,
                        mount = mount,
                        adUnitId = ids.yandex,
                        widthDp = widthDp,
                        modifier = bannerModifier,
                        onDispatched = {
                            BannerLoadPacing.recordDispatched(placement)
                            dispatchEvent(BannerWaterfallEvent.YandexDispatched(attemptId))
                        },
                        onSkipped = { dispatchEvent(BannerWaterfallEvent.YandexSkipped(attemptId)) },
                        onLoaded = { dispatchEvent(BannerWaterfallEvent.YandexLoaded(attemptId)) },
                        onFailed = { error ->
                            Log.w(TAG, "Yandex banner failed for $placement: ${error.description}")
                            dispatchEvent(BannerWaterfallEvent.YandexFailed(attemptId))
                        },
                    )
                    BannerProvider.EXHAUSTED -> Unit
                }
            }
        }
    }
}

@Composable
private fun GoogleInlineAdaptiveBanner(
    authority: AdsManager.AdultAuthority,
    mount: InlineBannerMount,
    adUnitId: String,
    widthDp: Int,
    modifier: Modifier,
    onDispatched: () -> Unit,
    onSkipped: () -> Unit,
    onLoaded: () -> Unit,
    onFailed: (String) -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    if (activity == null) {
        LaunchedEffect(adUnitId) {
            onSkipped()
        }
        return
    }
    AndroidView<View>(
        factory = {
            if (!mount.current() || !AdsManager.mayDispatchAdLoad(authority)) return@AndroidView FrameLayout(activity)
            if (!context.isCurrentlyOnline() || !AdsAvailability.shouldTryAds() ||
                !AdsAvailability.shouldTry(BannerProvider.GOOGLE) || !AdsManager.providerReady(BannerProvider.GOOGLE)) {
                onSkipped()
                return@AndroidView FrameLayout(activity)
            }
            AdView(activity).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                val adSize = AdSize.getInlineAdaptiveBannerAdSize(widthDp, MAX_INLINE_BANNER_HEIGHT_DP)
                val request = BannerAdRequest.Builder(adUnitId, adSize).build()
                onDispatched() // exact native load boundary; no timer before this.
                loadAd(
                    request,
                    object : AdLoadCallback<BannerAd> {
                        override fun onAdLoaded(ad: BannerAd) = onLoaded()
                        override fun onAdFailedToLoad(adError: LoadAdError) = onFailed(adError.message)
                    },
                )
            }
        },
        modifier = modifier,
        onReset = null,
        onRelease = { (it as? AdView)?.destroy() },
    )
}

@Composable
private fun YandexInlineAdaptiveBanner(
    authority: AdsManager.AdultAuthority,
    mount: InlineBannerMount,
    adUnitId: String,
    widthDp: Int,
    modifier: Modifier,
    onDispatched: () -> Unit,
    onSkipped: () -> Unit,
    onLoaded: () -> Unit,
    onFailed: (AdRequestError) -> Unit,
) {
    val context = LocalContext.current
    AndroidView<View>(
        factory = {
            if (!mount.current() || !AdsManager.mayDispatchAdLoad(authority)) return@AndroidView FrameLayout(context)
            if (!context.isCurrentlyOnline() || !AdsAvailability.shouldTryAds() ||
                !AdsAvailability.shouldTry(BannerProvider.YANDEX) || !AdsManager.providerReady(BannerProvider.YANDEX)) {
                onSkipped()
                return@AndroidView FrameLayout(context)
            }
            BannerAdView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                setAdSize(BannerAdSize.inline(context, widthDp, MAX_INLINE_BANNER_HEIGHT_DP))
                setBannerAdEventListener(
                    object : BannerAdEventListener {
                        override fun onAdLoaded() = onLoaded()
                        override fun onAdFailedToLoad(error: AdRequestError) = onFailed(error)
                        override fun onAdClicked() = Unit
                        override fun onImpression(impressionData: ImpressionData?) = Unit
                    },
                )
                val request = AdRequest.Builder(adUnitId).build()
                onDispatched() // exact native load boundary; no timer before this.
                loadAd(request)
            }
        },
        modifier = modifier,
        onReset = null,
        onRelease = {
            (it as? BannerAdView)?.let { banner ->
                banner.setBannerAdEventListener(null)
                banner.destroy()
            }
        },
    )
}

internal enum class BannerProvider { GOOGLE, YANDEX, EXHAUSTED }

internal data class BannerWaterfallState(
    val provider: BannerProvider = BannerProvider.YANDEX,
    val attemptId: Int = 0,
    val loaded: Boolean = false,
    val attemptedProviders: Set<BannerProvider> = setOf(provider),
    val dispatched: Boolean = false,
    val failedProviders: Set<BannerProvider> = emptySet(),
)

/** Pick the preferred available provider, never a cooled-down or absent unit. */
internal fun initialBannerWaterfallState(
    tryYandex: Boolean,
    hasYandexUnit: Boolean = true,
    hasGoogleUnit: Boolean = true,
    tryGoogle: Boolean = true,
    preferred: BannerProvider = BannerProvider.YANDEX,
): BannerWaterfallState {
    val yandex = hasYandexUnit && tryYandex
    val google = hasGoogleUnit && tryGoogle
    return when {
        google && preferred == BannerProvider.GOOGLE -> BannerWaterfallState(BannerProvider.GOOGLE, 1)
        yandex -> BannerWaterfallState()
        google -> BannerWaterfallState(BannerProvider.GOOGLE, 1)
        else -> BannerWaterfallState(BannerProvider.EXHAUSTED, 2)
    }
}

internal sealed interface BannerWaterfallEvent {
    val attemptId: Int
    val isFailure: Boolean get() = this is YandexFailed || this is GoogleFailed ||
        this is YandexTimedOut || this is GoogleTimedOut

    data class YandexDispatched(override val attemptId: Int) : BannerWaterfallEvent
    data class YandexLoaded(override val attemptId: Int) : BannerWaterfallEvent
    data class YandexFailed(override val attemptId: Int) : BannerWaterfallEvent
    data class YandexTimedOut(override val attemptId: Int) : BannerWaterfallEvent
    data class YandexSkipped(override val attemptId: Int) : BannerWaterfallEvent
    data class GoogleDispatched(override val attemptId: Int) : BannerWaterfallEvent
    data class GoogleLoaded(override val attemptId: Int) : BannerWaterfallEvent
    data class GoogleFailed(override val attemptId: Int) : BannerWaterfallEvent
    data class GoogleTimedOut(override val attemptId: Int) : BannerWaterfallEvent
    data class GoogleSkipped(override val attemptId: Int) : BannerWaterfallEvent
}

private fun BannerWaterfallEvent.provider(): BannerProvider = when (this) {
    is BannerWaterfallEvent.YandexDispatched, is BannerWaterfallEvent.YandexLoaded,
    is BannerWaterfallEvent.YandexFailed, is BannerWaterfallEvent.YandexTimedOut,
    is BannerWaterfallEvent.YandexSkipped -> BannerProvider.YANDEX
    else -> BannerProvider.GOOGLE
}
private fun BannerWaterfallEvent.asSkip(): BannerWaterfallEvent =
    if (provider() == BannerProvider.YANDEX) BannerWaterfallEvent.YandexSkipped(attemptId)
    else BannerWaterfallEvent.GoogleSkipped(attemptId)

internal fun reduceBannerWaterfall(
    state: BannerWaterfallState,
    event: BannerWaterfallEvent,
    hasGoogleUnit: Boolean = true,
    hasYandexUnit: Boolean = false,
): BannerWaterfallState {
    if (event.attemptId != state.attemptId || state.provider == BannerProvider.EXHAUSTED ||
        state.loaded || event.provider() != state.provider) return state
    if (event is BannerWaterfallEvent.YandexDispatched || event is BannerWaterfallEvent.GoogleDispatched) {
        return state.copy(dispatched = true)
    }
    val skipped = event is BannerWaterfallEvent.YandexSkipped || event is BannerWaterfallEvent.GoogleSkipped
    if (!skipped && !state.dispatched) return state // no native load, no timeout/error/credit
    if (event is BannerWaterfallEvent.YandexLoaded || event is BannerWaterfallEvent.GoogleLoaded) return state.copy(loaded = true)
    val other = if (state.provider == BannerProvider.YANDEX) BannerProvider.GOOGLE else BannerProvider.YANDEX
    val alternative = if (other == BannerProvider.GOOGLE) hasGoogleUnit else hasYandexUnit
    val next = if (alternative && other !in state.attemptedProviders) other else BannerProvider.EXHAUSTED
    return BannerWaterfallState(next, state.attemptId + 1,
        attemptedProviders = state.attemptedProviders + next,
        failedProviders = if (event.isFailure) state.failedProviders + state.provider else state.failedProviders)
}

internal fun Context.isCurrentlyOnline(): Boolean =
    runCatching {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching true
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val TAG = "BannerWaterfall"
// Yandex video creatives require at least 300x160 dp (or 160x300 dp).
// Use the landscape-compatible width and a variable inline height up to 250 dp.
private const val MIN_BANNER_WIDTH_DP = 300
private const val MAX_INLINE_BANNER_HEIGHT_DP = 250
private const val YANDEX_BANNER_TIMEOUT_MILLIS = 8_000L
private const val GOOGLE_BANNER_TIMEOUT_MILLIS = 15_000L
