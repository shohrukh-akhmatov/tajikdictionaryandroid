package com.shohlabs.langlearn.domain.model

import java.io.ByteArrayInputStream
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuelNicknameEngineTest {
    private fun fixture(): ByteArray {
        val relative = "src/main/assets/" + DuelNicknameEngine.ASSET_PATH
        return listOf(File(relative), File("app", relative)).first { it.isFile }.readBytes()
    }

    private fun engine() = checkNotNull(DuelNicknameEngine.load(ByteArrayInputStream(fixture())))

    @Test fun exactBundledFixtureAndEverySinglePairAreUnique() {
        val bytes = fixture()
        assertEquals(2698, bytes.size)
        assertEquals("198c85e753bfab8b9abe44396fc2a42a6fd8ecc1", DuelNicknameEngine.gitBlobSha1(bytes))
        val bank = engine()
        val seen = mutableSetOf<String>()
        repeat(DuelNicknameEngine.PAIR_COUNT) { index ->
            val value = checkNotNull(bank.composePair(index))
            assertEquals(index, value.pairIndex)
            assertTrue(seen.add(value.text))
            assertEquals(value, bank.validateGenerated(value.text))
            assertEquals(DuelNicknameEngine.Classification.GENERATED_APPROVED, bank.classify(value.text))
            assertNotNull(DuelNicknameEngine.canonicalKey(value.text))
            assertNull(value.suffix)
        }
        assertEquals(10_000, seen.size)
        assertEquals("Amber Alpaca", bank.composePair(0)?.text)
        assertEquals("Amber Acorn", bank.composePair(2)?.text)
        assertEquals("Witty Mountain", bank.composePair(9999)?.text)
        assertNull(bank.validateGenerated("Amber Apple"))
        assertNull(DuelNicknameEngine.fromFixture(bytes + byteArrayOf(32)))
        assertNull(DuelNicknameEngine.load(ByteArrayInputStream(ByteArray(4097))))
        assertNull(DuelNicknameEngine.fromFixture(byteArrayOf()))
    }

    @Test fun strictGeneratedSpellingSuffixAndBounds() {
        val bank = engine()
        for (suffix in listOf(0, 1, 42, 9999)) {
            val value = checkNotNull(bank.compose(0, 0, suffix))
            assertEquals(suffix, value.suffix)
            assertEquals(value, bank.validateGenerated(value.text))
            assertEquals("Amber Alpaca".length + 4, value.text.length)
        }
        assertEquals("Amber Alpaca0000", bank.composePair(0, suffix = 0)?.text)
        assertEquals("Amber Alpaca0042", bank.composePair(0, suffix = 42)?.text)
        assertNull(bank.composePair(-1))
        assertNull(bank.composePair(10_000))
        assertNull(bank.compose(100, 0))
        assertNull(bank.compose(0, -1))
        assertNull(bank.composePair(0, suffix = -1))
        assertNull(bank.composePair(0, suffix = 10_000))
        for (raw in listOf("amber Alpaca", "Amber alpaca", "Amber  Alpaca", " Amber Alpaca",
            "Amber Alpaca ", "Amber Alpaca1", "Amber Alpaca12345", "Amber Alpaca١٢٣٤",
            "Amber Unicorn", "Amber\tAlpaca", "Amber Alpaca\n", "Amber Alpaca0000x", "Amber Apple")) {
            assertNull(raw, bank.validateGenerated(raw))
        }
        assertEquals(DuelNicknameEngine.Classification.CUSTOM_REVIEW_REQUIRED, bank.classify("amber Alpaca"))
        assertEquals(DuelNicknameEngine.Classification.INVALID, bank.classify("Amber Apple"))
    }

    @Test fun regenerationUniformlyExcludesPriorPairAndNeverDeadEndsOnCustom() {
        val bank = engine()
        val rng = Random(719)
        for (prior in listOf(0, 1234, 9999)) {
            val mapped = (0 until 9999).map { checkNotNull(DuelNicknameEngine.replacementPair(prior, it)) }
            assertEquals(9999, mapped.toSet().size)
            assertFalse(prior in mapped)
            assertTrue(mapped.all { it in 0 until 10_000 })
            val previous = checkNotNull(bank.composePair(prior, suffix = 42))
            repeat(32) {
                val next = bank.regenerate(previous.text, random = rng)
                assertTrue(next.pairIndex != prior)
                assertNull(next.suffix)
                assertEquals(next, bank.validateGenerated(next.text))
                val suffixed = bank.regenerate(previous.text, includingSuffix = true, random = rng)
                assertTrue(suffixed.pairIndex != prior)
                assertNotNull(suffixed.suffix)
                assertEquals(suffixed, bank.validateGenerated(suffixed.text))
            }
        }
        assertNull(DuelNicknameEngine.replacementPair(-1, 0))
        assertNull(DuelNicknameEngine.replacementPair(0, 9999))
        for (prior in listOf(null, "Unknown Name", "invalid!", "admin")) {
            assertNotNull(bank.validateGenerated(bank.regenerate(prior, random = rng).text))
        }
        val generated = bank.generate(includingSuffix = true, random = rng)
        assertNotNull(generated.suffix)
        assertEquals(generated, bank.validateGenerated(generated.text))
    }

    @Test fun customSyntaxIsOnlyReviewRequiredNeverPublicApproved() {
        val review = DuelNicknameEngine.Classification.CUSTOM_REVIEW_REQUIRED
        val invalid = DuelNicknameEngine.Classification.INVALID
        for (raw in listOf("Ab", "Shoh", "Clever Fox", "Alice A", "Alice1234", "A1234B1234",
            "Amber Alpaca0000", "abcdefghijkl")) {
            assertEquals(raw, review, DuelNicknameEngine.classifyCustom(raw))
        }
        for (raw in listOf("", " ", "A", "A Fox", " Alice", "Alice ", "Alice  Fox", "Ab B C",
            "123Alice", "abcdefghijklM", "A12345", "Alice12345", "1234567890", "@Alice",
            "Alice@example", "www.example", "Alice-Fox", "Alice_Fox", "+1234", "Аlice",
            "Alice\nFox", "Alice\tFox", "Alice\u200BFox", "x".repeat(10_000))) {
            assertEquals(raw.take(30), invalid, DuelNicknameEngine.classifyCustom(raw))
        }
        for (token in listOf("admin", "administrator", "support", "official", "moderator", "system",
            "jahon", "shohlabs", "firebase", "google", "apple", "owner", "bot", "staff", "team")) {
            assertEquals(invalid, DuelNicknameEngine.classifyCustom(token.uppercase()))
            assertEquals(invalid, DuelNicknameEngine.classifyCustom("Clever " + token + "1"))
        }
    }

    @Test fun fourteenDayCutoffIsOnlyAdvisoryAndSameCanonicalNameNoop() {
        val savedAt = 1_800_000_000_000L
        val cutoff = savedAt + DuelNicknameEngine.CHANGE_COOLDOWN_MS
        assertEquals(14L * 24L * 60L * 60L * 1000L, DuelNicknameEngine.CHANGE_COOLDOWN_MS)
        assertEquals("amber alpaca0000", DuelNicknameEngine.canonicalKey("AMBER Alpaca0000"))
        assertNull(DuelNicknameEngine.canonicalKey("Amber  Alpaca"))
        fun advisory(name: String, current: String?, next: Long?, now: Long?) =
            DuelNicknameEngine.changeAdvisory(name, current, next, now)
        assertEquals(DuelNicknameEngine.ChangeAdvisory.InitialPreviewOnly, advisory("Clever Fox", null, null, null))
        assertEquals(DuelNicknameEngine.ChangeAdvisory.Unchanged, advisory("AMBER Alpaca", "Amber Alpaca", null, null))
        for (time in listOf(savedAt - 1000, savedAt, cutoff - 1)) {
            assertEquals(DuelNicknameEngine.ChangeAdvisory.Wait(cutoff),
                advisory("Clever Fox", "Amber Alpaca", cutoff, time))
        }
        assertEquals(DuelNicknameEngine.ChangeAdvisory.MayRequest,
            advisory("Clever Fox", "Amber Alpaca", cutoff, cutoff))
        assertEquals(DuelNicknameEngine.ChangeAdvisory.Unknown,
            advisory("Clever Fox", "Amber Alpaca", null, cutoff))
        assertEquals(DuelNicknameEngine.ChangeAdvisory.Unknown,
            advisory("Clever Fox", "Amber Alpaca", -1, cutoff))
        assertEquals(DuelNicknameEngine.ChangeAdvisory.Unknown,
            advisory("Clever Fox", "Amber Alpaca", cutoff, -1))
        assertEquals(DuelNicknameEngine.ChangeAdvisory.Invalid,
            advisory("Admin", "Amber Alpaca", cutoff, cutoff))
    }
}
