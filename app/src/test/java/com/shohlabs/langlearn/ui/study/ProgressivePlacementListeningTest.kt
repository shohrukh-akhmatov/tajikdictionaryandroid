package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class ProgressivePlacementListeningTest {
    private val levels = listOf("A1", "A2", "B1", "B2", "C1", "C2")
    private val payload = DiagnosticPayload(
        1, emptyList(),
        levels.flatMap { level -> List(12) { i -> DiagnosticDualClozeItem("g-$level-$i", level, "___",
            listOf(DiagnosticBlankSpec(role = "grammar", accepted = listOf("yes")))) } },
        emptyList(),
        levels.flatMap { level -> List(12) { i -> DiagnosticVocabProbe("v-$level-$i", level, "", emptyList(),
            "___", "", "", "", "", listOf("yes"), false, false) } },
        levels.flatMap { level -> List(4) { i -> DiagnosticListeningItem("l-$level-$i", level,
            "audio-$level-$i", "___", "", "", "", "", listOf("yes")) } },
    )

    private fun response(item: DiagnosticItem, answer: String): DiagnosticRecordedResponse =
        if (item is DiagnosticDualClozeItem) DiagnosticRecordedResponse(item.id, answer, listOf(answer))
        else DiagnosticRecordedResponse(item.id, answer)

    private fun prepared(anchor: DiagnosticAnchor, correctGrammar: Int = 0,
        policy: DiagnosticRoutingPolicy = DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING
    ): DiagnosticPlacementEngine.AdaptiveStepper {
        val s = DiagnosticPlacementEngine.AdaptiveStepper(payload, DiagnosticMode.FULL, anchor, routingPolicy = policy)
        repeat(22) { n ->
            val item = s.nextItem()!!
            s.submitResponse(item, response(item, if (n < correctGrammar) "yes" else ""))
        }
        return s
    }

    private fun answer(s: DiagnosticPlacementEngine.AdaptiveStepper, text: String, verified: Boolean): String {
        val item = s.nextItem() as DiagnosticListeningItem
        s.submitResponse(item, response(item, text), listeningPlaybackAdmitted = verified)
        return item.id
    }

    @Test fun achievedGrammarBandStartsAudioAndTwoQualifiedAnswersMoveOneBand() {
        assertEquals("A1", prepared(DiagnosticAnchor.STARTER).nextItem()!!.level)
        val c1 = prepared(DiagnosticAnchor.ADVANCED, 2)
        assertEquals("C1", c1.nextItem()!!.level)
        answer(c1, "yes", true)
        assertEquals("C1", c1.nextItem()!!.level)
        answer(c1, "yes", true)
        assertEquals("C2", c1.nextItem()!!.level)

        val down = prepared(DiagnosticAnchor.ADVANCED, 2)
        answer(down, "wrong", true)
        assertEquals("C1", down.nextItem()!!.level)
        answer(down, "wrong", true)
        assertEquals("B2", down.nextItem()!!.level)
    }

    @Test fun blankAndUnverifiedClearStreakAndCannotRebaseOrClaimEvidence() {
        val s = prepared(DiagnosticAnchor.BASICS)
        answer(s, "yes", true)
        answer(s, "", true)
        answer(s, "yes", false)
        assertEquals("A1", s.nextItem()!!.level)
        // Fourth A1 is a single qualified response; subsequent nearby band
        // is pool fallback, not a completed pair of evidence.
        answer(s, "yes", true)
        assertEquals("A2", s.nextItem()!!.level)
        answer(s, "yes", false)
        answer(s, "wrong", false)
        assertTrue(s.canFinish())
        assertEquals(28, s.recordedResponses().size)
        assertEquals(6, s.recordedResponses().takeLast(6).map { it.itemId }.distinct().size)
    }

    @Test fun punctuationOnlyQualifiedAudioIsUnansweredAndClearsDirection() {
        val s = prepared(DiagnosticAnchor.ADVANCED, 2)
        val first = answer(s, "...", true)
        val second = answer(s, "?!", true)
        assertEquals("C1", s.nextItem()!!.level)
        answer(s, "yes", true)
        assertEquals("C1", s.nextItem()!!.level)
        answer(s, "yes", true)
        assertEquals("C2", s.nextItem()!!.level)
        val old = observePractice(payload, s.recordedResponses(), false, setOf(first, second))
        val current = observePractice(payload, s.recordedResponses(), false, setOf(first, second),
            DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING)
        assertEquals(2, old.listening.answered)
        assertEquals(2, current.listening.offered)
        assertEquals(0, current.listening.answered)
    }

    @Test fun sixDistinctOffersAtSparseUpperEdgeAndOptionalSkip() {
        val s = prepared(DiagnosticAnchor.ADVANCED, 4)
        assertEquals("C2", s.nextItem()!!.level)
        val ids = List(6) { answer(s, "yes", true) }
        assertEquals(6, ids.distinct().size)
        assertTrue(s.canFinish())
        val skip = prepared(DiagnosticAnchor.BASICS)
        assertTrue(skip.skipListening())
        assertTrue(skip.canFinish())
        assertEquals(22, skip.recordedResponses().size)
    }

    @Test fun exactV4PartialReplayUsesOnlyAdmittedPlaybackIdsAndHoldsMismatches() {
        val s = prepared(DiagnosticAnchor.ADVANCED, 2)
        val first = answer(s, "yes", true)
        val second = answer(s, "yes", true)
        val third = s.nextItem()!!.id
        val draft = PracticeDraft("bank", DiagnosticMode.FULL, DiagnosticAnchor.ADVANCED, s.recordedResponses(),
            setOf(first, second), DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING)
        val restored = PracticeDraft.decode(draft.encode()).restore(payload)!!
        assertEquals(third, restored.nextItem()!!.id)
        assertEquals("C2", restored.nextItem()!!.level)
        val noReceipt = draft.copy(completedListeningIds = emptySet())
        assertEquals("C1", noReceipt.restore(payload)!!.nextItem()!!.level)
        assertNull(draft.copy(completedListeningIds = setOf("not-listening")).restore(payload))
        val bad = draft.copy(responses = draft.responses.dropLast(1) +
            draft.responses.last().copy(itemId = first))
        assertTrue(admitPlacementDraft(bad.encode(), "bank", payload) is PlacementDraftAdmission.Unavailable)
        assertTrue(admitPlacementDraft(draft.encode(), "wrong-bank", payload) is PlacementDraftAdmission.Unavailable)

        val v3 = prepared(DiagnosticAnchor.ADVANCED, 2, DiagnosticRoutingPolicy.SECTIONED)
        val old = answer(v3, "yes", false)
        val legacy = PracticeDraft("bank", DiagnosticMode.FULL, DiagnosticAnchor.ADVANCED, v3.recordedResponses(),
            routingPolicy = DiagnosticRoutingPolicy.SECTIONED)
        assertEquals(v3.nextItem()!!.id, legacy.restore(payload)!!.nextItem()!!.id)
        assertEquals(old, legacy.responses.last().itemId)
    }

    @Test fun verifiedV3QuickPrefixCanContinueInV4FullWithoutDuplicateAndV4QuickRejected() {
        val quick = DiagnosticPlacementEngine.AdaptiveStepper(payload, DiagnosticMode.QUICK, DiagnosticAnchor.BASICS)
        repeat(9) {
            val item = quick.nextItem()!!
            quick.submitResponse(item, response(item, "yes"))
        }
        assertTrue(quick.canFinish())
        val prefix=quick.recordedResponses()
        val draft=PracticeDraft("bank",DiagnosticMode.FULL,DiagnosticAnchor.BASICS,prefix,
            routingPolicy=DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING,quickPrefixCount=9)
        val full=PracticeDraft.decode(draft.encode()).restore(payload)!!
        assertEquals(prefix,full.recordedResponses())
        assertFalse(full.skipListening())
        repeat(19) {
            val item=full.nextItem()!!
            full.submitResponse(item,response(item,"yes"),listeningPlaybackAdmitted=item is DiagnosticListeningItem)
        }
        assertTrue(full.canFinish());assertEquals(28,full.recordedResponses().map { it.itemId }.distinct().size)
        assertEquals(prefix,full.recordedResponses().take(9))
        assertTrue(runCatching { PracticeDraft("bank",DiagnosticMode.QUICK,DiagnosticAnchor.BASICS,emptyList(),
            routingPolicy=DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING) }.isFailure)
    }
}
