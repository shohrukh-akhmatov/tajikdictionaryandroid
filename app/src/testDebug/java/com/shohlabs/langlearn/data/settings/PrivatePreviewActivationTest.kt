package com.shohlabs.langlearn.data.settings

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivatePreviewActivationTest {
    @Test fun sameClockOrRollbackABARejectsOldOfferPendingStartAndEphemeralEdits() {
        val store = Any()
        val fence = PrivatePreviewActivation.forStore(store)
        val seenA = checkNotNull(fence.tokens.value)
        // A pending Start can pass its initial check, then gets suspended on the profile read.
        assertTrue(fence.isCurrent(seenA))
        var activeProfile = "A"
        val atMs = 1000L
        fun switchTo(profile: String, clockMs: Long) {
            val finish = PrivatePreviewActivation.forStore(store).beginMutation()
            try {
                // Wall time is deliberately not passed to the mutation fence.
                check(clockMs > 0)
                activeProfile = profile
                assertNull(fence.tokens.value)
            } finally {
                finish()
            }
        }
        switchTo("B", atMs)
        switchTo("A", atMs - 1)
        assertEquals("A", activeProfile)
        assertNotSame(seenA, fence.tokens.value)

        val callbacks = mutableListOf<String>()
        for (oldAction in listOf("offer choice", "pending start", "draft", "submit", "reveal")) {
            assertFalse(fence.whileCurrent(seenA) { callbacks += oldAction })
        }
        assertTrue(callbacks.isEmpty())
        assertTrue(fence.whileCurrent(checkNotNull(fence.tokens.value)) { callbacks += "new session" })
        assertEquals(listOf("new session"), callbacks)
    }

    @Test fun pendingStartLosesTokenDuringSuspendedSnapshotRead() = runBlocking {
        val fence = PrivatePreviewActivation.forStore(Any())
        val token = checkNotNull(fence.tokens.value)
        val profileSnapshot = CompletableDeferred<String>()
        var opened = false
        val action = launch(start = CoroutineStart.UNDISPATCHED) {
            if (!fence.isCurrent(token)) return@launch
            val profile = profileSnapshot.await()
            if (profile == "A") fence.whileCurrent(token) { opened = true }
        }
        fence.beginMutation().invoke() // A -> B
        fence.beginMutation().invoke() // B -> A before the snapshot is delivered
        profileSnapshot.complete("A")
        action.join()
        assertFalse(opened)
    }

    @Test fun cancelledOriginalEditRemainsCancellableWhileFenceWaitsForBarrierAck() = runBlocking<Unit> {
        val fence = PrivatePreviewActivation.forStore(Any())
        val previous = checkNotNull(fence.tokens.value)
        val editing = CompletableDeferred<Unit>()
        val barrierStarted = CompletableDeferred<Unit>()
        val barrierAck = CompletableDeferred<Unit>()
        var originalExited = false
        var returnedToCaller = false
        val writer = launch(start = CoroutineStart.UNDISPATCHED) {
            fence.aroundMutation<Unit>(drain = {
                barrierStarted.complete(Unit)
                barrierAck.await()
            }) {
                editing.complete(Unit)
                try { awaitCancellation() } finally { originalExited = true }
            }
            // Explicitly retain a reachable normal-return branch for this host seam.
            returnedToCaller = true
        }
        editing.await()
        writer.cancel()
        barrierStarted.await()
        assertTrue(originalExited)
        assertNull(fence.tokens.value)
        assertFalse(writer.isCompleted)
        assertFalse(fence.isCurrent(previous))
        barrierAck.complete(Unit)
        writer.join()
        assertTrue(writer.isCancelled)
        assertFalse(returnedToCaller)
        assertNotSame(previous, fence.tokens.value)
        checkNotNull(fence.tokens.value)
    }

    @Test fun failedBarrierKeepsStoreClosedAndRethrowsOriginalCancellation() = runBlocking {
        val fence = PrivatePreviewActivation.forStore(Any())
        val old = checkNotNull(fence.tokens.value)
        val original = CancellationException("original edit")
        val thrown = runCatching {
            fence.aroundMutation(drain = { throw IOException("barrier failed") }) { throw original }
        }.exceptionOrNull()
        assertSame(original, thrown)
        assertNull(fence.tokens.value)
        assertFalse(fence.isCurrent(old))
        // A later ticket cannot acknowledge the first failed drain.
        fence.beginMutation().invoke()
        assertNull(fence.tokens.value)
    }

    @Test fun cancellationBeforeEntryDoesNotStartEditOrBarrier() = runBlocking {
        val fence = PrivatePreviewActivation.forStore(Any())
        val token = checkNotNull(fence.tokens.value)
        var entered = false
        var drained = false
        launch(start = CoroutineStart.UNDISPATCHED) {
            cancel()
            fence.aroundMutation(drain = { drained = true }) { entered = true }
        }.join()
        assertFalse(entered)
        assertFalse(drained)
        assertSame(token, fence.tokens.value)
    }

    @Test fun overlappingMutationsAndCancellationStayClosedUntilAllFinish() {
        val store = Any()
        val fence = PrivatePreviewActivation.forStore(store)
        val secondFacade = PrivatePreviewActivation.forStore(store)
        assertSame(fence, secondFacade)
        val old = checkNotNull(fence.tokens.value)
        val outer = fence.beginMutation()
        val inner = secondFacade.beginMutation()
        try {
            assertNull(fence.tokens.value)
            assertFalse(fence.isCurrent(old))
        } finally {
            inner() // same finally path as a throwing/cancelled DataStore transaction
        }
        assertNull(fence.tokens.value)
        inner() // duplicate cleanup is harmless
        assertNull(fence.tokens.value)
        outer()
        assertNotSame(old, fence.tokens.value)
        assertFalse(fence.isCurrent(old))
    }

    @Test fun kindChangeAndEvenATransactionThatDoesNotCommitInvalidateConservatively() {
        val fence = PrivatePreviewActivation.forStore(Any())
        val adultToken = checkNotNull(fence.tokens.value)
        fence.beginMutation().invoke()
        assertFalse(fence.isCurrent(adultToken))
    }
}
