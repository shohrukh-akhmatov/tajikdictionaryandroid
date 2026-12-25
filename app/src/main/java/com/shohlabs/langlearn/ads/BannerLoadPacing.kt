package com.shohlabs.langlearn.ads

import android.os.SystemClock
import java.util.EnumMap

/**
 * Process-local pacing for inline banners inside scrolling containers.
 *
 * - [MOUNT_DEBOUNCE_MILLIS] prevents fast flings past a LazyColumn item from constructing
 *   a native ad view or firing network requests.
 * - [MIN_RELOAD_INTERVAL_MILLIS] prevents a placement scrolled off-screen and back on-screen
 *   from immediately destroying and re-requesting a fresh creative.
 */
internal object BannerLoadPacing {
    internal const val MOUNT_DEBOUNCE_MILLIS = 350L
    internal const val MIN_RELOAD_INTERVAL_MILLIS = 30_000L

    internal var clock: () -> Long = SystemClock::elapsedRealtime
    private val lastDispatchedAt = EnumMap<AdPlacement, Long>(AdPlacement::class.java)

    @Synchronized
    fun shouldAllowLoad(placement: AdPlacement): Boolean {
        val last = lastDispatchedAt[placement] ?: return true
        val elapsed = clock() - last
        return elapsed < 0L || elapsed >= MIN_RELOAD_INTERVAL_MILLIS
    }

    @Synchronized
    fun recordDispatched(placement: AdPlacement) {
        lastDispatchedAt[placement] = clock()
    }

    @Synchronized
    internal fun resetForTests() {
        lastDispatchedAt.clear()
        clock = SystemClock::elapsedRealtime
    }
}
