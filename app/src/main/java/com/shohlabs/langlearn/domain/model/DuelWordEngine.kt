package com.shohlabs.langlearn.domain.model

import android.content.Context
import com.shohlabs.langlearn.core.json.MiniJson
import java.io.InputStream
import java.io.InputStreamReader
import java.text.Normalizer

enum class DuelRejectReason(val message: String) {
    INVALID_SCRIPT("Use only valid letters for this language (single word, no spaces)."),
    TOO_SHORT("Word must be at least 2 letters long."),
    BELOW_MIN_LENGTH("Word is shorter than the current round's minimum length."),
    WRONG_START_LETTER("Word must start with the required letter."),
    NOT_IN_LEXICON("Word was not found in the duel lexicon."),
    ALREADY_USED_LEMMA("This word (or its root form) was already used in this duel."),
    OUT_OF_TOPIC("Word does not match the active topic/exam filter."),
    UNSUPPORTED_LANG("Unsupported duel language."),
}

data class LetterAnalysis(
    val valid: Boolean,
    val reason: DuelRejectReason? = null,
    val norm: String = "",
    val start: String = "",
    val next: String = "",
)

data class DuelLexiconEntry(
    val id: Long,
    val norm: String,
    val start: String,
    val next: String,
    val frequency: Int,
    val pos: String,
    val topic: String,
    val examTag: String,
    val display: String,
)

data class DuelInflectionTarget(
    val form: String,
    val lemmaEntryId: Long,
    val next: String,
    val formId: String = "",
)

sealed interface DuelValidationResult {
    data class Accepted(
        val normWord: String,
        val displayWord: String,
        val lemmaEntryId: Long,
        val nextLetter: String,
        val isInflectedForm: Boolean,
        val pos: String,
        val frequency: Int,
        val usedFallbackLetter: Boolean = false,
    ) : DuelValidationResult

    data class Rejected(
        val reason: DuelRejectReason,
        val expectedLetter: String,
        val minLength: Int,
    ) : DuelValidationResult
}

sealed interface PeerVerifyResult {
    data object Valid : PeerVerifyResult
    data class Invalid(val reason: String) : PeerVerifyResult
}

/** Minimum in the header after the specified number of accepted moves. */
internal fun duelMinimumAfterSequence(format: String, committedSeq: Int): Int = when {
    format == "escalating" && committedSeq >= 24 -> 5
    format == "escalating" && committedSeq >= 12 -> 4
    else -> 2
}

/** An accepted event was admitted against the preceding header, not its replacement. */
internal fun duelMinimumForAcceptedEvent(format: String, eventSeq: Int): Int {
    require(eventSeq > 0)
    return duelMinimumAfterSequence(format, eventSeq - 1)
}

/**
 * Removes at most one trailing ASCII space so mobile keyboard auto-space after a word is accepted.
 */
internal fun stripSingleTrailingAsciiSpace(raw: String): String =
    if (raw.endsWith(" ") && !raw.endsWith("  ")) raw.dropLast(1) else raw

/**
 * Deterministic cross-platform letter-transition rules matching `spec/duel_letter_vectors.json` (`duel-letters-2.0`).
 */
object LetterTransitionEngine {
    const val RULE_VERSION = "duel-letters-2.0"

    private val EN_ALPHA = ('a'..'z').toSet()
    private val RU_ALPHA = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя".toSet()
    private val TG_ALPHA = "абвгғдеёжзиӣйкқлмнопрстуӯфхҳчҷшъэюя".toSet()
    private val UZ_ALPHA = "abcdefghijklmnopqrstuvxyz'".toSet()
    private val UZ_DIGRAPHS = setOf("o'", "g'", "sh", "ch", "ng")

    private val RU_STEP_BACK = setOf('ь', 'ъ', 'ы')
    private val RU_TERMINAL_MAP = mapOf('й' to 'и')
    private val TG_TERMINAL_MAP = mapOf('ӣ' to 'и')
    private val UZ_TERMINAL_MAP = mapOf("ng" to "n")

    fun analyze(lang: String, raw: String): LetterAnalysis {
        val s = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFC)
        if (s.isEmpty() || s.any { it.isWhitespace() }) {
            return LetterAnalysis(valid = false, reason = DuelRejectReason.INVALID_SCRIPT)
        }

        return when (lang) {
            "en" -> {
                val nfd = Normalizer.normalize(s, Normalizer.Form.NFD)
                val sb = StringBuilder(nfd.length)
                for (ch in nfd) {
                    val type = Character.getType(ch)
                    if (type != Character.NON_SPACING_MARK.toInt() &&
                        type != Character.COMBINING_SPACING_MARK.toInt() &&
                        type != Character.ENCLOSING_MARK.toInt()
                    ) {
                        sb.append(ch)
                    }
                }
                val stripped = sb.toString()
                if (stripped.any { it !in EN_ALPHA }) {
                    LetterAnalysis(valid = false, reason = DuelRejectReason.INVALID_SCRIPT)
                } else if (stripped.length < 2) {
                    LetterAnalysis(valid = false, reason = DuelRejectReason.TOO_SHORT)
                } else {
                    LetterAnalysis(
                        valid = true,
                        norm = stripped,
                        start = stripped.first().toString(),
                        next = stripped.last().toString(),
                    )
                }
            }

            "ru" -> {
                if (s.any { it !in RU_ALPHA }) {
                    return LetterAnalysis(valid = false, reason = DuelRejectReason.INVALID_SCRIPT)
                }
                val norm = s.replace('ё', 'е')
                if (norm.length < 2) {
                    return LetterAnalysis(valid = false, reason = DuelRejectReason.TOO_SHORT)
                }
                var nxt: Char? = null
                for (i in norm.length - 1 downTo 0) {
                    val ch = norm[i]
                    if (ch !in RU_STEP_BACK) {
                        nxt = RU_TERMINAL_MAP[ch] ?: ch
                        break
                    }
                }
                if (nxt == null) {
                    LetterAnalysis(valid = false, reason = DuelRejectReason.INVALID_SCRIPT)
                } else {
                    LetterAnalysis(
                        valid = true,
                        norm = norm,
                        start = norm.first().toString(),
                        next = nxt.toString(),
                    )
                }
            }

            "tg" -> {
                if (s.any { it !in TG_ALPHA }) {
                    return LetterAnalysis(valid = false, reason = DuelRejectReason.INVALID_SCRIPT)
                }
                if (s.length < 2) {
                    return LetterAnalysis(valid = false, reason = DuelRejectReason.TOO_SHORT)
                }
                var nxt: Char? = null
                for (i in s.length - 1 downTo 0) {
                    val ch = s[i]
                    if (ch != 'ъ') {
                        nxt = TG_TERMINAL_MAP[ch] ?: ch
                        break
                    }
                }
                if (nxt == null) {
                    LetterAnalysis(valid = false, reason = DuelRejectReason.INVALID_SCRIPT)
                } else {
                    LetterAnalysis(
                        valid = true,
                        norm = s,
                        start = s.first().toString(),
                        next = nxt.toString(),
                    )
                }
            }

            "uz" -> {
                val norm = s
                    .replace('\u02BB', '\'')
                    .replace('\u02BC', '\'')
                    .replace('\u2019', '\'')
                    .replace('\u2018', '\'')
                    .replace('`', '\'')
                if (norm.any { it !in UZ_ALPHA }) {
                    return LetterAnalysis(valid = false, reason = DuelRejectReason.INVALID_SCRIPT)
                }
                val tokens = mutableListOf<String>()
                var i = 0
                while (i < norm.length) {
                    if (i + 1 < norm.length && norm.substring(i, i + 2) in UZ_DIGRAPHS) {
                        tokens.add(norm.substring(i, i + 2))
                        i += 2
                    } else {
                        val ch = norm[i]
                        if (ch == 'c') {
                            return LetterAnalysis(valid = false, reason = DuelRejectReason.INVALID_SCRIPT)
                        }
                        if (ch != '\'') tokens.add(ch.toString())
                        i += 1
                    }
                }
                if (tokens.size < 2) {
                    return LetterAnalysis(valid = false, reason = DuelRejectReason.TOO_SHORT)
                }
                val last = tokens.last()
                val nxt = UZ_TERMINAL_MAP[last] ?: last
                LetterAnalysis(valid = true, norm = norm, start = tokens.first(), next = nxt)
            }

            else -> LetterAnalysis(valid = false, reason = DuelRejectReason.UNSUPPORTED_LANG)
        }
    }
}

/**
 * On-device duel word validator and lexicon index loaded from bundled `duel_lexicon_v2.json`.
 * Used on BOTH sender (before network) and receiver (on move arrival) so Supabase does zero word checking.
 */
class DuelWordEngine(
    val lexiconVersion: String,
    val ruleVersion: String,
    private val wordsByLang: Map<String, Map<String, DuelLexiconEntry>>,
    private val byStartLetter: Map<String, Map<String, List<DuelLexiconEntry>>>,
    private val inflectionsByLang: Map<String, Map<String, DuelInflectionTarget>>,
    private val entriesById: Map<String, Map<Long, DuelLexiconEntry>>,
    private val englishWordV2Unambiguous: Boolean = true,
) {
    private val inflectionsByFormId: Map<String, Map<String, DuelInflectionTarget>> =
        inflectionsByLang.mapValues { (lang, targets) ->
            targets.values.mapIndexed { idx, target ->
                val fid = target.formId.ifBlank { "$lang:i:${target.lemmaEntryId}:$idx" }
                fid to (if (target.formId.isBlank()) target.copy(formId = fid) else target)
            }.toMap()
        }

    fun supportsLanguage(lang: String): Boolean = lang in wordsByLang

    fun allEntries(lang: String): List<DuelLexiconEntry> =
        wordsByLang[lang]?.values?.toList().orEmpty()

    fun findById(lang: String, entryId: Long): DuelLexiconEntry? =
        entriesById[lang]?.get(entryId)

    /**
     * Deterministic opaque form ID matching backend `lexiconIndex.ts` (`§30.18.2` zero raw word wire).
     */
    fun opaqueFormId(lang: String, normWord: String, lemmaEntryId: Long, isInflectedForm: Boolean): String {
        if (isInflectedForm) {
            val inf = inflectionsByLang[lang]?.get(normWord.lowercase())
            if (inf != null && inf.formId.isNotBlank()) return inf.formId
        }
        return "$lang:w:$lemmaEntryId"
    }

    /**
     * Resolves an opaque ID-only wire payload (`<lang>:w:<id>` or `<lang>:i:<id>:<idx>`) locally (`§30.18.2`).
     */
    fun resolveApprovedForm(lang: String, formIdOrText: String, lemmaEntryId: Long?): Pair<String, String>? {
        val trimmed = formIdOrText.trim()
        if (':' in trimmed) {
            val parts = trimmed.split(':')
            val effectiveLang = parts.firstOrNull()?.takeIf { supportsLanguage(it) } ?: lang
            if (parts.size >= 4 && parts[1] == "i") {
                val target = inflectionsByFormId[effectiveLang]?.get(trimmed) ?: return null
                if (lemmaEntryId != null && lemmaEntryId != target.lemmaEntryId) return null
                return target.form to target.form
            }
            if (parts.size >= 3 && parts[1] == "w") {
                val lid = parts[2].toLongOrNull() ?: lemmaEntryId ?: return null
                val entry = entriesById[effectiveLang]?.get(lid) ?: return null
                if (lemmaEntryId != null && lemmaEntryId != entry.id) return null
                return entry.norm to entry.display.ifBlank { entry.norm }
            }
            return null
        }
        if (trimmed.isEmpty()) {
            val lid = lemmaEntryId ?: return null
            val entry = entriesById[lang]?.get(lid) ?: return null
            return entry.norm to entry.display.ifBlank { entry.norm }
        }
        return trimmed.lowercase() to trimmed
    }

    fun candidatesForLetter(
        lang: String,
        startLetter: String,
        usedLemmaIds: Set<Long>,
        minLength: Int = 2,
        topicFilter: String = "",
    ): List<DuelLexiconEntry> {
        val pool = byStartLetter[lang]?.get(startLetter.lowercase()).orEmpty()
        if (pool.isEmpty()) return emptyList()
        return pool.filter { entry ->
            entry.id !in usedLemmaIds &&
                entry.norm.length >= minLength &&
                matchesTopicFilter(entry, topicFilter)
        }
    }

    fun remainingCountByLetter(
        lang: String,
        usedLemmaIds: Set<Long>,
        minLength: Int = 2,
        topicFilter: String = "",
    ): Map<String, Int> {
        val map = byStartLetter[lang] ?: return emptyMap()
        return map.mapValues { (_, list) ->
            list.count {
                it.id !in usedLemmaIds &&
                    it.norm.length >= minLength &&
                    matchesTopicFilter(it, topicFilter)
            }
        }
    }

    fun pickFallbackNextLetter(
        lang: String,
        preferred: String,
        usedLemmaIds: Set<Long>,
        minLength: Int = 2,
        topicFilter: String = "",
    ): Pair<String, Boolean> {
        if (candidatesForLetter(lang, preferred, usedLemmaIds, minLength, topicFilter).isNotEmpty()) {
            return preferred to false
        }
        val counts = remainingCountByLetter(lang, usedLemmaIds, minLength, topicFilter)
        val best = counts.entries
            .filter { it.value > 0 }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .firstOrNull()?.key
        return (best ?: preferred) to (best != null && best != preferred)
    }

    /**
     * Sender-side check (and offline bot check). Invalid inputs never leave the device.
     */
    fun validateLocalMove(
        lang: String,
        rawInput: String,
        requiredLetter: String,
        usedLemmaIds: Set<Long>,
        minLength: Int = 2,
        topicFilter: String = "",
        nextMinLength: Int = minLength,
    ): DuelValidationResult {
        if (!supportsLanguage(lang)) {
            return DuelValidationResult.Rejected(DuelRejectReason.UNSUPPORTED_LANG, requiredLetter, minLength)
        }
        // Gameplay requires original English ASCII letters; the shared analyzer remains normalization-friendly.
        // Allow at most a single trailing ASCII space (common with mobile keyboards).
        val candidateInput = if (lang == "en") stripSingleTrailingAsciiSpace(rawInput) else rawInput
        if (lang == "en" && (candidateInput.isEmpty() || candidateInput.any { it !in 'A'..'Z' && it !in 'a'..'z' })) {
            return DuelValidationResult.Rejected(DuelRejectReason.INVALID_SCRIPT, requiredLetter, minLength)
        }
        val analysis = LetterTransitionEngine.analyze(lang, candidateInput)
        if (!analysis.valid) {
            return DuelValidationResult.Rejected(
                analysis.reason ?: DuelRejectReason.INVALID_SCRIPT,
                requiredLetter,
                minLength,
            )
        }
        if (analysis.norm.length < minLength) {
            return DuelValidationResult.Rejected(DuelRejectReason.BELOW_MIN_LENGTH, requiredLetter, minLength)
        }
        if (requiredLetter.isNotBlank() && analysis.start != requiredLetter.lowercase()) {
            return DuelValidationResult.Rejected(DuelRejectReason.WRONG_START_LETTER, requiredLetter, minLength)
        }

        val direct = wordsByLang[lang]?.get(analysis.norm)
        if (direct != null) {
            if (direct.id in usedLemmaIds) {
                return DuelValidationResult.Rejected(DuelRejectReason.ALREADY_USED_LEMMA, requiredLetter, minLength)
            }
            if (!matchesTopicFilter(direct, topicFilter)) {
                return DuelValidationResult.Rejected(DuelRejectReason.OUT_OF_TOPIC, requiredLetter, minLength)
            }
            val (nextLetter, fallbackUsed) = pickFallbackNextLetter(
                lang = lang,
                preferred = direct.next,
                usedLemmaIds = usedLemmaIds + direct.id,
                minLength = nextMinLength,
                topicFilter = topicFilter,
            )
            return DuelValidationResult.Accepted(
                normWord = direct.norm,
                displayWord = direct.display.ifBlank { direct.norm },
                lemmaEntryId = direct.id,
                nextLetter = nextLetter,
                isInflectedForm = false,
                pos = direct.pos,
                frequency = direct.frequency,
                usedFallbackLetter = fallbackUsed,
            )
        }

        val inflected = inflectionsByLang[lang]?.get(analysis.norm)
        if (inflected != null) {
            if (inflected.lemmaEntryId in usedLemmaIds) {
                return DuelValidationResult.Rejected(DuelRejectReason.ALREADY_USED_LEMMA, requiredLetter, minLength)
            }
            val parent = entriesById[lang]?.get(inflected.lemmaEntryId)
            if (parent != null && !matchesTopicFilter(parent, topicFilter)) {
                return DuelValidationResult.Rejected(DuelRejectReason.OUT_OF_TOPIC, requiredLetter, minLength)
            }
            val (nextLetter, fallbackUsed) = pickFallbackNextLetter(
                lang = lang,
                preferred = inflected.next,
                usedLemmaIds = usedLemmaIds + inflected.lemmaEntryId,
                minLength = nextMinLength,
                topicFilter = topicFilter,
            )
            return DuelValidationResult.Accepted(
                normWord = inflected.form,
                displayWord = inflected.form,
                lemmaEntryId = inflected.lemmaEntryId,
                nextLetter = nextLetter,
                isInflectedForm = true,
                pos = parent?.pos.orEmpty(),
                frequency = parent?.frequency ?: 0,
                usedFallbackLetter = fallbackUsed,
            )
        }

        return DuelValidationResult.Rejected(DuelRejectReason.NOT_IN_LEXICON, requiredLetter, minLength)
    }

    /**
     * Exact English online word-v2 membership and turn check. No database query,
     * no offline fallback-letter scan, no arbitrary text or opaque ID fallback.
     * This is intentionally not the legacy local/bot normalization contract.
     */
    internal fun validateCanonicalEnglishWireWord(
        word: String,
        requiredLetter: String,
        usedLemmaIds: Set<Long>,
        minLength: Int,
        topicFilter: String,
        revokedFormIds: Set<String>,
    ): VerifiedEnglishDuelWord? {
        if (!englishWordV2Unambiguous || !EnglishDuelWordWireV2.isCanonicalWord(word) ||
            minLength !in 1..32 ||
            word.length < minLength ||
            requiredLetter.length != 1 || requiredLetter[0] !in 'a'..'z' ||
            word[0] != requiredLetter[0]) return null
        val direct = wordsByLang["en"]?.get(word)
        val inflected = inflectionsByLang["en"]?.get(word)
        // Ambiguous base/inflection spelling cannot be resolved by client choice.
        if (direct != null && inflected != null) return null
        if (direct != null) {
            val formId = "en:w:${direct.id}"
            if (direct.id <= 0 || direct.id in usedLemmaIds || formId in revokedFormIds ||
                direct.norm != word || direct.start != requiredLetter ||
                direct.next.length != 1 || direct.next[0] !in 'a'..'z' ||
                !matchesTopicFilter(direct, topicFilter)) return null
            return VerifiedEnglishDuelWord(word, direct.id, formId, direct.next)
        }
        if (inflected == null || inflected.form != word || inflected.lemmaEntryId <= 0 ||
            inflected.lemmaEntryId in usedLemmaIds || inflected.formId.isBlank() ||
            inflected.formId in revokedFormIds || inflected.next.length != 1 ||
            inflected.next[0] !in 'a'..'z') return null
        val lemma = entriesById["en"]?.get(inflected.lemmaEntryId) ?: return null
        if (!matchesTopicFilter(lemma, topicFilter)) return null
        return VerifiedEnglishDuelWord(word, inflected.lemmaEntryId, inflected.formId, inflected.next)
    }

    /**
     * Receiver-side peer verification on incoming remote moves from Supabase.
     * Catches any tampered/modded sender client without putting lexicon load on Supabase.
     */
    fun verifyPeerMove(
        lang: String,
        submittedText: String,
        expectedStartLetter: String,
        claimedLemmaEntryId: Long?,
        claimedNextLetter: String,
        usedLemmaIds: Set<Long>,
        minLength: Int = 2,
        topicFilter: String = "",
    ): PeerVerifyResult {
        if (!supportsLanguage(lang)) return PeerVerifyResult.Invalid("UNSUPPORTED_LANG")
        val check = validateLocalMove(
            lang = lang,
            rawInput = submittedText,
            requiredLetter = expectedStartLetter,
            usedLemmaIds = usedLemmaIds,
            minLength = minLength,
            topicFilter = topicFilter,
        )
        return when (check) {
            is DuelValidationResult.Rejected -> PeerVerifyResult.Invalid(check.reason.name)
            is DuelValidationResult.Accepted -> {
                if (claimedLemmaEntryId != null && claimedLemmaEntryId != check.lemmaEntryId) {
                    PeerVerifyResult.Invalid("LEMMA_ID_MISMATCH")
                } else if (claimedNextLetter.isNotBlank() &&
                    claimedNextLetter.lowercase() != check.nextLetter.lowercase()
                ) {
                    PeerVerifyResult.Invalid("NEXT_LETTER_MISMATCH")
                } else {
                    PeerVerifyResult.Valid
                }
            }
        }
    }

    private fun matchesTopicFilter(entry: DuelLexiconEntry, filter: String): Boolean {
        val f = filter.trim().lowercase()
        if (f.isEmpty() || f == "all") return true
        return when (f) {
            "ielts" -> entry.examTag.equals("ielts", ignoreCase = true)
            "toefl" -> entry.examTag.equals("toefl", ignoreCase = true)
            "torfl", "torfl_patent" -> entry.examTag.startsWith("torfl", ignoreCase = true)
            else -> entry.topic.equals(f, ignoreCase = true)
        }
    }

    companion object {
        fun fromAssets(context: Context): DuelWordEngine =
            context.assets.open("duel_lexicon_v2.json").use { fromStream(it) }

        fun fromStream(stream: InputStream): DuelWordEngine {
            val root = MiniJson.asObj(MiniJson.parse(InputStreamReader(stream, Charsets.UTF_8)))
            val lexiconVersion = MiniJson.asStr(root["lexicon_version"]).orEmpty()
            val ruleVersion = MiniJson.asStr(root["rule_version"]).orEmpty()

            val wordsByLang = mutableMapOf<String, Map<String, DuelLexiconEntry>>()
            val byStartLetter = mutableMapOf<String, Map<String, List<DuelLexiconEntry>>>()
            val entriesById = mutableMapOf<String, Map<Long, DuelLexiconEntry>>()

            // V2 fails closed for ambiguous spellings; V1 retains historical map behavior.
            var englishWordV2Unambiguous = true
            val wordsObj = MiniJson.asObj(root["words"])
            for ((lang, rawList) in wordsObj) {
                val wordMap = HashMap<String, DuelLexiconEntry>(20_000)
                val startMap = HashMap<String, MutableList<DuelLexiconEntry>>(40)
                val idMap = HashMap<Long, DuelLexiconEntry>(20_000)

                for (rowAny in MiniJson.asArr(rawList)) {
                    val row = MiniJson.asArr(rowAny)
                    if (row.size < 6) continue
                    val id = (row[0] as? Number)?.toLong() ?: continue
                    val norm = MiniJson.asStr(row[1]) ?: continue
                    val start = MiniJson.asStr(row[2]) ?: continue
                    val next = MiniJson.asStr(row[3]) ?: continue
                    val freq = MiniJson.asInt(row[4], 0)
                    val pos = MiniJson.asStr(row[5]).orEmpty()
                    val topic = if (row.size > 6) MiniJson.asStr(row[6]).orEmpty() else ""
                    val exam = if (row.size > 7) MiniJson.asStr(row[7]).orEmpty() else ""
                    val disp = if (row.size > 8) MiniJson.asStr(row[8]).orEmpty() else ""
                    val entry = DuelLexiconEntry(
                        id = id,
                        norm = norm,
                        start = start,
                        next = next,
                        frequency = freq,
                        pos = pos,
                        topic = topic,
                        examTag = exam,
                        display = disp.ifBlank { norm },
                    )
                    if (wordMap.put(norm, entry) != null && lang == "en") englishWordV2Unambiguous = false
                    idMap[id] = entry
                    startMap.getOrPut(start) { mutableListOf() }.add(entry)
                }
                wordsByLang[lang] = wordMap
                byStartLetter[lang] = startMap
                entriesById[lang] = idMap
            }

            val inflectionsByLang = mutableMapOf<String, Map<String, DuelInflectionTarget>>()
            val infObj = MiniJson.asObj(root["inflections"])
            for ((lang, rawList) in infObj) {
                val map = HashMap<String, DuelInflectionTarget>(12_000)
                for ((idx, rowAny) in MiniJson.asArr(rawList).withIndex()) {
                    val row = MiniJson.asArr(rowAny)
                    if (row.size < 3) continue
                    val form = MiniJson.asStr(row[0]) ?: continue
                    val lemmaId = (row[1] as? Number)?.toLong() ?: continue
                    val nxt = MiniJson.asStr(row[2]) ?: continue
                    val fid = "$lang:i:$lemmaId:$idx"
                    if (map.put(form, DuelInflectionTarget(form = form, lemmaEntryId = lemmaId, next = nxt, formId = fid)) != null && lang == "en") {
                        englishWordV2Unambiguous = false
                    }
                    if (lang == "en" && wordsByLang[lang]?.containsKey(form) == true) englishWordV2Unambiguous = false
                }
                inflectionsByLang[lang] = map
            }

            return DuelWordEngine(
                lexiconVersion = lexiconVersion,
                ruleVersion = ruleVersion,
                wordsByLang = wordsByLang,
                byStartLetter = byStartLetter,
                inflectionsByLang = inflectionsByLang,
                entriesById = entriesById,
                englishWordV2Unambiguous = englishWordV2Unambiguous,
            )
        }
    }
}
