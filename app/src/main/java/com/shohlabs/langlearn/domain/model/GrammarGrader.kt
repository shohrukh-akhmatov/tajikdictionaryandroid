package com.shohlabs.langlearn.domain.model

data class GrammarGradeResult(
    val isCorrect: Boolean,
    val feedback: String? = null,
    val expectedDisplay: String = "",
    val isSelfCheck: Boolean = false,
    val wordCount: Int = 0,
)

/**
 * Deterministic cross-platform grader for all 8 grammar item types (`spec/grammar_grader_vectors.json`).
 * Pure Kotlin — matches `GrammarGrader.swift` 1:1.
 */
object GrammarGrader {

    private val WHITESPACE_RE = Regex("\\s+")
    private val WORD_RE = Regex("\\S+")

    fun normalize(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.trim()) {
            val mapped = when (ch) {
                '\u2019', '\u2018', '\u02BB', '\u02BC', '`' -> '\''
                else -> ch
            }
            sb.append(mapped)
        }
        var end = sb.length
        while (end > 0) {
            val c = sb[end - 1]
            if (c == '.' || c == '!' || c == '?' || c.isWhitespace()) {
                end--
            } else {
                break
            }
        }
        val trimmed = sb.substring(0, end).trim()
        return WHITESPACE_RE.replace(trimmed, " ").lowercase()
    }

    // ORDER_WORDS has immutable authored tiles: spacing before comma or semicolon
    // is a presentation artefact, not a grammar error. Do not use this for typed answers.
    private fun attachOrderPunctuation(text: String): String =
        Regex("\\s+([,;])(?=\\s|$)").replace(text, "$1")

    fun renderOrderedTokens(tokens: List<String>, indices: List<Int>): String? {
        if (indices.any { it !in tokens.indices } || indices.distinct().size != indices.size) return null
        return attachOrderPunctuation(indices.joinToString(" ") { tokens[it] })
    }

    fun isCompleteOrder(item: GrammarItem, indices: List<Int>): Boolean =
        item.type == GrammarItemType.ORDER_WORDS && item.tokens.isNotEmpty() &&
            indices.size == item.tokens.size && renderOrderedTokens(item.tokens, indices) != null

    private fun normalizeOrderWords(text: String) = attachOrderPunctuation(normalize(text))

    fun grade(
        item: GrammarItem,
        textInput: String = "",
        blankInputs: List<String> = emptyList(),
        pairInputs: List<Pair<String, String>> = emptyList(),
    ): GrammarGradeResult = when (item.type) {
        GrammarItemType.MCQ -> {
            val expected = item.answer.orEmpty()
            val ok = expected.isNotEmpty() && normalize(textInput) == normalize(expected)
            val distractorMsg = if (!ok) {
                item.distractorFeedback.entries
                    .firstOrNull { normalize(it.key) == normalize(textInput) }
                    ?.value
            } else {
                null
            }
            GrammarGradeResult(
                isCorrect = ok,
                feedback = distractorMsg ?: item.feedback,
                expectedDisplay = expected,
            )
        }

        GrammarItemType.TRUE_FALSE -> {
            val expected = item.boolAnswer ?: false
            val norm = normalize(textInput)
            val parsed = when (norm) {
                "true", "t", "1", "yes" -> true
                "false", "f", "0", "no" -> false
                else -> null
            }
            GrammarGradeResult(
                isCorrect = parsed != null && parsed == expected,
                feedback = item.feedback,
                expectedDisplay = if (expected) "True" else "False",
            )
        }

        GrammarItemType.MATCH -> {
            val expectedPairs = item.pairs.map { normalize(it.first) to normalize(it.second) }.toSet()
            val actualPairs = pairInputs.map { normalize(it.first) to normalize(it.second) }.toSet()
            val ok = expectedPairs.isNotEmpty() &&
                pairInputs.size == item.pairs.size &&
                actualPairs == expectedPairs
            GrammarGradeResult(
                isCorrect = ok,
                feedback = item.feedback,
                expectedDisplay = item.pairs.joinToString(" · ") { "${it.first} → ${it.second}" },
            )
        }

        GrammarItemType.GAP_FILL -> {
            val expectedBlanks = item.blanks
            val ok = expectedBlanks.isNotEmpty() &&
                blankInputs.size == expectedBlanks.size &&
                expectedBlanks.indices.all { idx ->
                    val actual = normalize(blankInputs[idx])
                    expectedBlanks[idx].any { normalize(it) == actual }
                }
            GrammarGradeResult(
                isCorrect = ok,
                feedback = item.feedback,
                expectedDisplay = expectedBlanks.joinToString(" / ") { it.firstOrNull().orEmpty() },
            )
        }

        GrammarItemType.ORDER_WORDS -> {
            val actual = normalizeOrderWords(textInput)
            val commaUnavailable = item.tokens.isNotEmpty() && item.tokens.none { ',' in it }
            val ok = actual.isNotEmpty() && item.answers.any { answer ->
                val expected = normalizeOrderWords(answer)
                actual == expected || (commaUnavailable && ',' !in actual &&
                    actual == expected.replace(", ", " "))
            }
            GrammarGradeResult(isCorrect = ok, feedback = item.feedback,
                expectedDisplay = item.answers.firstOrNull().orEmpty())
        }

        GrammarItemType.TRANSFORM,
        GrammarItemType.ERROR_CORRECTION -> {
            val norm = normalize(textInput)
            val ok = norm.isNotEmpty() && item.answers.any { normalize(it) == norm }
            GrammarGradeResult(
                isCorrect = ok,
                feedback = item.feedback,
                expectedDisplay = item.answers.firstOrNull().orEmpty(),
            )
        }

        GrammarItemType.FREE_WRITE -> {
            val words = WORD_RE.findAll(textInput.trim()).count()
            val meetsMin = words >= item.minWords
            GrammarGradeResult(
                isCorrect = meetsMin,
                feedback = item.feedback,
                expectedDisplay = item.modelAnswers.firstOrNull().orEmpty(),
                isSelfCheck = true,
                wordCount = words,
            )
        }
    }

    /**
     * Builds a 3-tier progressive hint for any grammar item (Hint 1 free, Hint 2 structural/clue,
     * Hint 3 reveal). Never coin-gates answers.
     */
    fun hint(item: GrammarItem, tier: Int): String {
        val primaryAnswer = when (item.type) {
            GrammarItemType.MCQ -> item.answer.orEmpty()
            GrammarItemType.TRUE_FALSE -> if (item.boolAnswer == true) "True" else "False"
            GrammarItemType.MATCH -> item.pairs.firstOrNull()?.let { "${it.first} → ${it.second}" }.orEmpty()
            GrammarItemType.GAP_FILL -> item.blanks.joinToString(", ") { it.firstOrNull().orEmpty() }
            GrammarItemType.TRANSFORM,
            GrammarItemType.ORDER_WORDS,
            GrammarItemType.ERROR_CORRECTION -> item.answers.firstOrNull().orEmpty()
            GrammarItemType.FREE_WRITE -> item.modelAnswers.firstOrNull().orEmpty()
        }
        return when (tier.coerceIn(1, 3)) {
            1 -> when (item.type) {
                GrammarItemType.FREE_WRITE -> item.focus.takeIf { it.isNotEmpty() }
                    ?.joinToString(", ", prefix = "Try including: ")
                    ?: "Aim for at least ${item.minWords} words."
                GrammarItemType.ERROR_CORRECTION -> item.error?.let { "Check the word \"$it\"." }
                    ?: "Look closely at verb agreement or word order."
                GrammarItemType.ORDER_WORDS -> "Starts with: \"${primaryAnswer.split(' ').firstOrNull().orEmpty()}\""
                else -> {
                    val words = primaryAnswer.trim().split(WHITESPACE_RE).filter { it.isNotEmpty() }
                    val firstWord = words.firstOrNull().orEmpty()
                    val firstChar = firstWord.firstOrNull()?.toString().orEmpty()
                    if (firstChar.isNotEmpty()) {
                        "Starts with \"$firstChar…\" (${words.size} word${if (words.size == 1) "" else "s"})"
                    } else {
                        item.feedback ?: "Think about the rule in Meaning & Use."
                    }
                }
            }
            2 -> item.feedback?.takeIf { it.isNotBlank() }
                ?: "First word: \"${primaryAnswer.trim().split(WHITESPACE_RE).firstOrNull().orEmpty()}\""
            else -> primaryAnswer
        }
    }
}
