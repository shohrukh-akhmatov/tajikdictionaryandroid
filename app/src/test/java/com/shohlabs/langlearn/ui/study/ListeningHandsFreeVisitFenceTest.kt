package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningManualListeningVisitFenceTest {
    private fun current(fence: ManualListeningVisitFence, visit: Any): Boolean =
        fence.allows(visit, mounted = true, manualListening = true, ownerCurrent = true, hasCard = true)

    @Test
    fun activeVisitRejectsEveryUnavailableContext() {
        val fence = ManualListeningVisitFence()
        val visit = fence.open()
        val playback = checkNotNull(fence.playback(visit))

        assertTrue(current(fence, visit))
        assertFalse(fence.allows(visit, mounted = false, manualListening = true, ownerCurrent = true, hasCard = true))
        assertFalse(fence.allows(visit, mounted = true, manualListening = false, ownerCurrent = true, hasCard = true))
        assertFalse(fence.allows(visit, mounted = true, manualListening = true, ownerCurrent = false, hasCard = true))
        assertFalse(fence.allows(visit, mounted = true, manualListening = true, ownerCurrent = true, hasCard = false))
        assertFalse(current(fence, Any()))
        assertTrue(fence.allowsPlayback(visit, playback))
    }

    @Test
    fun tabExitAndReopenNeverReadmitQueuedCommandsOrCleanup() {
        val fence = ManualListeningVisitFence()
        val manualListening = fence.open()
        val oldPlayback = checkNotNull(fence.playback(manualListening))
        // Switching to the quiz revokes the actual visit before callback delivery.
        assertTrue(fence.retire(manualListening))
        assertFalse(current(fence, manualListening))
        assertFalse(fence.allowsPlayback(manualListening, oldPlayback))
        assertNull(fence.invalidatePlayback(manualListening))

        val reopened = fence.open()
        val newPlayback = checkNotNull(fence.playback(reopened))
        assertNotSame(manualListening, reopened)
        assertFalse(current(fence, manualListening))
        assertFalse(fence.retire(manualListening))
        assertSame(newPlayback, fence.playback(reopened))
        assertTrue(current(fence, reopened))
        assertTrue(fence.allowsPlayback(reopened, newPlayback))
    }

    @Test
    fun pauseResumeOrSkipCannotReuseDelayedPlaybackGeneration() {
        val fence = ManualListeningVisitFence()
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
    fun sameVisitQueuedCommandCannotActAfterManualRotation() {
        val fence = ManualListeningVisitFence()
        val visit = fence.open()
        val earlier = checkNotNull(fence.playback(visit))
        // The queued command first validates at dispatch time; another valid
        // action then changes the playback while it awaits owner admission.
        assertTrue(fence.allowsPlayback(visit, earlier))
        val later = checkNotNull(fence.invalidatePlayback(visit))
        assertTrue(current(fence, visit))
        assertFalse(fence.allowsPlayback(visit, earlier))
        assertTrue(fence.allowsPlayback(visit, later))

        // Explicit completion retires the same generation.
        val nextCard = checkNotNull(fence.invalidatePlayback(visit))
        assertFalse(fence.allowsPlayback(visit, later))
        assertFalse(fence.allowsPlayback(visit, earlier))
        assertTrue(fence.allowsPlayback(visit, nextCard))
    }
    @Test
    fun explicitDeckReopenFencesOldReadRetryAndPlayback() {
        val requests = ListeningDeckReloadFence()
        val firstRequest = requests.ticket()
        val playback = ManualListeningVisitFence()
        val firstVisit = playback.open()
        val firstClip = checkNotNull(playback.playback(firstVisit))
        val replacement = checkNotNull(requests.renew(firstRequest))
        assertFalse(requests.isCurrent(firstRequest))
        assertNull(requests.renew(firstRequest))
        assertTrue(requests.isCurrent(replacement))

        assertTrue(playback.retire(firstVisit))
        val secondVisit = playback.open()
        assertFalse(playback.allowsPlayback(firstVisit, firstClip))
        assertFalse(playback.retire(firstVisit))
        assertTrue(current(playback, secondVisit))
        requests.close()
        assertFalse(requests.isCurrent(replacement))
        assertNull(requests.renew(replacement))
    }

    @Test
    fun onlyExplicitPlayCommandsRequestAudio() {
        assertEquals(ManualListeningClip.WORD, manualListeningClipFor(ManualListeningCommand.PLAY_WORD))
        assertEquals(ManualListeningClip.MEANING, manualListeningClipFor(ManualListeningCommand.PLAY_MEANING))
        for (command in listOf(ManualListeningCommand.STOP, ManualListeningCommand.NEXT,
            ManualListeningCommand.PREVIOUS, ManualListeningCommand.RATE, ManualListeningCommand.REVEAL)) {
            assertNull(manualListeningClipFor(command))
        }
    }
}
