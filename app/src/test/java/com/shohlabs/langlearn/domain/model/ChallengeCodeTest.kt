package com.shohlabs.langlearn.domain.model

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Golden-vector tests for the Challenge Code v1 codec ([WeeklyChallengeEngine.encodeCode] /
 * [WeeklyChallengeEngine.decodeCode] / [WeeklyChallengeEngine.extractCode]).
 *
 * Reads the shared contract `shared/spec/weekly_challenge_vectors.json` — the same file the iOS
 * suite asserts, so both platforms must produce bit-identical codes.
 */
class ChallengeCodeTest {

    companion object {
        private var checks = 0

        @JvmStatic
        @AfterClass
        fun assertEnoughChecks() {
            assertTrue("expected at least 40 codec checks, ran $checks", checks >= 40)
        }

        private val MODES = mapOf(
            "tjRu" to ChallengeCodeMode.TJ_RU,
            "tjEn" to ChallengeCodeMode.TJ_EN,
            "kidTjRu" to ChallengeCodeMode.KID_TJ_RU,
            "kidTjEn" to ChallengeCodeMode.KID_TJ_EN,
        )

        private val PLATFORMS = mapOf(
            "ios" to ChallengeCodePlatform.IOS,
            "android" to ChallengeCodePlatform.ANDROID,
        )
    }

    private fun check(condition: Boolean, message: String) {
        checks++
        assertTrue(message, condition)
    }

    private fun <T> checkEquals(expected: T, actual: T, message: String) {
        checks++
        assertEquals(message, expected, actual)
    }

    private fun modeOf(name: String): ChallengeCodeMode =
        MODES[name] ?: error("unknown challenge code mode '$name'")

    private fun platformOf(name: String): ChallengeCodePlatform =
        PLATFORMS[name] ?: error("unknown challenge code platform '$name'")

    @Test
    fun validCodesEncodeAndDecodeExactly() {
        val codes = WeeklyChallengeVectors.root["challengeCodes"].arr()
        check(codes.isNotEmpty(), "challengeCodes vectors present")
        for (entry in codes) {
            val row = entry.obj()
            val label = row["label"].str()
            val name = row["name"].str()
            val data = ChallengeCodeData(
                weekIndex = row["weekIndex"].int(),
                mode = modeOf(row["mode"].str()),
                platform = platformOf(row["platform"].str()),
                score = row["score"].int(),
                accuracy = row["accuracy"].int(),
                streakDays = row["streak"].int(),
                avatarIndex = row["avatar"].int(),
                weeklyXp = row["weeklyXp"].int(),
                senderTag = row["senderTag"].int(),
                name = name,
            )

            val encoded = WeeklyChallengeEngine.encodeCode(data)
            checkEquals(row["code"].str(), encoded, "$label encoded code")
            checkEquals(row["codeLength"].int(), encoded.length, "$label code length")

            val result = WeeklyChallengeEngine.decodeCode(encoded)
            check(result is ChallengeCodeResult.Success, "$label decodes: $result")
            if (result !is ChallengeCodeResult.Success) continue
            val decoded = result.data
            val expected = row["decoded"].obj()
            checkEquals(expected["version"].int(), decoded.version, "$label version")
            checkEquals(expected["weekIndex"].int(), decoded.weekIndex, "$label weekIndex")
            checkEquals(modeOf(expected["mode"].str()), decoded.mode, "$label mode")
            checkEquals(platformOf(expected["platform"].str()), decoded.platform, "$label platform")
            checkEquals(expected["score"].int(), decoded.score, "$label score")
            checkEquals(expected["accuracy"].int(), decoded.accuracy, "$label accuracy")
            checkEquals(expected["streakDays"].int(), decoded.streakDays, "$label streakDays")
            checkEquals(expected["avatarIndex"].int(), decoded.avatarIndex, "$label avatarIndex")
            checkEquals(expected["weeklyXp"].int(), decoded.weeklyXp, "$label weeklyXp")
            checkEquals(expected["senderTag"].int(), decoded.senderTag, "$label senderTag")
            checkEquals(expected["name"].str(), decoded.name, "$label name")
        }
    }

    @Test
    fun invalidCodesAreRejected() {
        val invalid = WeeklyChallengeVectors.root["invalidCodes"].arr()
        check(invalid.isNotEmpty(), "invalidCodes vectors present")
        for (entry in invalid) {
            val row = entry.obj()
            val name = row["name"].str()
            val result = WeeklyChallengeEngine.decodeCode(row["code"].str())
            check(result is ChallengeCodeResult.Failure, "invalid code '$name' must be rejected, got $result")
            if (result is ChallengeCodeResult.Failure) {
                check(result.reason.isNotBlank(), "invalid code '$name' has a reason")
            }
        }
    }

    @Test
    fun extractionFindsFirstCodeInText() {
        val cases = WeeklyChallengeVectors.root["extract"].arr()
        check(cases.isNotEmpty(), "extract vectors present")
        for (entry in cases) {
            val row = entry.obj()
            val text = row["text"].str()
            val expected = row["expected"]?.str()
            checkEquals(expected, WeeklyChallengeEngine.extractCode(text), "extract from '${text.take(40)}'")
        }
        checkEquals(null, WeeklyChallengeEngine.extractCode(null), "extract null input")
        checkEquals(null, WeeklyChallengeEngine.extractCode(""), "extract empty input")
    }

    @Test
    fun decodingIsCaseInsensitiveAndIgnoresSeparators() {
        val canonical = WeeklyChallengeVectors.root["challengeCodes"].arr().first().obj()["code"].str()
        check(WeeklyChallengeEngine.decodeCode(canonical) is ChallengeCodeResult.Success, "canonical code decodes")
        check(
            WeeklyChallengeEngine.decodeCode(canonical.lowercase()) is ChallengeCodeResult.Success,
            "lowercase code decodes",
        )
        check(
            WeeklyChallengeEngine.decodeCode("  $canonical  ") is ChallengeCodeResult.Success,
            "padded code decodes",
        )
        val noDashes = canonical.removePrefix("TJ1-").replace("-", "")
        check(
            WeeklyChallengeEngine.decodeCode("TJ1-$noDashes") is ChallengeCodeResult.Success,
            "dash-free code decodes",
        )
        check(WeeklyChallengeEngine.decodeCode("XX1-20RG") is ChallengeCodeResult.Failure, "bad prefix rejected")
        check(WeeklyChallengeEngine.decodeCode("TJ1") is ChallengeCodeResult.Failure, "empty body rejected")
    }

    @Test
    fun roundTripPreservesNameBoundaries() {
        // 12-byte limit, truncation on a code-point boundary (Cyrillic is 2 bytes/char).
        val cases = listOf(
            "",
            "Zarina",
            "Зарина",
            "Abdurahmonovich",
            "🚀Zarina",
            " twelvechars ",
        )
        for (name in cases) {
            val data = ChallengeCodeData(
                weekIndex = 49,
                mode = ChallengeCodeMode.KID_TJ_EN,
                platform = ChallengeCodePlatform.ANDROID,
                score = 860,
                accuracy = 92,
                streakDays = 12,
                avatarIndex = 6,
                weeklyXp = 340,
                senderTag = 4865948,
                name = name,
            )
            val result = WeeklyChallengeEngine.decodeCode(WeeklyChallengeEngine.encodeCode(data))
            check(result is ChallengeCodeResult.Success, "round trip decodes for '$name'")
            if (result is ChallengeCodeResult.Success) {
                checkEquals(860, result.data.score, "round trip score for '$name'")
                checkEquals(92, result.data.accuracy, "round trip accuracy for '$name'")
                check(result.data.name!!.toByteArray(Charsets.UTF_8).size <= 12, "name within 12 UTF-8 bytes for '$name'")
                val decodedName = result.data.name.orEmpty()
                check(name.trim().startsWith(decodedName), "round trip name is a prefix for '$name'")
            }
        }
    }
}
