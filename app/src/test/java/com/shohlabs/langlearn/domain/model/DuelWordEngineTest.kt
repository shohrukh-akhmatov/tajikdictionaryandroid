package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.json.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun rejectsOriginalNonAsciiEnglishWithoutChangingLegacyAnalyzer() {
        val accepted = engine.validateLocalMove("en", "Apple", "a", emptySet()) as DuelValidationResult.Accepted
        assertEquals("apple", accepted.normWord)
        assertEquals("e", accepted.nextLetter)
        assertEquals(PeerVerifyResult.Valid, engine.verifyPeerMove("en", "Apple", "a", accepted.lemmaEntryId, "e", emptySet()))
        // A single trailing ASCII space is accepted; double trailing spaces or leading spaces are rejected.
        val trailingSpace = engine.validateLocalMove("en", "Apple ", "a", emptySet())
        assertTrue("Expected single trailing space accepted, got $trailingSpace", trailingSpace is DuelValidationResult.Accepted)
        assertEquals("apple", (trailingSpace as DuelValidationResult.Accepted).normWord)

        val invalid = listOf(
            "", " Apple", "Apple  ", "App le", "Apple\n", "\tApple",
            "\u00C1pple", "A\u0301pple", "\u0410pple", "\uFF21pple",
            "Apple1", "Apple!", "App-le", "App\u200Ble", "Apple\u00A0", "Apple\uD83D\uDE00",
        )
        for (raw in invalid) {
            assertEquals(
                "Invalid sender: $raw",
                DuelValidationResult.Rejected(DuelRejectReason.INVALID_SCRIPT, "a", 2),
                engine.validateLocalMove("en", raw, "a", emptySet()),
            )
            assertEquals(
                "Invalid peer: $raw",
                PeerVerifyResult.Invalid(DuelRejectReason.INVALID_SCRIPT.name),
                engine.verifyPeerMove("en", raw, "a", accepted.lemmaEntryId, "e", emptySet()),
            )
        }
        // Historical shared letter vectors still deliberately accept normalized input.
        assertTrue(LetterTransitionEngine.analyze("en", " \u00C1pple ").valid)
        assertTrue(engine.validateLocalMove("ru", " май ", "м", emptySet()) is DuelValidationResult.Accepted)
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
    fun localPracticeClockOnlyRunsOnHumanTurn() {
        assertEquals(5_000L, localPracticePlayerDeadline(5_000L, true, false))
        assertEquals(0L, localPracticePlayerDeadline(5_000L, false, true))
        assertEquals(0L, localPracticePlayerDeadline(5_000L, false, false))
        assertEquals(0L, localPracticePlayerDeadline(5_000L, true, true))
    }

    @Test
    fun localPracticeDurationHonorsUntimedAndEscalation() {
        for (format in listOf("classic", "three_lives", "escalating")) {
            assertEquals(0L, localPracticeTurnDurationMs(format, "untimed", 1))
            assertEquals(0L, localPracticeTurnDurationMs(format, "untimed", 24))
        }
        assertEquals(60_000L, localPracticeTurnDurationMs("classic", "per_turn_60s", 1))
        assertEquals(45_000L, localPracticeTurnDurationMs("classic", "per_turn_45s", 1))
        assertEquals(30_000L, localPracticeTurnDurationMs("classic", "per_turn_30s", 1))
        assertEquals(45_000L, localPracticeTurnDurationMs("classic", "unknown_policy", 1))
        assertEquals(35_000L, localPracticeTurnDurationMs("three_lives", "per_turn_30s", 1))
        assertEquals(45_000L, localPracticeTurnDurationMs("escalating", "per_turn_45s", 11))
        assertEquals(20_000L, localPracticeTurnDurationMs("escalating", "per_turn_30s", 12))
        assertEquals(15_000L, localPracticeTurnDurationMs("escalating", "per_turn_30s", 24))
    }

    @Test
    fun downloadUrlUsesDeviceLanguageWithRussianFallback() {
        assertEquals("https://jahon.web.app/download/?lang=en", com.shohlabs.langlearn.core.AppLinks.downloadUrl("en-US"))
        assertEquals("https://jahon.web.app/download/?lang=tg", com.shohlabs.langlearn.core.AppLinks.downloadUrl("tg_TJ"))
        assertEquals("https://jahon.web.app/download/?lang=ru", com.shohlabs.langlearn.core.AppLinks.downloadUrl("ru-RU"))
        assertEquals("https://jahon.web.app/download/?lang=uz", com.shohlabs.langlearn.core.AppLinks.downloadUrl("uz"))
        assertEquals("https://jahon.web.app/download/?lang=ru", com.shohlabs.langlearn.core.AppLinks.downloadUrl("fr-FR"))
        assertEquals("https://jahon.web.app/download/?lang=ru", com.shohlabs.langlearn.core.AppLinks.downloadUrl(""))
        assertEquals("https://jahon.web.app/download/?lang=ru", com.shohlabs.langlearn.core.AppLinks.downloadUrl(null))
    }

    @Test
    fun opaqueFormIdRoundTripResolvesBaseAndInflectedWordsWithoutRawTextWire() {
        val base = engine.validateLocalMove("en", "apple", "a", emptySet()) as DuelValidationResult.Accepted
        assertFalse(base.isInflectedForm)
        val baseFormId = engine.opaqueFormId("en", base.normWord, base.lemmaEntryId, base.isInflectedForm)
        assertEquals("en:w:${base.lemmaEntryId}", baseFormId)
        val resolvedBase = requireNotNull(engine.resolveApprovedForm("en", baseFormId, base.lemmaEntryId))
        assertEquals(base.normWord, resolvedBase.first)
        assertEquals(base.displayWord, resolvedBase.second)
        assertEquals(
            PeerVerifyResult.Valid,
            engine.verifyPeerMove("en", resolvedBase.first, "a", base.lemmaEntryId, base.nextLetter, emptySet()),
        )

        val inf = engine.validateLocalMove("en", "books", "b", emptySet()) as DuelValidationResult.Accepted
        assertTrue(inf.isInflectedForm)
        val infFormId = engine.opaqueFormId("en", inf.normWord, inf.lemmaEntryId, inf.isInflectedForm)
        assertTrue(infFormId.startsWith("en:i:${inf.lemmaEntryId}:"))
        val resolvedInf = requireNotNull(engine.resolveApprovedForm("en", infFormId, inf.lemmaEntryId))
        assertEquals("books", resolvedInf.first)
        assertEquals("s", inf.nextLetter)
        assertNull(engine.resolveApprovedForm("en", "en:w:999999999", 999999999L))
    }

    @Test
    fun staleBotReplyCannotCrossRoundTurnOrEndedState() {
        assertTrue(canApplyLocalBotReply(1, 1, 2, 2, false, true, false))
        assertFalse(canApplyLocalBotReply(1, 2, 2, 2, false, true, false))
        assertFalse(canApplyLocalBotReply(1, 1, 2, 3, false, true, false))
        assertFalse(canApplyLocalBotReply(1, 1, 2, 2, true, true, false))
        assertFalse(canApplyLocalBotReply(1, 1, 2, 2, false, false, false))
        assertFalse(canApplyLocalBotReply(1, 1, 2, 2, false, true, true))
    }

    // Small authored synthetic fixture; no dictionary database/translation audit.
    private fun fixtureBotEngine(): DuelWordEngine {
        fun word(id: Long, value: String, topic: String = "fixture", frequency: Int = 10) =
            DuelLexiconEntry(id, value, value.take(1), value.takeLast(1), frequency, "n", topic, "", value)
        val words = listOf(
            word(1, "singers"), word(2, "shelter"), word(3, "seabird"), word(4, "sunbeam"),
            word(5, "dealer"), word(6, "rabbit"), word(7, "reader"), word(8, "ribbon"),
            word(9, "master"), word(10, "matter"), word(11, "sun"), word(12, "seaside", "other"),
        )
        return DuelWordEngine("synthetic", "fixture", mapOf("en" to words.associateBy { it.norm }),
            mapOf("en" to words.groupBy { it.start }), emptyMap(), mapOf("en" to words.associateBy { it.id }))
    }

    @Test fun fourNamedTiersHavePairedLengthsMissRatesAndBoundedTypingDelays() {
        assertEquals(listOf("Turtle · Easy", "Fox · Medium", "Eagle · Hard", "Dragon · Expert"),
            BotDifficulty.entries.map { it.label })
        assertEquals(listOf(4..7, 5..9, 6..11, 7..12), BotDifficulty.entries.map { it.preferredLength })
        val rates = BotDifficulty.entries.map { it.missChance(5, 50) }
        assertEquals(listOf(0.15, 0.075, 0.035, 0.018), rates)
        for (tier in BotDifficulty.entries) {
            assertEquals(0.0, tier.missChance(2, 1), 0.0001)
            assertEquals(1.0, tier.missChance(1, 0), 0.0001)
            assertEquals(0.12, tier.missChance(5, 3) - tier.missChance(5, 50), 0.0001)
            assertEquals(0.10, tier.missChance(99, 50) - tier.missChance(5, 50), 0.0001)
            val quick = tier.delayMs(4, 100, 0.0)
            val longer = tier.delayMs(9, 100, 0.0)
            assertEquals(1_600L, longer - quick)
            assertEquals(1_600L, tier.delayMs(9, 3, 0.0) - longer)
            assertEquals(1_250L, tier.delayMs(9, 3, 0.5) - tier.delayMs(9, 3, 0.0))
            assertEquals(13_000L, tier.delayMs(100, 1, 1.0))
        }
    }

    @Test fun genuineCandidateMissAndExhaustionAreDistinctAndNoWordIsFabricated() {
        val fixture = fixtureBotEngine()
        val bot = OfflinePracticeBotEngine(fixture, Random(42))
        for (tier in BotDifficulty.entries) {
            fun plan(turn: Int, roll: Double, letter: String = "s", used: Set<Long> = emptySet()) =
                bot.planTurn("en", letter, used, tier, 5, "fixture", turn, roll, 0.5)
            assertNotNull(plan(1, 0.0).word)
            assertNotNull(plan(2, 0.0).word)
            val miss = plan(3, 0.0)
            assertNull(miss.word)
            assertFalse(miss.exhausted)
            assertEquals(9_000L, miss.delayMs)
            val success = requireNotNull(plan(3, 0.99, used = setOf(1L)).word)
            assertTrue(success.id in setOf(2L, 3L, 4L))
            val accepted = fixture.validateLocalMove("en", success.norm, "s", setOf(1L), 5, "fixture")
            assertTrue(accepted is DuelValidationResult.Accepted)
            assertTrue(plan(1, 1.0, "!").exhausted)
            val exhausted = plan(9, 0.99, used = setOf(1L, 2L, 3L, 4L))
            assertNull(exhausted.word)
            assertTrue(exhausted.exhausted)
        }
    }

    @Test fun legalDeadEndRawLetterUsesActualValidatorFallbackWithoutFalseUnavailable() {
        val base = fixtureBotEngine()
        val candidate = DuelLexiconEntry(13L, "sphinx", "s", "x", 10, "n", "fixture", "", "sphinx")
        val words = base.allEntries("en") + candidate
        val fixture = DuelWordEngine("synthetic", "fixture", mapOf("en" to words.associateBy { it.norm }),
            mapOf("en" to words.groupBy { it.start }), emptyMap(), mapOf("en" to words.associateBy { it.id }))
        // Actual validator must resolve to a legal alternate, not the raw x.
        assertTrue(fixture.candidatesForLetter("en", candidate.next, setOf(candidate.id), 5, "fixture").isEmpty())
        val accepted = requireNotNull(validatePlannedPracticeBotReply(
            fixture, "en", candidate, "s", emptySet(), 5, "fixture",
        ))
        assertEquals(candidate.id, accepted.lemmaEntryId)
        assertEquals(candidate.norm, accepted.normWord)
        assertTrue(accepted.usedFallbackLetter)
        assertEquals("s", accepted.nextLetter)
        assertTrue(fixture.candidatesForLetter("en", accepted.nextLetter, setOf(candidate.id), 5, "fixture").isNotEmpty())
        assertNull(validatePlannedPracticeBotReply(fixture, "en", candidate, "s", setOf(candidate.id), 5, "fixture"))
        assertNull(validatePlannedPracticeBotReply(fixture, "en", candidate, "r", emptySet(), 5, "fixture"))
        assertNull(validatePlannedPracticeBotReply(fixture, "en", candidate.copy(next = "z"), "s", emptySet(), 5, "fixture"))
    }

    @Test fun expertSamplesOnlyLegalAlternativesAndNeverPrefersMoreRemainingChoices() {
        val fixture = fixtureBotEngine()
        val counts = fixture.remainingCountByLetter("en", emptySet(), 5, "fixture")
        fun remaining(word: DuelLexiconEntry): Int {
            val count = (counts[word.next] ?: 0) - if (word.start == word.next) 1 else 0
            return if (count > 0) count else Int.MAX_VALUE
        }
        var strictImprovement = false
        for (seed in 0..63) {
            // Same seed and explicit roll/hesitation => same first sample.
            val initial = requireNotNull(OfflinePracticeBotEngine(fixture, Random(seed))
                .pickReply("en", "s", emptySet(), BotDifficulty.EXPERT, 5, "fixture"))
            val selected = requireNotNull(OfflinePracticeBotEngine(fixture, Random(seed))
                .planTurn("en", "s", emptySet(), BotDifficulty.EXPERT, 5, "fixture", 5, 0.99, 0.0).word)
            assertTrue(selected.id in setOf(1L, 2L, 3L, 4L))
            assertTrue(remaining(selected) <= remaining(initial))
            if (remaining(selected) < remaining(initial)) strictImprovement = true
        }
        assertTrue("Dragon should sometimes leave a harder legal letter", strictImprovement)
    }

    @Test fun deliberateThreeLivesMissRetriesOnlyUntilLivesExpireAndExhaustionEndsImmediately() {
        val first = localBotMissOutcome("three_lives", 3, false)
        assertTrue(first.retry)
        assertEquals(2, first.remainingLives)
        assertNull(first.endReason)
        val second = localBotMissOutcome("three_lives", first.remainingLives, false)
        assertTrue(second.retry)
        assertEquals(1, second.remainingLives)
        val final = localBotMissOutcome("three_lives", second.remainingLives, false)
        assertFalse(final.retry)
        assertEquals(0, final.remainingLives)
        assertEquals("bot_timeout", final.endReason)
        val exhausted = localBotMissOutcome("three_lives", 3, true)
        assertFalse(exhausted.retry)
        assertEquals(3, exhausted.remainingLives)
        assertEquals("bot_out_of_words", exhausted.endReason)
        assertEquals("bot_timeout", localBotMissOutcome("classic", 3, false).endReason)
        // Even a reused round/turn number cannot consume a reply for another move.
        assertFalse(canApplyLocalBotReply(1, 1, 2, 2, false, true, false, samePlayerMove = false))
        assertEquals(0L, localPracticePlayerDeadline(1000L, false, true))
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
