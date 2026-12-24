package com.shohlabs.langlearn.ui.watch

import com.shohlabs.langlearn.data.media.MediaCue
import org.junit.Assert.*
import org.junit.Test

class WatchLocalPlaybackEvidenceTest {
    @Test fun transcriptCurrentCueRequiresPlayingAndObservedPosition() {
        val cues = listOf(MediaCue(100L, 300L, "first", emptyList()),
            MediaCue(500L, 700L, "next", emptyList()))
        // Requested replay index or a still-stopped decoder cannot highlight.
        assertEquals(-1, watchObservedCueIndex(cues, 100L, false))
        assertEquals(-1, watchObservedCueIndex(cues, 500L, false))
        assertEquals(-1, watchObservedCueIndex(cues, -1L, true))
        assertEquals(-1, watchObservedCueIndex(cues, 0L, true))
        assertEquals(0, watchObservedCueIndex(cues, 100L, true))
        assertEquals(0, watchObservedCueIndex(cues, 299L, true))
        assertEquals(-1, watchObservedCueIndex(cues, 300L, true))
        assertEquals(-1, watchObservedCueIndex(cues, 499L, true))
        assertEquals(1, watchObservedCueIndex(cues, 500L, true))
        assertEquals(-1, watchObservedCueIndex(cues, 700L, true))
        assertEquals(-1, watchObservedCueIndex(emptyList(), 500L, true))
    }

    @Test fun onlyBundledRelativePathAndNoTraversal() {
        assertEquals("audio/lesson.mp3", watchAudioAssetPath("lesson.mp3"))
        assertEquals("audio/lesson.mp3", watchAudioAssetPath("/audio/lesson.mp3"))
        assertNull(watchAudioAssetPath("https://example.invalid/lesson.mp3"))
        assertNull(watchAudioAssetPath("../lesson.mp3"))
        assertNull(watchAudioAssetPath("audio/../lesson.mp3"))
        assertNull(watchAudioAssetPath("audio//lesson.mp3"))
        assertNull(watchAudioAssetPath("audio\\lesson.mp3"))
        assertNull(watchAudioAssetPath(""))
    }

    @Test fun onlyExactRealFullEndCanProveLocalPlaybackAndBlind() {
        val state = WatchLocalPlaybackEvidence()
        val full = state.request(0, null, 2000, captionsHidden = true)!!
        assertFalse(state.complete(full, 2000, 2000, actualCompletionCallback = true, terminalPlayerStopped = true)) // Never started.
        val fresh = state.request(0, null, 2000, captionsHidden = true)!!
        assertTrue(state.confirmStarted(fresh, 0, isPlaying = true, captionsHidden = true))
        assertFalse(state.complete(fresh, 1999, 2000, actualCompletionCallback = true, terminalPlayerStopped = true))
        assertFalse(state.fullPlaybackObserved)
        val exact = state.request(0, null, 2000, captionsHidden = true)!!
        assertTrue(state.confirmStarted(exact, 0, isPlaying = true, captionsHidden = true))
        assertTrue(state.complete(exact, 2000, 2000, actualCompletionCallback = true, terminalPlayerStopped = true))
        assertTrue(state.fullPlaybackObserved)
        assertTrue(state.blindPlaybackObserved)
        assertFalse(state.complete(exact, 2000, 2000, actualCompletionCallback = true, terminalPlayerStopped = true))
    }

    @Test fun revealCuePauseAndLateCallbackNeverProduceBlindCredit() {
        val state = WatchLocalPlaybackEvidence()
        val cue = state.request(100, 800, 1000, captionsHidden = true)!!
        assertTrue(state.confirmStarted(cue, 100, isPlaying = true, captionsHidden = true))
        assertFalse(state.complete(cue, 1000, 1000, actualCompletionCallback = true, terminalPlayerStopped = true))
        assertFalse(state.fullPlaybackObserved)
        val old = state.request(0, null, 1000, captionsHidden = true)!!
        assertTrue(state.confirmStarted(old, 0, isPlaying = true, captionsHidden = true))
        state.interrupt()
        val fresh = state.request(0, null, 1000, captionsHidden = true)!!
        assertFalse(state.complete(old, 1000, 1000, actualCompletionCallback = true, terminalPlayerStopped = true))
        state.revealCaptions()
        assertTrue(state.confirmStarted(fresh, 0, isPlaying = true, captionsHidden = true))
        assertTrue(state.complete(fresh, 1000, 1000, actualCompletionCallback = true, terminalPlayerStopped = true))
        assertTrue(state.fullPlaybackObserved)
        assertFalse(state.blindPlaybackObserved)
    }

    @Test fun currentBackwardOutOfRangeOrWrongDurationInvalidatesWholeEvidence() {
        for ((position, duration) in listOf(100L to 1000L, 1001L to 1000L, 301L to 999L, -1L to 1000L)) {
            val state = WatchLocalPlaybackEvidence()
            val request = state.request(0, null, 1000, captionsHidden = true)!!
            assertTrue(state.confirmStarted(request, 0, isPlaying = true, captionsHidden = true))
            assertTrue(state.observePosition(request, 300, 1000))
            assertFalse(state.observePosition(request, position, duration))
            assertFalse(state.complete(request, 1000, 1000,
                actualCompletionCallback = true, terminalPlayerStopped = true))
            assertFalse(state.fullPlaybackObserved)
            assertFalse(state.blindPlaybackObserved)
        }
    }

    @Test fun staleRequestCannotRetireCurrentGenerationAndTerminalMustActuallyStop() {
        val state = WatchLocalPlaybackEvidence()
        val old = state.request(0, null, 1000, captionsHidden = true)!!
        assertTrue(state.confirmStarted(old, 0, isPlaying = true, captionsHidden = true))
        assertTrue(state.observePosition(old, 200, 1000))
        state.interrupt()
        val fresh = state.request(0, null, 1000, captionsHidden = true)!!
        assertTrue(state.confirmStarted(fresh, 0, isPlaying = true, captionsHidden = true))
        assertFalse(state.observePosition(old, 1000, 1000))
        assertFalse(state.complete(old, 1000, 1000,
            actualCompletionCallback = true, terminalPlayerStopped = true))
        assertTrue(state.observePosition(fresh, 400, 1000))
        assertFalse(state.complete(fresh, 1000, 1000,
            actualCompletionCallback = true, terminalPlayerStopped = false))
        assertFalse(state.fullPlaybackObserved)
        assertFalse(state.blindPlaybackObserved)
        val final = state.request(0, null, 1000, captionsHidden = true)!!
        assertTrue(state.confirmStarted(final, 0, isPlaying = true, captionsHidden = true))
        assertTrue(state.observePosition(final, 400, 1000))
        assertTrue(state.observePosition(final, 400, 1000))
        assertTrue(state.observePosition(final, 999, 1000))
        assertTrue(state.complete(final, 1000, 1000,
            actualCompletionCallback = true, terminalPlayerStopped = true))
        assertTrue(state.fullPlaybackObserved)
        assertTrue(state.blindPlaybackObserved)
    }

    @Test fun invalidSeekOrSimulatedEndNeverProvesPlayback() {
        val state = WatchLocalPlaybackEvidence()
        assertNull(state.request(-1, null, 1000, captionsHidden = true))
        assertNull(state.request(0, 1001, 1000, captionsHidden = true))
        val pending = state.request(0, null, 1000, captionsHidden = true)!!
        assertNull(state.request(0, null, 1000, captionsHidden = true))
        assertFalse(state.confirmStarted(pending, 800, isPlaying = true, captionsHidden = true))
        assertFalse(state.confirmStarted(pending, 0, isPlaying = false, captionsHidden = true))
        assertTrue(state.confirmStarted(pending, 0, isPlaying = true, captionsHidden = true))
        assertFalse(state.complete(pending, 1000, 1000, actualCompletionCallback = false, terminalPlayerStopped = true))
        assertFalse(state.fullPlaybackObserved)
        assertFalse(state.blindPlaybackObserved)
    }
}
