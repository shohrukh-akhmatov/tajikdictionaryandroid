package com.shohlabs.langlearn.domain.model

import org.json.JSONObject
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.random.Random

/**
 * Offline preview only. A generated or preferred nickname is not an internal
 * identity, moderation receipt, global reservation or server write authority.
 * The app holds two small word lists; it never materializes all 10,000 pairs.
 */
internal class DuelNicknameEngine private constructor(
    private val adjectives: List<String>,
    private val nouns: List<String>,
) {
    data class Generated(val adjectiveIndex: Int, val nounIndex: Int, val suffix: Int?, val text: String) {
        val pairIndex: Int get() = adjectiveIndex * WIDTH + nounIndex
    }

    enum class Classification { GENERATED_APPROVED, CUSTOM_REVIEW_REQUIRED, INVALID }

    fun compose(adjectiveIndex: Int, nounIndex: Int, suffix: Int? = null): Generated? {
        if (adjectiveIndex !in adjectives.indices || nounIndex !in nouns.indices ||
            (suffix != null && suffix !in 0..9999)) return null
        val digits = suffix?.toString()?.padStart(4, '0').orEmpty()
        return Generated(adjectiveIndex, nounIndex, suffix, adjectives[adjectiveIndex] + " " + nouns[nounIndex] + digits)
    }

    fun composePair(pairIndex: Int, suffix: Int? = null): Generated? {
        if (pairIndex !in 0 until PAIR_COUNT) return null
        return compose(pairIndex / WIDTH, pairIndex % WIDTH, suffix)
    }

    /** Canonical, case-sensitive, exactly one space and optional exact four ASCII digits. */
    fun validateGenerated(raw: String): Generated? {
        if (raw.length !in 3..25) return null
        val space = raw.indexOf(' ')
        if (space <= 0 || space == raw.lastIndex || raw.indexOf(' ', space + 1) >= 0) return null
        val adjective = adjectives.indexOf(raw.substring(0, space))
        if (adjective < 0) return null
        val nounAndSuffix = raw.substring(space + 1)
        val digits = nounAndSuffix.takeLastWhile { it in '0'..'9' }
        if (digits.isNotEmpty() && digits.length != 4) return null
        val noun = nouns.indexOf(nounAndSuffix.dropLast(digits.length))
        if (noun < 0) return null
        val suffix: Int? = if (digits.isEmpty()) null else (digits.toIntOrNull() ?: return null)
        return compose(adjective, noun, suffix)?.takeIf { it.text == raw }
    }

    fun classify(raw: String): Classification =
        if (validateGenerated(raw) != null) Classification.GENERATED_APPROVED else classifyCustom(raw)

    fun generate(includingSuffix: Boolean = false, random: Random = Random.Default): Generated =
        checkNotNull(composePair(random.nextInt(PAIR_COUNT), if (includingSuffix) random.nextInt(10_000) else null))

    /** Exact prior pair is excluded uniformly, even if its suffix differs.
     * Missing/custom/malformed previous previews have no known pair to exclude. */
    fun regenerate(excluding: String?, includingSuffix: Boolean = false, random: Random = Random.Default): Generated {
        val prior = excluding?.let(::validateGenerated) ?: return generate(includingSuffix, random)
        val pair = checkNotNull(replacementPair(prior.pairIndex, random.nextInt(PAIR_COUNT - 1)))
        return checkNotNull(composePair(pair, if (includingSuffix) random.nextInt(10_000) else null))
    }

    sealed interface ChangeAdvisory {
        object Invalid : ChangeAdvisory
        object InitialPreviewOnly : ChangeAdvisory
        object Unchanged : ChangeAdvisory
        object Unknown : ChangeAdvisory
        data class Wait(val untilMs: Long) : ChangeAdvisory
        object MayRequest : ChangeAdvisory
    }

    companion object {
        const val ASSET_PATH = "duel_nickname/duel_nickname_words.v1.json"
        const val FIXTURE_BLOB_SHA1 = "198c85e753bfab8b9abe44396fc2a42a6fd8ecc1"
        const val PAIR_COUNT = 10_000
        const val CHANGE_COOLDOWN_MS = 1_209_600_000L
        private const val WIDTH = 100
        private const val MAXIMUM_BYTES = 4096
        private const val MAX_TIMESTAMP = 9_007_199_254_740_991L
        private val reserved = setOf("admin", "administrator", "support", "official", "moderator", "system",
            "jahon", "shohlabs", "firebase", "google", "apple", "owner", "bot", "staff", "team")

        /** Caller opens the shipped asset at ASSET_PATH. The engine owns and closes
         * the supplied stream; at most 4097 bytes are read and no context is kept. */
        fun load(input: InputStream): DuelNicknameEngine? {
            return try {
                input.use { source ->
                    val buffer = ByteArray(MAXIMUM_BYTES + 1)
                    var used = 0
                    while (used < buffer.size) {
                        val count = source.read(buffer, used, buffer.size - used)
                        if (count < 0) break
                        if (count == 0) return@use null
                        used += count
                    }
                    if (used > MAXIMUM_BYTES) null else fromFixture(buffer.copyOf(used))
                }
            } catch (_: Exception) { null }
        }

        fun gitBlobSha1(data: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update(("blob " + data.size + "\u0000").toByteArray(Charsets.UTF_8))
            return digest.digest(data).joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
        }

        fun fromFixture(bytes: ByteArray): DuelNicknameEngine? {
            if (bytes.isEmpty() || bytes.size > MAXIMUM_BYTES || gitBlobSha1(bytes) != FIXTURE_BLOB_SHA1) return null
            return try {
                val json = JSONObject(String(bytes, Charsets.UTF_8))
                if (json.getInt("version") != 1) return null
                fun list(name: String, maximum: Int): List<String>? {
                    val array = json.getJSONArray(name)
                    if (array.length() != WIDTH) return null
                    val values = List(WIDTH) { array.getString(it) }
                    return values.takeIf { it.toSet().size == WIDTH && it.all { word ->
                        word.length in 2..maximum && word.first() in 'A'..'Z' &&
                            word.drop(1).all { ch -> ch in 'a'..'z' } &&
                            word.lowercase(Locale.ROOT) !in reserved
                    } }
                }
                val adjectives = list("adjectives", 12) ?: return null
                val nouns = list("nouns", 8) ?: return null
                DuelNicknameEngine(adjectives, nouns)
            } catch (_: Exception) { null }
        }

        /** A bijection from 0..<9999 onto all pairs except prior; no rejection loop. */
        fun replacementPair(excluding: Int, draw: Int): Int? {
            if (excluding !in 0 until PAIR_COUNT || draw !in (0 until (PAIR_COUNT - 1))) return null
            return if (draw >= excluding) draw + 1 else draw
        }

        private fun isLetter(ch: Char) = ch in 'A'..'Z' || ch in 'a'..'z'

        /** Syntactic screening only: arbitrary custom names never gain automatic
         * public approval. No claim of comprehensive language/profanity filtering. */
        fun classifyCustom(raw: String): Classification {
            if (raw.length !in 2..25) return Classification.INVALID
            val words = raw.split(' ')
            if (words.size !in 1..2) return Classification.INVALID
            for ((index, word) in words.withIndex()) {
                if (word.length !in (if (index == 0) 2 else 1)..12 || !isLetter(word.first()))
                    return Classification.INVALID
                var digitRun = 0
                for (ch in word) {
                    if (!isLetter(ch) && ch !in '0'..'9') return Classification.INVALID
                    digitRun = if (ch in '0'..'9') digitRun + 1 else 0
                    if (digitRun >= 5) return Classification.INVALID
                }
                val stem = word.dropLastWhile { it in '0'..'9' }.lowercase(Locale.ROOT)
                if (stem in reserved) return Classification.INVALID
            }
            return Classification.CUSTOM_REVIEW_REQUIRED
        }

        /** Case-insensitive exact single-space key; uniqueness is atomically decided server-side. */
        fun canonicalKey(raw: String): String? =
            raw.takeIf { classifyCustom(it) == Classification.CUSTOM_REVIEW_REQUIRED }?.lowercase(Locale.ROOT)

        /** Cached server-confirmed cutoff and local clock are advisory only.
         * No timer, network, persistence or permission to edit/publicly claim. */
        fun changeAdvisory(
            proposed: String,
            confirmedCurrent: String?,
            serverNextChangeAtMs: Long?,
            localNowMs: Long?,
        ): ChangeAdvisory {
            val proposedKey = canonicalKey(proposed) ?: return ChangeAdvisory.Invalid
            if (confirmedCurrent == null) return ChangeAdvisory.InitialPreviewOnly
            val currentKey = canonicalKey(confirmedCurrent) ?: return ChangeAdvisory.Unknown
            if (proposedKey == currentKey) return ChangeAdvisory.Unchanged
            val cutoff = serverNextChangeAtMs ?: return ChangeAdvisory.Unknown
            val now = localNowMs ?: return ChangeAdvisory.Unknown
            if (cutoff !in 0..MAX_TIMESTAMP || now !in 0..MAX_TIMESTAMP) return ChangeAdvisory.Unknown
            return if (now < cutoff) ChangeAdvisory.Wait(cutoff) else ChangeAdvisory.MayRequest
        }
    }
}
