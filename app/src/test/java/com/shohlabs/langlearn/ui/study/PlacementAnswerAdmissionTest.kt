package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.settings.EnglishPracticeSave
import com.shohlabs.langlearn.domain.model.DiagnosticAnchor
import com.shohlabs.langlearn.domain.model.DiagnosticBlankSpec
import com.shohlabs.langlearn.domain.model.DiagnosticDualClozeItem
import com.shohlabs.langlearn.domain.model.DiagnosticMode
import com.shohlabs.langlearn.domain.model.DiagnosticMorphologyItem
import com.shohlabs.langlearn.domain.model.DiagnosticPayload
import com.shohlabs.langlearn.domain.model.DiagnosticRecordedResponse
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacementAnswerAdmissionTest {
    @Test
    fun initialRoundCannotPublishUntilDurableSaveAndExactCurrentReadback() {
        assertTrue(admitsInitialPlacementPublication(EnglishPracticeSave.SAVED, true, true, true, true))
        assertFalse(admitsInitialPlacementPublication(EnglishPracticeSave.DENIED, true, true, true, true))
        assertFalse(admitsInitialPlacementPublication(EnglishPracticeSave.UNCONFIRMED, true, true, true, true))
        assertFalse(admitsInitialPlacementPublication(EnglishPracticeSave.SAVED, false, true, true, true))
        assertFalse(admitsInitialPlacementPublication(EnglishPracticeSave.SAVED, true, false, true, true))
        assertFalse(admitsInitialPlacementPublication(EnglishPracticeSave.SAVED, true, true, false, true))
        assertFalse(admitsInitialPlacementPublication(EnglishPracticeSave.SAVED, true, true, true, false))
    }

    @Test
    fun combinedRawUtf8LimitIncludesEveryBlankAndSeparator() {
        assertTrue(placementInputsWithinLimit(listOf("a".repeat(4_000))))
        assertFalse(placementInputsWithinLimit(listOf("a".repeat(4_001))))
        assertTrue(placementInputsWithinLimit(listOf("ғ".repeat(2_000))))
        assertFalse(placementInputsWithinLimit(listOf("ғ".repeat(2_001))))
        assertTrue(placementInputsWithinLimit(listOf("a".repeat(1_999), "b".repeat(2_000))))
        assertFalse(placementInputsWithinLimit(listOf("a".repeat(2_000), "b".repeat(2_000))))
        assertFalse(placementInputsWithinLimit(listOf("a".repeat(4_000), "")))
        assertTrue(placementInputsWithinLimit(listOf("😀".repeat(1_000))))
        assertFalse(placementInputsWithinLimit(listOf("😀".repeat(1_001))))
    }

    @Test
    fun boundaryChecksTheExactResponseAndDoesNotCountDualMirrorTwice() {
        val dual = DiagnosticDualClozeItem("d", "A1", "___ and ___",
            listOf(DiagnosticBlankSpec(role = "grammar"), DiagnosticBlankSpec(role = "vocabulary")))
        val first = "a".repeat(3_999)
        assertTrue(placementResponseWithinLimit(dual, DiagnosticRecordedResponse("d", first, listOf(first, ""))))
        assertFalse(placementResponseWithinLimit(dual, DiagnosticRecordedResponse("d", first, listOf(first, "b"))))
        assertFalse(placementResponseWithinLimit(dual, DiagnosticRecordedResponse("d", "wrong mirror", listOf(first, ""))))
        assertFalse(placementResponseWithinLimit(dual, DiagnosticRecordedResponse("other", first, listOf(first, ""))))
        assertFalse(placementResponseWithinLimit(dual, DiagnosticRecordedResponse("d", first, listOf(first))))
        val single = DiagnosticMorphologyItem("m", "A1", "field", "", "___", "", listOf("yes"))
        assertTrue(placementResponseWithinLimit(single, DiagnosticRecordedResponse("m", "yes")))
        assertFalse(placementResponseWithinLimit(single, DiagnosticRecordedResponse("m", "yes", listOf("hidden"))))
    }

    @Test
    fun unsafeHistoricalResponseIsNotReplayedButOriginalDraftRemains() {
        fun question(id: String) = DiagnosticDualClozeItem(id, "A1", "___", listOf(
            DiagnosticBlankSpec(role = "grammar", accepted = listOf("yes"))))
        val payload = DiagnosticPayload(1, emptyList(), listOf(question("first"), question("second")),
            emptyList(), emptyList(), emptyList())
        val valid = PracticeDraft("bank", DiagnosticMode.FULL, DiagnosticAnchor.BASICS,
            listOf(DiagnosticRecordedResponse("first", "yes", listOf("yes"))))
        assertNotNull(valid.restore(payload))
        assertTrue(admitPlacementDraft(null, "bank", payload) is PlacementDraftAdmission.Absent)
        assertTrue(admitPlacementDraft(valid.encode(), "bank", payload) is PlacementDraftAdmission.Ready)
        assertTrue(admitPlacementDraft(valid.encode(), "other-bank", payload) is PlacementDraftAdmission.Unavailable)
        assertTrue(admitPlacementDraft("invalid", "bank", payload) is PlacementDraftAdmission.Unavailable)
        val tooLong = "a".repeat(4_001)
        val legacy = valid.copy(responses = listOf(DiagnosticRecordedResponse("first", tooLong, listOf(tooLong))))
        val original = legacy.encode()
        assertNull(PracticeDraft.decode(original).restore(payload))
        assertTrue(admitPlacementDraft(original, "bank", payload) is PlacementDraftAdmission.Unavailable)
        assertTrue(legacy.encode() == original)
    }
}
