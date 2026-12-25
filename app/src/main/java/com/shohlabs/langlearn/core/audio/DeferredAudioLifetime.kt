package com.shohlabs.langlearn.core.audio

import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/** A process-wide admission bound; retiring player resources stay counted
 * until native release has actually returned successfully. Never wait on
 * the UI thread for an available native player. */
internal class NativeAudioPlayerBudget(limit: Int) {
    init { require(limit > 0) }
    private val permits = Semaphore(limit)

    fun tryReserve(): Lease? = if (permits.tryAcquire()) Lease(this) else null

    internal class Lease internal constructor(private val budget: NativeAudioPlayerBudget) {
        private val confirmed = AtomicBoolean(false)
        fun confirmReleased() {
            if (confirmed.compareAndSet(false, true)) budget.permits.release()
        }
    }
}

internal const val MAX_OUTSTANDING_BUNDLED_AUDIO_PLAYERS = 4
internal val bundledAudioPlayerBudget = NativeAudioPlayerBudget(MAX_OUTSTANDING_BUNDLED_AUDIO_PLAYERS)

/** Main-looper lifetime of a single native player. Owner admission is sampled
 * again when asynchronous preparation actually arrives, not just when queued. */
internal class DeferredAudioLifetime(private val ownerCurrent: () -> Boolean = { true }) {
    private var retired = false
    private var startGranted = false
    private var allocationAttempted = false
    private var allocation: NativeAudioPlayerBudget.Lease? = null

    /** Exactly one non-blocking native allocation attempt per player lifetime. */
    fun reserveAllocation(budget: NativeAudioPlayerBudget = bundledAudioPlayerBudget): Boolean {
        if (allocationAttempted || !isCurrent()) return false
        allocationAttempted = true
        allocation = budget.tryReserve()
        return allocation != null
    }

    /** Transfer cleanup responsibility exactly once to the release worker. */
    fun takeAllocation(): NativeAudioPlayerBudget.Lease? =
        allocation.also { allocation = null }

    /** Only for a failed constructor (no native handle was ever returned). */
    fun retireUnconstructed() {
        retire { takeAllocation()?.confirmReleased() }
    }

    fun isCurrent(): Boolean = !retired && runCatching(ownerCurrent).getOrDefault(false)

    fun startOnce(start: () -> Unit): Boolean {
        if (startGranted || !isCurrent()) return false
        startGranted = true
        start()
        return true
    }

    fun retire(release: () -> Unit) {
        if (retired) return
        retired = true
        release()
    }
}
