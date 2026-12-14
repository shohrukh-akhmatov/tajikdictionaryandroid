package com.shohlabs.langlearn.domain.model

import kotlin.random.Random

enum class BotDifficulty(val label: String, val thinkRangeMs: LongRange) {
    EASY("Easy", 1400L..2200L),
    MEDIUM("Medium", 950L..1650L),
    HARD("Hard", 650L..1250L),
}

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
        val letter = starterLetters[random.nextInt(starterLetters.size)]
        return pickReply(
            lang = lang,
            requiredLetter = letter,
            usedLemmaIds = emptySet(),
            difficulty = difficulty,
            minLength = 3,
            topicFilter = topicFilter,
        ) ?: engine.allEntries(lang).firstOrNull()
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
        if (candidates.isEmpty()) return null

        val sorted = candidates.sortedByDescending { it.frequency }
        val slice = when (difficulty) {
            BotDifficulty.EASY -> sorted.take(maxOf(1, (sorted.size * 0.35).toInt()))
            BotDifficulty.MEDIUM -> sorted.take(maxOf(1, (sorted.size * 0.70).toInt()))
            BotDifficulty.HARD -> sorted
        }
        val window = slice.take(minOf(slice.size, 24))
        return window[random.nextInt(window.size)]
    }
}
