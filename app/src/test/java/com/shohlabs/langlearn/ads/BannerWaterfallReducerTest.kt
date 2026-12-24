package com.shohlabs.langlearn.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BannerWaterfallReducerTest {
    @Test
    fun `the waterfall starts at Yandex`() {
        val initial = BannerWaterfallState()

        assertEquals(BannerProvider.YANDEX, initial.provider)
        assertEquals(0, initial.attemptId)
    }

    @Test
    fun `an open yandex breaker starts the waterfall at Google`() {
        val skipped = initialBannerWaterfallState(tryYandex = false)

        assertEquals(BannerProvider.GOOGLE, skipped.provider)
        assertEquals(1, skipped.attemptId)

        val exhausted = reduceBannerWaterfall(
            skipped.copy(dispatched = true),
            BannerWaterfallEvent.GoogleFailed(attemptId = 1),
        )
        assertEquals(BannerProvider.EXHAUSTED, exhausted.provider)
    }

    @Test
    fun `a closed yandex breaker starts the waterfall at Yandex`() {
        val normal = initialBannerWaterfallState(tryYandex = true)

        assertEquals(BannerProvider.YANDEX, normal.provider)
        assertEquals(0, normal.attemptId)
    }

    @Test
    fun `Yandex failure advances to one Google attempt`() {
        val next = reduceBannerWaterfall(
            BannerWaterfallState(dispatched = true),
            BannerWaterfallEvent.YandexFailed(attemptId = 0),
        )

        assertEquals(BannerProvider.GOOGLE, next.provider)
        assertEquals(1, next.attemptId)
    }

    @Test
    fun `Yandex timeout follows the same fallback path`() {
        val next = reduceBannerWaterfall(
            BannerWaterfallState(dispatched = true),
            BannerWaterfallEvent.YandexTimedOut(attemptId = 0),
        )

        assertEquals(BannerProvider.GOOGLE, next.provider)
        assertEquals(1, next.attemptId)
    }

    @Test
    fun `late Yandex callbacks cannot mutate the Google attempt`() {
        val google = BannerWaterfallState(
            provider = BannerProvider.GOOGLE,
            attemptId = 1,
            dispatched = true,
        )

        val afterLateLoad = reduceBannerWaterfall(
            google,
            BannerWaterfallEvent.YandexLoaded(attemptId = 0),
        )
        val afterLateFailure = reduceBannerWaterfall(
            afterLateLoad,
            BannerWaterfallEvent.YandexFailed(attemptId = 0),
        )

        assertEquals(google, afterLateFailure)
    }

    @Test
    fun `a loaded Yandex creative survives later failure callbacks`() {
        val loaded = reduceBannerWaterfall(
            BannerWaterfallState(dispatched = true),
            BannerWaterfallEvent.YandexLoaded(attemptId = 0),
        )
        val afterFailure = reduceBannerWaterfall(
            loaded,
            BannerWaterfallEvent.YandexFailed(attemptId = 0),
        )

        assertEquals(BannerProvider.YANDEX, afterFailure.provider)
        assertTrue(afterFailure.loaded)
    }

    @Test
    fun `Google failure exhausts and collapses the slot`() {
        val google = BannerWaterfallState(
            provider = BannerProvider.GOOGLE,
            attemptId = 1,
            dispatched = true,
        )
        val exhausted = reduceBannerWaterfall(
            google,
            BannerWaterfallEvent.GoogleFailed(attemptId = 1),
        )

        assertEquals(BannerProvider.EXHAUSTED, exhausted.provider)
        assertEquals(2, exhausted.attemptId)
    }

    @Test
    fun `Google timeout follows the same exhaust path`() {
        val google = BannerWaterfallState(
            provider = BannerProvider.GOOGLE,
            attemptId = 1,
            dispatched = true,
        )
        val exhausted = reduceBannerWaterfall(
            google,
            BannerWaterfallEvent.GoogleTimedOut(attemptId = 1),
        )

        assertEquals(BannerProvider.EXHAUSTED, exhausted.provider)
        assertEquals(2, exhausted.attemptId)
    }

    @Test
    fun `a loaded Google creative survives later failure callbacks`() {
        val google = BannerWaterfallState(
            provider = BannerProvider.GOOGLE,
            attemptId = 1,
            dispatched = true,
        )
        val loaded = reduceBannerWaterfall(
            google,
            BannerWaterfallEvent.GoogleLoaded(attemptId = 1),
        )
        val afterFailure = reduceBannerWaterfall(
            loaded,
            BannerWaterfallEvent.GoogleFailed(attemptId = 1),
        )

        assertEquals(BannerProvider.GOOGLE, afterFailure.provider)
        assertTrue(afterFailure.loaded)
    }

    @Test
    fun `empty yandex unit falls back immediately to google`() {
        val initial = initialBannerWaterfallState(
            tryYandex = true,
            hasYandexUnit = false,
            hasGoogleUnit = true,
        )

        assertEquals(BannerProvider.GOOGLE, initial.provider)
        assertEquals(1, initial.attemptId)
    }

    @Test
    fun `missing both units starts exhausted`() {
        val initial = initialBannerWaterfallState(
            tryYandex = true,
            hasYandexUnit = false,
            hasGoogleUnit = false,
        )

        assertEquals(BannerProvider.EXHAUSTED, initial.provider)
    }
    @Test fun preferredGoogleCanFallBackToYandexExactlyOnce() {
        val google = initialBannerWaterfallState(true, preferred = BannerProvider.GOOGLE)
        assertEquals(BannerProvider.GOOGLE, google.provider)
        val yandex = reduceBannerWaterfall(google.copy(dispatched = true), BannerWaterfallEvent.GoogleFailed(google.attemptId), hasYandexUnit = true)
        assertEquals(BannerProvider.YANDEX, yandex.provider)
        assertEquals(yandex, reduceBannerWaterfall(yandex, BannerWaterfallEvent.GoogleLoaded(google.attemptId), hasYandexUnit = true))
        val done = reduceBannerWaterfall(yandex.copy(dispatched = true), BannerWaterfallEvent.YandexTimedOut(yandex.attemptId), hasYandexUnit = true)
        assertEquals(BannerProvider.EXHAUSTED, done.provider)
        assertEquals(done, reduceBannerWaterfall(done, BannerWaterfallEvent.YandexLoaded(yandex.attemptId)))
    }

    @Test fun cooldownOrAbsentLegIsSkippedWithoutRetry() {
        assertEquals(BannerProvider.YANDEX, initialBannerWaterfallState(true, tryGoogle = false,
            preferred = BannerProvider.GOOGLE).provider)
        assertEquals(BannerProvider.EXHAUSTED, initialBannerWaterfallState(false, tryGoogle = false).provider)
        val skip = BannerWaterfallEvent.YandexSkipped(0)
        assertTrue(!skip.isFailure)
        val done = reduceBannerWaterfall(BannerWaterfallState(), skip, hasGoogleUnit = false)
        assertEquals(BannerProvider.EXHAUSTED, done.provider)
        val google = reduceBannerWaterfall(BannerWaterfallState(dispatched = true), BannerWaterfallEvent.YandexFailed(0))
        assertEquals(BannerProvider.EXHAUSTED, reduceBannerWaterfall(google,
            BannerWaterfallEvent.GoogleSkipped(google.attemptId), hasYandexUnit = true).provider)
    }

    @Test fun onlyDispatchedFailuresCountTowardBothProviderExhaustion() {
        val initial = BannerWaterfallState()
        assertEquals(initial, reduceBannerWaterfall(initial, BannerWaterfallEvent.YandexTimedOut(0)))
        assertEquals(initial, reduceBannerWaterfall(initial, BannerWaterfallEvent.YandexFailed(0)))
        val started = reduceBannerWaterfall(initial, BannerWaterfallEvent.YandexDispatched(0))
        assertTrue(started.dispatched)
        val g = reduceBannerWaterfall(started, BannerWaterfallEvent.YandexFailed(0))
        assertEquals(setOf(BannerProvider.YANDEX), g.failedProviders)
        assertTrue(!g.dispatched)
        val skipped = reduceBannerWaterfall(g, BannerWaterfallEvent.GoogleSkipped(g.attemptId))
        assertEquals(setOf(BannerProvider.YANDEX), skipped.failedProviders)
        val gStarted = reduceBannerWaterfall(g, BannerWaterfallEvent.GoogleDispatched(g.attemptId))
        val both = reduceBannerWaterfall(gStarted, BannerWaterfallEvent.GoogleTimedOut(g.attemptId))
        assertEquals(setOf(BannerProvider.YANDEX, BannerProvider.GOOGLE), both.failedProviders)
    }

}
