package com.shohlabs.langlearn.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsPlaybackOwnershipTest {
    @Test fun outgoingSurfaceDisposalCannotStopSuccessorPlaybackOrReacquire() {
        val gate = TtsPlaybackOwnership()
        val outgoing = TtsPlaybackSurface(true)
        val next = TtsPlaybackSurface(true)
        val oldVisit = requireNotNull(outgoing.current())
        val nextVisit = requireNotNull(next.current())
        val first = requireNotNull(gate.acquire(outgoing, oldVisit))
        assertTrue(gate.current(first))
        val second = requireNotNull(gate.acquire(next, nextVisit))
        assertFalse(gate.current(first))
        assertTrue(gate.current(second))
        assertSame(oldVisit, outgoing.retire())
        assertFalse(gate.release(outgoing, oldVisit))
        assertTrue(gate.current(second))
        assertNull(gate.acquire(outgoing, oldVisit))
        assertFalse(gate.current(first))
        outgoing.resume()
        assertNull(outgoing.current())
        assertTrue(gate.release(next, nextVisit))
        assertFalse(gate.current(second))
    }

    @Test fun oldVisitCannotAcquireOrStopNewVisitOnSameSurfaceAfterPauseResume() {
        val gate = TtsPlaybackOwnership()
        val surface = TtsPlaybackSurface(false)
        assertNull(surface.current())
        surface.resume()
        val firstVisit = requireNotNull(surface.current())
        val first = requireNotNull(gate.acquire(surface, firstVisit))
        assertSame(firstVisit, surface.pause())
        assertFalse(gate.current(first))
        assertNull(gate.acquire(surface, firstVisit))
        surface.resume()
        val nextVisit = requireNotNull(surface.current())
        assertNotSame(firstVisit, nextVisit)
        val second = requireNotNull(gate.acquire(surface, nextVisit))
        assertFalse(gate.release(surface, firstVisit))
        assertTrue(gate.current(second))
        assertNull(gate.acquire(surface, firstVisit))
        assertTrue(gate.release(surface, nextVisit))
        assertFalse(gate.current(second))
    }

    @Test fun delayedFallbackOfSupersededAttemptCannotAdoptLatestReceiptEvenOnSameVisit() {
        val gate = TtsPlaybackOwnership()
        val surface = TtsPlaybackSurface(true)
        val visit = requireNotNull(surface.current())
        val first = requireNotNull(gate.acquire(surface, visit))
        val second = requireNotNull(gate.acquire(surface, visit))
        assertFalse(gate.current(first))
        assertTrue(gate.current(second))
        gate.clear()
        assertFalse(gate.current(second))
        assertFalse(gate.release(surface, visit))
    }

    @Test fun currentRetiredVisitCanSilenceOnlyItsOwnAlreadyAcquiredPlayback() {
        val gate = TtsPlaybackOwnership()
        val surface = TtsPlaybackSurface(true)
        val visit = requireNotNull(surface.current())
        val owner = requireNotNull(gate.acquire(surface, visit))
        assertSame(visit, surface.retire())
        assertFalse(gate.current(owner))
        // Retirement can still release the exact held native audio even
        // though it can no longer authorize a new sound or callback.
        assertTrue(gate.release(surface, visit))
        assertFalse(gate.release(surface, visit))
        assertNull(gate.acquire(surface, visit))
    }
}
