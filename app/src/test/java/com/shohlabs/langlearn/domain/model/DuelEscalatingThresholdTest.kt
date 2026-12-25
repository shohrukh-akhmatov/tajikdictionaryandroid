package com.shohlabs.langlearn.domain.model

import org.junit.Assert.*
import org.junit.Test

class DuelEscalatingThresholdTest {
    private fun entry(id: Long, word: String) =
        DuelLexiconEntry(id, word, word.take(1), word.takeLast(1), 10, "n", "", "", word)

    private val words = listOf(entry(1L, "ox"), entry(2L, "xi"), entry(3L, "apple"),
        entry(4L, "back"), entry(5L, "keen"), entry(6L, "banana"),
        entry(7L, "fox"), entry(8L, "so"))
    private val engine = DuelWordEngine("synthetic", "fixture",
        mapOf("en" to words.associateBy { it.norm }), mapOf("en" to words.groupBy { it.start }),
        mapOf("en" to mapOf("foxes" to DuelInflectionTarget("foxes", 7L, "s"))),
        mapOf("en" to words.associateBy { it.id }))

    @Test fun eventUsesPrecedingHeaderAndNextHeaderUsesAcceptedSequence() {
        for ((seq, old, next) in listOf(Triple(11, 2, 2), Triple(12, 2, 4),
            Triple(13, 4, 4), Triple(23, 4, 4), Triple(24, 4, 5), Triple(25, 5, 5))) {
            assertEquals(old, duelMinimumForAcceptedEvent("escalating", seq))
            assertEquals(next, duelMinimumAfterSequence("escalating", seq))
            assertEquals(2, duelMinimumForAcceptedEvent("classic", seq))
            assertEquals(2, duelMinimumAfterSequence("three_lives", seq))
        }
        assertEquals(2, duelMinimumAfterSequence("escalating", 0))
    }

    @Test fun boundaryWordAcceptedAtOldMinimumButFallbackUsesNewMinimum() {
        val old = engine.validateLocalMove("en","ox","o",emptySet(),2) as DuelValidationResult.Accepted
        assertEquals("x", old.nextLetter)
        val crossing = engine.validateLocalMove("en","ox","o",emptySet(),2,nextMinLength=4) as DuelValidationResult.Accepted
        assertTrue(crossing.usedFallbackLetter)
        assertFalse(crossing.nextLetter == "x")
        assertTrue(engine.candidatesForLetter("en",crossing.nextLetter,setOf(1L),4).isNotEmpty())
        assertTrue(engine.validateLocalMove("en","ox","o",emptySet(),4) is DuelValidationResult.Rejected)
        assertEquals(PeerVerifyResult.Valid, engine.verifyPeerMove("en","ox","o",1L,"x",
            emptySet(),duelMinimumForAcceptedEvent("escalating",12)))
        assertTrue(engine.verifyPeerMove("en","ox","o",1L,"x",
            emptySet(),duelMinimumForAcceptedEvent("escalating",13)) is PeerVerifyResult.Invalid)
    }

    @Test fun inflectedLegalityAndFallbackRemainSeparate() {
        val old = engine.validateLocalMove("en","foxes","f",emptySet(),4) as DuelValidationResult.Accepted
        assertTrue(old.isInflectedForm)
        val crossing = engine.validateLocalMove("en","foxes","f",emptySet(),4,nextMinLength=5) as DuelValidationResult.Accepted
        assertEquals(7L, crossing.lemmaEntryId)
        assertTrue(crossing.usedFallbackLetter)
        assertTrue(engine.candidatesForLetter("en", crossing.nextLetter, setOf(7L), 5).isNotEmpty())
        assertTrue(engine.validateLocalMove("en","foxes","f",setOf(7L),4,nextMinLength=5)
            is DuelValidationResult.Rejected)
    }

    @Test fun botBoundaryUsesFutureMinimumAndKeepsCurrentWordAdmission() {
        val back = words.single { it.id == 4L }
        val old = requireNotNull(validatePlannedPracticeBotReply(engine,"en",back,"b",emptySet(),4,""))
        assertEquals("k", old.nextLetter)
        val crossing = requireNotNull(validatePlannedPracticeBotReply(engine,"en",back,"b",emptySet(),4,"",
            nextMinLength=5))
        assertTrue(crossing.usedFallbackLetter)
        assertFalse(crossing.nextLetter == "k")
        assertTrue(engine.candidatesForLetter("en",crossing.nextLetter,setOf(4L),5).isNotEmpty())
        assertNull(validatePlannedPracticeBotReply(engine,"en",back,"b",emptySet(),5,""))
    }
}
