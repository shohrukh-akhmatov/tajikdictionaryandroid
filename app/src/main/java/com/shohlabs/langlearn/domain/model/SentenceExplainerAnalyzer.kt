package com.shohlabs.langlearn.domain.model

data class SentenceGrammarPattern(
    val title: String,
    val explanation: String,
    val topicId: String,
)

object SentenceExplainerAnalyzer {
    private val PUNCT_STRIP = Regex("^[\\p{Punct}«»“”\"'()]+|[\\p{Punct}«»“”\"'()]+$")
    private val PASSIVE_RE = Regex("\\b(am|is|are|was|were|be|been|being)\\s+([a-z]+(?:ed|en)|built|bought|written|spoken|taken|given|made|done|known|seen|told|found|sent|held|shown|kept|felt|left|put|set|cut|read)\\b", RegexOption.IGNORE_CASE)
    private val PERFECT_RE = Regex("\\b(have|has|had|'ve|'s|'d)\\s+(?:already\\s+|just\\s+|never\\s+|ever\\s+|recently\\s+|not\\s+)?(been|[a-z]+(?:ed|en)|written|spoken|taken|given|made|done|known|seen|told|found|begun|completed|finished)\\b", RegexOption.IGNORE_CASE)
    private val CONTINUOUS_RE = Regex("\\b(am|is|are|was|were|'m|'re|'s)\\s+(?:not\\s+)?[a-z]{3,}ing\\b", RegexOption.IGNORE_CASE)
    private val MODAL_RE = Regex("\\b(must|should|might|may|could|would|can|can't|cannot|ought to|have to|has to|had to|will)\\b", RegexOption.IGNORE_CASE)
    private val CONDITIONAL_RE = Regex("\\bif\\b.*\\b(would|will|'d|'ll|were|had)\\b", RegexOption.IGNORE_CASE)
    private val INVERSION_RE = Regex("^(seldom|rarely|never|hardly|scarcely|little|only\\s+then|not\\s+only)\\s+(have|has|had|do|does|did|can|could|will|would|is|are|was|were)\\b", RegexOption.IGNORE_CASE)
    private val RELATIVE_RE = Regex("\\b(who|which|whose|whom|where|that)\\s+[a-z]+", RegexOption.IGNORE_CASE)
    private val CONCESSION_RE = Regex("\\b(although|though|even though|despite|in spite of|however|whereas)\\b", RegexOption.IGNORE_CASE)

    fun detectPatterns(sentence: String): List<SentenceGrammarPattern> {
        val text = sentence.trim()
        if (text.isEmpty()) return emptyList()
        val found = ArrayList<SentenceGrammarPattern>()

        if (INVERSION_RE.containsMatchIn(text)) {
            found += SentenceGrammarPattern(
                title = "Negative / Emphatic Inversion",
                explanation = "Putting a negative adverbial first flips auxiliary + subject order for emphasis.",
                topicId = "C1-U01-T01",
            )
        }
        if (CONDITIONAL_RE.containsMatchIn(text)) {
            val isSecondOrThird = text.contains("would", ignoreCase = true) || text.contains("'d ", ignoreCase = true)
            found += SentenceGrammarPattern(
                title = if (isSecondOrThird) "Hypothetical Conditional (2nd / 3rd)" else "First Conditional",
                explanation = if (isSecondOrThird) "Hypothetical or unreal condition paired with 'would'." else "Real future condition using 'if' + present tense and 'will'.",
                topicId = if (isSecondOrThird) "B1-U04-T01" else "A2-U08-T02",
            )
        }
        if (PASSIVE_RE.containsMatchIn(text)) {
            found += SentenceGrammarPattern(
                title = "Passive Voice (be + V3)",
                explanation = "Focuses on the action or receiver rather than who performed it.",
                topicId = "A2-U10-T01",
            )
        }
        if (PERFECT_RE.containsMatchIn(text)) {
            found += SentenceGrammarPattern(
                title = "Perfect Aspect (have/had + V3)",
                explanation = "Connects an earlier action or experience with a later reference point.",
                topicId = "A2-U02-T01",
            )
        }
        if (CONTINUOUS_RE.containsMatchIn(text)) {
            found += SentenceGrammarPattern(
                title = "Continuous Aspect (be + -ing)",
                explanation = "Describes an ongoing, temporary, or in-progress action.",
                topicId = "A1-U05-T01",
            )
        }
        if (MODAL_RE.containsMatchIn(text)) {
            found += SentenceGrammarPattern(
                title = "Modal Verb / Stance",
                explanation = "Expresses ability, obligation, possibility, or advice before a base verb.",
                topicId = "A2-U04-T01",
            )
        }
        if (CONCESSION_RE.containsMatchIn(text)) {
            found += SentenceGrammarPattern(
                title = "Contrast & Concession",
                explanation = "Links two contrasting ideas; remember 'although' takes a clause while 'despite' takes a noun/V-ing.",
                topicId = "B1-U10-T01",
            )
        }
        if (RELATIVE_RE.containsMatchIn(text)) {
            found += SentenceGrammarPattern(
                title = "Relative Clause",
                explanation = "Adds defining or extra information about a noun using who/which/where/that.",
                topicId = "B1-U07-T01",
            )
        }

        return found
    }

    fun extractLookupTokens(sentence: String, maxTokens: Int = 10): List<String> {
        val stopWords = setOf(
            "the", "a", "an", "and", "or", "but", "in", "on", "at", "to", "for", "of",
            "is", "are", "was", "were", "am", "be", "been", "i", "you", "he", "she",
            "it", "we", "they", "my", "your", "his", "her", "its", "our", "their", "this", "that",
        )
        val rawWords = sentence.split(Regex("\\s+"))
            .map { it.replace(PUNCT_STRIP, "").trim() }
            .filter { it.length >= 2 }

        val result = LinkedHashSet<String>()
        // Include high-value 2-word expressions/collocations first when non-stop words pair cleanly.
        for (i in 0 until rawWords.size - 1) {
            val w1 = rawWords[i].lowercase()
            val w2 = rawWords[i + 1].lowercase()
            if (w1 !in stopWords && w2 !in stopWords && result.size < maxTokens) {
                result += "${rawWords[i]} ${rawWords[i + 1]}"
            }
        }
        for (w in rawWords) {
            if (result.size >= maxTokens) break
            if (w.lowercase() !in stopWords) {
                result += w
            }
        }
        return result.toList()
    }
}
