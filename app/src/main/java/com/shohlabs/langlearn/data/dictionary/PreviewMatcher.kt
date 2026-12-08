package com.shohlabs.langlearn.data.dictionary

/**
 * Disambiguates homograph entries when re-linking saved user data.
 *
 * A headword can appear several times with the same `(lang, headword)` but different senses
 * (`боз`, `дар`, `яд`, …). The stored preview text is the only sense signal the user rows carry,
 * so the candidate whose translation headwords overlap it most is the one the user saved.
 */
object PreviewMatcher {

    private val TOKEN = Regex("[\\p{L}\\p{N}]+")

    fun tokens(text: String): Set<String> =
        TOKEN.findAll(text.lowercase()).map { it.value }.filter { it.length > 1 }.toSet()

    /**
     * Index of the best candidate for [preview], or null when there is nothing to choose between
     * (no candidates, a single candidate, or a preview without usable tokens).
     */
    fun bestIndex(preview: String, candidateTexts: List<String>): Int? {
        if (candidateTexts.size <= 1) return candidateTexts.indices.firstOrNull()
        val wanted = tokens(preview)
        if (wanted.isEmpty()) return null
        var bestIndex = -1
        var bestScore = -1
        candidateTexts.forEachIndexed { index, text ->
            val score = tokens(text).count { it in wanted }
            if (score > bestScore) {
                bestScore = score
                bestIndex = index
            }
        }
        return if (bestIndex >= 0) bestIndex else null
    }
}
