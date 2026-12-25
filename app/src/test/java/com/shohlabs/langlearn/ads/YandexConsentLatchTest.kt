package com.shohlabs.langlearn.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YandexConsentLatchTest {
    @Test fun neverGrantedDoesNotCallSdkOnOwnerOrPrivacyRevocation() {
        val latch = YandexConsentLatch()
        val calls = mutableListOf<Boolean>()
        latch.revokeIfGranted { calls.add(it) }
        latch.applyConsent(false) { calls.add(it) }
        latch.revokeIfGranted { calls.add(it) }
        assertEquals(listOf(false), calls)
    }

    @Test fun grantRevocationIsOneShotAndNextFreshGrantCanBeRevoked() {
        val latch = YandexConsentLatch()
        val calls = mutableListOf<Boolean>()
        latch.applyConsent(true) { calls.add(it) }
        latch.revokeIfGranted { calls.add(it) }
        latch.revokeIfGranted { calls.add(it) }
        latch.applyConsent(true) { calls.add(it) }
        latch.revokeIfGranted { calls.add(it) }
        assertEquals(listOf(true, false, true, false), calls)
    }

    @Test fun ambiguousGrantAndFailedRevocationKeepPendingRevocation() {
        val latch = YandexConsentLatch()
        val calls = mutableListOf<Boolean>()
        assertTrue(runCatching { latch.applyConsent(true) { error("grant outcome unknown") } }.isFailure)
        assertTrue(runCatching { latch.revokeIfGranted { error("revoke outcome unknown") } }.isFailure)
        latch.revokeIfGranted { calls.add(it) }
        latch.revokeIfGranted { calls.add(it) }
        assertEquals(listOf(false), calls)
    }
}
