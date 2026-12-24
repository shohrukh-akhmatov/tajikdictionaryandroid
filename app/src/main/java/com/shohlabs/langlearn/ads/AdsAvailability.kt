package com.shohlabs.langlearn.ads

/** Process-wide, independent provider breakers and bounded full-slot cooldown.
 * The provider that most recently actually loaded starts subsequent eligible slots.
 * No automatic restart is scheduled: cooldown is inspected only on a new eligible mount.
 */
object AdsAvailability {
    private data class Health(var failures: Long = 0, var until: Long = 0)
    private val yandex = Health()
    private val google = Health()
    private var preferred = BannerProvider.YANDEX
    private var adsFailures = 0L
    private var adsCooldownUntil = 0L

    /** Monotonic device uptime, injectable for deterministic tests. */
    @Volatile internal var uptimeMillis: () -> Long = { android.os.SystemClock.elapsedRealtime() }

    @Synchronized internal fun shouldTry(provider: BannerProvider): Boolean =
        provider != BannerProvider.EXHAUSTED && uptimeMillis() >= health(provider).until

    @Synchronized fun shouldTryYandex(): Boolean = shouldTry(BannerProvider.YANDEX)
    @Synchronized internal fun shouldTryGoogle(): Boolean = shouldTry(BannerProvider.GOOGLE)
    @Synchronized fun shouldTryAds(): Boolean = uptimeMillis() >= adsCooldownUntil
    @Synchronized internal fun preferredProvider(): BannerProvider = preferred

    @Synchronized internal fun recordSuccess(provider: BannerProvider) {
        if (provider == BannerProvider.EXHAUSTED) return
        health(provider).apply { failures = 0; until = 0 }
        preferred = provider
        recordAdsSuccess()
    }
    fun recordYandexSuccess() = recordSuccess(BannerProvider.YANDEX)
    @Synchronized fun recordAdsSuccess() { adsFailures = 0; adsCooldownUntil = 0 }

    @Synchronized internal fun recordFailure(provider: BannerProvider, isOnline: Boolean = true) {
        if (!isOnline || provider == BannerProvider.EXHAUSTED) return
        health(provider).apply {
            failures = (failures + 1).coerceAtMost(3)
            until = deadline(when (failures) {
                1L -> YANDEX_BACKOFF_RETRY_MILLIS
                2L -> YANDEX_BACKOFF_FIRST_MILLIS
                else -> YANDEX_BACKOFF_MAX_MILLIS
            })
        }
    }
    fun recordYandexFailure(isOnline: Boolean = true) = recordFailure(BannerProvider.YANDEX, isOnline)

    @Synchronized fun recordAdsFailure(isOnline: Boolean = true) {
        if (!isOnline || !shouldTryAds()) return
        if (++adsFailures >= ADS_FAILURE_THRESHOLD) {
            adsFailures = 0
            adsCooldownUntil = deadline(ADS_COOLDOWN_MILLIS)
        }
    }

    private fun health(provider: BannerProvider): Health =
        if (provider == BannerProvider.YANDEX) yandex else google
    private fun deadline(duration: Long): Long = uptimeMillis().coerceAtMost(Long.MAX_VALUE - duration) + duration

    @Synchronized internal fun resetForTest() {
        yandex.apply { failures = 0; until = 0 }
        google.apply { failures = 0; until = 0 }
        preferred = BannerProvider.YANDEX
        adsFailures = 0
        adsCooldownUntil = 0
    }

    internal const val YANDEX_BACKOFF_RETRY_MILLIS = 10 * 1000L
    internal const val YANDEX_BACKOFF_FIRST_MILLIS = 5 * 60 * 1000L
    internal const val YANDEX_BACKOFF_MAX_MILLIS = 15 * 60 * 1000L
    internal const val ADS_FAILURE_THRESHOLD = 3L
    internal const val ADS_COOLDOWN_MILLIS = 6 * 60 * 60 * 1000L
}
