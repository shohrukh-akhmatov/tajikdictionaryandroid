package com.shohlabs.langlearn.domain.model

import kotlinx.coroutines.withContext

object SentenceCheck {
    // Count punctuation runs once. Keep decimals, names and common titles intact.
    private val BOUNDARY_REGEX =
        Regex("(?i)(?<!\\bMr)(?<!\\bMs)(?<!\\bDr)(?<!\\bMrs)(?<!\\bProf)\\.(?!\\d)|[!?\n\r…。！？]+")
    private val LATIN_LETTER_REGEX = Regex("[a-zA-Z]")

    /** Cheap length guard prevents encoding arbitrarily large pasted input. */
    fun withinBudget(input: String): Boolean =
        input.length <= 4000 && input.toByteArray(Charsets.UTF_8).size <= 4000

    fun sentences(input: String): List<String> {
        // Retain the exact boundary punctuation. Adjacent terminators (?!, ...,
        // newline runs) are one boundary, not additional empty sentences.
        val endings = mutableListOf<Int>()
        BOUNDARY_REGEX.findAll(input).forEach { match ->
            val end = match.range.last + 1
            if (endings.lastOrNull() == match.range.first) endings[endings.lastIndex] = end
            else endings.add(end)
        }
        if (endings.lastOrNull() != input.length) endings.add(input.length)
        var start = 0
        return endings.mapNotNull { end ->
            val value = input.substring(start, end).trim()
            start = end
            value.takeIf { LATIN_LETTER_REGEX.containsMatchIn(it) }
        }
    }

    fun issues(sentence: String): List<WritingIssue> =
        WritingAnalyzer.analyze(text = sentence, targetWords = emptyList()).issues

    suspend fun issuesAsync(sentence: String): List<WritingIssue> =
        withContext(HarperGrammarBridge.grammarDispatcher) { issues(sentence) }
}
