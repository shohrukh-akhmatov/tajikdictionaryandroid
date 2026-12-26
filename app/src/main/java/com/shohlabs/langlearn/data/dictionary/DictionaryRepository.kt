package com.shohlabs.langlearn.data.dictionary

import android.database.Cursor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.shohlabs.langlearn.core.text.LanguageDetector
import com.shohlabs.langlearn.core.text.TajikTransliterator
import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.core.text.UzbekTransliterator
import com.shohlabs.langlearn.core.text.WordStemmer
import com.shohlabs.langlearn.domain.model.CollocationRecord
import com.shohlabs.langlearn.domain.model.DictionaryInfo
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Entry
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Example
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerDetail
import com.shohlabs.langlearn.domain.model.LexicalSense
import com.shohlabs.langlearn.domain.model.LexicalWarning
import com.shohlabs.langlearn.domain.model.LexiconStats
import com.shohlabs.langlearn.domain.model.PartOfSpeech
import com.shohlabs.langlearn.domain.model.PhrasalExpressionRecord
import com.shohlabs.langlearn.domain.model.SearchMatchType
import com.shohlabs.langlearn.domain.model.SearchOutcome
import com.shohlabs.langlearn.domain.model.SearchPhraseHit
import com.shohlabs.langlearn.domain.model.SearchResult
import com.shohlabs.langlearn.domain.model.TopicCount
import com.shohlabs.langlearn.domain.model.Translation
import com.shohlabs.langlearn.domain.model.WeeklyDeckCandidate
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordFamilyLink
import com.shohlabs.langlearn.domain.model.WordGameEngine
import java.time.LocalDate

internal object DictionarySearchBudget {
    const val MAX_UTF8_BYTES = 4_000
    fun admits(raw: String): Boolean = raw.length <= MAX_UTF8_BYTES &&
        raw.toByteArray(Charsets.UTF_8).size <= MAX_UTF8_BYTES

    /** Null means explicit rejection; null/empty input remains an ordinary empty query. */
    fun externalText(raw: CharSequence?): String? {
        if (raw == null) return ""
        if (raw.length > MAX_UTF8_BYTES) return null
        val text = raw.toString()
        return text.takeIf(::admits)?.trim()
    }
}

/**
 * One row of the curriculum CTE: the partner-frequency rank of the primary translation, whether this
 * Tajik entry is the primary concept for that rank, and its position in the full curriculum order.
 */
internal data class CurriculumMeta(
    val id: Long,
    val partnerRank: Int?,
    val isPrimaryConcept: Boolean,
    val curriculumRank: Int,
    val hasCloze: Boolean = false,
)

internal const val LEARNER_SENSE_ROWS_SQL = "SELECT id, order_seq, pos, cefr_level, def_en, grammar_pattern FROM senses WHERE entry_id = ? ORDER BY order_seq ASC"

/**
 * Read-side only qualification of one exact current package entry. Preview is
 * verified display metadata but not part of entry identity. This receipt is
 * process-local and cannot prove equivalence to any other package revision.
 */
internal class QualifiedDictionaryEntryProof private constructor(
    private val authority: Any,
    internal val pin: DictionaryDatabase.PackagePin,
    val entry: DictionaryIdentityEntry,
    val fingerprint: String,
    val previewTarget: Language,
    val preview: String,
    val partnerRelationCount: Int,
) {
    val packageSha256: String get() = pin.packageSha256
    internal fun belongsTo(expected: Any): Boolean = authority === expected

    companion object {
        internal fun issue(
            authority: Any,
            pin: DictionaryDatabase.PackagePin,
            rows: QualifiedEntryRows,
            previewTarget: Language,
        ) = QualifiedDictionaryEntryProof(
            authority, pin, rows.entry, rows.fingerprint,
            previewTarget, rows.preview, rows.partnerRelationCount,
        )
    }
}

// CAST text to raw bytes and validate original SQLite types, including nullable
// fields. LEFT JOIN preserves malformed orphan relations so qualification fails
// instead of silently omitting them. Rows are ordered by actual relation ID.
internal const val QUALIFIED_ENTRY_SQL = """
    SELECT e.id, CAST(e.lang AS BLOB), CAST(e.headword AS BLOB), CAST(e.pos AS BLOB),
           CASE WHEN typeof(e.id) = 'integer' AND typeof(e.lang) = 'text'
             AND typeof(e.headword) = 'text' AND typeof(e.pos) IN ('null','text')
             THEN 1 ELSE 0 END
    FROM entries e WHERE e.id = ?
"""
internal const val QUALIFIED_RELATIONS_SQL = """
    SELECT t.id, t.to_id, CAST(e.lang AS BLOB), CAST(e.headword AS BLOB),
           CAST(e.pos AS BLOB), t.position, CAST(t.note AS BLOB),
           CASE WHEN typeof(t.id) = 'integer' AND typeof(t.from_id) = 'integer'
             AND typeof(t.to_id) = 'integer' AND typeof(e.id) = 'integer'
             AND typeof(e.lang) = 'text' AND typeof(e.headword) = 'text'
             AND typeof(e.pos) IN ('null','text') AND typeof(t.position) = 'integer'
             AND typeof(t.note) IN ('null','text') THEN 1 ELSE 0 END
    FROM translations t LEFT JOIN entries e ON e.id = t.to_id
    WHERE t.from_id = ? ORDER BY t.id ASC
"""

internal data class QualifiedEntryRows(
    val entry: DictionaryIdentityEntry,
    val fingerprint: String,
    val preview: String,
    val partnerRelationCount: Int,
)

/** Actual row extraction used only after a package pin, testable with a synthetic SQLite fixture. */
internal fun readQualifiedEntryRows(
    database: android.database.sqlite.SQLiteDatabase,
    entryId: Long,
    previewTarget: Language,
): QualifiedEntryRows? {
    if (!DictionaryEntryFingerprint.validId(entryId)) return null
    // The shared package is UTF-8; other encodings would make raw CAST bytes
    // differ from the strict UTF-8 representation on the other platform.
    val utf8 = database.rawQuery("PRAGMA encoding", null).use { c ->
        c.moveToFirst() && c.getString(0) == "UTF-8" && !c.moveToNext()
    }
    if (!utf8) return null
    val entry = database.rawQuery(QUALIFIED_ENTRY_SQL, arrayOf(entryId.toString())).use { c ->
        if (!c.moveToFirst() || c.getInt(4) != 1) return null
        val lang = dictionaryIdentityText(c.getBlob(1)) ?: return null
        val headword = dictionaryIdentityText(c.getBlob(2)) ?: return null
        val pos = if (c.isNull(3)) null else {
            dictionaryIdentityText(c.getBlob(3)) ?: return null
        }
        val found = DictionaryIdentityEntry(c.getLong(0), lang, headword, pos)
        if (c.moveToNext()) return null
        found
    }
    if (entry.id != entryId || entry.lang == previewTarget.code) return null
    val relations = database.rawQuery(QUALIFIED_RELATIONS_SQL, arrayOf(entryId.toString())).use { c ->
        val result = ArrayList<DictionaryIdentityRelation>()
        while (c.moveToNext()) {
            if (c.getInt(7) != 1) return null
            val lang = dictionaryIdentityText(c.getBlob(2)) ?: return null
            val headword = dictionaryIdentityText(c.getBlob(3)) ?: return null
            val pos = if (c.isNull(4)) null else { dictionaryIdentityText(c.getBlob(4)) ?: return null }
            val note = if (c.isNull(6)) null else { dictionaryIdentityText(c.getBlob(6)) ?: return null }
            result.add(DictionaryIdentityRelation(
                c.getLong(0), c.getLong(1), lang, headword, pos, c.getLong(5), note,
            ))
        }
        result
    }
    val fingerprint = DictionaryEntryFingerprint.fingerprint(entry, relations) ?: return null
    val partnerCount = relations.count { it.lang == previewTarget.code }
    if (partnerCount == 0) return null
    val preview = database.rawQuery(
        "SELECT CAST(${DictionaryRepository.previewColumn("e", 4, fixedPartner = true)} AS BLOB) FROM entries e WHERE e.id = ?",
        arrayOf(previewTarget.code, entryId.toString()),
    ).use { c ->
        if (!c.moveToFirst() || c.isNull(0)) return null
        val found = dictionaryIdentityText(c.getBlob(0)) ?: return null
        if (c.moveToNext()) return null
        found
    }
    if (preview.none { it != ' ' && it !in '\u0009'..'\u000D' }) return null
    return QualifiedEntryRows(entry, fingerprint, preview, partnerCount)
}

/** Cache a successful observation (including real absence), never a failed open or SQL query. */
internal fun retryableDictionarySchemaProbe(probe: () -> Boolean): Lazy<Boolean> = lazy(probe)

/** Read-only access to the bundled dictionary. SQL follows docs/DATA_AND_SEARCH.md §4. */
class DictionaryRepository(
    private val db: DictionaryDatabase,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    private val qualifiedEntryAuthority = Any()

    private val hasV4Schema: Boolean by retryableDictionarySchemaProbe {
        db.get().rawQuery("PRAGMA table_info(entries)", null).use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == "stressed_headword") return@use true
            }
            false
        }
    }

    private val hasIpaExamCols: Boolean by retryableDictionarySchemaProbe {
        db.get().rawQuery("PRAGMA table_info(entries)", null).use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == "ipa") return@use true
            }
            false
        }
    }

    private val hasV5Schema: Boolean by retryableDictionarySchemaProbe {
        db.get().rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='senses'",
            null,
        ).use { it.moveToFirst() }
    }

    suspend fun search(rawQuery: String, mode: DictionaryMode, limit: Int = 50): SearchOutcome =
        withContext(io) {
            require(DictionarySearchBudget.admits(rawQuery)) { "Dictionary query exceeds supported limits" }
            val key = TextNormalizer.searchKey(rawQuery)
            if (key.isEmpty()) return@withContext SearchOutcome.Empty

            val rawCandidates = LanguageDetector.candidates(rawQuery)
            val candidates = if (Language.ENGLISH in rawCandidates) {
                rawCandidates + Language.UZBEK
            } else {
                rawCandidates
            }
            val languages = candidates intersect mode.languages
            
            // Schema v5 phrasal rows are NOT entries. An exact phrase
            // may coexist with genuine ordinary entries, but never fork a
            // base-entry ID into a synthetic phrase search row.
            val phraseHits = if (languages.isNotEmpty()) phraseExactAndInflectedSearch(key, languages, limit) else emptyList()
            if (phraseHits.any { it.matchedExactly }) {
                val ordinary = prefixSearch(key, languages, mode, limit)
                return@withContext SearchOutcome(
                    query = rawQuery,
                    results = ordinary,
                    searchedLanguages = languages,
                    suggestedMode = null,
                    matchType = SearchMatchType.DIRECT,
                    phraseHits = phraseHits,
                )
            }

            val primary = if (languages.isNotEmpty()) searchIn(key, rawQuery, languages, mode, limit) else null
            val primaryMerged = primary?.copy(phraseHits = phraseHits)
                ?: if (phraseHits.isNotEmpty()) SearchOutcome(rawQuery, emptyList(), languages, null,
                    SearchMatchType.DIRECT, phraseHits = phraseHits) else null

            // Cyrillic Uzbek query ("китоб", "ўзбек") -> canonical Latin Uzbek ("kitob", "ozbek") when Uzbek is active.
            if (Language.UZBEK in mode.languages && UzbekTransliterator.looksCyrillic(rawQuery)) {
                val uzLatin = TextNormalizer.searchKey(UzbekTransliterator.toLatin(rawQuery))
                if (uzLatin.isNotEmpty()) {
                    val uzHits = searchIn(uzLatin, rawQuery, setOf(Language.UZBEK), mode, limit)
                    if (uzHits.results.isNotEmpty() && (primaryMerged == null || primaryMerged.results.isEmpty())) {
                        return@withContext uzHits.copy(
                            matchType = SearchMatchType.TRANSLIT,
                            transliteratedQuery = UzbekTransliterator.toLatin(rawQuery),
                            phraseHits = phraseHits,
                        )
                    }
                    if (uzHits.results.isNotEmpty() && primaryMerged != null) {
                        val merged = (primaryMerged.results + uzHits.results).distinctBy { it.id }.take(limit)
                        return@withContext primaryMerged.copy(
                            results = merged,
                            searchedLanguages = primaryMerged.searchedLanguages + Language.UZBEK,
                        )
                    }
                }
            }

            // Latin-script Tajik ("salom", "kitob", "rahmat"): learners often lack a Tajik keyboard.
            val cyrillic = if (Language.TAJIK in mode.languages && TajikTransliterator.looksLatin(rawQuery)) {
                TajikTransliterator.fromLatin(rawQuery)
            } else {
                ""
            }
            val translitKey = TextNormalizer.searchKey(cyrillic)
            if (translitKey.isNotEmpty() && translitKey.none { it in 'a'..'z' }) {
                val tajik = searchIn(translitKey, rawQuery, setOf(Language.TAJIK), mode, limit)
                val tajikIsStrong = tajik.matchType != SearchMatchType.FUZZY && tajik.matchType != SearchMatchType.WORDS
                if (tajik.results.isNotEmpty() && (primaryMerged == null || primaryMerged.results.isEmpty())) {
                    return@withContext tajik.copy(
                        matchType = if (tajikIsStrong) SearchMatchType.TRANSLIT else tajik.matchType,
                        transliteratedQuery = cyrillic,
                        phraseHits = phraseHits,
                    )
                }
                if (tajik.results.isNotEmpty() && primaryMerged != null && primaryMerged.matchType == SearchMatchType.WORDS) {
                    // Word-by-word is the weakest fallback: only a direct/stem Tajik reading beats it, and
                    // the two lists are never mixed ("good morning" must not add Cyrillic "гоод…").
                    return@withContext if (tajikIsStrong) {
                        tajik.copy(matchType = SearchMatchType.TRANSLIT, transliteratedQuery = cyrillic, phraseHits = phraseHits)
                    } else {
                        primaryMerged
                    }
                }
                if (tajik.results.isNotEmpty() && primaryMerged != null) {
                    if (tajikIsStrong) {
                        // Ambiguous input like "man" (EN man / TJ ман): exact hits of both first.
                        val primaryExact = primaryMerged.results.filter { TextNormalizer.searchKey(it.headword) == key }
                        val tajikExact = tajik.results.filter { TextNormalizer.searchKey(it.headword) == translitKey }
                        val normalOrder = (primaryExact + tajikExact + primaryMerged.results + tajik.results)
                        val englishRoot = WordStemmer.englishConsonantIedRoot(rawQuery)
                        // Preserve any already-proven English lemma priority if
                        // an independent Tajik transliteration also matches.
                        val merged = englishRoot?.let {
                            prioritizeEnglishPastVerb(it, key, primaryMerged.results, normalOrder, limit)
                        } ?: normalOrder.distinctBy { it.id }.take(limit)
                        return@withContext primaryMerged.copy(
                            results = merged,
                            searchedLanguages = primaryMerged.searchedLanguages + Language.TAJIK,
                            transliteratedQuery = cyrillic,
                        )
                    }
                }
            }

            if (primaryMerged == null) {
                val suggestion = DictionaryMode.entries.firstOrNull { (candidates intersect it.languages).isNotEmpty() }
                return@withContext SearchOutcome(rawQuery, emptyList(), emptySet(), suggestion)
            }
            primaryMerged
        }

    private fun phraseExactAndInflectedSearch(
        key: String,
        languages: Set<Language>,
        limit: Int,
    ): List<SearchPhraseHit> {
        if (!hasV5Schema || Language.ENGLISH !in languages || !admitsPhrasalQuery(key, limit)) return emptyList()
        return runCatching {
            val database = db.get()
            // Strict UTF-8, matching the shared package and iOS exactText
            // contract. The selected BLOB casts never coerce malformed bytes
            // into a replacement-character spelling/definition.
            val utf8 = database.rawQuery("PRAGMA encoding", null).use { c ->
                c.moveToFirst() && c.getString(0) == "UTF-8" && !c.moveToNext()
            }
            if (!utf8) return@runCatching emptyList()
            database.rawQuery(englishPhrasalHitsSql(limit), englishPhrasalHitsArgs(key)).use { c ->
                c.mapRows {
                    if (getType(0) != Cursor.FIELD_TYPE_INTEGER ||
                        (1..3).any { getType(it) != Cursor.FIELD_TYPE_BLOB }) null
                    else {
                        val phrase = dictionaryIdentityText(getBlob(1))
                        val definition = dictionaryIdentityText(getBlob(2))
                        val storedKey = dictionaryIdentityText(getBlob(3))
                        if (phrase == null || definition == null || storedKey == null) null
                        else qualifyPhrasalHit(getLong(0), phrase, definition, storedKey, key)
                    }
                }.filterNotNull()
            }
        }.getOrDefault(emptyList())
    }

    /** Direct prefix → stem → typo fallback pipeline for one normalized [key] within [languages]. */
    private fun searchIn(
        key: String,
        rawQuery: String,
        languages: Set<Language>,
        mode: DictionaryMode,
        limit: Int,
    ): SearchOutcome = run {
            val direct = prefixSearch(key, languages, mode, limit)
            val hasExactDirect = direct.any { TextNormalizer.searchKey(it.headword) == key }
            // A published exact adjective (e.g. "tried") must not hide a
            // proven high-confidence English verb lemma ("try"). This is a
            // separate bounded indexed query, not fuzzy or unrestricted stems.
            val englishRoot = if (Language.ENGLISH in languages &&
                rawQuery.lowercase(java.util.Locale.ROOT) == key && limit > 0
            ) WordStemmer.englishConsonantIedRoot(rawQuery) else null
            if (englishRoot != null) {
                val roots = englishPastVerbMatches(englishRoot, mode, limit.coerceAtMost(8))
                val combined = prioritizeEnglishPastVerb(englishRoot, key, roots, direct, limit)
                if (combined != null) {
                    val relatedPhrases = if (hasExactDirect) {
                        phrasesContaining(key, languages, mode, excludingId = null, limit = 8)
                    } else emptyList()
                    return@run SearchOutcome(
                        rawQuery, combined, languages, null,
                        if (hasExactDirect) SearchMatchType.DIRECT else SearchMatchType.STEM,
                        phrases = relatedPhrases,
                    )
                }
            }
            if (direct.isNotEmpty() && hasExactDirect) {
                val relatedPhrases = if (' ' in key) {
                    emptyList()
                } else {
                    phrasesContaining(key, languages, mode, excludingId = null, limit = 8)
                }
                return@run SearchOutcome(
                    query = rawQuery,
                    results = direct,
                    searchedLanguages = languages,
                    suggestedMode = null,
                    matchType = SearchMatchType.DIRECT,
                    phrases = relatedPhrases,
                )
            }

            // Phase D4: multi-word all-tokens phrase match (any token order, izofat & stem tolerant)
            if (' ' in key) {
                val phraseHits = allTokensPhraseSearch(key, languages, mode, limit)
                if (phraseHits.isNotEmpty()) {
                    val phraseIds = phraseHits.map { it.id }.toHashSet()
                    val combined = (phraseHits + direct.filter { it.id !in phraseIds }).take(limit)
                    return@run SearchOutcome(rawQuery, combined, languages, null, SearchMatchType.DIRECT)
                }
            }

            // Phase 1 fallback 1: Tajik / Russian / English morphological stem hints (exact lemma match)
            // Also checked when `direct` only had longer prefix hits (e.g. "китобҳо" vs "китобхона").
            val stems = WordStemmer.candidateStems(key, languages)
                .filter { if (direct.isNotEmpty()) it.length >= 3 else true }
            if (stems.isNotEmpty()) {
                val stemResults = exactMatches(stems, languages, mode, limit)
                if (stemResults.isNotEmpty()) {
                    val stemIds = stemResults.map { it.id }.toHashSet()
                    val directIds = direct.map { it.id }.toHashSet()
                    val onlyLongPrefixHits = direct.isNotEmpty() && key.length >= 4 && direct.all {
                        TextNormalizer.searchKey(it.headword).length >= key.length + 2
                    }
                    val combined = if (direct.isEmpty() || onlyLongPrefixHits) {
                        (stemResults + direct.filter { it.id !in stemIds }).take(limit)
                    } else {
                        // Keep prefix hits ahead of stem hints; stem hits only fill remaining slots.
                        (direct + stemResults.filter { it.id !in directIds }).take(limit)
                    }
                    return@run SearchOutcome(
                        rawQuery, combined, languages, null,
                        if (direct.isEmpty()) SearchMatchType.STEM else SearchMatchType.DIRECT,
                    )
                }
            }
            if (direct.isNotEmpty()) {
                // If every prefix hit is a much longer word (4+ extra chars) and a 1-edit typo match exists
                // (e.g. "салам" vs prefix "саламандра" when user meant "салом"), surface the close typo match.
                val onlyLongPrefixHits = key.length >= 5 && direct.all {
                    TextNormalizer.searchKey(it.headword).length >= key.length + 4
                }
                if (onlyLongPrefixHits) {
                    val closeFuzzy = fuzzySearch(key, languages, mode, limit = 20, maxDistanceOverride = 1)
                    if (closeFuzzy.isNotEmpty()) {
                        val fuzzyIds = closeFuzzy.map { it.id }.toHashSet()
                        val combined = (closeFuzzy + direct.filter { it.id !in fuzzyIds }).take(limit)
                        return@run SearchOutcome(rawQuery, combined, languages, null, SearchMatchType.FUZZY)
                    }
                }
                return@run SearchOutcome(rawQuery, direct, languages, null, SearchMatchType.DIRECT)
            }

            // Phase 1 fallback 2: bounded edit-distance typo tolerance
            if (key.length >= 3) {
                val fuzzy = fuzzySearch(key, languages, mode, limit = 20)
                if (fuzzy.isNotEmpty()) {
                    return@run SearchOutcome(rawQuery, fuzzy, languages, null, SearchMatchType.FUZZY)
                }
            }

            // Fallback 3: a phrase that isn't an entry ("добрый день", "good morning") → look up each word.
            val wordResults = wordByWordSearch(key, languages, mode, limit)
            if (wordResults.isNotEmpty()) {
                return@run SearchOutcome(rawQuery, wordResults, languages, null, SearchMatchType.WORDS)
            }

            SearchOutcome(rawQuery, emptyList(), languages, suggestedMode = null)
        }

    private fun allTokensPhraseSearch(
        key: String,
        languages: Set<Language>,
        mode: DictionaryMode,
        limit: Int,
    ): List<SearchResult> {
        val tokenGroups = phraseTokenVariants(key, languages)
        if (tokenGroups.size < 2) return emptyList()
        val sql = allTokensPhraseSql(tokenGroups.map { it.size }, languages.size, limit, mode.base.code)
        val args = allTokensPhraseArgs(tokenGroups, languages, mode)
        return db.get().rawQuery(sql, args).use { c ->
            c.mapRows {
                SearchResult(
                    id = getLong(0),
                    language = Language.fromCode(getString(1)),
                    headword = getString(2),
                    pos = PartOfSpeech.fromCode(stringOrNull(3)),
                    preview = stringOrNull(4).orEmpty(),
                )
            }
        }
    }

    private fun phrasesContaining(
        token: String,
        languages: Set<Language>,
        mode: DictionaryMode,
        excludingId: Long?,
        limit: Int,
    ): List<SearchResult> {
        if (' ' in token || token.length < 2 || languages.isEmpty()) return emptyList()
        val sql = phrasesContainingSql(languages.size, excludingId != null, limit, mode.base.code)
        val args = phrasesContainingArgs(token, languages, mode, excludingId)
        return db.get().rawQuery(sql, args).use { c ->
            c.mapRows {
                SearchResult(
                    id = getLong(0),
                    language = Language.fromCode(getString(1)),
                    headword = getString(2),
                    pos = PartOfSpeech.fromCode(stringOrNull(3)),
                    preview = stringOrNull(4).orEmpty(),
                )
            }
        }
    }

    /**
     * Looks up each word of a multi-word [key] separately (exact form, then base form, then prefix),
     * keeping query word order so a phrase reads left to right. Mirrors iOS `wordByWordSearch`.
     */
    private fun wordByWordSearch(
        key: String,
        languages: Set<Language>,
        mode: DictionaryMode,
        limit: Int,
    ): List<SearchResult> {
        return wordByWord(
            key, languages, limit,
            exact = { keys, n -> exactMatches(keys, languages, mode, n) },
            prefix = { word, n -> prefixSearch(word, languages, mode, n) },
        )
    }

    private fun exactMatches(
        keys: List<String>,
        languages: Set<Language>,
        mode: DictionaryMode,
        limit: Int,
    ): List<SearchResult> {
        val sql = exactMatchesSql(keys.size, languages.size, limit, mode.base.code)
        val args = exactMatchesArgs(keys, languages, mode)

        return db.get().rawQuery(sql, args).use { c ->
            c.mapRows {
                SearchResult(
                    id = getLong(0),
                    language = Language.fromCode(getString(1)),
                    headword = getString(2),
                    pos = PartOfSpeech.fromCode(stringOrNull(3)),
                    preview = stringOrNull(4).orEmpty(),
                )
            }
        }
    }

    private fun englishPastVerbMatches(root: String, mode: DictionaryMode, limit: Int): List<SearchResult> =
        db.get().rawQuery(englishPastVerbMatchesSql(limit, mode.base.code), englishPastVerbMatchesArgs(root, mode)).use { c ->
            c.mapRows {
                SearchResult(
                    id = getLong(0),
                    language = Language.fromCode(getString(1)),
                    headword = getString(2),
                    pos = PartOfSpeech.fromCode(stringOrNull(3)),
                    preview = stringOrNull(4).orEmpty(),
                )
            }
        }

    private fun prefixSearch(
        key: String,
        languages: Set<Language>,
        mode: DictionaryMode,
        limit: Int,
    ): List<SearchResult> {
        val sql = prefixSearchSql(languages.size, limit, mode.base.code)
        val args = prefixSearchArgs(key, languages, mode)

        return db.get().rawQuery(sql, args).use { c ->
            c.mapRows {
                SearchResult(
                    id = getLong(0),
                    language = Language.fromCode(getString(1)),
                    headword = getString(2),
                    pos = PartOfSpeech.fromCode(stringOrNull(3)),
                    preview = stringOrNull(4).orEmpty(),
                )
            }
        }
    }

    private fun fuzzySearch(
        key: String,
        languages: Set<Language>,
        mode: DictionaryMode,
        limit: Int,
        maxDistanceOverride: Int? = null,
    ): List<SearchResult> {
        val maxDist = maxDistanceOverride ?: if (key.length >= 5) 2 else 1
        val minLen = (key.length - maxDist).coerceAtLeast(2)
        val maxLen = key.length + maxDist
        val sql = fuzzySearchSql(languages.size, minLen, maxLen, mode.base.code)
        val args = fuzzySearchArgs(languages, mode)

        data class Scored(val dist: Int, val freq: Int, val result: SearchResult)
        val scored = ArrayList<Scored>()
        db.get().rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val candidateKey = c.getString(4)
                val dist = WordStemmer.editDistance(key, candidateKey, maxDist)
                if (dist <= maxDist) {
                    scored += Scored(
                        dist = dist,
                        freq = c.getInt(5),
                        result = SearchResult(
                            id = c.getLong(0),
                            language = Language.fromCode(c.getString(1)),
                            headword = c.getString(2),
                            pos = PartOfSpeech.fromCode(c.stringOrNull(3)),
                            preview = c.stringOrNull(6).orEmpty(),
                        ),
                    )
                }
            }
        }
        return scored.sortedWith(compareBy<Scored> { it.dist }.thenByDescending { it.freq })
            .take(limit)
            .map { it.result }
    }

    private fun topicBaseLanguage(mode: DictionaryMode): Language {
        val base = mode.base
        if (base == Language.TAJIK) return base
        val count = db.get().rawQuery(
            "SELECT COUNT(*) FROM entries WHERE lang = ? AND topic IS NOT NULL AND topic != ''",
            arrayOf(base.code),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        return if (count > 0) base else Language.TAJIK
    }

    suspend fun topics(mode: DictionaryMode = DictionaryMode.TJ_EN): List<TopicCount> = withContext(io) {
        val lang = topicBaseLanguage(mode)
        db.get().rawQuery(
            """
            SELECT topic, COUNT(*) AS cnt FROM entries
            WHERE lang = ? AND topic IS NOT NULL AND topic != ''
            GROUP BY topic ORDER BY cnt DESC, topic ASC
            """.trimIndent(),
            arrayOf(lang.code),
        ).use { c -> c.mapRows { TopicCount(getString(0), getInt(1)) } }
    }

    suspend fun entriesByTopic(topic: String, mode: DictionaryMode): List<SearchResult> = withContext(io) {
        val lang = topicBaseLanguage(mode)
        db.get().rawQuery(
            """
            SELECT e.id, e.lang, e.headword, e.pos,
                   ${previewColumn("e", 4, fixedPartner = true, baseCode = mode.base.code)} AS preview
            FROM entries e
            WHERE e.lang = ? AND e.topic = ?
            ORDER BY e.frequency DESC, e.headword ASC
            LIMIT 500
            """.trimIndent(),
            arrayOf(mode.partner.code, lang.code, topic),
        ).use { c ->
            c.mapRows {
                SearchResult(
                    id = getLong(0),
                    language = Language.fromCode(getString(1)),
                    headword = getString(2),
                    pos = PartOfSpeech.fromCode(stringOrNull(3)),
                    preview = stringOrNull(4).orEmpty(),
                )
            }
        }
    }

    suspend fun entry(id: Long): Entry? = withContext(io) {
        val sql = when {
            hasIpaExamCols -> "SELECT id, lang, headword, pos, frequency, topic, stressed_headword, cefr_level, ipa, exam_tag FROM entries WHERE id = ?"
            hasV4Schema -> "SELECT id, lang, headword, pos, frequency, topic, stressed_headword, cefr_level FROM entries WHERE id = ?"
            else -> "SELECT id, lang, headword, pos, frequency, topic FROM entries WHERE id = ?"
        }
        db.get().rawQuery(sql, arrayOf(id.toString())).use { c -> c.mapRows { toEntry() }.firstOrNull() }
    }

    suspend fun detail(id: Long, mode: DictionaryMode = DictionaryMode.TJ_RU): EntryDetail? = withContext(io) {
        val entry = entry(id) ?: return@withContext null
        val translations = db.get().rawQuery(
            """
            SELECT t2.id, t2.lang, t2.headword, t2.pos, t.note, t.position
            FROM translations t JOIN entries t2 ON t2.id = t.to_id
            WHERE t.from_id = ? ORDER BY t.position, t2.lang
            """.trimIndent(),
            arrayOf(id.toString()),
        ).use { c ->
            c.mapRows {
                Translation(
                    entryId = getLong(0),
                    language = Language.fromCode(getString(1)),
                    headword = getString(2),
                    pos = PartOfSpeech.fromCode(stringOrNull(3)),
                    note = stringOrNull(4),
                    position = getInt(5),
                )
            }
        }
        val exSql = if (hasV4Schema) {
            "SELECT tg, ru, en, uz FROM examples WHERE entry_id = ?"
        } else {
            "SELECT tg, ru, en FROM examples WHERE entry_id = ?"
        }
        var examples = db.get().rawQuery(exSql, arrayOf(id.toString())).use { c ->
            c.mapRows {
                Example(
                    tg = getString(0),
                    ru = stringOrNull(1),
                    en = stringOrNull(2),
                    uz = if (columnCount > 3) stringOrNull(3) else null,
                )
            }
        }

        // Reverse-direction entries (RU/EN/UZ) link examples via their primary Tajik translation.
        if (examples.isEmpty() && entry.language != Language.TAJIK) {
            val primaryTgId = translations.firstOrNull { it.language == Language.TAJIK }?.entryId
            if (primaryTgId != null) {
                examples = db.get().rawQuery("$exSql LIMIT 3", arrayOf(primaryTgId.toString())).use { c ->
                    c.mapRows {
                        Example(
                            tg = getString(0),
                            ru = stringOrNull(1),
                            en = stringOrNull(2),
                            uz = if (columnCount > 3) stringOrNull(3) else null,
                        )
                    }
                }
            }
        }

        val entryKey = TextNormalizer.searchKey(entry.headword)
        val previewPartner = mode.translationTarget(entry.language).code

        val homographs = if (entryKey.isNotEmpty()) {
            db.get().rawQuery(
                """
                SELECT e2.id, e2.lang, e2.headword, e2.pos,
                       ${previewColumn("e2", 3, fixedPartner = true)} AS preview
                FROM entries e2
                WHERE e2.lang = ? AND e2.search_key = ? AND e2.id != ?
                ORDER BY e2.frequency DESC, e2.id ASC
                LIMIT 6
                """.trimIndent(),
                arrayOf(previewPartner, entry.language.code, entryKey, id.toString()),
            ).use { c ->
                c.mapRows {
                    SearchResult(
                        id = getLong(0),
                        language = Language.fromCode(getString(1)),
                        headword = getString(2),
                        pos = PartOfSpeech.fromCode(stringOrNull(3)),
                        preview = stringOrNull(4).orEmpty(),
                    )
                }
            }
        } else emptyList()

        val synonyms = db.get().rawQuery(
            """
            SELECT e2.id, e2.lang, e2.headword, e2.pos,
                   ${previewColumn("e2", 2, fixedPartner = true)} AS preview,
                   COUNT(*) AS shared
            FROM translations t1
            JOIN translations t_rev ON t_rev.from_id = t1.to_id
            JOIN entries e2 ON e2.id = t_rev.to_id
            WHERE t1.from_id = ? AND e2.lang = ? AND e2.id != ? AND e2.search_key != ?
            GROUP BY e2.id
            ORDER BY shared DESC, e2.frequency DESC
            LIMIT 8
            """.trimIndent(),
            arrayOf(previewPartner, id.toString(), entry.language.code, id.toString(), entryKey),
        ).use { c ->
            c.mapRows {
                SearchResult(
                    id = getLong(0),
                    language = Language.fromCode(getString(1)),
                    headword = getString(2),
                    pos = PartOfSpeech.fromCode(stringOrNull(3)),
                    preview = stringOrNull(4).orEmpty(),
                )
            }
        }

        val synonymIds = synonyms.map { it.id }.toHashSet()
        val homographIds = homographs.map { it.id }.toHashSet()
        val rootKey = when {
            entryKey.length >= 6 -> entryKey.dropLast(1)
            else -> entryKey
        }
        val relatedWords = if (rootKey.length >= 3) {
            db.get().rawQuery(
                """
                SELECT e2.id, e2.lang, e2.headword, e2.pos,
                       ${previewColumn("e2", 2, fixedPartner = true)} AS preview
                FROM entries e2
                WHERE e2.lang = ?
                  AND e2.search_key >= ?
                  AND e2.search_key < ? || char(65535)
                  AND e2.id != ?
                ORDER BY e2.frequency DESC, length(e2.headword) ASC
                LIMIT 12
                """.trimIndent(),
                arrayOf(previewPartner, entry.language.code, rootKey, rootKey, id.toString()),
            ).use { c ->
                c.mapRows {
                    SearchResult(
                        id = getLong(0),
                        language = Language.fromCode(getString(1)),
                        headword = getString(2),
                        pos = PartOfSpeech.fromCode(stringOrNull(3)),
                        preview = stringOrNull(4).orEmpty(),
                    )
                }
            }.filter { it.id !in synonymIds && it.id !in homographIds }.take(8)
        } else emptyList()

        val phrases = if (' ' in entryKey) {
            emptyList()
        } else {
            phrasesContaining(entryKey, setOf(entry.language), mode, excludingId = id, limit = 8)
        }

        val learnerDetail = fetchLearnerDetail(id, mode.base)

        EntryDetail(
            entry = entry,
            translations = translations.groupBy { it.language },
            examples = examples,
            homographs = homographs,
            synonyms = synonyms,
            relatedWords = relatedWords,
            phrases = phrases,
            learnerDetail = learnerDetail,
        )
    }

    private fun fetchLearnerDetail(entryId: Long, baseLang: Language): LearnerDetail? {
        if (!hasV5Schema) return null
        return runCatching {
            val database = db.get()
            val senses = database.rawQuery(
                LEARNER_SENSE_ROWS_SQL,
                arrayOf(entryId.toString()),
            ).use { c ->
                c.mapRows {
                    val sId = getLong(0)
                    val glosses = mutableMapOf<String, String>()
                    database.rawQuery(
                        "SELECT lang, gloss FROM sense_translations WHERE sense_id = ?",
                        arrayOf(sId.toString()),
                    ).use { gc ->
                        while (gc.moveToNext()) {
                            glosses[gc.getString(0)] = gc.getString(1)
                        }
                    }
                    val exampleEn = database.rawQuery(
                        "SELECT en_text FROM sense_examples WHERE sense_id = ? AND en_text IS NOT NULL LIMIT 1",
                        arrayOf(sId.toString()),
                    ).use { xc -> if (xc.moveToFirst()) xc.stringOrNull(0) else null }
                    LexicalSense(
                        id = sId,
                        order = getInt(1),
                        pos = stringOrNull(2),
                        cefrLevel = stringOrNull(3),
                        defEn = stringOrNull(4),
                        grammarPattern = stringOrNull(5),
                        glosses = glosses,
                        exampleEn = exampleEn,
                    )
                }
            }

            val collocations = database.rawQuery(
                "SELECT id, pattern_type, phrase, gloss_tg, gloss_ru, gloss_uz, example_en FROM collocations WHERE entry_id = ? LIMIT 8",
                arrayOf(entryId.toString()),
            ).use { c ->
                c.mapRows {
                    CollocationRecord(
                        id = getLong(0),
                        patternType = getString(1),
                        phrase = getString(2),
                        glossTg = stringOrNull(3),
                        glossRu = stringOrNull(4),
                        glossUz = stringOrNull(5),
                        exampleEn = stringOrNull(6),
                    )
                }
            }

            val phrasals = database.rawQuery(
                "SELECT id, phrase, pos, def_en, gloss_tg, gloss_ru, gloss_uz, example_en, cefr_level FROM phrasal_expressions WHERE base_entry_id = ? LIMIT 8",
                arrayOf(entryId.toString()),
            ).use { c ->
                c.mapRows {
                    PhrasalExpressionRecord(
                        id = getLong(0),
                        phrase = getString(1),
                        pos = stringOrNull(2),
                        defEn = stringOrNull(3),
                        glossTg = stringOrNull(4),
                        glossRu = stringOrNull(5),
                        glossUz = stringOrNull(6),
                        exampleEn = stringOrNull(7),
                        cefrLevel = stringOrNull(8),
                    )
                }
            }

            val family = database.rawQuery(
                "SELECT root_lemma, entry_id, headword, pos, cefr_level FROM word_families WHERE family_id IN (SELECT family_id FROM word_families WHERE entry_id = ?) ORDER BY headword ASC LIMIT 12",
                arrayOf(entryId.toString()),
            ).use { c ->
                c.mapRows {
                    val eid = if (isNull(1)) null else getLong(1).takeIf { it > 0L }
                    WordFamilyLink(
                        rootLemma = getString(0),
                        entryId = eid,
                        headword = getString(2),
                        pos = getString(3),
                        cefrLevel = stringOrNull(4),
                    )
                }
            }

            val warnings = database.rawQuery(
                "SELECT id, target_l1, warning_type, title, explanation FROM lexical_warnings WHERE entry_id = ? AND target_l1 = ? LIMIT 4",
                arrayOf(entryId.toString(), baseLang.code),
            ).use { c ->
                c.mapRows {
                    LexicalWarning(
                        id = getLong(0),
                        targetL1 = getString(1),
                        warningType = getString(2),
                        title = getString(3),
                        explanation = getString(4),
                    )
                }
            }

            if (senses.isEmpty() && collocations.isEmpty() && phrasals.isEmpty() && family.isEmpty() && warnings.isEmpty()) {
                null
            } else {
                LearnerDetail(
                    senses = senses,
                    collocations = collocations,
                    phrasalExpressions = phrasals,
                    wordFamily = family,
                    warnings = warnings,
                )
            }
        }.getOrNull()
    }

    /** Deterministic, offline word of the day — identical algorithm on iOS (§4.4). */
    suspend fun wordOfTheDay(date: LocalDate = LocalDate.now()): Entry? = withContext(io) {
        val count = db.get().rawQuery(
            "SELECT COUNT(*) FROM entries WHERE lang = 'tg' AND frequency >= 50", null,
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        if (count == 0L) return@withContext null
        val offset = Math.floorMod(date.toEpochDay(), count)
        db.get().rawQuery(
            """
            SELECT id, lang, headword, pos, frequency, topic FROM entries
            WHERE lang = 'tg' AND frequency >= 50 ORDER BY id LIMIT 1 OFFSET ?
            """.trimIndent(),
            arrayOf(offset.toString()),
        ).use { c -> c.mapRows { toEntry() }.firstOrNull() }
    }

    /**
     * Deterministic Word of the Day drawn from the curated illustrated Tajik pool so Today's
     * featured card always has a bespoke illustration. Falls back to [wordOfTheDay] if none matches.
     */
    suspend fun illustratedWordOfTheDay(
        imageCatalog: WordImageCatalog,
        date: LocalDate = LocalDate.now(),
    ): Entry? = withContext(io) {
        val pool = imageCatalog.dailyPool
        if (pool.isNotEmpty()) {
            val start = Math.floorMod(date.toEpochDay(), pool.size.toLong()).toInt()
            for (step in 0 until minOf(pool.size, 8)) {
                val headword = pool[(start + step) % pool.size]
                val found = exactIllustratedTajikEntry(headword)
                if (found != null) return@withContext found
            }
        }
        wordOfTheDay(date)
    }

    /** Strict Home-only selection. Unlike widget selection, it cannot return an unpictured entry. */
    internal suspend fun <Picture : Any> picturedHomeWordOfTheDay(
        imageCatalog: WordImageCatalog,
        date: LocalDate,
        loadPicture: suspend (String) -> Picture?,
    ): PicturedDailyWord<Entry, Picture>? = withContext(io) {
        selectPicturedDailyWord(
            pool = imageCatalog.dailyPool,
            date = date,
            lookupWord = ::exactIllustratedTajikEntry,
            imageKeyFor = { entry -> imageCatalog.imageKeyFor(entry.language, entry.headword) },
            loadPicture = loadPicture,
        )
    }

    private fun exactIllustratedTajikEntry(headword: String): Entry? = db.get().rawQuery(
        """
        SELECT id, lang, headword, pos, frequency, topic FROM entries
        WHERE lang = 'tg' AND lower(headword) = lower(?)
        ORDER BY (pos = 'n') DESC, frequency DESC, id ASC
        LIMIT 1
        """.trimIndent(),
        arrayOf(headword),
    ).use { c -> c.mapRows { toEntry() }.firstOrNull() }

    /**
     * Curated illustrated candidates in [mode]'s base language, ordered by curriculum rank.
     * Powers the Illustrated flashcards deck.
     */
    suspend fun illustratedCandidates(
        mode: DictionaryMode,
        imageCatalog: WordImageCatalog,
        limit: Int = 450,
    ): List<WordCardCandidate> {
        val headwords = withContext(io) {
            imageCatalog.headwordsFor(mode.base).map { it.lowercase() }.distinct()
        }
        if (headwords.isEmpty()) return emptyList()

        val bestIdByHeadword = LinkedHashMap<String, Long>(headwords.size)
        withContext(io) {
            for (chunkStart in headwords.indices step DETAIL_CHUNK_SIZE) {
                val chunk = headwords.subList(chunkStart, minOf(chunkStart + DETAIL_CHUNK_SIZE, headwords.size))
                val placeholders = List(chunk.size) { "?" }.joinToString(",")
                db.get().rawQuery(
                    """
                    SELECT id, lower(headword) FROM entries
                    WHERE lang = ? AND lower(headword) IN ($placeholders)
                    ORDER BY (pos = 'n') DESC, frequency DESC, id ASC
                    """.trimIndent(),
                    arrayOf(mode.base.code) + chunk.toTypedArray(),
                ).use { c ->
                    while (c.moveToNext()) {
                        val hw = c.getString(1)
                        if (hw !in bestIdByHeadword) {
                            bestIdByHeadword[hw] = c.getLong(0)
                        }
                    }
                }
            }
        }
        val ids = bestIdByHeadword.values.toList()
        if (ids.isEmpty()) return emptyList()
        return learningCandidates(forEntryIds = ids, mode = mode).take(limit)
    }

    /** Short translation preview for an entry (used by Word of the Day, history, favorites). */
    suspend fun preview(id: Long, mode: DictionaryMode): String = withContext(io) {
        db.get().rawQuery(
            "SELECT ${previewColumn("e", 4, baseCode = mode.base.code)} FROM entries e WHERE e.id = ?",
            arrayOf(mode.partner.code, id.toString()),
        ).use { c -> if (c.moveToFirst()) c.stringOrNull(0).orEmpty() else "" }
    }

    /**
     * Opt-in background identity lookup for a newly rendered, exact entry ID.
     * It never searches, ranks, relinks or resolves an older stored numeric ID.
     * The actual immutable opened package is pinned before and after the query.
     * No production save/learning route is activated by this prerequisite.
     */
    internal suspend fun qualifyCurrentEntry(
        entryId: Long,
        previewTarget: Language,
    ): QualifiedDictionaryEntryProof? = withContext(io) {
        if (!DictionaryEntryFingerprint.validId(entryId)) return@withContext null
        val pin = db.immutablePackagePin() ?: return@withContext null
        try {
            if (!db.isCurrentPackagePin(pin)) return@withContext null
            val rows = readQualifiedEntryRows(pin.database, entryId, previewTarget) ?: return@withContext null
            if (!db.isCurrentPackagePin(pin)) return@withContext null
            QualifiedDictionaryEntryProof.issue(qualifiedEntryAuthority, pin, rows, previewTarget)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    /** Background metadata/handle recheck, never a repeated byte digest or remapping. */
    internal suspend fun isCurrentQualifiedEntry(proof: QualifiedDictionaryEntryProof): Boolean =
        withContext(io) { proof.belongsTo(qualifiedEntryAuthority) && db.isCurrentPackagePin(proof.pin) }

    suspend fun info(): DictionaryInfo = withContext(io) {
        val meta = db.get().rawQuery("SELECT key, value FROM metadata", null).use { c ->
            c.mapRows { getString(0) to getString(1) }.toMap()
        }
        DictionaryInfo(meta["data_version"].orEmpty(), meta["stats"].orEmpty())
    }

    /**
     * Resolves the current entry ID for `(lang, headword)` after a `dictionary.sqlite` update.
     * Lookup order:
     *  1. Exact case-insensitive `(lang, headword)` match (highest frequency first).
     *  2. Normalized `(lang, search_key)` match.
     *  3. Modern post-1998 Tajik orthography fallback for pre-1998 Soviet Tajik headwords (`ц, щ, ы, ь`).
     */
    suspend fun resolveEntryId(lang: String, headword: String): Long? =
        resolveEntryId(lang, headword, preview = null)

    /**
     * Preview-aware resolution used when re-linking saved user data.
     *
     * A headword can be a homograph (same `(lang, headword)`, different senses — e.g. `боз`, `дар`,
     * `яд`). The stored preview disambiguates: the candidate whose translations overlap it most
     * wins, so a favourite never jumps to a different homograph after a dictionary update.
     */
    suspend fun resolveEntryId(lang: String, headword: String, preview: String?): Long? = withContext(io) {
        val trimmed = headword.trim()
        if (trimmed.isEmpty()) return@withContext null

        if (!preview.isNullOrBlank()) {
            chooseByPreview(lang, trimmed, preview)?.let { return@withContext it }
        }
        queryIdByHeadwordOrKey(lang, trimmed)?.let { return@withContext it }

        if (lang == Language.TAJIK.code && containsSovietTajikChars(trimmed)) {
            val modernized = modernizeSovietTajik(trimmed)
            if (modernized.isNotEmpty() && !modernized.equals(trimmed, ignoreCase = true)) {
                if (!preview.isNullOrBlank()) {
                    chooseByPreview(lang, modernized, preview)?.let { return@withContext it }
                }
                queryIdByHeadwordOrKey(lang, modernized)?.let { return@withContext it }
            }
        }
        null
    }

    /** Picks the homograph whose translation headwords best overlap [preview]. */
    private fun chooseByPreview(lang: String, headword: String, preview: String): Long? {
        val ids = ArrayList<Long>()
        db.get().rawQuery(
            "SELECT id FROM entries WHERE lang = ? AND LOWER(headword) = LOWER(?) ORDER BY frequency DESC, id ASC",
            arrayOf(lang, headword),
        ).use { c -> while (c.moveToNext()) ids.add(c.getLong(0)) }
        if (ids.isEmpty()) return null
        if (ids.size == 1) return ids.first()

        val texts = ids.map { translationHeadwords(it) }
        val index = PreviewMatcher.bestIndex(preview, texts) ?: return ids.first()
        return ids[index]
    }

    private fun translationHeadwords(entryId: Long): String {
        val sb = StringBuilder()
        db.get().rawQuery(
            "SELECT t2.headword FROM translations t JOIN entries t2 ON t2.id = t.to_id " +
                "WHERE t.from_id = ? ORDER BY t.position",
            arrayOf(entryId.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                if (sb.isNotEmpty()) sb.append("; ")
                sb.append(c.getString(0))
            }
        }
        return sb.toString()
    }


    private fun queryIdByHeadwordOrKey(lang: String, headword: String): Long? {
        db.get().rawQuery(
            "SELECT id FROM entries WHERE lang = ? AND LOWER(headword) = LOWER(?) ORDER BY frequency DESC, id ASC LIMIT 1",
            arrayOf(lang, headword),
        ).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        val key = TextNormalizer.searchKey(headword)
        if (key.isEmpty()) return null
        db.get().rawQuery(
            "SELECT id FROM entries WHERE lang = ? AND search_key = ? ORDER BY frequency DESC, id ASC LIMIT 1",
            arrayOf(lang, key),
        ).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        return null
    }

    /**
     * Returns frequency-ordered Tajik candidates (plus optional cloze example) for the word-teaching game.
     *
     * Ordering follows the partner-language frequency word list (same curriculum CTE as iOS):
     * 1. Ranked primary everyday words (`syn_rn = 1`, `frequency >= 70`) by `partnerRank` ascending,
     * 2. Ranked primary rarer words (`frequency < 70`),
     * 3. Secondary Tajik synonyms sharing an already-covered `partnerRank`,
     * 4. Unranked entries by dictionary `frequency` descending.
     *
     * [startOffset] rotates the list (entries after the placement baseline first, then the rest);
     * [excludingIds] drops already-studied cards before the rotation. Cards with a blank preview
     * are dropped, exactly like iOS.
     */
    suspend fun learningCandidates(
        topic: String? = null,
        mode: DictionaryMode,
        maxFrequency: Int = 100,
        startOffset: Int = 0,
        excludingIds: Set<Long> = emptySet(),
        preferCloze: Boolean = false,
        limit: Int = 450,
    ): List<WordCardCandidate> = withContext(io) {
        if (limit <= 0) return@withContext emptyList()
        val selectedMeta = db.get().rawQuery(
            curriculumCandidatesSql(topic, maxFrequency, mode, preferCloze),
            curriculumCandidatesArgs(topic, maxFrequency),
        ).use { c ->
            // Consume the already-ordered cursor within its lifetime. Only the
            // bounded selected metadata survives, never the full curriculum.
            val ordered = generateSequence {
                if (!c.moveToNext()) null else {
                    val rank = c.getInt(1)
                    CurriculumMeta(
                        id = c.getLong(0),
                        partnerRank = rank,
                        isPrimaryConcept = true,
                        curriculumRank = rank,
                        hasCloze = c.getInt(2) != 0,
                    )
                }
            }
            selectCurriculumStream(ordered, excludingIds, startOffset, limit, preferCloze)
        }
        if (selectedMeta.isEmpty()) return@withContext emptyList()

        val selectedIds = selectedMeta.map { it.id }
        val rowsById = HashMap<Long, WordCardCandidate>(selectedIds.size)
        for (chunkStart in selectedIds.indices step DETAIL_CHUNK_SIZE) {
            val chunk = selectedIds.subList(chunkStart, minOf(chunkStart + DETAIL_CHUNK_SIZE, selectedIds.size))
            db.get().rawQuery(
                learningCandidatesDetailsSql(chunk.size, mode),
                learningCandidatesDetailsArgs(chunk, mode),
            ).use { c ->
                c.mapRows { toWordCardCandidate(entryId = getLong(0)) }.forEach { rowsById[it.entryId] = it }
            }
        }

        selectedMeta.mapNotNull { meta ->
            val row = rowsById[meta.id] ?: return@mapNotNull null
            if (row.preview.isBlank()) return@mapNotNull null
            row.copy(
                partnerRank = meta.partnerRank,
                isPrimaryConcept = meta.isPrimaryConcept,
                curriculumRank = meta.curriculumRank,
            )
        }
    }

    /** Returns live headword counts across frequency tiers in `dictionary.sqlite`. */
    suspend fun lexiconStats(): LexiconStats = withContext(io) {
        val sql = """
            SELECT COUNT(*),
                   SUM(CASE WHEN frequency >= 90 THEN 1 ELSE 0 END),
                   SUM(CASE WHEN frequency BETWEEN 80 AND 89 THEN 1 ELSE 0 END),
                   SUM(CASE WHEN frequency BETWEEN 70 AND 79 THEN 1 ELSE 0 END),
                   SUM(CASE WHEN frequency < 70 THEN 1 ELSE 0 END)
            FROM entries
            WHERE lang = 'tg'
        """.trimIndent()
        db.get().rawQuery(sql, null).use { c ->
            if (c.moveToFirst()) {
                val total = if (c.isNull(0)) 0 else c.getInt(0)
                if (total <= 0) return@withContext LexiconStats.FALLBACK
                LexiconStats(
                    totalTajik = total,
                    tier90Count = if (c.isNull(1)) 0 else c.getInt(1),
                    tier80Count = if (c.isNull(2)) 0 else c.getInt(2),
                    tier70Count = if (c.isNull(3)) 0 else c.getInt(3),
                    tierOtherCount = if (c.isNull(4)) 0 else c.getInt(4),
                )
            } else {
                LexiconStats.FALLBACK
            }
        }
    }

    /** Samples stratified cloze-backed Tajik entries across all 4 curriculum frequency bands for the sentence placement test. */
    suspend fun placementPool(mode: DictionaryMode): List<WordCardCandidate> = withContext(io) {
        val bands = listOf(1 to 250, 251 to 1000, 1001 to 3000, 3001 to 20000)
        fun queryBands(sql: String): List<WordCardCandidate> {
            val combined = ArrayList<WordCardCandidate>(100)
            for ((lo, hi) in bands) {
                db.get().rawQuery(
                    sql,
                    arrayOf(mode.partner.code, Language.RUSSIAN.code, lo.toString(), hi.toString()),
                ).use { c ->
                    c.mapRows {
                        val rank = if (isNull(7)) null else getInt(7)
                        WordCardCandidate(
                            entryId = getLong(0),
                            language = Language.fromCode(getString(1)),
                            headword = getString(2),
                            preview = stringOrNull(6).orEmpty(),
                            pos = PartOfSpeech.fromCode(stringOrNull(3)),
                            frequency = getInt(4),
                            topic = stringOrNull(5),
                            exampleTg = null,
                            examplePartner = null,
                            partnerRank = rank,
                            isPrimaryConcept = true,
                            curriculumRank = rank,
                            previewRu = stringOrNull(8),
                            clozeEn = stringOrNull(9),
                            clozeRu = stringOrNull(10),
                            clozeTgSentence = stringOrNull(11),
                            clozeHintEn = stringOrNull(12),
                            clozeHintRu = stringOrNull(13),
                            clozeAcceptedEn = splitAcceptedList(stringOrNull(14)),
                            clozeAcceptedRu = splitAcceptedList(stringOrNull(15)),
                            clozeDifficulty = if (isNull(16)) null else getInt(16),
                            clozeUz = stringOrNull(17),
                            clozeHintUz = stringOrNull(18),
                            clozeAcceptedUz = splitAcceptedList(stringOrNull(19)),
                        )
                    }.let { combined.addAll(it) }
                }
            }
            return combined
        }

        val clozeBacked = queryBands(placementPoolSql(mode, requireCloze = true))
        if (clozeBacked.size >= 12) clozeBacked else queryBands(placementPoolSql(mode, requireCloze = false))
    }

    /**
     * Fetches candidates for specific entry IDs (favorites / active reviews) in partner mode,
     * resolving non-Tajik IDs to their primary Tajik entry. Mirrors the iOS overload: chunks of 400,
     * partner rank of the primary translation, dedupe by resolved id, blank previews dropped, and
     * [WordGameEngine.trainerOrder] applied across all chunks.
     */
    suspend fun learningCandidates(
        forEntryIds: List<Long>,
        mode: DictionaryMode,
        canonicalizeToTajik: Boolean = false,
    ): List<WordCardCandidate> = withContext(io) {
        if (forEntryIds.isEmpty()) return@withContext emptyList()
        val allRows = ArrayList<WordCardCandidate>(forEntryIds.size)
        val seenIds = HashSet<Long>()
        for (chunkStart in forEntryIds.indices step DETAIL_CHUNK_SIZE) {
            val chunk = forEntryIds.subList(chunkStart, minOf(chunkStart + DETAIL_CHUNK_SIZE, forEntryIds.size))
            db.get().rawQuery(
                learningCandidatesForEntryIdsSql(chunk.size, mode),
                learningCandidatesForEntryIdsArgs(chunk, mode),
            ).use { c ->
                c.mapRows {
                    val resolvedId = if (canonicalizeToTajik) getLong(10) else getLong(0)
                    val rank = if (isNull(9)) null else getInt(9)
                    toWordCardCandidate(
                        entryId = resolvedId,
                        partnerRank = rank,
                        curriculumRank = rank,
                        clozeColOffset = 11,
                    )
                }
            }.forEach { row ->
                if (row.preview.isBlank()) return@forEach
                if (seenIds.add(row.entryId)) allRows += row
            }
        }
        allRows.sortedWith { a, b -> WordGameEngine.trainerOrder(a, b) }
    }

    /** Convenience wrapper kept for existing callers; delegates to the named overload above. */
    suspend fun learningCandidatesForIds(
        entryIds: List<Long>,
        mode: DictionaryMode,
    ): List<WordCardCandidate> = learningCandidates(forEntryIds = entryIds, mode = mode)

    suspend fun topTajikHeadwords(limit: Int = 60): List<String> = withContext(io) {
        db.get().rawQuery(
            "SELECT headword FROM entries WHERE lang = 'tg' ORDER BY frequency DESC, id ASC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c -> c.mapRows { getString(0) } }
    }

    /**
     * Curated exam pack deck (`ielts`, `toefl`, `torfl_patent`) resolved into [mode] cards.
     */
    suspend fun examPackCandidates(
        examTag: String,
        mode: DictionaryMode,
        limit: Int = 150,
    ): List<WordCardCandidate> = withContext(io) {
        if (!hasIpaExamCols) return@withContext emptyList()
        val taggedIds = db.get().rawQuery(
            """
            SELECT id FROM entries
            WHERE exam_tag = ?
            ORDER BY (rank IS NULL) ASC, rank ASC, frequency DESC, id ASC
            LIMIT ?
            """.trimIndent(),
            arrayOf(examTag, (limit * 2).toString()),
        ).use { c -> c.mapRows { getLong(0) } }
        if (taggedIds.isEmpty()) return@withContext emptyList()
        learningCandidates(forEntryIds = taggedIds, mode = mode, canonicalizeToTajik = true).take(limit)
    }

    /**
     * Resolves [entryId] to the primary base-language entry for [mode] (for example an English
     * tagged exam word to its primary Tajik concept). Returns null when the entry cannot be resolved.
     */
    suspend fun canonicalBaseEntryId(entryId: Long, mode: DictionaryMode): Long? = withContext(io) {
        val baseLang = mode.base.code
        db.get().rawQuery(
            """
            SELECT CASE
                WHEN req.lang = ? THEN req.id
                ELSE (
                    SELECT t.to_id FROM translations t
                    JOIN entries pe ON pe.id = t.to_id
                    WHERE t.from_id = req.id AND pe.lang = ?
                    ORDER BY t.position ASC LIMIT 1
                )
            END AS base_id
            FROM entries req
            WHERE req.id = ?
            """.trimIndent(),
            arrayOf(baseLang, baseLang, entryId.toString()),
        ).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }

    /**
     * Eligible weekly-challenge pool (WEEKLY_CHALLENGES.md §2.1): base-language entries with a build-time
     * curriculum rank for the learner's partner language, ordered strictly by `id ASC`.
     */
    suspend fun weeklyChallengePool(theme: String?, mode: DictionaryMode): List<WeeklyDeckCandidate> = withContext(io) {
        val rankCol = learnRankColumn(mode)
        val baseLang = mode.base.code
        val sql: String
        val args: Array<String>
        if (!theme.isNullOrBlank()) {
            sql = """
                SELECT id, $rankCol AS rank
                FROM entries
                WHERE lang = '$baseLang' AND topic = ? AND $rankCol IS NOT NULL
                ORDER BY id ASC
                LIMIT 5000
            """.trimIndent()
            args = arrayOf(theme)
        } else {
            sql = """
                SELECT id, $rankCol AS rank
                FROM entries
                WHERE lang = '$baseLang' AND topic IS NULL AND $rankCol IS NOT NULL AND $rankCol <= 6000
                ORDER BY id ASC
                LIMIT 6000
            """.trimIndent()
            args = emptyArray()
        }
        db.get().rawQuery(sql, args).use { c ->
            c.mapRows {
                WeeklyDeckCandidate(id = getLong(0), rank = getInt(1))
            }
        }
    }

    companion object {
        /** SQLite caps the number of bound variables, so ids are fetched in chunks. */
        private const val DETAIL_CHUNK_SIZE = 400
        private val SOVIET_TAJIK_RE = Regex("[цщыьЦЩЫЬ]")
        private val ARABIC_SOFT_SIGN_RE = Regex("([ғқҳҷзбдтсшрлнмвфкпг])ь([ие])", RegexOption.IGNORE_CASE)
        private val TSIYA_RE = Regex("(.)(ция\\w*|цион\\w*)", RegexOption.IGNORE_CASE)
        private val TAJIK_VOWELS = setOf('а', 'о', 'у', 'э', 'и', 'і', 'ї', 'е', 'ё', 'ю', 'я', 'ӯ')
        private val EXPLICIT_MODERN_TAJIK = mapOf(
            "лыжа" to "лижа",
            "лыжатозӣ" to "лижатозӣ",
            "циркуль" to "паргор",
            "цирк" to "сирк",
            "цикл" to "сикл",
            "цистерна" to "систерна",
            "цитата" to "иқтибос",
            "цемент" to "семент",
            "цементӣ" to "сементӣ",
            "цех" to "сех",
            "центр" to "марказ",
            "концерт" to "консерт",
            "концертӣ" to "консертӣ",
            "концерн" to "консерн",
            "канцелярия" to "канселярия",
            "канцеляриявӣ" to "канселяриявӣ",
            "канцелярӣ" to "канселярӣ",
            "рецензия" to "тақриз",
            "офицер" to "афсар",
            "принцип" to "принсип",
            "медицина" to "тиб",
            "медицинӣ" to "тиббӣ",
            "дисциплина" to "интизом",
            "лицей" to "литсей",
            "социалист" to "сотсиалист",
            "социалистӣ" to "сотсиалистӣ",
            "социалӣ" to "сотсиалӣ",
            "нацист" to "натсист",
            "нацистӣ" to "натсистӣ",
            "публицист" to "публитсист",
            "публицистӣ" to "публитсистӣ",
            "процент" to "фоиз",
            "доцент" to "дотсент",
            "акцент" to "аксент",
            "абзац" to "абзатс",
            "лоцман" to "лотсман",
            "швейцариягӣ" to "швейтсариягӣ",
            "швейцарӣ" to "швейтсарӣ",
            "французӣ" to "фаронсавӣ",
            "интернационал" to "интернатсионал",
            "интернационалӣ" to "интернатсионалӣ",
            "энциклопедия" to "энсиклопедия",
            "энциклопедӣ" to "энсиклопедӣ",
            "ассоциация" to "ассотсиатсия",
            "концентрация" to "консентратсия",
            "концентрационӣ" to "консентратсионӣ",
            "концентрат" to "консентрат",
            "милиционер" to "милитсионер",
            "революционер" to "револютсионер",
            "пьеса" to "песа",
            "эскадрилья" to "эскадриля",
            "батальон" to "баталон",
            "интервью" to "интервю",
            "судья" to "судя",
            "фильм" to "филм",
            "кинофильм" to "кинофилм",
            "роль" to "рол",
            "руль" to "рул",
            "гриль" to "грил",
            "пальто" to "палто",
            "тюрьма" to "маҳбас",
            "мадьюнӣ" to "мадюнӣ",
        )

        internal fun containsSovietTajikChars(text: String): Boolean = SOVIET_TAJIK_RE.containsMatchIn(text)

        /** Converts pre-1998 Soviet Tajik orthography (`бисьёр`, `тағьир`, `коллекция`, `революция`) to modern Tajik. */
        internal fun modernizeSovietTajik(raw: String): String {
            val w0 = raw.trim()
            EXPLICIT_MODERN_TAJIK[w0.lowercase()]?.let { return it }
            var w = ARABIC_SOFT_SIGN_RE.replace(w0) { m -> "${m.groupValues[1]}й${m.groupValues[2]}" }
            w = w.replace("ь", "").replace("Ь", "")
            w = TSIYA_RE.replace(w) { m ->
                val prev = m.groupValues[1]
                val suf = m.groupValues[2]
                val isTsiya = suf.lowercase().startsWith("ция")
                val stem = if (prev.lowercase().firstOrNull() in TAJIK_VOWELS) {
                    if (isTsiya) "тсия" else "тсион"
                } else {
                    if (isTsiya) "сия" else "сион"
                }
                prev + stem + suf.drop(4)
            }
            w = w.replace("ц", "тс").replace("Ц", "Тс")
                .replace("щ", "ш").replace("Щ", "Ш")
                .replace("ы", "и").replace("Ы", "И")
            return w
        }
        /**
         * Word-by-word phrase fallback: each word of a multi-word [key] (up to 8, length >= 2, in query
         * order) is looked up as an exact search key (3 hits), then by its stems (2), then - for words
         * of 3+ letters - by prefix (2). Duplicate entries are skipped. Mirrors iOS `wordByWordSearch`.
         */
        internal fun wordByWord(
            key: String,
            languages: Set<Language>,
            limit: Int,
            exact: (keys: List<String>, limit: Int) -> List<SearchResult>,
            prefix: (word: String, limit: Int) -> List<SearchResult>,
        ): List<SearchResult> {
            val words = key.split(' ').filter { it.isNotEmpty() }
            if (words.size < 2) return emptyList()

            val seen = HashSet<Long>()
            val combined = ArrayList<SearchResult>()
            for (word in words.take(8)) {
                if (word.length < 2) continue
                var hits = exact(listOf(word), 3)
                if (hits.isEmpty()) {
                    val stems = WordStemmer.candidateStems(word, languages)
                    if (stems.isNotEmpty()) hits = exact(stems, 2)
                }
                if (hits.isEmpty() && word.length >= 3) hits = prefix(word, 2)
                for (hit in hits) if (seen.add(hit.id)) combined += hit
            }
            return combined.take(limit)
        }

        private fun boundedPhrasalText(text: String, minimum: Int, maximum: Int): Boolean {
            // Bound UTF-16 chars before encoding so even malformed input cannot
            // allocate an oversized byte array. Round trip rejects surrogate
            // replacement; selected SQLite rows also undergo strict decoding.
            if (text.length !in minimum..maximum || text.any { it.isISOControl() }) return false
            val bytes = text.toByteArray(Charsets.UTF_8)
            return bytes.size in minimum..maximum && dictionaryIdentityText(bytes) == text
        }

        internal fun admitsPhrasalQuery(key: String, limit: Int): Boolean =
            limit > 0 && ' ' in key && boundedPhrasalText(key, 3, 256)

        /** Indexed literal prefix range; no LIKE wildcard aliases. The base
         * entry is checked for existence/language only, and never returned as
         * a phrase identity or used for navigation/progress mutation. */
        internal fun englishPhrasalHitsSql(limit: Int): String = """
            SELECT p.id, CAST(p.phrase AS BLOB), CAST(p.def_en AS BLOB), CAST(p.search_key AS BLOB)
            FROM phrasal_expressions p JOIN entries e ON e.id = p.base_entry_id AND e.lang = 'en'
            WHERE p.id > 0 AND p.base_entry_id > 0
              AND p.search_key >= ? AND p.search_key < ? || char(65535)
              AND (p.search_key = ? OR length(?) >= 4)
              AND typeof(p.id) = 'integer' AND typeof(p.base_entry_id) = 'integer'
              AND typeof(p.phrase) = 'text' AND typeof(p.def_en) = 'text' AND typeof(p.search_key) = 'text'
              AND length(CAST(p.phrase AS BLOB)) BETWEEN 3 AND 256
              AND length(CAST(p.def_en AS BLOB)) BETWEEN 1 AND 2048
              AND length(CAST(p.search_key AS BLOB)) BETWEEN 3 AND 256
            ORDER BY (p.search_key = ?) DESC, length(p.search_key) ASC, p.search_key ASC, p.id ASC
            LIMIT ${limit.coerceIn(0, 8)}
        """.trimIndent()

        internal fun englishPhrasalHitsArgs(key: String): Array<String> = arrayOf(key, key, key, key, key)

        internal fun qualifyPhrasalHit(
            phraseId: Long, phrase: String, definitionEn: String, storedKey: String, requestedKey: String,
        ): SearchPhraseHit? {
            if (phraseId <= 0 || !admitsPhrasalQuery(requestedKey, 1) ||
                !boundedPhrasalText(phrase, 3, 256) ||
                !boundedPhrasalText(definitionEn, 1, 2048) || definitionEn.isBlank() ||
                !boundedPhrasalText(storedKey, 3, 256) ||
                storedKey != TextNormalizer.searchKey(phrase) || !storedKey.contains(' ') ||
                (storedKey != requestedKey && (requestedKey.length < 4 || !storedKey.startsWith(requestedKey)))
            ) return null
            return SearchPhraseHit(phraseId, phrase, definitionEn, storedKey == requestedKey)
        }

        /** Indexed English lemma query; exact verb POS and ASCII headword proof. */
        internal fun englishPastVerbMatchesSql(limit: Int, baseCode: String): String = """
            SELECT e.id, e.lang, e.headword, e.pos,
                   ${previewColumn("e", 4, baseCode = baseCode)} AS preview
            FROM entries e
            WHERE e.lang = 'en' AND e.search_key = ? AND e.pos = 'v'
              AND (e.headword COLLATE NOCASE = ? OR e.headword COLLATE NOCASE = ?)
            ORDER BY e.frequency DESC, e.headword ASC, e.id ASC
            LIMIT ${limit.coerceIn(0, 8)}
        """.trimIndent()

        internal fun englishPastVerbMatchesArgs(root: String, mode: DictionaryMode): Array<String> =
            arrayOf(mode.partner.code, root, root, "to $root")

        /** Never replace a published surface sense; reserve it after the first proven lemma. */
        internal fun prioritizeEnglishPastVerb(
            root: String, surface: String, candidateRoots: List<SearchResult>, direct: List<SearchResult>, limit: Int,
        ): List<SearchResult>? {
            if (limit <= 0) return null
            val proven = candidateRoots.filter {
                it.language == Language.ENGLISH && it.pos == PartOfSpeech.VERB &&
                    it.headword.all { ch -> ch in 'A'..'Z' || ch in 'a'..'z' || ch == ' ' } &&
                    it.headword.lowercase(java.util.Locale.ROOT) in setOf(root, "to $root")
            }
            val first = proven.firstOrNull() ?: return null
            val exactSurface = direct.filter { TextNormalizer.searchKey(it.headword) == surface }
            val exactEnglishAdjective = exactSurface.firstOrNull { it.language == Language.ENGLISH && it.pos == PartOfSpeech.ADJECTIVE }
            return (listOfNotNull(first, exactEnglishAdjective) + exactSurface + proven + direct).distinctBy { it.id }.take(limit)
        }

        /** Columns: id, lang, headword, pos, preview. Bindings: [exactMatchesArgs]. */
        internal fun exactMatchesSql(keyCount: Int, langCount: Int, limit: Int, baseCode: String = "tg"): String = """
            SELECT e.id, e.lang, e.headword, e.pos,
                   ${previewColumn("e", 4, baseCode = baseCode)} AS preview
            FROM entries e
            WHERE e.lang IN (${List(langCount) { "?" }.joinToString(",")})
              AND e.search_key IN (${List(keyCount) { "?" }.joinToString(",")})
            ORDER BY e.frequency DESC, e.headword ASC
            LIMIT $limit
        """.trimIndent()

        internal fun exactMatchesArgs(keys: List<String>, languages: Set<Language>, mode: DictionaryMode): Array<String> =
            buildList {
                add(mode.partner.code)
                languages.forEach { add(it.code) }
                keys.forEach { add(it) }
            }.toTypedArray()

        /** Columns: id, lang, headword, pos, preview. Bindings: [prefixSearchArgs]. */
        private val ENGLISH_PHRASE_STOPWORDS = setOf("a", "an", "the", "of", "to")

        internal fun phraseTokenVariants(key: String, languages: Set<Language>): List<List<String>> {
            var rawTokens = key.split(' ').filter { it.length >= 2 }
            if (languages == setOf(Language.ENGLISH)) {
                val filtered = rawTokens.filter { it !in ENGLISH_PHRASE_STOPWORDS }
                if (filtered.size >= 2) rawTokens = filtered
            }
            if (rawTokens.size < 2) return emptyList()
            return rawTokens.take(6).map { tok ->
                val variants = LinkedHashSet<String>()
                variants += tok
                if (Language.TAJIK in languages && tok.length >= 4 && tok.endsWith("и")) {
                    variants += tok.dropLast(1)
                }
                for (stem in WordStemmer.candidateStems(tok, languages)) {
                    if (stem.length >= 2) variants += stem
                }
                variants.toList()
            }
        }

        internal fun allTokensPhraseSql(tokenGroupSizes: List<Int>, langCount: Int, limit: Int, baseCode: String = "tg"): String {
            val langPlaceholders = List(langCount) { "?" }.joinToString(",")
            val intersectSelects = tokenGroupSizes.joinToString(" INTERSECT ") { sz ->
                val ph = List(sz) { "?" }.joinToString(",")
                "SELECT entry_id FROM phrase_tokens WHERE token IN ($ph)"
            }
            return """
                SELECT e.id, e.lang, e.headword, e.pos,
                       ${previewColumn("e", 4, baseCode = baseCode)} AS preview
                FROM ($intersectSelects) m
                JOIN entries e ON e.id = m.entry_id
                WHERE e.lang IN ($langPlaceholders)
                  AND e.word_count >= 2
                ORDER BY e.frequency DESC, e.word_count ASC, length(e.headword) ASC, e.headword ASC
                LIMIT $limit
            """.trimIndent()
        }

        internal fun allTokensPhraseArgs(
            tokenGroups: List<List<String>>,
            languages: Set<Language>,
            mode: DictionaryMode,
        ): Array<String> = buildList {
            add(mode.partner.code)
            tokenGroups.forEach { group -> group.forEach { add(it) } }
            languages.sortedBy { it.code }.forEach { add(it.code) }
        }.toTypedArray()

        internal fun phrasesContainingSql(langCount: Int, excludeId: Boolean, limit: Int, baseCode: String = "tg"): String {
            val langPlaceholders = List(langCount) { "?" }.joinToString(",")
            val excludeClause = if (excludeId) "AND e.id != ?" else ""
            return """
                SELECT e.id, e.lang, e.headword, e.pos,
                       ${previewColumn("e", 4, baseCode = baseCode)} AS preview
                FROM phrase_tokens pt
                JOIN entries e ON e.id = pt.entry_id
                WHERE pt.token = ?
                  AND e.lang IN ($langPlaceholders)
                  $excludeClause
                ORDER BY e.frequency DESC, e.word_count ASC, e.headword ASC
                LIMIT $limit
            """.trimIndent()
        }

        internal fun phrasesContainingArgs(
            token: String,
            languages: Set<Language>,
            mode: DictionaryMode,
            excludingId: Long?,
        ): Array<String> = buildList {
            add(mode.partner.code)
            add(token)
            languages.sortedBy { it.code }.forEach { add(it.code) }
            if (excludingId != null) add(excludingId.toString())
        }.toTypedArray()

        internal fun fuzzySearchSql(langCount: Int, minLen: Int, maxLen: Int, baseCode: String): String = """
            SELECT e.id, e.lang, e.headword, e.pos, e.search_key, e.frequency,
                   ${previewColumn("e", 4, baseCode = baseCode)} AS preview
            FROM entries e
            WHERE e.lang IN (${List(langCount) { "?" }.joinToString(",")})
              AND length(e.search_key) BETWEEN $minLen AND $maxLen
            ORDER BY e.frequency DESC
            LIMIT 1500
        """.trimIndent()

        internal fun fuzzySearchArgs(languages: Set<Language>, mode: DictionaryMode): Array<String> =
            buildList {
                add(mode.partner.code)
                languages.forEach { add(it.code) }
            }.toTypedArray()

        internal fun prefixSearchSql(langCount: Int, limit: Int, baseCode: String = "tg"): String = """
            SELECT e.id, e.lang, e.headword, e.pos,
                   ${previewColumn("e", 4, baseCode = baseCode)} AS preview
            FROM entries e
            WHERE e.lang IN (${List(langCount) { "?" }.joinToString(",")})
              AND e.search_key >= ?
              AND e.search_key < ? || char(65535)
            ORDER BY (e.search_key = ?) DESC, e.frequency DESC, length(e.headword) ASC, e.headword ASC
            LIMIT $limit
        """.trimIndent()

        internal fun prefixSearchArgs(key: String, languages: Set<Language>, mode: DictionaryMode): Array<String> =
            buildList {
                add(mode.partner.code)
                languages.forEach { add(it.code) }
                add(key); add(key); add(key)
            }.toTypedArray()

        private fun learnRankColumn(mode: DictionaryMode): String = when (mode.partner) {
            Language.RUSSIAN -> "learn_rank_ru"
            Language.UZBEK -> "learn_rank_uz"
            else -> "learn_rank_en"
        }

        internal fun clozeColumnFor(mode: DictionaryMode): String =
            if (mode.partner == Language.ENGLISH) "en_cloze" else "ru_cloze"

        /**
         * Reads the build-time Zipf curriculum (`entries.learn_rank_en` / `learn_rank_ru`).
         * Columns: id, learn_rank.
         */
        internal fun curriculumCandidatesSql(
            topic: String?,
            maxFrequency: Int,
            mode: DictionaryMode,
            preferCloze: Boolean = false,
        ): String {
            val rankCol = learnRankColumn(mode)
            val baseLang = mode.base.code
            val clozeCol = clozeColumnFor(mode)
            val topicClause = if (topic == null) "" else "AND e.topic = ?"
            val freqClause = if (maxFrequency < 100) "AND e.frequency <= ?" else ""
            val clozeOrder = if (preferCloze) "has_cloze DESC, " else ""
            val bridgeExpr = if (baseLang == "tg") {
                "e.id"
            } else {
                "COALESCE((SELECT t.to_id FROM translations t JOIN entries pe ON pe.id = t.to_id WHERE t.from_id = e.id AND pe.lang = 'tg' ORDER BY t.position ASC LIMIT 1), e.id)"
            }
            return """
                SELECT e.id, e.$rankCol,
                       (EXISTS (SELECT 1 FROM cloze_cards cc WHERE cc.entry_id = $bridgeExpr AND cc.$clozeCol IS NOT NULL)) AS has_cloze
                FROM entries e
                WHERE e.lang = '$baseLang'
                  AND e.$rankCol IS NOT NULL
                  $topicClause
                  $freqClause
                ORDER BY $clozeOrder e.$rankCol ASC
            """.trimIndent()
        }

        internal fun curriculumCandidatesArgs(
            topic: String?,
            maxFrequency: Int,
        ): Array<String> = buildList {
            if (topic != null) add(topic)
            if (maxFrequency < 100) add(maxFrequency.toString())
        }.toTypedArray()

        /**
         * Applies [excludingIds] and the [startOffset] rotation to curriculum-ordered rows:
         * entries after the offset first, then the ones up to the offset, then `take(limit)`.
         * When [preferCloze] is true, cloze-backed entries stay ahead of non-cloze entries across rotation.
         */
        internal fun selectCurriculum(
            ordered: List<CurriculumMeta>,
            excludingIds: Set<Long>,
            startOffset: Int,
            limit: Int,
            preferCloze: Boolean = false,
        ): List<CurriculumMeta> =
            selectCurriculumStream(ordered.asSequence(), excludingIds, startOffset, limit, preferCloze)

        /**
         * Stable, bounded prefix of the original selection. SQL order within
         * each bucket is unchanged. No bucket can contribute more than limit
         * rows to a final limit-sized result, regardless of curriculum size.
         */
        internal fun selectCurriculumStream(
            ordered: Sequence<CurriculumMeta>,
            excludingIds: Set<Long>,
            startOffset: Int,
            limit: Int,
            preferCloze: Boolean = false,
        ): List<CurriculumMeta> {
            if (limit <= 0) return emptyList()
            if (startOffset <= 0) return ordered.filter { it.id !in excludingIds }.take(limit).toList()

            // With a placement offset: cloze-after, cloze-before,
            // noncloze-after, noncloze-before (or just after/before).
            val buckets = Array(if (preferCloze) 4 else 2) { ArrayList<CurriculumMeta>() }
            for (row in ordered) {
                if (row.id in excludingIds) continue
                val clozeBucket = if (preferCloze && !row.hasCloze) 2 else 0
                val offsetBucket = if (row.curriculumRank > startOffset) 0 else 1
                val bucket = buckets[clozeBucket + offsetBucket]
                if (bucket.size < limit) bucket.add(row)
                if (buckets[0].size == limit) break
            }
            val selected = ArrayList<CurriculumMeta>()
            for (bucket in buckets) {
                for (row in bucket) {
                    selected.add(row)
                    if (selected.size == limit) return selected
                }
            }
            return selected
        }

        /**
         * Columns 0-8: id, lang, headword, pos, frequency, topic, preview, ex_tg, ex_partner;
         * 9: preview_ru; 10-20: en_cloze, ru_cloze, tg_sentence, hint_en, hint_ru, accepted_en, accepted_ru, difficulty, uz_cloze, hint_uz, accepted_uz.
         */
        internal fun learningCandidatesDetailsSql(idCount: Int, mode: DictionaryMode): String {
            val baseCol = when (mode.base) {
                Language.RUSSIAN -> "ex.ru"
                Language.UZBEK -> "ex.uz"
                else -> "ex.tg"
            }
            val partnerCol = when (mode.partner) {
                Language.RUSSIAN -> "ex.ru"
                Language.UZBEK -> "ex.uz"
                else -> "ex.en"
            }
            val bridgeExpr = if (mode.base == Language.TAJIK) {
                "e.id"
            } else {
                "COALESCE((SELECT t.to_id FROM translations t JOIN entries pe ON pe.id = t.to_id WHERE t.from_id = e.id AND pe.lang = 'tg' ORDER BY t.position ASC LIMIT 1), e.id)"
            }
            val clozeCol = clozeColumnFor(mode)
            val placeholders = List(idCount) { "?" }.joinToString(",")
            return """
                SELECT e.id, e.lang, e.headword, e.pos, e.frequency, e.topic,
                       ${previewColumn("e", 4, fixedPartner = true)} AS preview,
                       (SELECT $baseCol FROM examples ex WHERE ex.entry_id = $bridgeExpr LIMIT 1) AS ex_tg,
                       (SELECT $partnerCol FROM examples ex WHERE ex.entry_id = $bridgeExpr LIMIT 1) AS ex_partner,
                       ${previewColumn("e", 3, fixedPartner = true)} AS preview_ru,
                       cc.en_cloze, cc.ru_cloze, cc.tg_sentence, cc.hint_en, cc.hint_ru,
                       cc.accepted_en, cc.accepted_ru, cc.difficulty,
                       cc.uz_cloze, cc.hint_uz, cc.accepted_uz
                FROM entries e
                LEFT JOIN cloze_cards cc ON cc.id = (
                    SELECT cc2.id FROM cloze_cards cc2
                    WHERE cc2.entry_id = $bridgeExpr AND cc2.$clozeCol IS NOT NULL
                    ORDER BY cc2.difficulty ASC, cc2.id ASC
                    LIMIT 1
                )
                WHERE e.id IN ($placeholders)
            """.trimIndent()
        }

        internal fun learningCandidatesDetailsArgs(ids: List<Long>, mode: DictionaryMode): Array<String> =
            buildList {
                add(mode.partner.code)
                add(Language.RUSSIAN.code)
                ids.forEach { add(it.toString()) }
            }.toTypedArray()

        /**
         * Placement pool query: samples 25 random cloze-backed rows per build-time curriculum band
         * (1-250, 251-1000, 1001-3000, 3001-20000). Columns 0-16: id, lang, headword, pos,
         * frequency, topic, preview, learn_rank, preview_ru, cloze cols. Bindings: partner, "ru", lo, hi.
         */
        internal fun placementPoolSql(mode: DictionaryMode, requireCloze: Boolean = true): String {
            val rankCol = learnRankColumn(mode)
            val baseLang = mode.base.code
            val clozeCol = clozeColumnFor(mode)
            val bridgeExpr = if (baseLang == "tg") {
                "e.id"
            } else {
                "COALESCE((SELECT t.to_id FROM translations t JOIN entries pe ON pe.id = t.to_id WHERE t.from_id = e.id AND pe.lang = 'tg' ORDER BY t.position ASC LIMIT 1), e.id)"
            }
            val joinKeyword = if (requireCloze) "JOIN" else "LEFT JOIN"
            return """
                SELECT e.id, e.lang, e.headword, e.pos, e.frequency, e.topic,
                       ${previewColumn("e", 4, fixedPartner = true)} AS preview,
                       e.$rankCol AS learn_rank,
                       ${previewColumn("e", 3, fixedPartner = true)} AS preview_ru,
                       cc.en_cloze, cc.ru_cloze, cc.tg_sentence, cc.hint_en, cc.hint_ru,
                       cc.accepted_en, cc.accepted_ru, cc.difficulty,
                       cc.uz_cloze, cc.hint_uz, cc.accepted_uz
                FROM entries e
                $joinKeyword cloze_cards cc ON cc.id = (
                    SELECT cc2.id FROM cloze_cards cc2
                    WHERE cc2.entry_id = $bridgeExpr AND cc2.$clozeCol IS NOT NULL
                    ORDER BY cc2.difficulty ASC, cc2.id ASC
                    LIMIT 1
                )
                WHERE e.lang = '$baseLang'
                  AND e.$rankCol BETWEEN ? AND ?
                ORDER BY RANDOM()
                LIMIT 25
            """.trimIndent()
        }

        /**
         * Fetches candidates for explicit entry ids, resolving entries to their primary [mode.base] entry.
         * Columns 0-8 as in [learningCandidatesDetailsSql], 9 = learn_rank,
         * 10 = canonical base entry id, 11 = preview_ru, 12-22 = cloze_cards. Bindings: partner, "ru", ids.
         */
        internal fun learningCandidatesForEntryIdsSql(idCount: Int, mode: DictionaryMode): String {
            val baseLang = mode.base.code
            val baseCol = when (mode.base) {
                Language.RUSSIAN -> "ex.ru"
                Language.UZBEK -> "ex.uz"
                else -> "ex.tg"
            }
            val partnerCol = when (mode.partner) {
                Language.RUSSIAN -> "ex.ru"
                Language.UZBEK -> "ex.uz"
                else -> "ex.en"
            }
            val bridgeExpr = if (baseLang == "tg") {
                "e.id"
            } else {
                "COALESCE((SELECT t.to_id FROM translations t JOIN entries pe ON pe.id = t.to_id WHERE t.from_id = e.id AND pe.lang = 'tg' ORDER BY t.position ASC LIMIT 1), e.id)"
            }
            val rankCol = learnRankColumn(mode)
            val clozeCol = clozeColumnFor(mode)
            val placeholders = List(idCount) { "?" }.joinToString(",")
            return """
                SELECT req.id, e.lang, e.headword, e.pos, e.frequency, e.topic,
                       ${previewColumn("e", 4, fixedPartner = true)} AS preview,
                       (SELECT $baseCol FROM examples ex WHERE ex.entry_id = $bridgeExpr LIMIT 1) AS ex_tg,
                       (SELECT $partnerCol FROM examples ex WHERE ex.entry_id = $bridgeExpr LIMIT 1) AS ex_partner,
                       e.$rankCol AS learn_rank,
                       e.id AS canonical_tg_id,
                       ${previewColumn("e", 3, fixedPartner = true)} AS preview_ru,
                       cc.en_cloze, cc.ru_cloze, cc.tg_sentence, cc.hint_en, cc.hint_ru,
                       cc.accepted_en, cc.accepted_ru, cc.difficulty,
                       cc.uz_cloze, cc.hint_uz, cc.accepted_uz
                FROM entries req
                JOIN entries e ON e.id = CASE
                    WHEN req.lang = '$baseLang' THEN req.id
                    ELSE (
                        SELECT t.to_id FROM translations t
                        JOIN entries pe ON pe.id = t.to_id
                        WHERE t.from_id = req.id AND pe.lang = '$baseLang'
                        ORDER BY t.position ASC LIMIT 1
                    )
                END
                LEFT JOIN cloze_cards cc ON cc.id = (
                    SELECT cc2.id FROM cloze_cards cc2
                    WHERE cc2.entry_id = $bridgeExpr AND cc2.$clozeCol IS NOT NULL
                    ORDER BY cc2.difficulty ASC, cc2.id ASC
                    LIMIT 1
                )
                WHERE req.id IN ($placeholders)
                ORDER BY (e.$rankCol IS NULL) ASC, e.$rankCol ASC, e.frequency DESC, req.id ASC
            """.trimIndent()
        }

        internal fun learningCandidatesForEntryIdsArgs(ids: List<Long>, mode: DictionaryMode): Array<String> =
            buildList {
                add(mode.partner.code)
                add(Language.RUSSIAN.code)
                ids.forEach { add(it.toString()) }
            }.toTypedArray()

        internal fun previewColumn(
            alias: String,
            limit: Int,
            fixedPartner: Boolean = false,
            baseCode: String = "tg",
        ): String {
            val langCondition = if (fixedPartner) "?" else "CASE WHEN $alias.lang = '$baseCode' THEN ? ELSE '$baseCode' END"
            return """
                (SELECT group_concat(h, ', ') FROM (
                    SELECT pe.headword AS h, MIN(pt.position) AS p, MIN(pt.id) AS first_id
                    FROM translations pt JOIN entries pe ON pe.id = pt.to_id
                    WHERE pt.from_id = $alias.id AND pe.lang = $langCondition
                    GROUP BY pe.headword
                    ORDER BY p, first_id
                    LIMIT $limit))
            """.trimIndent()
        }
    }

    private fun Cursor.toEntry() = Entry(
        id = getLong(0),
        language = Language.fromCode(getString(1)),
        headword = getString(2),
        pos = PartOfSpeech.fromCode(stringOrNull(3)),
        frequency = getInt(4),
        topic = stringOrNull(5),
        stressedHeadword = if (columnCount > 6) stringOrNull(6) else null,
        cefrLevel = if (columnCount > 7) stringOrNull(7) else null,
        ipa = if (columnCount > 8) stringOrNull(8) else null,
        examTag = if (columnCount > 9) stringOrNull(9) else null,
    )

    private fun splitAcceptedList(raw: String?): List<String> =
        raw?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    /**
     * Maps columns 0-8 of a candidate query (id, lang, headword, pos, frequency, topic, preview,
     * ex_tg, ex_partner) plus `preview_ru` and `cloze_cards` starting at [clozeColOffset].
     */
    private fun Cursor.toWordCardCandidate(
        entryId: Long,
        partnerRank: Int? = null,
        isPrimaryConcept: Boolean = true,
        curriculumRank: Int? = null,
        clozeColOffset: Int = 9,
    ) = WordCardCandidate(
        entryId = entryId,
        language = Language.fromCode(getString(1)),
        headword = getString(2),
        preview = stringOrNull(6).orEmpty(),
        pos = PartOfSpeech.fromCode(stringOrNull(3)),
        frequency = getInt(4),
        topic = stringOrNull(5),
        exampleTg = stringOrNull(7),
        examplePartner = stringOrNull(8),
        partnerRank = partnerRank,
        isPrimaryConcept = isPrimaryConcept,
        curriculumRank = curriculumRank,
        previewRu = stringOrNull(clozeColOffset),
        clozeEn = stringOrNull(clozeColOffset + 1),
        clozeRu = stringOrNull(clozeColOffset + 2),
        clozeTgSentence = stringOrNull(clozeColOffset + 3),
        clozeHintEn = stringOrNull(clozeColOffset + 4),
        clozeHintRu = stringOrNull(clozeColOffset + 5),
        clozeAcceptedEn = splitAcceptedList(stringOrNull(clozeColOffset + 6)),
        clozeAcceptedRu = splitAcceptedList(stringOrNull(clozeColOffset + 7)),
        clozeDifficulty = if (isNull(clozeColOffset + 8)) null else getInt(clozeColOffset + 8),
        clozeUz = stringOrNull(clozeColOffset + 9),
        clozeHintUz = stringOrNull(clozeColOffset + 10),
        clozeAcceptedUz = splitAcceptedList(stringOrNull(clozeColOffset + 11)),
    )
}

private inline fun <T> Cursor.mapRows(transform: Cursor.() -> T): List<T> {
    val out = ArrayList<T>(count)
    while (moveToNext()) out += transform()
    return out
}

private fun Cursor.stringOrNull(index: Int): String? = if (isNull(index)) null else getString(index)
