package com.shohlabs.langlearn.domain.model

/** Same UTF-8 analysis ceiling as Sentence Check; it is not an editing limit. */
internal object WritingStudioAnalysisBudget {
    const val MAX_UTF8_BYTES = 4_000

    fun admits(text: String): Boolean {
        // UTF-8 encoding uses at least as many bytes as UTF-16 code units.
        // A huge paste never allocates an equally huge temporary byte array.
        if (text.length > MAX_UTF8_BYTES) return false
        return text.toByteArray(Charsets.UTF_8).size <= MAX_UTF8_BYTES
    }
}
