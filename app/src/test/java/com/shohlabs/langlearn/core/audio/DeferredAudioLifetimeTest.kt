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
    @Test fun activeAndRetiringAllocationsShareHardBoundUntilConfirmedRelease() {
        val budget = NativeAudioPlayerBudget(2)
        val first = DeferredAudioLifetime()
        val second = DeferredAudioLifetime()
        assertTrue(first.reserveAllocation(budget))
        assertTrue(second.reserveAllocation(budget))
        assertFalse(first.reserveAllocation(budget))
        var queued: NativeAudioPlayerBudget.Lease? = null
        first.retire { queued = first.takeAllocation() }
        // Revocation/queuing is not proof that native release has occurred.
        assertFalse(DeferredAudioLifetime().reserveAllocation(budget))
        first.retire { throw AssertionError("duplicate retirement") }
        queued!!.confirmReleased()
        val next = DeferredAudioLifetime()
        assertTrue(next.reserveAllocation(budget))
        queued!!.confirmReleased() // cannot donate a second permit
        assertFalse(DeferredAudioLifetime().reserveAllocation(budget))
        next.retireUnconstructed()
        second.retireUnconstructed()
        assertTrue(DeferredAudioLifetime().reserveAllocation(budget))
        assertTrue(DeferredAudioLifetime().reserveAllocation(budget))
        assertFalse(DeferredAudioLifetime().reserveAllocation(budget))
    }

    @Test fun failedConstructorReturnsOnlyItsOwnReservationOnce() {
        val budget = NativeAudioPlayerBudget(1)
        val lifetime = DeferredAudioLifetime()
        assertTrue(lifetime.reserveAllocation(budget))
        lifetime.retireUnconstructed()
        lifetime.retireUnconstructed()
        assertFalse(lifetime.isCurrent())
        assertFalse(lifetime.reserveAllocation(budget))
        assertTrue(DeferredAudioLifetime().reserveAllocation(budget))
        assertFalse(DeferredAudioLifetime().reserveAllocation(budget))
    }

    @Test fun uncertainCleanupCannotFreeCapacityOrRestartOldLifetime() {
        val budget = NativeAudioPlayerBudget(1)
        val lifetime = DeferredAudioLifetime()
        assertTrue(lifetime.reserveAllocation(budget))
        var cleanup: NativeAudioPlayerBudget.Lease? = null
        lifetime.retire { cleanup = lifetime.takeAllocation() }
        // Simulate a queued or failed release without a confirmation.
        assertTrue(cleanup != null)
        assertFalse(DeferredAudioLifetime().reserveAllocation(budget))
        assertFalse(lifetime.startOnce { throw AssertionError("retired player started") })
        assertFalse(lifetime.reserveAllocation(budget))
        assertFalse(lifetime.takeAllocation() != null)
        // Only the actual cleanup owner can later confirm success.
        cleanup!!.confirmReleased()
        assertTrue(DeferredAudioLifetime().reserveAllocation(budget))
        assertFalse(DeferredAudioLifetime().reserveAllocation(budget))
    }

    @Test fun revokedOwnerNeverConsumesANativeAllocationPermit() {
        val budget = NativeAudioPlayerBudget(1)
        val stale = DeferredAudioLifetime { false }
        assertFalse(stale.reserveAllocation(budget))
        stale.retireUnconstructed()
        assertTrue(DeferredAudioLifetime().reserveAllocation(budget))
        assertFalse(DeferredAudioLifetime().reserveAllocation(budget))
    }
}
