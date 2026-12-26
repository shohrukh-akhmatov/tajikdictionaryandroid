package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.settings.EnglishPracticeSave
import com.shohlabs.langlearn.domain.model.DiagnosticAnchor
import com.shohlabs.langlearn.domain.model.DiagnosticRoutingPolicy
import com.shohlabs.langlearn.domain.model.DiagnosticLoader
import com.shohlabs.langlearn.domain.model.DiagnosticPlacementEngine
import com.shohlabs.langlearn.domain.model.DiagnosticItem
import com.shohlabs.langlearn.domain.model.DiagnosticVocabProbe
import com.shohlabs.langlearn.domain.model.DiagnosticListeningItem
import java.io.File
import org.junit.Assert.assertEquals
import org.json.JSONObject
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
            listOf(DiagnosticRecordedResponse("first", "yes", listOf("yes"))),
            routingPolicy = DiagnosticRoutingPolicy.ANCHORED)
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

    @Test
    fun legacyDraftKeepsExactNextIdAndNewDraftKeepsAnchorAcrossReplay() {
        fun item(id: String, level: String) = DiagnosticDualClozeItem(id, level, "___", listOf(
            DiagnosticBlankSpec(role = "grammar", accepted = listOf("yes"))))
        val payload = DiagnosticPayload(1, emptyList(),
            listOf(item("a2", "A2"), item("b2-first", "B2"), item("b2-confirm", "B2")),
            emptyList(), emptyList(), emptyList())
        val first = DiagnosticRecordedResponse("b2-first", "wrong", listOf("wrong"))
        val original = PracticeDraft("bank", DiagnosticMode.FULL, DiagnosticAnchor.ADVANCED, listOf(first),
            routingPolicy = DiagnosticRoutingPolicy.ANCHORED)
        val missingVersion = JSONObject(original.encode()).also { it.remove("routingVersion") }.toString()
        val legacy = PracticeDraft.decode(missingVersion)
        assertEquals(DiagnosticRoutingPolicy.LEGACY, legacy.routingPolicy)
        assertEquals("a2", legacy.restore(payload)?.nextItem()?.id)
        assertEquals("a2", PracticeDraft.decode(legacy.encode()).restore(payload)?.nextItem()?.id)

        val modern = PracticeDraft.decode(original.encode())
        assertEquals(DiagnosticRoutingPolicy.ANCHORED, modern.routingPolicy)
        assertEquals("b2-confirm", modern.restore(payload)?.nextItem()?.id)
        // Replaying a second new-policy response must reconstruct the same descent,
        // not silently reroute a prior legacy answer history.
        val next = DiagnosticRecordedResponse("b2-confirm", "wrong", listOf("wrong"))
        val resumed = PracticeDraft.decode(modern.copy(responses = listOf(first, next)).encode())
        assertEquals("a2", resumed.restore(payload)?.nextItem()?.id)
        assertNull(legacy.copy(responses = listOf(first, next)).restore(payload))
        for (invalid in listOf<Any>(5, "3", 2.5, JSONObject.NULL)) {
            val bad = JSONObject(original.encode()).put("routingVersion", invalid).toString()
            assertTrue(admitPlacementDraft(bad, "bank", payload) is PlacementDraftAdmission.Unavailable)
        }
    }

    @Test
    fun sectionedDraftReplaysBlankAndAllowsNewFullBudgetOnlyForVersionThree() {
        val file = listOf(File("../shared/dist/placement_diagnostic.json"),
            File("shared/dist/placement_diagnostic.json")).first { it.exists() }
        val payload = file.inputStream().use(DiagnosticLoader::parse)
        val first = DiagnosticRecordedResponse("DC-24", "", listOf("", ""))
        val draft = PracticeDraft("bank", DiagnosticMode.FULL, DiagnosticAnchor.ADVANCED, listOf(first))
        val restored = PracticeDraft.decode(draft.encode())
        assertEquals(DiagnosticRoutingPolicy.SECTIONED, restored.routingPolicy)
        assertEquals("DC-25", restored.restore(payload)?.nextItem()?.id)
        assertNull(restored.restore(payload.copy(examVocabProbes = payload.examVocabProbes.take(9))))
        val more = restored.copy(responses = List(27) { DiagnosticRecordedResponse("response-$it") })
        assertEquals(27, PracticeDraft.decode(more.encode()).responses.size)
        for (old in listOf(DiagnosticRoutingPolicy.LEGACY, DiagnosticRoutingPolicy.ANCHORED)) {
            assertTrue(admitPlacementDraft(more.copy(routingPolicy = old).encode(), "bank", payload)
                is PlacementDraftAdmission.Unavailable)
        }
    }

    @Test
    fun continuationReplaysExactQuickPrefixThenRemainingSectionsWithoutDuplicates() {
        val file = listOf(File("../shared/dist/placement_diagnostic.json"),
            File("shared/dist/placement_diagnostic.json")).first { it.exists() }
        val payload = file.inputStream().use(DiagnosticLoader::parse)
        fun response(item: DiagnosticItem, blank: Boolean): DiagnosticRecordedResponse = when (item) {
            is DiagnosticDualClozeItem -> {
                val values = item.blanks.mapIndexed { index, spec -> if (blank && index == 0) "" else spec.accepted.first() }
                DiagnosticRecordedResponse(item.id, values.first(), values)
            }
            is DiagnosticMorphologyItem -> DiagnosticRecordedResponse(item.id, if (blank) "" else item.accepted.first())
            is DiagnosticVocabProbe -> DiagnosticRecordedResponse(item.id, if (blank) "" else item.accepted.first())
            is DiagnosticListeningItem -> DiagnosticRecordedResponse(item.id, if (blank) "" else item.accepted.first())
        }
        val quick = DiagnosticPlacementEngine.AdaptiveStepper(payload, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED)
        repeat(9) { index ->
            val item = quick.nextItem()!!
            quick.submitResponse(item, response(item, index % 2 == 0))
        }
        assertTrue(quick.canFinish())
        val prefix = quick.recordedResponses()
        val draft = PracticeDraft("bank", DiagnosticMode.FULL, DiagnosticAnchor.ADVANCED, prefix, quickPrefixCount = 9)
        var full = PracticeDraft.decode(draft.encode()).restore(payload)!!
        assertEquals(prefix, full.recordedResponses())
        assertFalse(full.canFinish())
        assertFalse(full.skipListening())
        repeat(19) { index ->
            val item = full.nextItem()!!
            when (index) {
                in 0..7 -> assertTrue(item is DiagnosticDualClozeItem || item is DiagnosticMorphologyItem)
                in 8..12 -> assertTrue(item is DiagnosticVocabProbe)
                else -> assertTrue(item is DiagnosticListeningItem)
            }
            full.submitResponse(item, response(item, index % 3 != 0))
            if (index == 4) {
                val nextId = full.nextItem()!!.id
                full = PracticeDraft.decode(draft.copy(responses = full.recordedResponses()).encode()).restore(payload)!!
                assertEquals(nextId, full.nextItem()!!.id)
            }
        }
        assertTrue(full.canFinish())
        assertEquals(28, full.recordedResponses().size)
        assertEquals(28, full.recordedResponses().map { it.itemId }.distinct().size)
        assertEquals(prefix, full.recordedResponses().take(9))
        val suffix = full.recordedResponses().drop(9)
        val previousEvidence = observePractice(payload, prefix, false, emptySet())
        val extraEvidence = observePractice(payload, suffix, false, emptySet())
        val combinedEvidence = observePractice(payload, full.recordedResponses(), false, emptySet())
        assertEquals(previousEvidence.grammar.offered + extraEvidence.grammar.offered, combinedEvidence.grammar.offered)
        assertEquals(previousEvidence.grammar.answered + extraEvidence.grammar.answered, combinedEvidence.grammar.answered)
        assertEquals(previousEvidence.vocabulary.correct + extraEvidence.vocabulary.correct, combinedEvidence.vocabulary.correct)
        assertNull(draft.copy(responses = prefix.reversed()).restore(payload))
        val raw = JSONObject(draft.encode()).put("quickPrefixCount", 8).toString()
        assertTrue(admitPlacementDraft(raw, "bank", payload) is PlacementDraftAdmission.Unavailable)
    }
}
