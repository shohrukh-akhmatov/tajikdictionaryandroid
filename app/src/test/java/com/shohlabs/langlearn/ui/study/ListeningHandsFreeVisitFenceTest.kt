package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningHandsFreeVisitFenceTest {
    private fun current(fence: HandsFreeVisitFence, visit: Any): Boolean =
        fence.allows(visit, mounted = true, handsFree = true, ownerCurrent = true, hasCard = true)

    @Test
    fun activeVisitRejectsEveryUnavailableContext() {
        val fence = HandsFreeVisitFence()
        val visit = fence.open()
        val playback = checkNotNull(fence.playback(visit))

        assertTrue(current(fence, visit))
        assertFalse(fence.allows(visit, mounted = false, handsFree = true, ownerCurrent = true, hasCard = true))
        assertFalse(fence.allows(visit, mounted = true, handsFree = false, ownerCurrent = true, hasCard = true))
        assertFalse(fence.allows(visit, mounted = true, handsFree = true, ownerCurrent = false, hasCard = true))
        assertFalse(fence.allows(visit, mounted = true, handsFree = true, ownerCurrent = true, hasCard = false))
        assertFalse(current(fence, Any()))
        assertTrue(fence.allowsPlayback(visit, playback))
    }

    @Test
    fun tabExitAndReopenNeverReadmitQueuedCommandsOrCleanup() {
        val fence = HandsFreeVisitFence()
        val handsFree = fence.open()
        val oldPlayback = checkNotNull(fence.playback(handsFree))
        // Switching to the quiz revokes the actual visit before callback delivery.
        assertTrue(fence.retire(handsFree))
        assertFalse(current(fence, handsFree))
        assertFalse(fence.allowsPlayback(handsFree, oldPlayback))
        assertNull(fence.invalidatePlayback(handsFree))

        val reopened = fence.open()
        val newPlayback = checkNotNull(fence.playback(reopened))
        assertNotSame(handsFree, reopened)
        assertFalse(current(fence, handsFree))
        assertFalse(fence.retire(handsFree))
        assertSame(newPlayback, fence.playback(reopened))
        assertTrue(current(fence, reopened))
        assertTrue(fence.allowsPlayback(reopened, newPlayback))
    }

    @Test
    fun pauseResumeOrSkipCannotReuseDelayedPlaybackGeneration() {
        val fence = HandsFreeVisitFence()
        val visit = fence.open()
        val speaking = checkNotNull(fence.playback(visit))
        val paused = checkNotNull(fence.invalidatePlayback(visit))
        val resumed = checkNotNull(fence.invalidatePlayback(visit))

        assertNotSame(speaking, resumed)
        assertFalse(fence.allowsPlayback(visit, speaking))
        assertFalse(fence.allowsPlayback(visit, paused))
        assertTrue(fence.allowsPlayback(visit, resumed))

        val skipped = checkNotNull(fence.invalidatePlayback(visit))
        assertFalse(fence.allowsPlayback(visit, resumed))
        assertTrue(fence.allowsPlayback(visit, skipped))
        assertTrue(fence.retire(visit))
        assertFalse(fence.allowsPlayback(visit, skipped))
        assertNull(fence.playback(visit))
    }

    @Test
    fun sameVisitQueuedCommandCannotActAfterManualOrAutomaticRotation() {
        val fence = HandsFreeVisitFence()
        val visit = fence.open()
        val earlier = checkNotNull(fence.playback(visit))
        // The queued command first validates at dispatch time; another valid
        // action then changes the playback while it awaits owner admission.
        assertTrue(fence.allowsPlayback(visit, earlier))
        val later = checkNotNull(fence.invalidatePlayback(visit))
        assertTrue(current(fence, visit))
        assertFalse(fence.allowsPlayback(visit, earlier))
        assertTrue(fence.allowsPlayback(visit, later))

        // Natural card advance/completion rotates the same generation.
        val nextCard = checkNotNull(fence.invalidatePlayback(visit))
        assertFalse(fence.allowsPlayback(visit, later))
        assertFalse(fence.allowsPlayback(visit, earlier))
        assertTrue(fence.allowsPlayback(visit, nextCard))
    }
}
