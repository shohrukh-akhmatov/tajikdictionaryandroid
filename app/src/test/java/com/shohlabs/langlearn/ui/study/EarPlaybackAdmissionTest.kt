package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EarPlaybackAdmissionTest {
    @Test fun queuedSoundNeverAdmitsAndActualStartAdmitsExactlyOnce() {
        val gate = EarPlaybackAdmission()
        val request = gate.begin()
        assertFalse(gate.consume(request))
        assertTrue(gate.acknowledgeStart(request))
        assertTrue(gate.consume(request))
        assertFalse(gate.acknowledgeStart(request))
        assertFalse(gate.consume(request))
    }

    @Test fun retryDoesNotCarryEarlierStartOrLateCallbacks() {
        val gate = EarPlaybackAdmission()
        val old = gate.begin()
        assertTrue(gate.acknowledgeStart(old))
        val retry = gate.begin()
        assertFalse(gate.consume(retry))
        assertFalse(gate.acknowledgeStart(old))
        assertFalse(gate.fail(old))
        assertTrue(gate.acknowledgeStart(retry))
        assertTrue(gate.consume(retry))
    }

    @Test fun failureOrCancellationAfterStartRevokesOnlyItsOwnAdmission() {
        val gate = EarPlaybackAdmission()
        val request = gate.begin()
        assertTrue(gate.acknowledgeStart(request))
        assertTrue(gate.fail(request))
        assertFalse(gate.consume(request))
        val current = gate.begin()
        assertFalse(gate.fail(request))
        assertTrue(gate.acknowledgeStart(current))
        assertTrue(gate.consume(current))
    }

    @Test fun skipLeaveOrProfileReplacementNeverAdoptsLateStart() {
        val gate = EarPlaybackAdmission()
        val old = gate.begin()
        gate.invalidate()
        val returned = gate.begin()
        assertFalse(gate.acknowledgeStart(old))
        assertFalse(gate.consume(returned))
        assertTrue(gate.acknowledgeStart(returned))
        assertTrue(gate.consume(returned))
    }
    @Test fun unavailableVoicesDoNotQualifyAsInstalledEarFallback() {
        assertTrue(isInstalledEarEnglishVoice("en", "US", false, false))
        assertFalse(isInstalledEarEnglishVoice("en", "US", true, false))
        assertFalse(isInstalledEarEnglishVoice("en", "US", false, true))
        assertFalse(isInstalledEarEnglishVoice("en", "GB", false, false))
        assertFalse(isInstalledEarEnglishVoice("ru", "US", false, false))
    }

    @Test fun queuedInitializeAndPopCannotReauthorizeOldRequest() {
        val gate = EarPlaybackAdmission()
        var currentTopResumed = true
        var liveProfile = "A"
        var queueCount = 0
        val first = gate.begin()
        val delayed = {
            if (currentTopResumed && liveProfile == "A" && gate.isCurrent(first)) queueCount++
        }
        currentTopResumed = false
        delayed()
        gate.invalidate()
        currentTopResumed = true
        liveProfile = "B"
        val replacement = gate.begin()
        delayed()
        assertTrue(queueCount == 0)
        assertFalse(gate.acknowledgeStart(first))
        assertTrue(gate.isCurrent(replacement))
    }
}
