package com.shohlabs.langlearn.data.reader

import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.SearchMatchType
import com.shohlabs.langlearn.domain.model.SearchOutcome
import com.shohlabs.langlearn.domain.model.SearchResult

data class ReadingTranslationResult(
    val detail: EntryDetail,
    val summary: String,
)

object ReadingAssistance {
    // Search also returns prefix and fuzzy suggestions. Only translate exact words
    // or recognized inflections, so an unrelated suggestion never costs a tap.
    fun readingHit(outcome: SearchOutcome): SearchResult? {
        val key = TextNormalizer.searchKey(outcome.query)
        val exact = outcome.results.firstOrNull { TextNormalizer.searchKey(it.headword) == key }
        if (exact != null) return exact
        return if (outcome.matchType == SearchMatchType.STEM) outcome.results.firstOrNull() else null
    }

    suspend fun translate(
        dictionary: DictionaryRepository,
        query: String,
        mode: DictionaryMode,
    ): ReadingTranslationResult? {
        val modes = mutableListOf(mode)
        if (Language.ENGLISH !in mode.languages && query.any { it in 'A'..'Z' || it in 'a'..'z' }) {
            modes.add(if (mode.base == Language.UZBEK) DictionaryMode.UZ_EN else DictionaryMode.TJ_EN)
        }
        val initial = dictionary.search(query, mode, limit = 5)
        initial.suggestedMode?.let { if (it !in modes) modes.add(it) }
        for (candidate in modes) {
            val outcome = if (candidate == mode) initial else dictionary.search(query, candidate, limit = 5)
            val hit = readingHit(outcome) ?: continue
            val detail = dictionary.detail(hit.id, candidate) ?: continue
            val target = candidate.translationTarget(hit.language)
            val summary = detail.translations[target].orEmpty()
                .map { it.headword }
                .filter { it.isNotBlank() }
                .distinct()
                .take(4)
                .joinToString(", ")
            if (summary.isNotBlank()) return ReadingTranslationResult(detail, summary)
        }
        return null
    }

    /** Exactly the selected pair. Do not chase suggestedMode or supply an
     * unrelated translation merely because the other dictionary has a hit. */
    suspend fun translateInPair(
        dictionary: DictionaryRepository,
        query: String,
        mode: DictionaryMode,
        sourceLanguage: Language? = null,
    ): ReadingTranslationResult? = translateInPair(
        query, mode, sourceLanguage,
        search = { text, selected -> dictionary.search(text, selected, limit = 5) },
        detail = { id, selected -> dictionary.detail(id, selected) },
    )

    internal suspend fun translateInPair(
        query: String,
        mode: DictionaryMode,
        sourceLanguage: Language? = null,
        search: suspend (String, DictionaryMode) -> SearchOutcome,
        detail: suspend (Long, DictionaryMode) -> EntryDetail?,
    ): ReadingTranslationResult? {
        if (sourceLanguage != null && sourceLanguage !in mode.languages) return null
        val outcome = search(query, mode)
        val inPair = outcome.results.filter {
            it.language in mode.languages && (sourceLanguage == null || it.language == sourceLanguage)
        }
        val hit = readingHit(outcome.copy(results = inPair)) ?: return null
        val entry = detail(hit.id, mode) ?: return null
        if (entry.entry.id != hit.id || entry.entry.language != hit.language || entry.entry.headword != hit.headword) return null
        val target = mode.translationTarget(hit.language)
        val summary = entry.translations[target].orEmpty()
            .filter { it.language == target }
            .map { it.headword }
            .filter { it.isNotBlank() }
            .distinct()
            .take(4)
            .joinToString(", ")
        return summary.takeIf { it.isNotBlank() }?.let { ReadingTranslationResult(entry, it) }
    }
}
