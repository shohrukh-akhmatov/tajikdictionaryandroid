package com.shohlabs.langlearn.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeferredAudioLifetimeTest {
    @Test fun ownerDepartureBetweenQueueAndPrepareRejectsActualNativeStart() {
        var ownerCurrent = true
        var starts = 0
        val lifetime = DeferredAudioLifetime { ownerCurrent }
        assertTrue(lifetime.isCurrent())
        ownerCurrent = false
        assertFalse(lifetime.startOnce { starts++ })
        assertEquals(0, starts)
        lifetime.retire {}
        ownerCurrent = true
        assertFalse(lifetime.startOnce { starts++ })
        assertEquals(0, starts)
    }

    @Test fun startedAndRetiredExactlyOnceEvenWithLateNativeCallbacks() {
        var starts = 0
        var releases = 0
        val lifetime = DeferredAudioLifetime()
        assertTrue(lifetime.startOnce { starts++ })
        assertFalse(lifetime.startOnce { starts++ })
        lifetime.retire { releases++ }
        lifetime.retire { releases++ }
        assertFalse(lifetime.isCurrent())
        assertFalse(lifetime.startOnce { starts++ })
        assertEquals(1, starts)
        assertEquals(1, releases)
    }
}
