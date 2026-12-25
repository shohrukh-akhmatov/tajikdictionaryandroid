package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.DiagnosticAnchor
import com.shohlabs.langlearn.domain.model.DiagnosticListeningItem
import com.shohlabs.langlearn.domain.model.DiagnosticMode
import com.shohlabs.langlearn.domain.model.DiagnosticMorphologyItem
import com.shohlabs.langlearn.domain.model.DiagnosticPayload
import com.shohlabs.langlearn.domain.model.DiagnosticRecordedResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacementListeningEvidenceTest {
    @Test
    fun completionReceiptCannotCrossAttemptItemVisitOrClip() {
        val attempt = Any()
        val item = Any()
        val visit = Any()
        val receipt = PlacementListeningReceipt(attempt, item, visit, "clip.mp3")
        assertTrue(receipt.matches(attempt, item, visit, "clip.mp3"))
        assertFalse(receipt.matches(Any(), item, visit, "clip.mp3"))
        assertFalse(receipt.matches(attempt, Any(), visit, "clip.mp3"))
        assertFalse(receipt.matches(attempt, item, Any(), "clip.mp3"))
        assertFalse(receipt.matches(attempt, item, visit, "other.mp3"))
    }

    @Test
    fun legacyDraftRetainsAnswersWithoutInventingPlaybackEvidence() {
        val legacy = """{"bank":"x","mode":"FULL","anchor":"BASICS","answers":[{"id":"l1","text":"yes","blanks":[]}]}"""
        val draft = PracticeDraft.decode(legacy)
        assertEquals(listOf(DiagnosticRecordedResponse("l1", "yes")), draft.responses)
        assertTrue(draft.completedListeningIds.isEmpty())
        assertTrue(PracticeDraft.decode(draft.encode()).completedListeningIds.isEmpty())
        val verified = PracticeDraft("x", DiagnosticMode.FULL, DiagnosticAnchor.BASICS,
            draft.responses, setOf("l1"))
        assertEquals(setOf("l1"), PracticeDraft.decode(verified.encode()).completedListeningIds)
    }

    @Test
    fun oldReportKeepsGrammarAndVocabularyButWithholdsListening() {
        val legacy = """{"g":{"offered":3,"answered":3,"correct":2},"v":{"offered":4,"answered":4,"correct":3},"l":{"offered":2,"answered":2,"correct":2},"skipped":false}"""
        val result = ObservedPractice.decode(legacy)
        assertEquals(ObservedEvidence(3, 2, 3), result.grammar)
        assertEquals(ObservedEvidence(4, 3, 4), result.vocabulary)
        assertEquals(ObservedEvidence(), result.listening)
        assertTrue(result.unverifiedListening)
        assertEquals(result, ObservedPractice.decode(result.encode()))
    }

    @Test
    fun textOnlyGuessDoesNotCountWhileVerifiedClipAndGrammarStillCount() {
        fun clip(id: String) = DiagnosticListeningItem(id, "A1", "$id.mp3",
            "___", "", "", "", "", listOf("yes"))
        val payload = DiagnosticPayload(1, emptyList(), emptyList(),
            listOf(DiagnosticMorphologyItem("g1", "A1", "g", "", "___", "", listOf("yes"))),
            emptyList(), listOf(clip("l1"), clip("l2")))
        val responses = listOf(DiagnosticRecordedResponse("g1", "yes"),
            DiagnosticRecordedResponse("l1", "yes"), DiagnosticRecordedResponse("l2", "yes"))
        val noReceipt = observePractice(payload, responses, false, emptySet())
        assertEquals(ObservedEvidence(1, 1, 1), noReceipt.grammar)
        assertEquals(ObservedEvidence(), noReceipt.listening)
        assertTrue(noReceipt.unverifiedListening)
        val oneReceipt = observePractice(payload, responses, false, setOf("l2"))
        assertEquals(ObservedEvidence(1, 1, 1), oneReceipt.listening)
        assertTrue(oneReceipt.unverifiedListening)
        val both = observePractice(payload, responses, false, setOf("l1", "l2"))
        assertEquals(ObservedEvidence(2, 2, 2), both.listening)
        assertFalse(both.unverifiedListening)
        assertEquals(both, ObservedPractice.decode(both.encode()))
        assertTrue(observePractice(payload, responses, true, emptySet()).skippedListening)
    }
}
