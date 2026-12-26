package com.shohlabs.langlearn.domain.model

import kotlin.random.Random

enum class BotDifficulty(
    val label: String,
    val preferredLength: IntRange,
    private val baseMissChance: Double,
    private val baseDelayMs: Long,
    internal val frequencyDraws: Int,
) {
    EASY("Turtle · Easy", 4..7, 0.15, 2_100L, 12),
    MEDIUM("Fox · Medium", 5..9, 0.075, 1_400L, 6),
    HARD("Eagle · Hard", 6..11, 0.035, 900L, 3),
    EXPERT("Dragon · Expert", 7..12, 0.018, 800L, 3);

    /** A deliberate miss is possible after the opening moves, especially with scarce choices. */
    fun missChance(turn: Int, choices: Int): Double {
        if (choices <= 0) return 1.0
        if (turn < 3) return 0.0
        return baseMissChance + (if (choices < 8) 0.12 else 0.0) +
            minOf(0.10, maxOf(0, turn - 7) * 0.01)
    }

    fun delayMs(letters: Int, choices: Int, hesitation: Double): Long {
        require(hesitation in 0.0..1.0)
        val typing = 320L * letters.coerceAtLeast(0).toLong()
        val recall = (if (choices < 8) 1_600L else 0L) +
            kotlin.math.round(5_000.0 * hesitation * hesitation).toLong()
        return minOf(13_000L, baseDelayMs + typing + recall)
    }
}

data class BotTurn(val word: DuelLexiconEntry?, val delayMs: Long, val exhausted: Boolean)

/**
 * 100% offline Practice Bot backed by the same bundled [DuelWordEngine] lexicon (`en` & `ru`).
 * Respects required starting letter, minimum length, topic/exam filters, and never repeats a lemma.
 */
class OfflinePracticeBotEngine(
    private val engine: DuelWordEngine,
    private val random: Random = Random.Default,
) {
    fun pickOpeningWord(
        lang: String,
        difficulty: BotDifficulty = BotDifficulty.MEDIUM,
        topicFilter: String = "",
    ): DuelLexiconEntry? {
        val starterLetters = if (lang == "ru") {
            listOf("а", "б", "в", "г", "д", "к", "м", "н", "о", "п", "р", "с", "т")
        } else {
            listOf("a", "b", "c", "d", "e", "f", "g", "h", "l", "m", "n", "p", "r", "s", "t")
        }
        return selectPracticeBotOpening(
            starterLetters = starterLetters,
            firstIndex = random.nextInt(starterLetters.size),
            topicFilter = topicFilter,
            pick = { letter ->
                pickReply(
                    lang = lang,
                    requiredLetter = letter,
                    usedLemmaIds = emptySet(),
                    difficulty = difficulty,
                    minLength = 3,
                    topicFilter = topicFilter,
                )
            },
            additionalLetters = {
                engine.remainingCountByLetter(lang, emptySet(), 3, topicFilter)
                    .filterValues { count -> count > 0 }.keys
            },
            neutralFallback = { engine.allEntries(lang).firstOrNull { it.norm.length >= 3 } },
        )
    }

    fun pickReply(
        lang: String,
        requiredLetter: String,
        usedLemmaIds: Set<Long>,
        difficulty: BotDifficulty = BotDifficulty.MEDIUM,
        minLength: Int = 2,
        topicFilter: String = "",
    ): DuelLexiconEntry? {
        val candidates = engine.candidatesForLetter(
            lang = lang,
            startLetter = requiredLetter,
            usedLemmaIds = usedLemmaIds,
            minLength = minLength,
            topicFilter = topicFilter,
        )
        return choose(candidates, difficulty)
    }

    private fun choose(words: List<DuelLexiconEntry>, difficulty: BotDifficulty): DuelLexiconEntry? {
        if (words.isEmpty()) return null
        val length = random.nextInt(difficulty.preferredLength.first, difficulty.preferredLength.last + 1)
        val preferred = words.filter { kotlin.math.abs(it.norm.length - length) <= 1 }
        val pool = preferred.ifEmpty { words }
        // Same behavior as iOS: beginners favor familiar high-frequency words;
        // higher levels sample a wider range of legitimate alternatives.
        var best = pool[random.nextInt(pool.size)]
        repeat(difficulty.frequencyDraws - 1) {
            val candidate = pool[random.nextInt(pool.size)]
            if (candidate.frequency > best.frequency) best = candidate
        }
        return best
    }

    /** A null deliberate miss is distinct from actual legal-candidate exhaustion. */
    fun planTurn(
        lang: String,
        requiredLetter: String,
        usedLemmaIds: Set<Long>,
        difficulty: BotDifficulty,
        minLength: Int,
        topicFilter: String,
        turn: Int,
        recallRoll: Double = random.nextDouble(),
        hesitation: Double = random.nextDouble(),
    ): BotTurn {
        require(recallRoll in 0.0..1.0 && hesitation in 0.0..1.0)
        val candidates = engine.candidatesForLetter(lang, requiredLetter, usedLemmaIds, minLength, topicFilter)
        if (candidates.isEmpty() || recallRoll < difficulty.missChance(turn, candidates.size)) {
            return BotTurn(null, 6_000L + kotlin.math.round(6_000.0 * hesitation).toLong(), candidates.isEmpty())
        }
        var reply = choose(candidates, difficulty)
        if (difficulty == BotDifficulty.EXPERT) {
            val counts = engine.remainingCountByLetter(lang, usedLemmaIds, minLength, topicFilter)
            fun choicesAfter(entry: DuelLexiconEntry): Int {
                val count = (counts[entry.next] ?: 0) - (if (entry.start == entry.next) 1 else 0)
                // A dead end invokes the existing fallback-letter rule, not a
                // fabricated word or an automatic winning move.
                return if (count > 0) count else Int.MAX_VALUE
            }
            repeat(3) {
                val other = choose(candidates, difficulty)
                if (other != null && choicesAfter(other) < (reply?.let(::choicesAfter) ?: Int.MAX_VALUE)) reply = other
            }
        }
        return BotTurn(reply, difficulty.delayMs(reply?.norm?.length ?: 0, candidates.size, hesitation), false)
    }
}

/**
 * Validate the exact candidate from the current engine and preserve the
 * validator's canonical resolved next letter (which may legitimately use the
 * existing fallback rule). Never compare resolved next to the raw lexicon next.
 */
internal fun validatePlannedPracticeBotReply(
    engine: DuelWordEngine, lang: String, reply: DuelLexiconEntry, requiredLetter: String,
    usedLemmaIds: Set<Long>, minLength: Int, topicFilter: String,
    nextMinLength: Int = minLength,
): DuelValidationResult.Accepted? {
    if (reply.start != requiredLetter.lowercase() || engine.findById(lang, reply.id) != reply) return null
    val validated = (engine.validateLocalMove(lang, reply.norm, requiredLetter, usedLemmaIds, minLength, topicFilter, nextMinLength)
        as? DuelValidationResult.Accepted) ?: return null
    return validated.takeIf {
        !it.isInflectedForm && it.lemmaEntryId == reply.id && it.normWord == reply.norm
    }
}

internal fun hasSpecificDuelTopic(topicFilter: String): Boolean {
    val topic = topicFilter.trim().lowercase()
    return topic.isNotEmpty() && topic != "all"
}

internal fun <T : Any> selectPracticeBotOpening(
    starterLetters: List<String>,
    firstIndex: Int,
    topicFilter: String,
    pick: (String) -> T?,
    additionalLetters: () -> Set<String>,
    neutralFallback: () -> T?,
): T? {
    if (!hasSpecificDuelTopic(topicFilter)) return pick(starterLetters[firstIndex]) ?: neutralFallback()
    for (offset in starterLetters.indices) {
        val letter = starterLetters[(firstIndex + offset) % starterLetters.size]
        pick(letter)?.let { return it }
    }
    for (letter in additionalLetters()) {
        if (letter !in starterLetters) pick(letter)?.let { return it }
    }
    return null
}

internal fun localPracticePlayerDeadline(deadlineMs: Long, isMyTurn: Boolean, isBotThinking: Boolean): Long =
    if (isMyTurn && !isBotThinking) deadlineMs else 0L

internal fun localPracticeTurnDurationMs(format: String, timerPolicy: String, turnSeq: Int): Long = when {
    timerPolicy == "untimed" || chessBankMs(timerPolicy) != null -> 0L
    format == "escalating" && turnSeq >= 24 -> 15_000L
    format == "escalating" && turnSeq >= 12 -> 20_000L
    format == "three_lives" -> 35_000L
    timerPolicy == "per_turn_60s" -> 60_000L
    timerPolicy == "per_turn_45s" -> 45_000L
    timerPolicy == "per_turn_30s", CHESS_DUEL_POLICY -> 30_000L
    timerPolicy == "per_turn_20s" -> 20_000L
    timerPolicy == "per_turn_15s" -> 15_000L
    else -> 45_000L
}

internal fun duelTurnSeconds(timerPolicy: String): Int = when (timerPolicy) {
    "untimed" -> 0
    "per_turn_60s" -> 60
    "per_turn_45s", CHESS_DUEL_45_POLICY -> 45
    "per_turn_30s" -> 30
    "per_turn_20s" -> 20
    "per_turn_15s" -> 15
    else -> 45
}

internal fun canApplyLocalBotReply(expectedRound: Int, actualRound: Int, expectedTurn: Int, actualTurn: Int,
                                  isMyTurn: Boolean, isBotThinking: Boolean, ended: Boolean,
                                  samePlayerMove: Boolean = true): Boolean =
    expectedRound == actualRound && expectedTurn == actualTurn && !isMyTurn && isBotThinking && !ended && samePlayerMove

internal data class LocalBotMissOutcome(val remainingLives: Int, val retry: Boolean, val endReason: String?)
internal fun localBotMissOutcome(format: String, remainingLives: Int, exhausted: Boolean): LocalBotMissOutcome {
    if (exhausted) return LocalBotMissOutcome(remainingLives, false, "bot_out_of_words")
    if (format != "three_lives") return LocalBotMissOutcome(remainingLives, false, "bot_timeout")
    val left = (remainingLives.coerceAtLeast(0) - 1).coerceAtLeast(0)
    return LocalBotMissOutcome(left, left > 0, if (left > 0) null else "bot_timeout")
}
