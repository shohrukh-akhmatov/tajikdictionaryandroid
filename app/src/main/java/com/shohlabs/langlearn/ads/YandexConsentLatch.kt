package com.shohlabs.langlearn.ads

/**
 * Main-thread-only latch for the process-global Yandex consent flag.
 * Conservatively remember a possible grant before calling into the SDK. If a
 * grant or revoke throws, its physical outcome is unknown and a later revocation
 * must still be attempted. No false call is made solely for a never-granted owner.
 */
internal class YandexConsentLatch {
    private var mayHaveGranted = false

    fun applyConsent(granted: Boolean, send: (Boolean) -> Unit) {
        if (granted) mayHaveGranted = true
        send(granted)
        if (!granted) mayHaveGranted = false
    }

    fun revokeIfGranted(send: (Boolean) -> Unit) {
        if (mayHaveGranted) applyConsent(false, send)
    }
}
