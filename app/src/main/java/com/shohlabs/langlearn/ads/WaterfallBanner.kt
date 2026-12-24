package com.shohlabs.langlearn.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.view.View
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
    fun current(): Boolean {
        if (!retired && !runCatching(admits).getOrDefault(false)) retire()
        return !retired
    }
    fun retire() { retired = true }
}

/**
 * Inline adaptive banner in content, with app-side Yandex -> Google fallback.
 *
 * - One provider view at a time: Yandex is destroyed before Google enters composition.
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
    if (!runCatching { rootAdmits(placement) && surfaceAdmits() }.getOrDefault(false) ||
        !canShowAds || AdsManager.isAdsSuppressed || !AdsAvailability.shouldTryAds()) return
    val authority = AdsManager.captureAdLoadTicket() ?: return
    val context = LocalContext.current
    if (!context.isCurrentlyOnline()) return
    val ids = remember(placement) { placement.ids() } ?: return
    val hasYandexUnit = ids.yandex.isNotBlank()
    val hasGoogleUnit = ids.google.isNotBlank()
    if (!hasYandexUnit && !hasGoogleUnit) return
    // Only mint after eligibility is established. Any subsequently observed denial
    // permanently retires this generation, even if the surface goes idle again.
    val mount = remember(rootAdmits, placement, authority) {
        InlineBannerMount {
            rootAdmits(placement) && surfaceAdmits() && AdsManager.mayDispatchAdLoad(authority)
        }
    }
    DisposableEffect(mount) { onDispose { mount.retire() } }
    if (!mount.current()) return

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val widthDp = floor(maxWidth.value).toInt()
        if (widthDp < MIN_BANNER_WIDTH_DP) return@BoxWithConstraints

        var waterfall by remember(authority, mount, placement, widthDp, hasYandexUnit, hasGoogleUnit) {
            // Skip Yandex while its breaker is open or its unit ID is empty.
            mutableStateOf(
                initialBannerWaterfallState(
                    tryYandex = AdsAvailability.shouldTryYandex(),
                    hasYandexUnit = hasYandexUnit,
                    hasGoogleUnit = hasGoogleUnit,
                ),
            )
        }
        if (waterfall.provider == BannerProvider.EXHAUSTED) return@BoxWithConstraints

        val scope = rememberCoroutineScope()
        val eventReducer = rememberUpdatedState<(BannerWaterfallEvent) -> Unit> { event ->
            val previous = waterfall
            val next = reduceBannerWaterfall(previous, event, hasGoogleUnit = hasGoogleUnit)
            if (next != previous) {
                val isOnline = context.isCurrentlyOnline()
                when (event) {
                    is BannerWaterfallEvent.YandexLoaded -> AdsAvailability.recordYandexSuccess()
                    is BannerWaterfallEvent.GoogleLoaded -> AdsAvailability.recordAdsSuccess()
                    is BannerWaterfallEvent.YandexFailed,
                    is BannerWaterfallEvent.YandexTimedOut,
                    -> AdsAvailability.recordYandexFailure(isOnline = isOnline)
                    else -> Unit
                }
                if (next.provider == BannerProvider.EXHAUSTED) AdsAvailability.recordAdsFailure(isOnline = isOnline)
            }
            waterfall = next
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
        LaunchedEffect(mount, placement, widthDp, waterfall.provider, attemptId, waterfall.loaded) {
            if (waterfall.loaded) return@LaunchedEffect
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
    onLoaded: () -> Unit,
    onFailed: (String) -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    if (activity == null) {
        LaunchedEffect(adUnitId) {
            onFailed("Google banner requires an Activity context")
        }
        return
    }
    AndroidView<View>(
        factory = {
            if (!mount.current() || !AdsManager.mayDispatchAdLoad(authority)) return@AndroidView FrameLayout(activity)
            AdView(activity).apply {
                val adSize = AdSize.getInlineAdaptiveBannerAdSize(widthDp, MAX_INLINE_BANNER_HEIGHT_DP)
                loadAd(
                    BannerAdRequest.Builder(adUnitId, adSize).build(),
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
    onLoaded: () -> Unit,
    onFailed: (AdRequestError) -> Unit,
) {
    val context = LocalContext.current
    AndroidView<View>(
        factory = {
            if (!mount.current() || !AdsManager.mayDispatchAdLoad(authority)) return@AndroidView FrameLayout(context)
            BannerAdView(context).apply {
                setAdSize(BannerAdSize.inline(context, widthDp, MAX_INLINE_BANNER_HEIGHT_DP))
                setBannerAdEventListener(
                    object : BannerAdEventListener {
                        override fun onAdLoaded() = onLoaded()
                        override fun onAdFailedToLoad(error: AdRequestError) = onFailed(error)
                        override fun onAdClicked() = Unit
                        override fun onImpression(impressionData: ImpressionData?) = Unit
                    },
                )
                loadAd(AdRequest.Builder(adUnitId).build())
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
)

/**
 * Starts at Google (attempt 1, the id the Yandex leg would have advanced to) when the Yandex
 * breaker is open or Yandex has no unit ID, so late callbacks cannot touch this leg.
 */
internal fun initialBannerWaterfallState(
    tryYandex: Boolean,
    hasYandexUnit: Boolean = true,
    hasGoogleUnit: Boolean = true,
): BannerWaterfallState = when {
    hasYandexUnit && tryYandex -> BannerWaterfallState()
    hasGoogleUnit -> BannerWaterfallState(provider = BannerProvider.GOOGLE, attemptId = 1)
    else -> BannerWaterfallState(provider = BannerProvider.EXHAUSTED, attemptId = 2)
}

internal sealed interface BannerWaterfallEvent {
    val attemptId: Int

    data class YandexLoaded(override val attemptId: Int) : BannerWaterfallEvent
    data class YandexFailed(override val attemptId: Int) : BannerWaterfallEvent
    data class YandexTimedOut(override val attemptId: Int) : BannerWaterfallEvent
    data class GoogleLoaded(override val attemptId: Int) : BannerWaterfallEvent
    data class GoogleFailed(override val attemptId: Int) : BannerWaterfallEvent
    data class GoogleTimedOut(override val attemptId: Int) : BannerWaterfallEvent
}

internal fun reduceBannerWaterfall(
    state: BannerWaterfallState,
    event: BannerWaterfallEvent,
    hasGoogleUnit: Boolean = true,
): BannerWaterfallState {
    if (event.attemptId != state.attemptId) return state
    return when (event) {
        is BannerWaterfallEvent.YandexLoaded ->
            if (state.provider == BannerProvider.YANDEX) state.copy(loaded = true) else state
        is BannerWaterfallEvent.YandexFailed,
        is BannerWaterfallEvent.YandexTimedOut,
        -> if (state.provider == BannerProvider.YANDEX && !state.loaded) {
            if (hasGoogleUnit) {
                BannerWaterfallState(provider = BannerProvider.GOOGLE, attemptId = state.attemptId + 1)
            } else {
                BannerWaterfallState(provider = BannerProvider.EXHAUSTED, attemptId = state.attemptId + 1)
            }
        } else {
            state
        }
        is BannerWaterfallEvent.GoogleLoaded ->
            if (state.provider == BannerProvider.GOOGLE) state.copy(loaded = true) else state
        is BannerWaterfallEvent.GoogleFailed,
        is BannerWaterfallEvent.GoogleTimedOut,
        -> if (state.provider == BannerProvider.GOOGLE && !state.loaded) {
            BannerWaterfallState(provider = BannerProvider.EXHAUSTED, attemptId = state.attemptId + 1)
        } else {
            state
        }
    }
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
