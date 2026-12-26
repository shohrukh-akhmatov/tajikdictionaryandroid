package com.shohlabs.langlearn.domain.model

import org.junit.Assert.*
import org.junit.Test

class EnglishDuelWordWireV2Test {
    private val engine = DuelWordEngine.fromStream(
        """{"lexicon_version":"fixture-v2","rule_version":"fixture","words":{"en":[[1,"apple","a","e",1,"n"],[2,"book","b","k",1,"n"]]},"inflections":{"en":[["books",2,"s"]]}}"""
            .byteInputStream(),
    )
    private val protocol = EnglishDuelWordWireV2.PROTOCOL

    private fun prepare(
        word: String, required: String = "a", used: Set<Long> = emptySet(),
        revoked: Set<String>? = emptySet(), room: String? = protocol,
    ) = EnglishDuelWordWireV2.prepareMove(
        room, engine, "match_1", "12345678-1234-4234-8234-123456789abc",
        "fixture-v2", 0, "op_1", word, required, used, 2, "", revoked,
    )

    @Test fun exactTextOnlyPayloadAndLegacyShapeIsNotSelected() {
        assertEquals(
            mapOf("matchId" to "match_1", "generation" to "12345678-1234-4234-8234-123456789abc",
                "lexiconVersion" to "fixture-v2", "expectedTurnSeq" to 0,
                "opId" to "op_1", "wordProtocol" to protocol, "word" to "apple"),
            prepare("Apple"),
        )
        assertNull(prepare("apple", room = null))
        assertNull(prepare("apple", room = "unexpected"))
        assertNull(prepare("apple", revoked = null))
        listOf("Apple ", " Apple", "App1e", "App\u043Be", "apple\n", "a".repeat(65), "unknown").forEach {
            assertNull(it, prepare(it))
        }
        assertNull(prepare("apple", used = setOf(1L)))
        assertNull(prepare("apple", revoked = setOf("en:w:1")))
        assertEquals("books", prepare("BOOKS", required = "b")?.get("word"))
        assertNull(prepare("books", required = "b", used = setOf(2L)))
        assertNull(prepare("books", required = "b", revoked = setOf("en:i:2:0")))
    }

    @Test fun receivedWordMustBeCanonicalAndIndependentlyApproved() {
        fun verify(event: Map<String, Any?>, next: String = "e", used: Set<Long> = emptySet(),
                   revoked: Set<String>? = emptySet(), version: String = "fixture-v2") =
            EnglishDuelWordWireV2.verifyEventWord(
                protocol, event, engine, version, "a", next, used, 2, "", revoked,
            )
        val event = mapOf("wordProtocol" to protocol, "word" to "apple")
        assertEquals(VerifiedEnglishDuelWord("apple", 1L, "en:w:1", "e"), verify(event))
        assertNull(verify(event + ("word" to "Apple")))
        assertNull(verify(event + ("word" to "apple ")))
        assertNull(verify(event + ("formId" to "en:w:1")))
        assertNull(verify(event + ("lemmaEntryId" to 1L)))
        assertNull(verify(event - "wordProtocol"))
        assertNull(verify(event, next = "z"))
        assertNull(verify(event, used = setOf(1L)))
        assertNull(verify(event, revoked = setOf("en:w:1")))
        assertNull(verify(event, revoked = null))
        assertNull(verify(event, version = "old"))
    }
}
