package com.shohlabs.langlearn.ui.duels

import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuelObservedHistoryTests {
    private fun scope(id: String = "fixture", actor: String = "p1") = DuelObservedHistoryScope(
        id, actor, "p1", "p2", "en", "classic", "per_turn_30s", "",
    )

    private fun row(seq: Int, player: String = if (seq % 2 == 1) "p1" else "p2") =
        SupabaseSyncClient.RemoteDuelMove("move-$seq", seq, player, "en:w:$seq", "fixture", seq.toLong(), "e", true)

    @Test
    fun exactRepeatedHistoryIsAdmittedButChangedSameSequenceIsNot() {
        val evidence = DuelObservedHistory()
        val first = row(1)
        assertTrue(evidence.admits(scope(), 1, listOf(first)))
        // Same coherent history is re-admitted, including when the UI later
        // projects a terminal match; status never bypasses exact row identity.
        assertTrue(evidence.admits(scope(), 1, listOf(first)))
        for (changed in listOf(
            first.copy(id = "replacement"), first.copy(playerId = "p2"),
            first.copy(submittedText = "en:w:99"), first.copy(canonicalWord = "changed"),
            first.copy(lemmaEntryId = 99L), first.copy(nextLetter = "a"), first.copy(accepted = false),
        )) {
            assertFalse(evidence.admits(scope(), 1, listOf(changed)))
        }
        assertTrue(evidence.admits(scope(), 1, listOf(first)))
    }

    @Test
    fun partialOutOfOrderAndRegressedHistoryIsNotAdmitted() {
        val evidence = DuelObservedHistory()
        assertFalse(evidence.admits(scope(), 2, listOf(row(2))))
        assertFalse(evidence.admits(scope(), 2, listOf(row(2), row(1))))
        assertFalse(evidence.admits(scope(), 2, listOf(row(1), row(1))))
        assertTrue(evidence.admits(scope(), 2, listOf(row(1), row(2))))
        assertFalse(evidence.admits(scope(), 1, listOf(row(1))))
        assertFalse(evidence.admits(scope(), 3, listOf(row(1), row(2), row(3, "foreign"))))
        assertTrue(evidence.admits(scope(), 3, listOf(row(1), row(2), row(3))))
    }

    @Test
    fun repeatedRowIdAcrossDistinctTurnsCannotPolluteRetainedHistory() {
        val evidence = DuelObservedHistory()
        val first = row(1)
        assertTrue(evidence.admits(scope(), 1, listOf(first)))
        assertFalse(evidence.admits(scope(), 2, listOf(first, row(2).copy(id = first.id))))
        assertFalse(evidence.admits(scope(), 2, listOf(first, row(2).copy(id = " "))))
        assertTrue(evidence.admits(scope(), 1, listOf(first)))
        assertTrue(evidence.admits(scope(), 2, listOf(first, row(2))))
    }

    @Test
    fun canonicallyEquivalentWireStringsAreStillDifferentRows() {
        val evidence = DuelObservedHistory()
        val composed = "synthetic-\u00e9"
        val decomposed = "synthetic-e\u0301"
        val first = row(1).copy(id = composed, submittedText = composed,
            canonicalWord = composed, nextLetter = composed)
        assertTrue(evidence.admits(scope(), 1, listOf(first)))
        for (changed in listOf(first.copy(id = decomposed), first.copy(submittedText = decomposed),
            first.copy(canonicalWord = decomposed), first.copy(nextLetter = decomposed))) {
            assertFalse(evidence.admits(scope(), 1, listOf(changed)))
        }
        assertTrue(evidence.admits(scope(), 1, listOf(first)))
    }

    @Test
    fun sameMatchCannotAdoptChangedActorOrRulesAndNewMatchHasOwnEvidence() {
        val evidence = DuelObservedHistory()
        assertTrue(evidence.admits(scope(), 1, listOf(row(1))))
        assertFalse(evidence.admits(scope(actor = "p2"), 1, listOf(row(1))))
        assertFalse(evidence.admits(scope().copy(matchFormat = "escalating"), 1, listOf(row(1))))
        assertFalse(evidence.admits(scope().copy(player2Id = null), 1, listOf(row(1))))
        assertFalse(evidence.admits(scope(id = "next"), 2, listOf(row(2))))
        assertTrue(evidence.admits(scope(), 1, listOf(row(1))))
        assertTrue(evidence.admits(scope(id = "next"), 1, listOf(row(1).copy(id = "other-match"))))
        assertFalse(evidence.admits(scope(), 1, listOf(row(1))))
    }
}
