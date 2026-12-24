package com.shohlabs.langlearn.core.audio

/** Main-looper lifetime of a single native player. Owner admission is sampled
 * again when asynchronous preparation actually arrives, not just when queued. */
internal class DeferredAudioLifetime(private val ownerCurrent: () -> Boolean = { true }) {
    private var retired = false
    private var startGranted = false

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
