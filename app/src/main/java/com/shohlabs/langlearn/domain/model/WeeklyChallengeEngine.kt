package com.shohlabs.langlearn.domain.model

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Calendar
import java.util.Date
import kotlin.math.abs
import kotlin.math.min

/*
 * Weekly Challenges v1 — shared cross-platform spec: shared/spec/WEEKLY_CHALLENGES.md
 *
 * Everything in this file is pure, offline and deterministic. 64-bit values are unsigned 64-bit
 * values stored in Kotlin `Long` bits; right shifts are logical (`ushr`), multiplication wraps
 * (two's complement), modulo uses `java.lang.Long.remainderUnsigned`. No floating point, no
 * platform `Random`/`Locale` anywhere.
 */

/** Medal awarded for a weekly sprint score (strict order, §3.2). */
enum class WeeklyMedal {
    NONE,
    BRONZE,
    SILVER,
    GOLD,
    DIAMOND,
}

/**
 * The 12-week rotating theme (§1.1). [slug] is the literal `entries.topic` value; [topic] is the
 * SQL topic filter, or `null` for the unfiltered "Core Survival Mix" week.
 */
enum class WeeklyTheme(val slug: String, val topic: String?) {
    CORE("Core Survival Mix", null),
    FOOD("food", "food"),
    VERBS("verbs", "verbs"),
    TRAVEL("travel", "travel"),
    FAMILY("family", "family"),
    HOME("home", "home"),
    NATURE("nature", "nature"),
    TIME("time", "time"),
    ANIMALS("animals", "animals"),
    BODY("body", "body"),
    EDUCATION("education", "education"),
    ADJECTIVES("adjectives", "adjectives"),
    ;

    companion object {
        /** `themeIndex = floorMod(weekIndex, 12)` (§1.1). */
        fun fromThemeIndex(index: Int): WeeklyTheme {
            val slot = ((index % entries.size) + entries.size) % entries.size
            return entries[slot]
        }

        /** Maps a `entries.topic` value (or `null`, meaning "Core Survival Mix") to a theme. */
        fun fromTopic(topic: String?): WeeklyTheme? {
            if (topic == null || topic.isBlank()) return CORE
            entries.firstOrNull { it.topic != null && it.topic == topic }?.let { return it }
            return entries.firstOrNull { it.topic != null && it.topic.equals(topic, ignoreCase = true) }
        }
    }
}

/** One ISO week of the rotating challenge (§1). */
data class WeeklyWeek(
    val key: String,
    val isoYear: Int,
    val isoWeek: Int,
    val index: Int,
    val theme: WeeklyTheme,
)

/** One eligible row of the §2.1 SQL pool, already `ORDER BY id ASC`. */
data class WeeklyDeckCandidate(
    val id: Long,
    val rank: Int,
)

/** A word's first-evaluation outcome and elapsed time, in round order (§3). */
data class WeeklyWordResult(
    val outcome: Outcome,
    val elapsedMs: Long,
) {
    enum class Outcome {
        EXACT,
        NEAR_MISS,
        WRONG,
    }
}

/** Weekly sprint result (§3.2). */
data class WeeklyScore(
    val score: Int,
    val accuracy: Int,
    val medal: WeeklyMedal,
    val wordPoints: List<Int>,
    val rawTotal: Int,
)

/** Challenge Code v1 study mode (§6.1, 2 bits). */
enum class ChallengeCodeMode {
    TJ_RU,
    TJ_EN,
    KID_TJ_RU,
    KID_TJ_EN,
}

/** Challenge Code v1 sender platform (§6.1, 2 bits). */
enum class ChallengeCodePlatform {
    IOS,
    ANDROID,
}

/**
 * Decoded payload of a Challenge Code v1 (§6.1). The wire `version` is always `1` and is validated
 * on decode; it is exposed as a defaulted trailing field for completeness.
 */
data class ChallengeCodeData(
    val weekIndex: Int,
    val mode: ChallengeCodeMode,
    val platform: ChallengeCodePlatform,
    val score: Int,
    val accuracy: Int,
    val streakDays: Int,
    val avatarIndex: Int,
    val weeklyXp: Int,
    val senderTag: Int,
    val name: String? = null,
    val version: Int = 1,
)

/** Result of decoding a Challenge Code v1 (§6.3): all-or-nothing. */
sealed interface ChallengeCodeResult {
    data class Success(val data: ChallengeCodeData) : ChallengeCodeResult

    data class Failure(val reason: String) : ChallengeCodeResult
}

/** Offline weekly quests (§4). */
enum class WeeklyQuest {
    SPRINT,
    EXPLORER,
    HABIT,
}

/** SplitMix64 PRNG (§2.3). The state IS the seed; do not advance it before the first draw. */
class SplitMix64(seed: Long) {
    private var state: Long = seed

    fun next(): Long {
        state += GAMMA
        var z = state
        z = (z xor (z ushr 30)) * MIX_1
        z = (z xor (z ushr 27)) * MIX_2
        return z xor (z ushr 31)
    }

    private companion object {
        const val GAMMA: Long = -0x61C8864680B583EBL // 0x9E3779B97F4A7C15
        const val MIX_1: Long = -0x40A7B892E31B1A47L // 0xBF58476D1CE4E5B9
        const val MIX_2: Long = -0x6B2FB644ECCEEE15L // 0x94D049BB133111EB
    }
}

/** Pure weekly-challenge algorithms: week keys, decks, scoring, choices/tiles, challenge codes. */
object WeeklyChallengeEngine {

    // ---------------------------------------------------------------------------------------------
    // Constants
    // ---------------------------------------------------------------------------------------------

    /** Monday of ISO week 2026-W01 (§1). */
    private const val EPOCH_YEAR = 2025
    private const val EPOCH_MONTH = 12
    private const val EPOCH_DAY = 29

    private const val TIER_HIGH_MAX_RANK = 1500
    private const val TIER_MEDIUM_MAX_RANK = 3500

    private val ADULT_QUOTAS = intArrayOf(4, 4, 2)
    private val KID_QUOTAS = intArrayOf(3, 2, 1)
    private const val ADULT_WORDS = 10
    private const val KID_WORDS = 6

    private const val FNV_OFFSET_BASIS: Long = -0x340D631B7BDDDCDBL // 0xCBF29CE484222325 (unsigned)
    private const val FNV_PRIME: Long = 0x100000001B3L

    /** §5.3 — duplicated on purpose so the weekly path never depends on engine internals. */
    private val FALLBACK_EN = listOf("water", "house", "book", "time", "school", "friend")
    private val FALLBACK_RU = listOf("вода", "дом", "книга", "время", "школа", "друг")

    private const val CODE_PREFIX = "TJ1-"
    private const val CRC_SALT = "TJCHAL1"
    private const val CHECK_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val NAME_MAX_BYTES = 12
    private const val CODE_VERSION = 1

    private val CHALLENGE_CODE_REGEX = Regex("TJ1(?:-[0-9A-Za-z]{1,4})+", RegexOption.IGNORE_CASE)

    // ---------------------------------------------------------------------------------------------
    // §1 Week keys — civil-date helpers (Howard Hinnant, floor division)
    // ---------------------------------------------------------------------------------------------

    /** Mathematical floor division for `b > 0` (negative values round toward -infinity). */
    internal fun floorDiv(a: Long, b: Long): Long = if (a >= 0) a / b else -((-a + b - 1) / b)

    /** Mathematical floor modulo (`0 <= result < b` for `b > 0`). */
    internal fun floorMod(a: Long, b: Long): Long = a - floorDiv(a, b) * b

    /** Days since 1970-01-01 for a proleptic Gregorian civil date. */
    internal fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        var y = year.toLong()
        val m = month.toLong()
        val d = day.toLong()
        if (m <= 2L) y -= 1L
        val era = floorDiv(y, 400L)
        val yoe = y - era * 400L
        val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + d - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146097L + doe - 719468L
    }

    /** Inverse of [daysFromCivil]: `(year, month, day)`. */
    internal fun civilFromDays(days: Long): Triple<Int, Int, Int> {
        val z = days + 719468L
        val era = floorDiv(z, 146097L)
        val doe = z - era * 146097L
        val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
        val y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = mp + if (mp < 10L) 3L else -9L
        val year = y + if (m <= 2L) 1L else 0L
        return Triple(year.toInt(), m.toInt(), d.toInt())
    }

    /** ISO-8601 week-year, week-of-year, global week index, theme and key for a civil date (§1). */
    fun weekInfo(year: Int, month: Int, day: Int): WeeklyWeek {
        val ed = daysFromCivil(year, month, day)
        val monday0 = floorMod(ed + 3L, 7L) // 0 = Monday … 6 = Sunday
        val thursday = ed - monday0 + 3L
        val isoYear = civilFromDays(thursday).first
        val jan4 = daysFromCivil(isoYear, 1, 4)
        val jan4Weekday = floorMod(jan4 + 3L, 7L)
        val week1Monday = jan4 - jan4Weekday
        val monday = ed - monday0
        val isoWeek = ((monday - week1Monday) / 7L + 1L).toInt()
        val index = ((monday - daysFromCivil(EPOCH_YEAR, EPOCH_MONTH, EPOCH_DAY)) / 7L).toInt()
        return WeeklyWeek(
            key = weekKeyOf(isoYear, isoWeek),
            isoYear = isoYear,
            isoWeek = isoWeek,
            index = index,
            theme = WeeklyTheme.fromThemeIndex(index),
        )
    }

    /** `"<isoYear>-W<isoWeek:02>"` (§1), formatted without any locale-dependent helper. */
    fun weekKeyOf(isoYear: Int, isoWeek: Int): String =
        isoYear.toString().padStart(4, '0') + "-W" + isoWeek.toString().padStart(2, '0')

    /** Parses a local `YYYY-MM-DD` date key; returns `null` when malformed or not a real date. */
    fun weekForDateKey(dateKey: String): WeeklyWeek? {
        val parts = dateKey.trim().split('-')
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        val roundTrip = civilFromDays(daysFromCivil(y, m, d))
        if (roundTrip.first != y || roundTrip.second != m || roundTrip.third != d) return null
        return weekInfo(y, m, d)
    }

    /** Week info for a local device date (§1). Only `(y, m, d)` extraction uses the calendar. */
    fun weekForLocalDate(date: Date, calendar: Calendar = Calendar.getInstance()): WeeklyWeek {
        calendar.time = date
        return weekInfo(
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH),
        )
    }

    // ---------------------------------------------------------------------------------------------
    // §2.3 FNV-1a-64 / SplitMix64 seeds
    // ---------------------------------------------------------------------------------------------

    /** FNV-1a-64 over the UTF-8 bytes of [text] (§2.3). */
    fun fnv1a64(text: String): Long {
        var hash = FNV_OFFSET_BASIS
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toLong() and 0xFFL)
            hash *= FNV_PRIME
        }
        return hash
    }

    /** Deck seed: `FNV-1a-64("TJ-WEEKLY|<weekKey>|<partner>|<1 if kid else 0>")` (§2.3). */
    fun deckSeed(weekKey: String, partner: String, isKid: Boolean): Long =
        fnv1a64("TJ-WEEKLY|" + weekKey + "|" + partner + "|" + (if (isKid) 1 else 0))

    // ---------------------------------------------------------------------------------------------
    // §2.4 Deck selection
    // ---------------------------------------------------------------------------------------------

    /** Difficulty tier of a curriculum rank (§2.2). */
    private fun tierOf(rank: Int): Int = when {
        rank <= TIER_HIGH_MAX_RANK -> 0
        rank <= TIER_MEDIUM_MAX_RANK -> 1
        else -> 2
    }

    /** Deterministic deck selection (§2.4): returns `entries.id` values in play order. */
    fun selectDeck(
        pool: List<WeeklyDeckCandidate>,
        weekKey: String,
        partner: String,
        isKid: Boolean,
    ): List<Long> {
        val quotas = if (isKid) KID_QUOTAS else ADULT_QUOTAS
        val total = if (isKid) KID_WORDS else ADULT_WORDS
        val prng = SplitMix64(deckSeed(weekKey, partner, isKid))

        // Stable partition, preserving the incoming id-ascending order.
        val tiers = Array(3) { ArrayList<WeeklyDeckCandidate>() }
        for (row in pool) tiers[tierOf(row.rank)].add(row)

        val picks = ArrayList<Long>(total)
        val leftovers = Array(3) { emptyList<WeeklyDeckCandidate>() }
        for (tier in 0..2) {
            val shuffled = fisherYates(tiers[tier], prng)
            val take = min(quotas[tier], shuffled.size)
            for (i in 0 until take) picks.add(shuffled[i].id)
            leftovers[tier] = shuffled.subList(take, shuffled.size).toList()
        }

        var shortage = total - picks.size
        for (tier in 0..2) {
            if (shortage <= 0) break
            val take = min(shortage, leftovers[tier].size)
            for (i in 0 until take) picks.add(leftovers[tier][i].id)
            shortage -= take
        }

        return fisherYates(picks, prng)
    }

    /** In-place Fisher–Yates over a copy, using unsigned modulo (§2.4). */
    private fun <T> fisherYates(items: List<T>, prng: SplitMix64): List<T> {
        val a = items.toMutableList()
        for (i in a.size - 1 downTo 1) {
            val j = java.lang.Long.remainderUnsigned(prng.next(), (i + 1).toLong()).toInt()
            val tmp = a[i]
            a[i] = a[j]
            a[j] = tmp
        }
        return a
    }

    // ---------------------------------------------------------------------------------------------
    // §3 Weekly scoring
    // ---------------------------------------------------------------------------------------------

    /** Integer speed bonus (§3.1): 20 → 0 across 3s … 12s, floor division, no floating point. */
    private fun speedBonus(elapsedMs: Long): Int = when {
        elapsedMs <= 3000L -> 20
        elapsedMs >= 12000L -> 0
        else -> ((20L * (12000L - elapsedMs)) / 9000L).toInt()
    }

    /** Weekly sprint scoring (§3.1–§3.2). */
    fun scoreWords(results: List<WeeklyWordResult>, isKid: Boolean): WeeklyScore {
        var combo = 0
        var rawTotal = 0
        var firstTryCorrect = 0
        val wordPoints = ArrayList<Int>(results.size)
        for (result in results) {
            val elapsed = maxOf(0L, result.elapsedMs)
            val points: Int
            if (result.outcome == WeeklyWordResult.Outcome.WRONG) {
                combo = 0
                points = 0
            } else {
                combo = min(combo + 1, 5)
                val base = if (result.outcome == WeeklyWordResult.Outcome.EXACT) 70 else 50
                points = base + speedBonus(elapsed) + 2 * combo
                firstTryCorrect += 1
            }
            wordPoints.add(points)
            rawTotal += points
        }

        val n = results.size
        if (n == 0) {
            return WeeklyScore(score = 0, accuracy = 0, medal = WeeklyMedal.NONE, wordPoints = wordPoints, rawTotal = 0)
        }

        val scaled = if (isKid) ((rawTotal.toLong() * 1000L + 300L) / 600L).toInt() else rawTotal
        val score = scaled.coerceIn(0, 1000)
        val accuracy = (100 * firstTryCorrect + n / 2) / n

        val medal = when {
            score >= 950 && accuracy == 100 -> WeeklyMedal.DIAMOND
            score >= 850 -> WeeklyMedal.GOLD
            score >= 650 -> WeeklyMedal.SILVER
            score >= 400 -> WeeklyMedal.BRONZE
            else -> WeeklyMedal.NONE
        }
        return WeeklyScore(
            score = score,
            accuracy = accuracy,
            medal = medal,
            wordPoints = wordPoints,
            rawTotal = rawTotal,
        )
    }

    /** Human-readable medal title (share cards / quest rows). */
    fun medalTitle(medal: WeeklyMedal): String = when (medal) {
        WeeklyMedal.DIAMOND -> "Diamond"
        WeeklyMedal.GOLD -> "Gold"
        WeeklyMedal.SILVER -> "Silver"
        WeeklyMedal.BRONZE -> "Bronze"
        WeeklyMedal.NONE -> "None"
    }

    // ---------------------------------------------------------------------------------------------
    // §5.1 Deterministic choices
    // ---------------------------------------------------------------------------------------------

    /** Partner-language target of a pool row, matching `WordGameEngine`'s notion of a target. */
    private fun targetOf(card: WordCardCandidate): String =
        WordGameEngine.primaryTargetWord(card.preview).ifEmpty { card.headword.trim() }

    /** Part-of-speech match tolerant of `PartOfSpeech.code`, enum name or label spelling. */
    private fun posMatches(pos: PartOfSpeech?, cardPos: String?): Boolean {
        if (cardPos == null) return pos == null
        if (pos == null) return false
        return pos.code.equals(cardPos, ignoreCase = true) ||
            pos.name.equals(cardPos, ignoreCase = true) ||
            pos.label.equals(cardPos, ignoreCase = true)
    }

    private fun frequencyDistance(card: WordCardCandidate, cardFrequency: Int): Int =
        abs(card.frequency - cardFrequency)

    /** Deterministic 4-option choice list for the weekly sprint (§5.1). */
    fun deterministicChoices(
        cardId: Long,
        cardPos: String?,
        cardFrequency: Int,
        correctTarget: String,
        pool: List<WordCardCandidate>,
        fallback: List<String>,
        builtIn: List<String>,
    ): List<String> {
        val seen = HashSet<String>()
        seen.add(correctTarget.lowercase())
        val candidates = ArrayList<String>(3)

        val samePos = pool
            .filter { it.entryId != cardId && posMatches(it.pos, cardPos) }
            .sortedWith(compareBy({ frequencyDistance(it, cardFrequency) }, { it.entryId }))
        for (row in samePos) {
            val choice = targetOf(row)
            if (choice.isNotEmpty() && seen.add(choice.lowercase())) {
                candidates.add(choice)
                if (candidates.size == 3) break
            }
        }

        if (candidates.size < 3) {
            val rest = pool
                .filter { it.entryId != cardId }
                .sortedWith(compareBy({ frequencyDistance(it, cardFrequency) }, { it.entryId }))
            for (row in rest) {
                val choice = targetOf(row)
                if (choice.isNotEmpty() && seen.add(choice.lowercase())) {
                    candidates.add(choice)
                    if (candidates.size == 3) break
                }
            }
        }

        if (candidates.size < 3) {
            for (word in fallback) {
                val choice = WordGameEngine.primaryTargetWord(word).ifEmpty { word.trim() }
                if (choice.isNotEmpty() && seen.add(choice.lowercase())) {
                    candidates.add(choice)
                    if (candidates.size == 3) break
                }
            }
        }

        if (candidates.size < 3) {
            for (word in builtIn) {
                val choice = WordGameEngine.primaryTargetWord(word).ifEmpty { word.trim() }
                if (choice.isNotEmpty() && seen.add(choice.lowercase())) {
                    candidates.add(choice)
                    if (candidates.size == 3) break
                }
            }
        }

        // options = [correctTarget] + candidates; k = cardId mod 4.
        val k = floorMod(cardId, 4L).toInt()
        val options = candidates.toMutableList()
        options.add(min(k, options.size), correctTarget)
        return options
    }

    // ---------------------------------------------------------------------------------------------
    // §5.2 Deterministic tiles
    // ---------------------------------------------------------------------------------------------

    /** Split [text] into consecutive code-point-safe chunks of [chunk] code points. */
    private fun chunkByCodePoints(text: String, chunk: Int): List<String> {
        val out = ArrayList<String>()
        var index = 0
        while (index < text.length) {
            var end = index
            var count = 0
            while (end < text.length && count < chunk) {
                end += Character.charCount(Character.codePointAt(text, end))
                count++
            }
            out.add(text.substring(index, end))
            index = end
        }
        return out
    }

    /** Deterministic Word Builder tiles for the weekly sprint (§5.2). */
    fun deterministicTiles(target: String, weekKey: String, cardId: Long): List<String> {
        if (target.isEmpty()) return emptyList()
        val chunk = if (target.length <= 6) 1 else 2
        val tiles = chunkByCodePoints(target, chunk)
        if (tiles.size <= 1) return tiles
        val prng = SplitMix64(fnv1a64("TJ-TILE|" + weekKey + "|" + cardId))
        val shuffled = fisherYates(tiles, prng)
        return if (shuffled == tiles) shuffled.reversed() else shuffled
    }

    // ---------------------------------------------------------------------------------------------
    // §5 Round items
    // ---------------------------------------------------------------------------------------------

    /**
     * Builds the weekly sprint round items with `WordGameEngine.makeRoundItems`, then replaces
     * `choices` and `tiles` with their deterministic versions (§5). Everything else is unchanged.
     *
     * [partner] is the learner's study-mode partner language (`"ru"` or `"en"`): it selects the
     * fallback/built-in distractor language (§5.3) and the study mode used for cloze generation.
     * `makeRoundItems` itself is mode-agnostic, so adult decks work in TJ↔RU as well.
     * [isKid] does not change the weekly algorithms (it only sizes decks/scoring elsewhere) and is
     * kept in the signature so callers can pass the profile kind through unchanged.
     */
    fun deterministicRoundItems(
        selected: List<WordCardCandidate>,
        distractorPool: List<WordCardCandidate>,
        progressById: Map<Long, WordProgressSnapshot>,
        weekKey: String,
        isKid: Boolean,
        partner: String = "en",
    ): List<GameRoundItem> {
        val partnerIsRu = partner.equals("ru", ignoreCase = true)
        val fallback = if (partnerIsRu) FALLBACK_RU else FALLBACK_EN
        val studyMode = if (partnerIsRu) DictionaryMode.TJ_RU else DictionaryMode.TJ_EN
        val base = WordGameEngine.makeRoundItems(
            selected = selected,
            allPool = distractorPool,
            fallbackDistractors = fallback,
            progressById = progressById,
            studyMode = studyMode,
        )
        return base.map { item ->
            val card = item.card
            val correctTarget = WordGameEngine.primaryTargetWord(card.preview).ifEmpty { card.headword.trim() }
            item.copy(
                choices = deterministicChoices(
                    cardId = card.entryId,
                    cardPos = card.pos?.code,
                    cardFrequency = card.frequency,
                    correctTarget = correctTarget,
                    pool = distractorPool,
                    fallback = fallback,
                    builtIn = fallback,
                ),
                tiles = deterministicTiles(item.buildTarget.ifEmpty { correctTarget }, weekKey, card.entryId),
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // §6 Challenge Code v1
    // ---------------------------------------------------------------------------------------------

    /** §6.4: first case-insensitive `TJ1(?:-[0-9A-Za-z]{1,4})+` match, or `null`. */
    fun extractCode(text: String?): String? {
        if (text.isNullOrEmpty()) return null
        return CHALLENGE_CODE_REGEX.find(text)?.value
    }

    /** Encodes a Challenge Code v1 (§6.1–§6.2). */
    fun encodeCode(data: ChallengeCodeData): String {
        val nameBytes = truncateNameBytes(data.name.orEmpty().trim(), NAME_MAX_BYTES)

        val bits = StringBuilder(92 + nameBytes.size * 8 + 8)
        putBits(bits, CODE_VERSION.toLong(), 4)
        putBits(bits, (data.weekIndex.coerceAtLeast(0) and 0xFFF).toLong(), 12)
        putBits(bits, data.mode.ordinal.toLong(), 2)
        putBits(bits, data.platform.ordinal.toLong(), 2)
        putBits(bits, (data.score.coerceIn(0, 1000) and 0x3FF).toLong(), 10)
        putBits(bits, (data.accuracy.coerceIn(0, 100) and 0x7F).toLong(), 7)
        putBits(bits, (data.streakDays and 0x1FF).toLong(), 9)
        putBits(bits, (data.avatarIndex.coerceIn(0, 11) and 0x1F).toLong(), 5)
        putBits(bits, (data.weeklyXp and 0x1FFF).toLong(), 13)
        putBits(bits, (data.senderTag and 0xFFFFFF).toLong(), 24)
        putBits(bits, nameBytes.size.toLong(), 4)
        for (byte in nameBytes) putBits(bits, (byte.toLong() and 0xFFL), 8)
        while (bits.length % 8 != 0) bits.append('0')

        val payload = ByteArray(bits.length / 8) { index -> bitStringByte(bits, index) }
        val crc = crc16CcittFalse(CRC_SALT.toByteArray(Charsets.US_ASCII) + payload)

        val data13 = payload + byteArrayOf((crc ushr 8).toByte(), crc.toByte())

        val codeBits = StringBuilder(data13.size * 8)
        for (byte in data13) putBits(codeBits, (byte.toLong() and 0xFFL), 8)
        while (codeBits.length % 5 != 0) codeBits.append('0')
        val characters = StringBuilder(codeBits.length / 5)
        var index = 0
        while (index < codeBits.length) {
            val value = parseBits(codeBits, index, 5)
            characters.append(CHECK_ALPHABET[value])
            index += 5
        }
        val groups = ArrayList<String>(characters.length / 4 + 1)
        index = 0
        while (index < characters.length) {
            val end = min(index + 4, characters.length)
            groups.add(characters.substring(index, end))
            index = end
        }
        return CODE_PREFIX + groups.joinToString("-")
    }

    /** Decodes and fully validates a Challenge Code v1 (§6.3). */
    fun decodeCode(text: String?): ChallengeCodeResult {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) return ChallengeCodeResult.Failure("empty")
        if (trimmed.length < CODE_PREFIX.length ||
            !trimmed.regionMatches(0, CODE_PREFIX, 0, CODE_PREFIX.length, ignoreCase = true)
        ) {
            return ChallengeCodeResult.Failure("prefix")
        }

        val body = StringBuilder(trimmed.length)
        for (index in CODE_PREFIX.length until trimmed.length) {
            val ch = trimmed[index]
            if (ch == '-' || ch == ' ') continue
            body.append(ch)
        }
        if (body.isEmpty()) return ChallengeCodeResult.Failure("length")

        val bitString = StringBuilder(body.length * 5)
        for (ch in body) {
            val value = checkAlphabetValue(ch) ?: return ChallengeCodeResult.Failure("alphabet")
            putBits(bitString, value.toLong(), 5)
        }
        val totalBits = bitString.length
        val byteCount = totalBits / 8
        val padBits = totalBits - byteCount * 8
        if (padBits > 0) {
            for (index in totalBits - padBits until totalBits) {
                if (bitString[index] != '0') return ChallengeCodeResult.Failure("pad")
            }
        }
        if (byteCount < 3) return ChallengeCodeResult.Failure("length")

        val data = ByteArray(byteCount) { index -> parseBits(bitString, index * 8, 8).toByte() }
        val payload = data.copyOfRange(0, byteCount - 2)
        val expectedCrc = ((data[byteCount - 2].toInt() and 0xFF) shl 8) or (data[byteCount - 1].toInt() and 0xFF)
        val actualCrc = crc16CcittFalse(CRC_SALT.toByteArray(Charsets.US_ASCII) + payload)
        if (actualCrc != expectedCrc) return ChallengeCodeResult.Failure("crc")

        val reader = BitReader(payload)
        val version = reader.read(4) ?: return ChallengeCodeResult.Failure("length")
        val weekIndex = reader.read(12) ?: return ChallengeCodeResult.Failure("length")
        val modeValue = reader.read(2) ?: return ChallengeCodeResult.Failure("length")
        val platformValue = reader.read(2) ?: return ChallengeCodeResult.Failure("length")
        val score = reader.read(10) ?: return ChallengeCodeResult.Failure("length")
        val accuracy = reader.read(7) ?: return ChallengeCodeResult.Failure("length")
        val streakDays = reader.read(9) ?: return ChallengeCodeResult.Failure("length")
        val avatarIndex = reader.read(5) ?: return ChallengeCodeResult.Failure("length")
        val weeklyXp = reader.read(13) ?: return ChallengeCodeResult.Failure("length")
        val senderTag = reader.read(24) ?: return ChallengeCodeResult.Failure("length")
        val nameLen = reader.read(4) ?: return ChallengeCodeResult.Failure("length")

        if (version != CODE_VERSION) return ChallengeCodeResult.Failure("version")
        if (nameLen > NAME_MAX_BYTES) return ChallengeCodeResult.Failure("namelen")
        if (score > 1000) return ChallengeCodeResult.Failure("score")
        if (accuracy > 100) return ChallengeCodeResult.Failure("accuracy")
        if (platformValue > 1) return ChallengeCodeResult.Failure("platform")
        if ((modeValue > 3) || (avatarIndex > 11)) return ChallengeCodeResult.Failure("range")
        if (reader.remainingBits < nameLen * 8) return ChallengeCodeResult.Failure("name")

        val nameBytes = ByteArray(nameLen) { (reader.read(8) ?: 0).toByte() }
        if (!reader.remainingBitsAreZero()) return ChallengeCodeResult.Failure("trailing")

        val name: String? = if (nameLen == 0) {
            ""
        } else {
            decodeUtf8Strict(nameBytes) ?: return ChallengeCodeResult.Failure("name")
        }

        val codeData = ChallengeCodeData(
            weekIndex = weekIndex,
            mode = ChallengeCodeMode.entries[modeValue],
            platform = ChallengeCodePlatform.entries[platformValue],
            score = score,
            accuracy = accuracy,
            streakDays = streakDays,
            avatarIndex = avatarIndex,
            weeklyXp = weeklyXp,
            senderTag = senderTag,
            name = name,
            version = version,
        )
        return ChallengeCodeResult.Success(codeData)
    }

    // ---------------------------------------------------------------------------------------------
    // §6 helpers
    // ---------------------------------------------------------------------------------------------

    private fun putBits(target: StringBuilder, value: Long, count: Int) {
        for (shift in count - 1 downTo 0) {
            target.append(if (((value ushr shift) and 1L) != 0L) '1' else '0')
        }
    }

    private fun parseBits(bits: CharSequence, start: Int, count: Int): Int {
        var value = 0
        for (index in start until start + count) value = (value shl 1) or (bits[index] - '0')
        return value
    }

    private fun bitStringByte(bits: CharSequence, byteIndex: Int): Byte =
        parseBits(bits, byteIndex * 8, 8).toByte()

    /** CRC-16/CCITT-FALSE: poly 0x1021, init 0xFFFF, no reflection, xorout 0 (§6.2). */
    private fun crc16CcittFalse(data: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in data) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc and 0xFFFF
    }

    private fun checkAlphabetValue(ch: Char): Int? {
        if (ch == 'O' || ch == 'o') return 0
        if (ch == 'I' || ch == 'i' || ch == 'L' || ch == 'l') return 1
        val upper = ch.uppercaseChar()
        val index = CHECK_ALPHABET.indexOf(upper)
        return if (index >= 0) index else null
    }

    /** Longest UTF-8 prefix of [text] that is at most [maxBytes] bytes, cut on a code-point boundary. */
    private fun truncateNameBytes(text: String, maxBytes: Int): ByteArray {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return bytes
        var end = maxBytes
        while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
        return bytes.copyOfRange(0, end)
    }

    private fun decodeUtf8Strict(bytes: ByteArray): String? {
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    /** MSB-first bit reader over a payload byte array. */
    private class BitReader(private val bytes: ByteArray) {
        private var position = 0

        val remainingBits: Int get() = bytes.size * 8 - position

        fun read(count: Int): Int? {
            if (remainingBits < count) return null
            var value = 0
            repeat(count) {
                val bit = (bytes[position ushr 3].toInt() ushr (7 - (position and 7))) and 1
                value = (value shl 1) or bit
                position++
            }
            return value
        }

        fun remainingBitsAreZero(): Boolean {
            while (remainingBits > 0) {
                if (read(1) != 0) return false
            }
            return true
        }
    }
}
