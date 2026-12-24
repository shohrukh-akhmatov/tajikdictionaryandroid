package com.shohlabs.langlearn.ui.study

import org.junit.Assert.*
import org.junit.Test

class ListeningClipEvidenceTest {
    @Test fun noAssessmentBeforeExactPlaybackCompletion() {
        val proof = ListeningClipEvidence()
        assertFalse(proof.canGrade())
        assertFalse(proof.grade())
        val first = proof.begin()!!
        assertFalse(proof.complete(Any()))
        assertFalse(proof.grade())
        assertTrue(proof.complete(first))
        assertTrue(proof.canGrade())
        assertFalse(proof.complete(first))
        assertTrue(proof.grade())
        assertFalse(proof.grade())
        assertNull(proof.begin())
    }

    @Test fun failedOrReplayedClipInvalidatesPriorReceipt() {
        val proof = ListeningClipEvidence()
        val old = proof.begin()!!
        assertTrue(proof.complete(old))
        val retry = proof.begin()!!
        assertFalse(proof.canGrade())
        assertFalse(proof.complete(old))
        proof.fail(old)
        assertTrue(proof.complete(retry))
        proof.fail(retry)
        assertFalse(proof.grade())
    }

    @Test fun retiringOneVisitCannotCompleteOrGradeAnother() {
        val old = ListeningClipEvidence()
        val stale = old.begin()!!
        old.retire()
        assertFalse(old.isActive)
        assertFalse(old.complete(stale))
        assertFalse(old.grade())
        assertNull(old.begin())
        val successor = ListeningClipEvidence()
        val current = successor.begin()!!
        assertFalse(successor.complete(stale))
        assertTrue(successor.complete(current))
        assertTrue(successor.grade())
    }

    @Test fun onlyPackagedLocalAudioPathAccepted() {
        assertEquals("audio/en_sentence_1.mp3", listeningClipPath("en_sentence_1.mp3"))
        assertEquals("audio/en/test.ogg", listeningClipPath("audio/en/test.ogg"))
        assertNull(listeningClipPath(null))
        assertNull(listeningClipPath(""))
        assertNull(listeningClipPath("http://example.invalid/clip.mp3"))
        assertNull(listeningClipPath("../other.mp3"))
        assertNull(listeningClipPath("audio/a/../b.mp3"))
        assertNull(listeningClipPath("/audio/prompt.mp3"))
        assertNull(listeningClipPath("audio//prompt.mp3"))
        assertNull(listeningClipPath("audio/prompt.mp3?key=x"))
        assertNull(listeningClipPath("audio/prompt.txt"))
    }
    @Test fun exactDraftSnapshotRejectsEditedInputAndAwayBackGeneration() {
        val generation = Any()
        val originalTiles = mutableListOf(2, 1)
        val captured = ListeningAnswerDraft(generation, "TILES", "", originalTiles.toList())
        assertTrue(captured.matches(ListeningAnswerDraft(generation, "TILES", "", listOf(2, 1))))
        originalTiles[0] = 0
        assertFalse(captured.matches(ListeningAnswerDraft(generation, "TILES", "", originalTiles.toList())))
        assertFalse(captured.matches(captured.copy(generation = Any())))
        assertFalse(captured.matches(captured.copy(mode = "CLOZE")))
        assertFalse(captured.matches(captured.copy(text = "other")))
        assertFalse(captured.matches(captured.copy(tiles = listOf(1, 2))))
    }

}
