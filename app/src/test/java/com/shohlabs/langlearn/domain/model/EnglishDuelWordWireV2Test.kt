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
        seq: Int = 0, testEngine: DuelWordEngine = engine, minLength: Int = 2,
    ) = EnglishDuelWordWireV2.prepareMove(
        room, testEngine, "match_1", "12345678-1234-4234-8234-123456789abc",
        "fixture-v2", seq, "op_1", word, required, used, minLength, "", revoked,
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
        assertNull(prepare("apple", seq = -1))
        assertNull(prepare("apple", seq = 65_537))
        assertNotNull(prepare("apple", seq = 65_536))
        assertNull(prepare("apple", minLength = 1))
        assertNull(prepare("apple", minLength = 6))
        assertNotNull(prepare("apple", minLength = 5))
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
                   revoked: Set<String>? = emptySet(), version: String = "fixture-v2",
                   expectedRevision: Long = 2L) =
            EnglishDuelWordWireV2.verifyEventWord(
                protocol, event, "12345678-1234-4234-8234-123456789abc", expectedRevision, 1, 1,
                engine, version, "a", next, used, 2, "", revoked,
            )
        val event = mapOf("g" to "12345678-1234-4234-8234-123456789abc", "r" to 2L,
            "n" to "e", "p" to 1, "s" to 1, "op" to "op_1", "ts" to 1000L,
            "wordProtocol" to protocol, "word" to "apple")
        assertEquals(VerifiedEnglishDuelWord("apple", 1L, "en:w:1", "e"), verify(event))
        assertNull(verify(event + ("word" to "Apple")))
        assertNull(verify(event + ("word" to "apple ")))
        assertNull(verify(event + ("formId" to "en:w:1")))
        assertNull(verify(event + ("lemmaEntryId" to 1L)))
        assertNull(verify(event - "wordProtocol"))
        assertNull(verify(event + ("g" to "different")))
        assertNull(verify(event + ("r" to 3L)))
        assertNull(verify(event + ("r" to 1L), expectedRevision = 1L))
        assertNull(verify(event + ("s" to 2)))
        assertNull(verify(event + ("p" to 2)))
        assertNull(verify(event + ("op" to "bad op")))
        assertNull(verify(event + ("ts" to 1000.5)))
        assertNull(verify(event + ("f" to null)))
        assertNull(verify(event + ("n" to "z")))
        assertNull(verify(event, next = "z"))
        assertNull(verify(event, used = setOf(1L)))
        assertNull(verify(event, revoked = setOf("en:w:1")))
        assertNull(verify(event, revoked = null))
        assertNull(verify(event, version = "old"))
    }

    @Test fun ambiguousPackageSpellingBlocksV2WithoutChangingLegacyMaps() {
        fun make(words: String, inflections: String) = DuelWordEngine.fromStream(
            """{"lexicon_version":"fixture-v2","rule_version":"fixture","words":{"en":[$words]},"inflections":{"en":[$inflections]}}"""
                .byteInputStream(),
        )
        val apple = """[1,"apple","a","e",1,"n"]"""
        val book = """[2,"book","b","k",1,"n"]"""
        val cases = listOf(
            make("$apple,$book," + """[3,"apple","a","e",1,"n"]""", ""),
            make("$apple,$book", """["books",2,"s"],["books",2,"s"]"""),
            make("$apple,$book", """["apple",2,"e"]"""),
        )
        cases.forEach { loaded ->
            assertNull(prepare("apple", testEngine = loaded))
            assertNull(prepare("book", required = "b", testEngine = loaded))
            assertTrue(loaded.validateLocalMove("en", "apple", "a", emptySet()) is DuelValidationResult.Accepted)
        }
    }

    @Test fun legacyDowngradeMarkerPresenceRejectsEvenNullOrUnknownProtocol() {
        val legacy = mapOf("f" to "en:w:1", "i" to 1)
        assertFalse(EnglishDuelWordWireV2.hasWordV2WireMarker(legacy::containsKey))
        listOf("wp", "wordProtocol", "word").forEach { key ->
            val marked = legacy + (key to null)
            assertTrue(EnglishDuelWordWireV2.hasWordV2WireMarker(marked::containsKey))
        }
        val future = legacy + ("wp" to "future-v3")
        assertTrue(EnglishDuelWordWireV2.hasWordV2WireMarker(future::containsKey))
    }
}
