package com.shohlabs.langlearn.domain.model

import kotlinx.coroutines.withContext

object SentenceCheck {
    // Count punctuation runs once. Keep decimals, names and common titles intact.
    private val BOUNDARY_REGEX =
        Regex("(?i)(?<!\\bMr)(?<!\\bMs)(?<!\\bDr)(?<!\\bMrs)(?<!\\bProf)\\.(?!\\d)|[!?\n\r…。！？]+")
    private val LATIN_LETTER_REGEX = Regex("[a-zA-Z]")

    fun sentences(input: String): List<String> =
        input.replace(BOUNDARY_REGEX, "\n")
            .split('\n')
            .map { it.trim() }
            .filter { LATIN_LETTER_REGEX.containsMatchIn(it) }

    fun issues(sentence: String): List<WritingIssue> =
        WritingAnalyzer.analyze(text = "$sentence.", targetWords = emptyList()).issues

    suspend fun issuesAsync(sentence: String): List<WritingIssue> =
        withContext(HarperGrammarBridge.grammarDispatcher) { issues(sentence) }
}
