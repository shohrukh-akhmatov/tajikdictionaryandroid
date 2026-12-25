package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.domain.model.GrammarItemType

/** Analysis only, not an edit/truncation limit. Matches the iOS grammar input budget. */
internal object GrammarExerciseAnalysisBudget {
    const val MAX_ANALYSIS_BYTES = 4_000
    const val MAX_DIAGNOSTIC_BYTES = MAX_ANALYSIS_BYTES + 10 // " [certain]" / " [guessed]"

    private fun consume(text: String, remaining: Int): Int? {
        // Bound encoding before allocating bytes; large pastes short-circuit.
        if (remaining < 0 || text.length > remaining) return null
        val bytes = text.toByteArray(Charsets.UTF_8).size
        return if (bytes <= remaining) remaining - bytes else null
    }

    fun fitsSubmitted(text: String): Boolean = consume(text, MAX_ANALYSIS_BYTES) != null
    fun fitsDiagnostic(text: String): Boolean = consume(text, MAX_DIAGNOSTIC_BYTES) != null

    fun fitsAnalysis(type: GrammarItemType, text: String, blanks: List<String>, matches: Map<String, String>): Boolean {
        var remaining = MAX_ANALYSIS_BYTES
        when (type) {
            GrammarItemType.GAP_FILL -> {
                // Include the exact persisted separator, before trim or normalization.
                for ((index, blank) in blanks.withIndex()) {
                    if (index > 0) remaining = consume(" | ", remaining) ?: return false
                    remaining = consume(blank, remaining) ?: return false
                }
            }
            GrammarItemType.MATCH -> {
                // Joining order is irrelevant to encoded length.
                for ((index, pair) in matches.entries.withIndex()) {
                    if (index > 0) remaining = consume("; ", remaining) ?: return false
                    remaining = consume(pair.key, remaining) ?: return false
                    remaining = consume(" -> ", remaining) ?: return false
                    remaining = consume(pair.value, remaining) ?: return false
                }
            }
            else -> return fitsSubmitted(text)
        }
        return true
    }

    fun diagnosticActualText(submitted: String, confidence: String?): String? {
        if (!fitsSubmitted(submitted)) return null
        if (confidence.isNullOrEmpty()) return submitted
        if (confidence !in setOf("certain", "unsure", "guessed")) return null
        val actual = "$submitted [$confidence]"
        return actual.takeIf(::fitsDiagnostic)
    }
}
