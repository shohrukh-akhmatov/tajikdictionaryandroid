package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.json.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class DuelWordEngineTest {

    private fun sharedFile(rel: String): File = listOf(
        "../shared/$rel",
        "shared/$rel",
    ).map(::File).first { it.exists() }

    private val engine: DuelWordEngine by lazy {
        sharedFile("dist/duel_lexicon_v2.json").inputStream().use { DuelWordEngine.fromStream(it) }
    }

    @Test
    fun matchesAllSharedLetterVectors() {
        val root = MiniJson.asObj(MiniJson.parse(sharedFile("spec/duel_letter_vectors.json").readText(Charsets.UTF_8)))
        val cases = MiniJson.asArr(root["cases"])
        assertTrue("Expected >= 49 duel letter vectors, found ${cases.size}", cases.size >= 49)

        for (raw in cases) {
            val c = MiniJson.asObj(raw)
            val id = MiniJson.asStr(c["id"]).orEmpty()
            val lang = MiniJson.asStr(c["lang"]).orEmpty()
            val word = MiniJson.asStr(c["word"]).orEmpty()
            val expectedValid = MiniJson.asBool(c["expectedValidScript"])!!
            val res = LetterTransitionEngine.analyze(lang, word)

            assertEquals("Vector $id validity mismatch", expectedValid, res.valid)
            if (!expectedValid) {
                val expReason = MiniJson.asStr(c["reason"])
                if (expReason != null) {
                    assertEquals("Vector $id reason mismatch", expReason, res.reason?.name)
                }
            } else {
                assertEquals("Vector $id norm", MiniJson.asStr(c["expectedNorm"]), res.norm)
                assertEquals("Vector $id start", MiniJson.asStr(c["expectedStart"]), res.start)
                assertEquals("Vector $id next", MiniJson.asStr(c["expectedNext"]), res.next)
            }
        }
    }

    @Test
    fun validatesLocalMovesInflectionsAndPeerDisputes() {
        assertTrue(engine.supportsLanguage("en"))
        assertTrue(engine.supportsLanguage("ru"))
        assertFalse(engine.supportsLanguage("tg"))

        // Valid English word
        val ok = engine.validateLocalMove("en", "Apple", "a", emptySet())
        assertTrue("Expected apple accepted, got $ok", ok is DuelValidationResult.Accepted)
        val okAcc = ok as DuelValidationResult.Accepted
        assertEquals("e", okAcc.nextLetter)

        // Duplicate lemma check across inflected form
        val book = engine.validateLocalMove("en", "book", "b", emptySet()) as DuelValidationResult.Accepted
        val booksDup = engine.validateLocalMove("en", "books", "b", setOf(book.lemmaEntryId))
        assertTrue("Expected books blocked when book already used, got $booksDup", booksDup is DuelValidationResult.Rejected)
        assertEquals(DuelRejectReason.ALREADY_USED_LEMMA, (booksDup as DuelValidationResult.Rejected).reason)

        // Wrong starting letter
        val wrongStart = engine.validateLocalMove("en", "banana", "a", emptySet())
        assertTrue(wrongStart is DuelValidationResult.Rejected)
        assertEquals(DuelRejectReason.WRONG_START_LETTER, (wrongStart as DuelValidationResult.Rejected).reason)

        // Non-lexicon word
        val gibberish = engine.validateLocalMove("en", "azzzzzq", "a", emptySet())
        assertEquals(DuelRejectReason.NOT_IN_LEXICON, (gibberish as DuelValidationResult.Rejected).reason)

        // Russian terminal й -> и
        val may = engine.validateLocalMove("ru", "май", "м", emptySet())
        assertTrue("Expected май accepted, got $may", may is DuelValidationResult.Accepted)
        assertEquals("и", (may as DuelValidationResult.Accepted).nextLetter)

        // Receiver peer-verification: valid vs tampered
        val peerValid = engine.verifyPeerMove("en", "apple", "a", okAcc.lemmaEntryId, "e", emptySet())
        assertTrue(peerValid is PeerVerifyResult.Valid)

        val peerTamperedWord = engine.verifyPeerMove("en", "notarealwordxyz", "n", 999999L, "z", emptySet())
        assertTrue(peerTamperedWord is PeerVerifyResult.Invalid)

        val peerTamperedNext = engine.verifyPeerMove("en", "apple", "a", okAcc.lemmaEntryId, "z", emptySet())
        assertTrue(peerTamperedNext is PeerVerifyResult.Invalid)
    }

    @Test
    fun offlinePracticeBotFindsValidChainWords() {
        val bot = OfflinePracticeBotEngine(engine, Random(42))
        for (lang in listOf("en", "ru")) {
            val opener = bot.pickOpeningWord(lang, BotDifficulty.MEDIUM)
            assertNotNull("Opener missing for $lang", opener)
            val used = mutableSetOf(opener!!.id)
            var req = opener.next
            for (step in 1..6) {
                val reply = bot.pickReply(lang, req, used, BotDifficulty.HARD)
                assertNotNull("Bot stalled at step $step for $lang letter=$req", reply)
                assertEquals(req, reply!!.start)
                assertTrue(used.add(reply.id))
                req = reply.next
            }
        }
    }
}
