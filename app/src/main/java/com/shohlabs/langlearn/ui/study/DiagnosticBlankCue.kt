package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.DiagnosticBlankSpec

private val cueSeparators = Regex("[^\\p{L}\\p{N}']+")

/** Render a full translated cue, with the same answer-reveal guard as the old field label. */
internal fun diagnosticBlankCue(blank: DiagnosticBlankSpec, appLanguage: String): String? {
    val rawCue = blank.localizedCue(appLanguage).takeIf { it.isNotBlank() } ?: return null
    if (blank.role != "vocab") return rawCue
    val cueWords = " " + rawCue.lowercase().replace(cueSeparators, " ").trim() + " "
    val revealsAnswer = blank.accepted.any { answer ->
        val normalized = answer.lowercase().replace(cueSeparators, " ").trim()
        normalized.isNotEmpty() && cueWords.contains(" $normalized ")
    }
    return rawCue.takeUnless { revealsAnswer }
}
