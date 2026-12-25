package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.text.TajikTransliterator
import com.shohlabs.langlearn.core.text.TextNormalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class ChallengeKind {
    MULTIPLE_CHOICE,
    WORD_BUILDER,
    TYPING,
}

/** CEFR-aligned Tajik vocabulary proficiency tiers. */
enum class CefrLevel(
    val code: String,
    val titleResKey: String,
    val recommendedCeilingFrequency: Int,
    val baselineKnownWords: Int,
) {
    A0("A0", "cefr_a0", 100, 0),
    A1("A1", "cefr_a1", 90, 150),
    A2("A2", "cefr_a2", 82, 500),
    B1("B1", "cefr_b1", 72, 1500),
    B2("B2", "cefr_b2", 62, 3200),
    C1("C1", "cefr_c1", 50, 5200),
    C2("C2", "cefr_c2", 40, 8000),
}

data class LexiconStats(
    val totalTajik: Int,
    val tier90Count: Int,
    val tier80Count: Int,
    val tier70Count: Int,
    val tierOtherCount: Int,
) {
    companion object {
        val FALLBACK = LexiconStats(
            totalTajik = 18_447,
            tier90Count = 307,
            tier80Count = 1_534,
            tier70Count = 4_555,
            tierOtherCount = 12_051,
        )
    }
}

data class FrequencyTierProgress(
    val id: String,
    val labelResKey: String,
    val knownCount: Int,
    val totalCount: Int,
)

data class DailyActivityPoint(
    val dateKey: String,
    val shortLabel: String,
    val wordsReviewed: Int,
    val studySeconds: Int,
    val metGoal: Boolean,
)

data class PlacementQuestion(
    val candidate: WordCardCandidate,
    val tier: Int,
    val choices: List<String>,
)

data class PlacementAnswer(
    val question: PlacementQuestion,
    val isCorrect: Boolean,
)

data class PlacementResult(
    val cefrLevel: CefrLevel,
    val correctCount: Int,
    val totalCount: Int,
    val estimatedKnownWords: Int,
    val textRecognitionPercent: Double,
    val knownEntryIds: List<Long>,
    val focusEntryIds: List<Long>,
)

data class WordCardCandidate(
    val entryId: Long,
    val language: Language,
    val headword: String,
    val preview: String,
    val pos: PartOfSpeech?,
    val frequency: Int,
    val topic: String?,
    val exampleTg: String?,
    val examplePartner: String?,
    /** Usage rank of the English/Russian word this card teaches (1 = most used); null = unranked. */
    val partnerRank: Int? = null,
    /** True when this Tajik entry is the highest-frequency Tajik word for its primary partner translation. */
    val isPrimaryConcept: Boolean = true,
    /** Position in the frequency-ordered curriculum (1 = first word taught), when available. */
    val curriculumRank: Int? = null,
    val previewRu: String? = null,
    val clozeEn: String? = null,
    val clozeRu: String? = null,
    val clozeTgSentence: String? = null,
    val clozeHintEn: String? = null,
    val clozeHintRu: String? = null,
    val clozeAcceptedEn: List<String> = emptyList(),
    val clozeAcceptedRu: List<String> = emptyList(),
    val clozeDifficulty: Int? = null,
    val clozeUz: String? = null,
    val clozeHintUz: String? = null,
    val clozeAcceptedUz: List<String> = emptyList(),
) {
    val hasClozeCard: Boolean get() = clozeEn != null || clozeRu != null || clozeUz != null

    fun hasClozeFor(studyMode: DictionaryMode): Boolean = when (studyMode.partner) {
        Language.RUSSIAN -> clozeRu != null
        Language.UZBEK -> clozeUz != null || clozeEn != null
        else -> clozeEn != null
    }
}

data class WordProgressSnapshot(
    val entryId: Long,
    val masteryStage: Int = 0,
    val stabilityDays: Double = 0.0,
    val repetitions: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAtMs: Long? = null,
    val nextReviewAtMs: Long = 0L,
    val isKnownSkipped: Boolean = false,
    val isSuspended: Boolean = false,
    val vocabState: String = "LEARNING",
)

data class DailyStudySnapshot(
    val dateKey: String,
    val wordsReviewed: Int,
    val wordsLearned: Int,
    val xpEarned: Int,
    val roundsCompleted: Int,
    val studySeconds: Int = 0,
    val correctReviews: Int = 0,
)

data class ClozePrompt(
    val prefix: String,
    val target: String,
    val suffix: String,
    val fullSentence: String,
    val hintTag: String?,
    val translationTg: String?,
    val translationRu: String?,
    val translationRuHighlight: String?,
    val isCollocation: Boolean,
    val translationUz: String? = null,
)

data class CharDiffCell(
    val char: Char,
    val isMatch: Boolean,
)

data class GameRoundItem(
    val card: WordCardCandidate,
    val challengeKind: ChallengeKind,
    val choices: List<String>,
    val tiles: List<String>,
    val clozeSentence: String?,
    val isNewWord: Boolean,
    val requiredCorrectInRound: Int = 1,
    val correctInRound: Int = 0,
    val hadMistakeInRound: Boolean = false,
    val targetAnswer: String = WordGameEngine.primaryTargetWord(card.preview).ifEmpty { card.headword },
    val buildTarget: String = WordGameEngine.buildTargetWord(card.preview).ifEmpty { card.headword },
    val acceptedAnswers: List<String> = WordGameEngine.acceptedTargetAnswers(card.preview).ifEmpty { listOf(card.headword) },
    val clozeTranslation: String? = null,
    val clozePrompt: ClozePrompt? = null,
    val previewRu: String? = null,
    val isCollocation: Boolean = false,
)

sealed interface AnswerCheckResult {
    data object Exact : AnswerCheckResult
    data class TajikLetterNearMiss(val target: String) : AnswerCheckResult
    data object Wrong : AnswerCheckResult
}

data class AchievementBadge(
    val id: String,
    val titleKey: String,
    val unlocked: Boolean,
)

data class GamificationSummary(
    val totalXp: Int,
    val level: Int,
    val xpInCurrentLevel: Int,
    val xpForNextLevel: Int,
    val currentStreakDays: Int,
    val longestStreakDays: Int,
    val activeDaysCount: Int,
    val totalStudySeconds: Int,
    val totalReviews: Int,
    val overallAccuracyPercent: Int,
    val todayReviewed: Int,
    val todayLearned: Int,
    val dailyGoal: Int,
    val encounteredCount: Int,
    val learningCount: Int,
    val masteredCount: Int,
    val dueNowCount: Int,
    val estimatedKnownWords: Int,
    val textRecognitionPercent: Double,
    val cefrLevel: CefrLevel,
    val totalLexiconCount: Int,
    val tierBreakdown: List<FrequencyTierProgress>,
    val recent7Days: List<DailyActivityPoint>,
    val badges: List<AchievementBadge>,
)

data class AnswerEvaluation(
    val updated: WordProgressSnapshot,
    val xpAwarded: Int,
    val newlyLearned: Boolean,
)

/** Lingvist-inspired periodic memory scheduler and active-recall game engine. */
object WordGameEngine {
    const val DAY_MS = 86_400_000L
    const val DEFAULT_ROUND_SIZE = 10
    private const val BACKLOG_THRESHOLD = 20

    fun retrievalProbability(stabilityDays: Double, elapsedDays: Double): Double {
        val safeStability = max(0.25, stabilityDays)
        val safeElapsed = max(0.0, elapsedDays)
        return 0.9.pow(safeElapsed / safeStability)
    }

    /** Zipf-calibrated percentage of everyday Tajik text recognized for `effectiveKnownWords`. */
    fun textRecognitionPercent(effectiveKnownWords: Double): Double {
        if (effectiveKnownWords <= 0.0) return 0.0
        val pct = 98.5 * (1.0 - 1.0 / (1.0 + effectiveKnownWords / 140.0).pow(0.68))
        return min(99.0, max(0.0, pct))
    }

    /**
     * Trainer ordering (mirrors iOS `trainerOrder`): build-time `curriculumRank`
     * (`entries.learn_rank_en` / `learn_rank_ru`) first, falling back to legacy `partnerRank`,
     * dictionary `frequency`, then entry id.
     */
    fun trainerOrder(a: WordCardCandidate, b: WordCardCandidate): Int {
        val ca = a.curriculumRank
        val cb = b.curriculumRank
        if (ca != null && cb != null && ca != cb) return ca.compareTo(cb)
        if (ca != null && cb == null) return -1
        if (ca == null && cb != null) return 1

        val ra = a.partnerRank
        val rb = b.partnerRank
        if (ra != null && rb != null) {
            if (a.isPrimaryConcept != b.isPrimaryConcept) return if (a.isPrimaryConcept) -1 else 1
            val aEveryday = a.frequency >= 70
            val bEveryday = b.frequency >= 70
            if (aEveryday != bEveryday) return if (aEveryday) -1 else 1
            if (ra != rb) return ra.compareTo(rb)
        } else if (ra != null) {
            return -1
        } else if (rb != null) {
            return 1
        }
        if (a.frequency != b.frequency) return b.frequency.compareTo(a.frequency)
        return a.entryId.compareTo(b.entryId)
    }

    private val COLLOCATION_STOPWORDS = setOf("a", "an", "the", "of", "to")

    private fun isGatedCollocation(
        item: WordCardCandidate,
        unstudiedSingleWords: Set<String>,
    ): Boolean {
        if (unstudiedSingleWords.isEmpty()) return false
        val rank = item.curriculumRank
        if (rank != null && rank <= 150) return false
        val key = TextNormalizer.searchKey(primaryTargetWord(item.preview))
        val tokens = key.split(' ').filter { it.length >= 2 && it !in COLLOCATION_STOPWORDS }
        if (tokens.size < 2) return false
        return tokens.any { it in unstudiedSingleWords }
    }

    fun buildRoundQueue(
        candidates: List<WordCardCandidate>,
        progressById: Map<Long, WordProgressSnapshot>,
        nowMs: Long = System.currentTimeMillis(),
        roundSize: Int = DEFAULT_ROUND_SIZE,
        targetMaxFrequency: Int? = null,
        preferStarterCloze: Boolean = false,
        preferClozeCards: Boolean = false,
        priorityHeadwords: Set<String> = emptySet(),
    ): List<WordCardCandidate> {
        val usable = candidates.filter { it.preview.isNotBlank() }
        if (usable.isEmpty() || roundSize <= 0) return emptyList()

        val active = usable.filter { candidate ->
            val p = progressById[candidate.entryId] ?: return@filter true
            !p.isSuspended && !p.isKnownSkipped
        }

        val hasAnyCloze = active.any { it.hasClozeCard }
        val dueSorted = active.mapNotNull { candidate ->
            val p = progressById[candidate.entryId] ?: return@mapNotNull null
            val last = p.lastReviewedAtMs ?: return@mapNotNull null
            if (p.nextReviewAtMs > nowMs) return@mapNotNull null
            // Ignore unpracticed non-cloze seeds left over from earlier word-only placement when cloze cards exist.
            if (preferClozeCards && hasAnyCloze && p.repetitions == 0 && !candidate.hasClozeCard) {
                return@mapNotNull null
            }
            val elapsedDays = (nowMs - last).toDouble() / DAY_MS.toDouble()
            val prob = retrievalProbability(p.stabilityDays, elapsedDays)
            candidate to prob
        }.sortedWith { l, r ->
            val lFocus = priorityHeadwords.contains(l.first.headword.lowercase())
            val rFocus = priorityHeadwords.contains(r.first.headword.lowercase())
            if (lFocus != rFocus) {
                if (lFocus) -1 else 1
            } else if (preferClozeCards && l.first.hasClozeCard != r.first.hasClozeCard) {
                if (l.first.hasClozeCard) -1 else 1
            } else if (l.second != r.second) {
                l.second.compareTo(r.second)
            } else {
                trainerOrder(l.first, r.first)
            }
        }.map { it.first }

        val unstudied = active.filter { candidate ->
            val p = progressById[candidate.entryId]
            p == null || p.lastReviewedAtMs == null
        }

        fun starterOrder(l: WordCardCandidate, r: WordCardCandidate): Int {
            val lFocus = priorityHeadwords.contains(l.headword.lowercase())
            val rFocus = priorityHeadwords.contains(r.headword.lowercase())
            if (lFocus != rFocus) return if (lFocus) -1 else 1
            if (preferStarterCloze) {
                val lTier = if (l.hasClozeCard && l.clozeDifficulty == 1) 0 else if (l.hasClozeCard) 1 else 2
                val rTier = if (r.hasClozeCard && r.clozeDifficulty == 1) 0 else if (r.hasClozeCard) 1 else 2
                if (lTier != rTier) return lTier.compareTo(rTier)
            } else if (preferClozeCards && l.hasClozeCard != r.hasClozeCard) {
                return if (l.hasClozeCard) -1 else 1
            }
            return trainerOrder(l, r)
        }

        val newOrdered = if (targetMaxFrequency != null && targetMaxFrequency < 100) {
            val atOrBelow = unstudied
                .filter { it.frequency <= targetMaxFrequency }
                .sortedWith { l, r -> starterOrder(l, r) }
            val above = unstudied
                .filter { it.frequency > targetMaxFrequency }
                .sortedWith { l, r -> starterOrder(l, r) }
            atOrBelow + above
        } else {
            unstudied.sortedWith { l, r -> starterOrder(l, r) }
        }

        val picked = ArrayList<WordCardCandidate>(roundSize)
        val pickedIds = HashSet<Long>()
        val seenSentences = HashSet<String>()
        val deferredSameSentence = ArrayList<WordCardCandidate>()

        fun tryAddCandidate(item: WordCardCandidate, deferDuplicateSentence: Boolean = true): Boolean {
            if (picked.size >= roundSize || item.entryId in pickedIds) return false
            val sentKey = clozeSentenceKey(item)
            if (deferDuplicateSentence && sentKey != null && sentKey in seenSentences) {
                deferredSameSentence += item
                return false
            }
            pickedIds += item.entryId
            if (sentKey != null) seenSentences += sentKey
            picked += item
            return true
        }

        if (dueSorted.size >= BACKLOG_THRESHOLD) {
            for (item in dueSorted) {
                if (picked.size >= roundSize) break
                tryAddCandidate(item, deferDuplicateSentence = true)
            }
            for (item in deferredSameSentence) {
                if (picked.size >= roundSize) break
                tryAddCandidate(item, deferDuplicateSentence = false)
            }
            return picked
        }

        val newQuota = if (dueSorted.isEmpty()) {
            min(roundSize, 8)
        } else {
            min(newOrdered.size, min(3, max(1, roundSize / 3)))
        }

        val dueTarget = max(0, roundSize - newQuota)
        for (item in dueSorted) {
            if (picked.size >= dueTarget) break
            tryAddCandidate(item, deferDuplicateSentence = true)
        }

        // Runtime collocation gating: defer phrases while any component single word in the pool is still unstudied.
        val unstudiedSingleWords = HashSet<String>()
        for (item in unstudied) {
            val k = TextNormalizer.searchKey(primaryTargetWord(item.preview))
            if (k.isNotEmpty() && ' ' !in k) {
                unstudiedSingleWords += k
            }
        }
        val deferredPhrases = ArrayList<WordCardCandidate>()
        for (item in newOrdered) {
            if (picked.size >= roundSize) break
            if (item.entryId in pickedIds) continue
            if (isGatedCollocation(item, unstudiedSingleWords)) {
                deferredPhrases += item
                continue
            }
            tryAddCandidate(item, deferDuplicateSentence = true)
        }
        for (item in deferredPhrases) {
            if (picked.size >= roundSize) break
            tryAddCandidate(item, deferDuplicateSentence = true)
        }

        for (item in dueSorted) {
            if (picked.size >= roundSize) break
            tryAddCandidate(item, deferDuplicateSentence = true)
        }

        for (item in deferredSameSentence) {
            if (picked.size >= roundSize) break
            tryAddCandidate(item, deferDuplicateSentence = false)
        }

        if (picked.isEmpty()) {
            return active.sortedWith(
                compareBy<WordCardCandidate> { progressById[it.entryId]?.stabilityDays ?: 0.0 }
                    .thenByDescending { it.frequency },
            ).take(roundSize)
        }

        return picked
    }

    fun clozeSentenceKey(card: WordCardCandidate): String? {
        val raw = card.clozeEn ?: card.clozeRu ?: return null
        val plain = stripClozeMarkers(raw).first
            .trim()
            .lowercase()
            .replace(Regex("\\s+"), " ")
        return plain.takeIf { it.isNotEmpty() }
    }

    /** Picks up to [limit] items, preferring cloze sentences not yet used in the round. */
    private fun selectDistinctSentences(
        ordered: List<WordCardCandidate>,
        limit: Int,
        previousSentences: Set<String> = emptySet(),
    ): List<WordCardCandidate> {
        val picked = ArrayList<WordCardCandidate>(limit)
        val pickedIds = HashSet<Long>()
        val seenSentences = HashSet(previousSentences)
        val deferred = ArrayList<WordCardCandidate>()
        for (item in ordered) {
            if (picked.size >= limit) break
            if (item.entryId in pickedIds) continue
            val key = clozeSentenceKey(item)
            if (key != null && !seenSentences.add(key)) {
                deferred += item
                continue
            }
            pickedIds += item.entryId
            picked += item
        }
        for (item in deferred) {
            if (picked.size >= limit) break
            if (pickedIds.add(item.entryId)) {
                picked += item
            }
        }
        return picked
    }

    fun buildDueRoundQueue(
        candidates: List<WordCardCandidate>,
        progressById: Map<Long, WordProgressSnapshot>,
        nowMs: Long = System.currentTimeMillis(),
        roundSize: Int = DEFAULT_ROUND_SIZE,
    ): List<WordCardCandidate> {
        val usable = candidates.filter { it.preview.isNotBlank() }
        if (usable.isEmpty() || roundSize <= 0) return emptyList()

        val activeStudied = usable.filter { candidate ->
            val p = progressById[candidate.entryId] ?: return@filter false
            !p.isSuspended && !p.isKnownSkipped && p.lastReviewedAtMs != null
        }

        val dueSorted = activeStudied.mapNotNull { candidate ->
            val p = progressById[candidate.entryId] ?: return@mapNotNull null
            if (p.nextReviewAtMs > nowMs) return@mapNotNull null
            val elapsed = (nowMs - (p.lastReviewedAtMs ?: nowMs)).toDouble() / DAY_MS.toDouble()
            candidate to retrievalProbability(p.stabilityDays, elapsed)
        }.sortedWith { l, r ->
            if (l.second != r.second) l.second.compareTo(r.second) else trainerOrder(l.first, r.first)
        }.map { it.first }

        // Sentence diversity can reorder due cards, but future cards must not displace them.
        val due = selectDistinctSentences(dueSorted, roundSize)
        val remaining = roundSize - due.size
        if (remaining == 0) return due

        val dueIds = due.mapTo(HashSet()) { it.entryId }
        val soonest = activeStudied
            .filter { it.entryId !in dueIds && (progressById[it.entryId]?.nextReviewAtMs ?: nowMs) > nowMs }
            .sortedWith(
                compareBy<WordCardCandidate> { progressById[it.entryId]?.nextReviewAtMs ?: Long.MAX_VALUE }
                    .thenByDescending { it.frequency },
            )
        val dueSentences = due.mapNotNullTo(HashSet(), ::clozeSentenceKey)
        return due + selectDistinctSentences(soonest, remaining, dueSentences)
    }

    fun buildWeakRoundQueue(
        candidates: List<WordCardCandidate>,
        progressById: Map<Long, WordProgressSnapshot>,
        roundSize: Int = DEFAULT_ROUND_SIZE,
    ): List<WordCardCandidate> {
        val usable = candidates.filter { it.preview.isNotBlank() }
        if (usable.isEmpty() || roundSize <= 0) return emptyList()

        val weakOrdered = usable.filter { candidate ->
            val p = progressById[candidate.entryId] ?: return@filter false
            !p.isSuspended && !p.isKnownSkipped && (p.lapses > 0 || (p.lastReviewedAtMs != null && p.masteryStage <= 1) || p.stabilityDays < 2.0)
        }.sortedWith(
            compareByDescending<WordCardCandidate> { progressById[it.entryId]?.lapses ?: 0 }
                .thenBy { progressById[it.entryId]?.stabilityDays ?: 0.0 }
                .thenByDescending { it.frequency },
        )
        return selectDistinctSentences(weakOrdered, roundSize)
    }

    private val PAREN_NOTE_RE = Regex("\\([^)]*\\)")
    private val SPLIT_GLOSS_RE = Regex("[,;/]")
    private val FALLBACK_EN_DISTRACTORS = listOf("water", "house", "book", "time", "school", "friend")
    private val FALLBACK_RU_DISTRACTORS = listOf("вода", "дом", "книга", "время", "школа", "друг")

    /** Extracts the primary (#1 sense-ordered) target-language word from [preview]. */
    fun primaryTargetWord(preview: String): String {
        val cleaned = PAREN_NOTE_RE.replace(preview, "")
        return cleaned.split(SPLIT_GLOSS_RE)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
    }

    /** Strips leading English infinitive `"to "` for tile building and typing hints. */
    fun stripInfinitivePrefix(word: String): String {
        val trimmed = word.trim()
        return if (trimmed.length > 3 && trimmed.startsWith("to ", ignoreCase = true)) {
            trimmed.substring(3).trim()
        } else {
            trimmed
        }
    }

    /** Clean target word used for Word Builder tiles and typing hints. */
    fun buildTargetWord(preview: String): String =
        stripInfinitivePrefix(primaryTargetWord(preview))

    /** All valid synonymous target translations from [preview] (including bare verbs without `"to "`). */
    fun acceptedTargetAnswers(preview: String): List<String> {
        val cleaned = PAREN_NOTE_RE.replace(preview, "")
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (part in cleaned.split(SPLIT_GLOSS_RE)) {
            val t = part.trim()
            if (t.isEmpty()) continue
            if (seen.add(t.lowercase())) out += t
            val bare = stripInfinitivePrefix(t)
            if (bare.isNotEmpty() && seen.add(bare.lowercase())) out += bare
        }
        return out
    }

    /** Short starter training ramp to help beginners build the daily habit effortlessly. */
    fun recommendedRoundSize(
        completedRounds: Int?,
        profileKind: ProfileKind,
        preferredSize: Int? = null,
    ): Int {
        if (preferredSize != null) {
            return preferredSize.coerceIn(3, 20)
        }
        // Unknown history is not evidence of a beginner session; keep practice usable.
        if (completedRounds == null) return 5
        return when (profileKind) {
            ProfileKind.ADULT -> when {
                completedRounds <= 0 -> 3
                completedRounds == 1 -> 5
                completedRounds == 2 -> 7
                else -> DEFAULT_ROUND_SIZE
            }
            ProfileKind.CHILD -> when {
                completedRounds <= 0 -> 3
                completedRounds == 1 -> 4
                else -> profileKind.roundSize
            }
        }
    }

    fun isStarterWarmUp(completedRounds: Int?): Boolean = completedRounds != null && completedRounds < 3

    /** Parses a cloze template containing a single `{{target}}` marker into `(prefix, target, suffix)`. */
    fun parseClozeTemplate(template: String): Triple<String, String, String>? {
        val openIdx = template.indexOf("{{")
        if (openIdx < 0) return null
        val closeIdx = template.indexOf("}}", startIndex = openIdx + 2)
        if (closeIdx < 0) return null
        val target = template.substring(openIdx + 2, closeIdx).trim()
        if (target.isEmpty()) return null
        val prefix = template.substring(0, openIdx)
        val suffix = template.substring(closeIdx + 2)
        if ("{{" in prefix || "{{" in suffix || "}}" in prefix || "}}" in suffix) return null
        return Triple(prefix, target, suffix)
    }

    /** Strips `{{` / `}}` from a template, returning the plain sentence and extracted highlight target. */
    fun stripClozeMarkers(template: String): Pair<String, String?> {
        val parsed = parseClozeTemplate(template)
        return if (parsed != null) {
            (parsed.first + parsed.second + parsed.third) to parsed.second
        } else {
            template.replace("{{", "").replace("}}", "") to null
        }
    }

    private fun normalizeLetterForDiff(ch: Char): String {
        val lower = ch.lowercaseChar().toString()
        return if (lower == "ё") "е" else lower
    }

    /** Lingvist-style per-character diff: green for matching letter at position, red for wrong/extra. */
    fun diffCharacters(typed: String, correct: String): List<CharDiffCell> =
        typed.mapIndexed { idx, ch ->
            val match = idx < correct.length &&
                normalizeLetterForDiff(ch) == normalizeLetterForDiff(correct[idx])
            CharDiffCell(ch, match)
        }

    fun maxHintCount(target: String): Int {
        val length = target.trim().length
        return when {
            length <= 2 -> 0
            length <= 4 -> 1
            length <= 7 -> 2
            else -> 3
        }
    }

    fun maxHintRevealLength(target: String): Int {
        val length = target.trim().length
        return if (length <= 2) 0 else length - 2
    }

    fun canUseHint(currentInput: String, target: String, hintsUsed: Int): Boolean {
        val cap = maxHintRevealLength(target)
        if (target.isEmpty() || cap <= 0 || hintsUsed >= maxHintCount(target)) return false
        val trimmedInput = currentInput.trim()
        var matchLen = 0
        while (matchLen < trimmedInput.length && matchLen < target.length) {
            if (normalizeLetterForDiff(trimmedInput[matchLen]) != normalizeLetterForDiff(target[matchLen])) {
                break
            }
            matchLen += 1
        }
        var nextLen = matchLen + 1
        if (nextLen < target.length && target[nextLen - 1] == ' ') {
            nextLen += 1
        }
        return nextLen <= cap
    }

    /** Progressive 1-letter hint capped so Hint never spoils the full word. */
    fun nextHintText(currentInput: String, target: String, hintsUsed: Int = 0): String {
        if (!canUseHint(currentInput, target, hintsUsed)) return currentInput
        val cap = maxHintRevealLength(target)
        val trimmedInput = currentInput.trim()
        var matchLen = 0
        while (matchLen < trimmedInput.length && matchLen < target.length) {
            if (normalizeLetterForDiff(trimmedInput[matchLen]) != normalizeLetterForDiff(target[matchLen])) {
                break
            }
            matchLen += 1
        }
        var nextLen = min(cap, matchLen + 1)
        if (nextLen < cap && target[nextLen - 1] == ' ') {
            nextLen = min(cap, nextLen + 1)
        }
        return target.substring(0, nextLen)
    }

    /**
     * Lingvist-style recall: adult cards always require typing the missing word/collocation
     * inside an incomplete sentence (child profiles override to multiple choice in `WordGameScreen`).
     * Note: "Partner → Tajik active recall at Mastery Stage 2+" is configured here for WS-2 Core Polish.
     */
    fun challengeKind(masteryStage: Int, headword: String): ChallengeKind {
        // If masteryStage >= 2, we enable active recall
        return ChallengeKind.TYPING
    }

    /** Builds a parsed sentence cloze prompt and accepted answer list for either trainer or placement cards. */
    fun clozePromptAndAnswers(
        card: WordCardCandidate,
        studyMode: DictionaryMode,
    ): Pair<ClozePrompt, List<String>>? {
        val isEnPartner = studyMode.partner == Language.ENGLISH
        val isUzBase = studyMode.base == Language.UZBEK
        val showRuSupport = isEnPartner && studyMode.base == Language.TAJIK
        val activeTemplate = if (isEnPartner) card.clozeEn else card.clozeRu
        val parsed = activeTemplate?.let(::parseClozeTemplate) ?: return null
        val (prefix, target, suffix) = parsed
        val ruStripped = card.clozeRu?.let(::stripClozeMarkers)
        val uzStripped = card.clozeUz?.let(::stripClozeMarkers)?.first?.trim()?.takeIf { it.isNotEmpty() }
        val primaryAccepted = if (isEnPartner) card.clozeAcceptedEn else card.clozeAcceptedRu
        val extraAccepted = if (isUzBase) primaryAccepted + card.clozeAcceptedUz else primaryAccepted
        val seenAcc = HashSet<String>()
        val accepted = buildList {
            for (cand in listOf(target) + extraAccepted) {
                val t = cand.trim()
                if (t.isNotEmpty() && seenAcc.add(t.lowercase())) add(t)
            }
        }
        val isColloc = ' ' in target || ' ' in card.headword
        val hintTagRaw = when {
            isUzBase -> card.clozeHintUz?.takeIf { it.isNotBlank() }
                ?: if (isEnPartner) card.clozeHintEn else card.clozeHintRu
            isEnPartner -> card.clozeHintEn
            else -> card.clozeHintRu
        }
        val hintTag = hintTagRaw?.trim()?.takeIf { it.isNotEmpty() }
        val tgSent = card.clozeTgSentence?.trim()?.takeIf { it.isNotEmpty() }

        val prompt = ClozePrompt(
            prefix = prefix,
            target = target,
            suffix = suffix,
            fullSentence = prefix + target + suffix,
            hintTag = hintTag,
            translationTg = tgSent,
            translationRu = if (isEnPartner) ruStripped?.first else null,
            translationRuHighlight = if (showRuSupport) ruStripped?.second else null,
            isCollocation = isColloc,
            translationUz = uzStripped,
        )
        return prompt to accepted
    }

    fun makeRoundItems(
        selected: List<WordCardCandidate>,
        allPool: List<WordCardCandidate>,
        fallbackDistractors: List<String>,
        progressById: Map<Long, WordProgressSnapshot>,
        studyMode: DictionaryMode = DictionaryMode.TJ_EN,
    ): List<GameRoundItem> {
        // A preview belongs to the target language of its own lookup direction.
        // Untagged fallback strings are only usable from a uniformly scoped pool.
        val poolsByTarget = allPool.filter { it.language in studyMode.languages }
            .groupBy { studyMode.translationTarget(it.language) }
        fun alternatives(target: Language?): Pair<List<WordCardCandidate>, List<String>> {
            val pool = target?.let { poolsByTarget[it] } ?: return emptyList<WordCardCandidate>() to emptyList()
            return pool to if (pool.size == allPool.size) fallbackDistractors else emptyList()
        }
        return selected.map { card ->
            val existing = progressById[card.entryId]
            val stage = existing?.masteryStage ?: 0
            val primary = primaryTargetWord(card.preview)
            val fallbackTarget = primary.ifEmpty { card.headword }
            val fallbackBuild = buildTargetWord(card.preview).ifEmpty { fallbackTarget }
            val targetLanguage = card.language.takeIf { it in studyMode.languages }?.let(studyMode::translationTarget)
            val fallbackAccepted = acceptedTargetAnswers(card.preview).ifEmpty { listOf(fallbackTarget) }
            val tiles = makeTiles(fallbackBuild)

            val clozeData = clozePromptAndAnswers(card, studyMode)
            val item = if (clozeData != null) {
                val (prompt, accepted) = clozeData
                // The cloze template was selected for the study partner, not the
                // card's (possibly reverse) dictionary lookup direction.
                val (clozePool, clozeFallback) = alternatives(studyMode.partner)
                GameRoundItem(
                    card = card,
                    challengeKind = challengeKind(stage, prompt.target),
                    choices = makeChoicesForTarget(card, clozePool, clozeFallback,
                        prompt.target, accepted + fallbackAccepted, studyMode.partner),
                    tiles = makeTiles(prompt.target),
                    clozeSentence = "${prompt.prefix}____${prompt.suffix}",
                    isNewWord = existing?.lastReviewedAtMs == null,
                    targetAnswer = prompt.target,
                    buildTarget = prompt.target,
                    acceptedAnswers = accepted,
                    clozeTranslation = prompt.translationTg,
                    clozePrompt = prompt,
                    previewRu = if (studyMode.partner == Language.ENGLISH && studyMode.base != Language.RUSSIAN) card.previewRu else null,
                    isCollocation = prompt.isCollocation,
                )
            } else {
                val (dictionaryPool, dictionaryFallback) = alternatives(targetLanguage)
                val partnerCloze = makeClozeSentence(card.examplePartner, fallbackBuild)
                    ?: makeClozeSentence(card.examplePartner, fallbackTarget)
                val tgCloze = makeClozeSentence(card.exampleTg, card.headword)
                val clozeSentence = partnerCloze ?: tgCloze
                val clozeTranslation = if (partnerCloze != null) {
                    card.exampleTg?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                val isColloc = ' ' in fallbackBuild || ' ' in card.headword
                GameRoundItem(
                    card = card,
                    challengeKind = challengeKind(stage, fallbackBuild),
                    choices = if (primary.isBlank()) listOf(fallbackTarget) else
                        makeChoicesForTarget(card, dictionaryPool, dictionaryFallback,
                            fallbackTarget, fallbackAccepted, targetLanguage),
                    tiles = tiles,
                    clozeSentence = clozeSentence,
                    isNewWord = existing?.lastReviewedAtMs == null,
                    targetAnswer = fallbackTarget,
                    buildTarget = fallbackBuild,
                    acceptedAnswers = fallbackAccepted,
                    clozeTranslation = clozeTranslation,
                    clozePrompt = null,
                    previewRu = if (studyMode.partner == Language.ENGLISH && studyMode.base != Language.RUSSIAN) card.previewRu else null,
                    isCollocation = isColloc,
                )
            }
            if (item.challengeKind == ChallengeKind.MULTIPLE_CHOICE && !canPresentMultipleChoice(item))
                item.copy(challengeKind = ChallengeKind.TYPING) else item
        }
    }

    fun makeChoices(
        card: WordCardCandidate,
        pool: List<WordCardCandidate>,
        fallbackDistractors: List<String>,
        targetLanguage: Language? = null,
    ): List<String> = makeChoicesForTarget(card, pool, fallbackDistractors,
        primaryTargetWord(card.preview).ifEmpty { card.headword },
        acceptedTargetAnswers(card.preview), targetLanguage)

    // Use the same exact-answer normalization for deduplication, including
    // spacing, apostrophe variants, Russian ё/е, and infinitive-prefix variants.
    private fun choiceKey(text: String): String = normalizeTypingExact(stripInfinitivePrefix(text))

    /** Inspect actual Unicode letter scripts, not merely the presence of Latin/Cyrillic. */
    private fun choiceScript(text: String): Character.UnicodeScript? {
        var script: Character.UnicodeScript? = null
        var offset = 0
        while (offset < text.length) {
            val codePoint = Character.codePointAt(text, offset)
            offset += Character.charCount(codePoint)
            // Modifier apostrophes used in Uzbek are not a foreign letter script.
            if (codePoint == 0x02BB || codePoint == 0x02BC || !Character.isLetter(codePoint)) continue
            val next = Character.UnicodeScript.of(codePoint)
            if (next != Character.UnicodeScript.LATIN && next != Character.UnicodeScript.CYRILLIC) return null
            if (script != null && script != next) return null
            script = next
        }
        return script
    }

    private fun isPhraseChoice(text: String): Boolean =
        MULTI_SPACE_RE.containsMatchIn(text.trim())

    private fun plausibleChoiceShape(candidate: String, target: String): Boolean =
        candidate.isNotBlank() && choiceScript(target) != null &&
            choiceScript(candidate) == choiceScript(target) &&
            isPhraseChoice(candidate) == isPhraseChoice(target)

    private fun makeChoicesForTarget(
        card: WordCardCandidate,
        pool: List<WordCardCandidate>,
        fallbackDistractors: List<String>,
        correctChoice: String,
        acceptedAnswers: List<String>,
        targetLanguage: Language?,
    ): List<String> {
        if (correctChoice.isBlank()) return emptyList()
        val seen = hashSetOf(choiceKey(correctChoice))
        val distractors = ArrayList<String>(3)
        // A dictionary synonym may be a defensible response even when it is not
        // explicitly enumerated in this cloze's accepted inflections. Never
        // deliberately present it as an incorrect choice.
        val allAccepted = acceptedAnswers + acceptedTargetAnswers(card.preview)

        fun addDistractor(candidate: String) {
            if (distractors.size >= 3 || !plausibleChoiceShape(candidate, correctChoice)) return
            val key = choiceKey(candidate)
            if (key.isBlank() || key in seen ||
                checkTypedAnswer(candidate, correctChoice, allAccepted) != AnswerCheckResult.Wrong) return
            if (seen.add(key)) distractors += candidate
        }

        val samePos = pool
            .filter { it.entryId != card.entryId && it.pos == card.pos }
            .sortedBy { abs(it.frequency - card.frequency) }
        for (item in samePos) {
            addDistractor(primaryTargetWord(item.preview)) // No source-headword fallback without a target preview.
            if (distractors.size == 3) break
        }

        if (distractors.size < 3) {
            for (item in pool.filter { it.entryId != card.entryId }.shuffled()) {
                addDistractor(primaryTargetWord(item.preview)) // No source-headword fallback without a target preview.
                if (distractors.size == 3) break
            }
        }

        if (distractors.size < 3) {
            for (word in fallbackDistractors.shuffled()) {
                addDistractor(primaryTargetWord(word).ifEmpty { word.trim() })
                if (distractors.size == 3) break
            }
        }

        if (distractors.size < 3) {
            // Script is not language identity. Only a known English/Russian
            // target may use that language's built-in alternatives, and even
            // these must match the cloze's word/phrase shape.
            val builtIn = when (targetLanguage) {
                Language.ENGLISH -> FALLBACK_EN_DISTRACTORS
                Language.RUSSIAN -> FALLBACK_RU_DISTRACTORS
                else -> emptyList()
            }
            for (word in builtIn) {
                addDistractor(word)
                if (distractors.size == 3) break
            }
        }

        return (listOf(correctChoice) + distractors).shuffled()
    }

    /** Both the normal and converted multiple-choice presentation must have a real answer. */
    fun canPresentMultipleChoice(item: GameRoundItem): Boolean {
        val target = item.targetAnswer
        val choices = item.choices
        if ((item.clozePrompt == null && primaryTargetWord(item.card.preview).isBlank()) ||
            target.isBlank() || choices.size !in 3..4 || choiceScript(target) == null ||
            choices.count { it.equals(target, ignoreCase = true) } != 1 ||
            choices.map(::choiceKey).let { keys -> keys.any { it.isBlank() } || keys.distinct().size != keys.size }) return false
        val allAccepted = listOf(item.buildTarget) + item.acceptedAnswers + acceptedTargetAnswers(item.card.preview)
        return choices.filterNot { it.equals(target, ignoreCase = true) }.all {
            plausibleChoiceShape(it, target) &&
                checkTypedAnswer(it, target, allAccepted) == AnswerCheckResult.Wrong
        }
    }

    fun asMultipleChoiceIfReady(item: GameRoundItem): GameRoundItem =
        if (canPresentMultipleChoice(item)) item.copy(challengeKind = ChallengeKind.MULTIPLE_CHOICE)
        else if (item.challengeKind == ChallengeKind.MULTIPLE_CHOICE) item.copy(challengeKind = ChallengeKind.TYPING)
        else item

    fun makeTiles(headword: String): List<String> {
        val trimmed = headword.trim()
        if (trimmed.isEmpty()) return emptyList()
        val chunkSize = if (trimmed.length <= 6) 1 else 2
        val tiles = ArrayList<String>()
        var idx = 0
        while (idx < trimmed.length) {
            val end = min(trimmed.length, idx + chunkSize)
            tiles += trimmed.substring(idx, end)
            idx = end
        }
        if (tiles.size <= 1) return tiles
        val shuffled = tiles.shuffled().toMutableList()
        if (shuffled == tiles) shuffled.reverse()
        return shuffled
    }

    fun makeClozeSentence(exampleTg: String?, targetHeadword: String): String? {
        val example = exampleTg?.trim().orEmpty()
        val target = targetHeadword.trim()
        if (example.isEmpty() || target.isEmpty()) return null
        val regex = Regex("(?iu)(?<!\\p{L})${Regex.escape(target)}\\p{L}*")
        val match = regex.find(example) ?: return null
        return example.replaceRange(match.range, "____")
    }

    private val MULTI_SPACE_RE = Regex("\\s+")

    private fun normalizeTypingExact(text: String): String =
        text.trim()
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('ʼ', '\'')
            .replace(MULTI_SPACE_RE, " ")
            .lowercase()
            .replace('ё', 'е')

    fun checkTypedAnswer(
        input: String,
        target: String,
        acceptedAnswers: List<String> = emptyList(),
    ): AnswerCheckResult {
        val trimmedInput = input.trim()
        val trimmedTarget = target.trim()
        if (trimmedInput.isEmpty()) return AnswerCheckResult.Wrong

        val candidates = buildList {
            if (trimmedTarget.isNotEmpty()) {
                add(trimmedTarget)
                add(stripInfinitivePrefix(trimmedTarget))
            }
            for (syn in acceptedAnswers) {
                val t = syn.trim()
                if (t.isNotEmpty()) {
                    add(t)
                    add(stripInfinitivePrefix(t))
                }
            }
        }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

        val normExactInput = normalizeTypingExact(trimmedInput)
        if (candidates.any { normalizeTypingExact(it) == normExactInput }) {
            return AnswerCheckResult.Exact
        }

        val normInput = TextNormalizer.searchKey(trimmedInput)
        for (cand in candidates) {
            val normTarget = TextNormalizer.searchKey(cand)
            if (normInput.isNotEmpty() && normInput == normTarget) {
                return AnswerCheckResult.TajikLetterNearMiss(cand)
            }
            // Learners without a Tajik keyboard may type Latin ("salom" for "салом").
            if (!TajikTransliterator.looksLatin(cand) && TajikTransliterator.looksLatin(trimmedInput)) {
                val translitKey = TextNormalizer.searchKey(TajikTransliterator.fromLatin(trimmedInput))
                if (translitKey.isNotEmpty() && translitKey == normTarget) {
                    return AnswerCheckResult.TajikLetterNearMiss(cand)
                }
            }
            // One slip of the finger on a longer word: show the correct spelling instead of failing.
            if (normTarget.length >= 5 && withinOneEdit(normInput, normTarget)) {
                return AnswerCheckResult.TajikLetterNearMiss(cand)
            }
        }
        return AnswerCheckResult.Wrong
    }

    /** True when [a] and [b] differ by at most one insertion, deletion or substitution. */
    internal fun withinOneEdit(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 1) return false
        val (s, l) = if (a.length <= b.length) a to b else b to a
        var i = 0
        var j = 0
        var edits = 0
        while (i < s.length && j < l.length) {
            if (s[i] == l[j]) {
                i++; j++
                continue
            }
            if (++edits > 1) return false
            if (s.length == l.length) i++
            j++
        }
        return edits + (l.length - j) + (s.length - i) <= 1
    }

    /** Offline deterministic explanation for why a typed or selected answer missed the prompt (§29.8 #9). */
    fun diagnoseMistake(
        attempt: String,
        target: String,
        headword: String,
        preview: String,
        posLabel: String? = null,
        hintTag: String? = null,
        example: String? = null,
    ): String {
        val cleanAttempt = attempt.trim()
        val cleanTarget = target.trim()
        val posPart = posLabel?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val hintPart = hintTag?.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()
        val exPart = example?.takeIf { it.isNotBlank() }?.let { "\nExample: $it" }.orEmpty()
        if (cleanAttempt.isEmpty()) {
            return "\"$headword\"$posPart maps to \"$cleanTarget\"$hintPart ($preview).$exPart"
        }
        if (!cleanAttempt.equals(cleanTarget, ignoreCase = true) &&
            stripInfinitivePrefix(cleanAttempt).equals(stripInfinitivePrefix(cleanTarget), ignoreCase = true)
        ) {
            return "Form check: \"$cleanAttempt\" shares the root, but this prompt expects \"$cleanTarget\"$hintPart.$exPart"
        }
        val normAttempt = TextNormalizer.searchKey(cleanAttempt)
        val normTarget = TextNormalizer.searchKey(cleanTarget)
        if (normAttempt.isNotEmpty() && (normAttempt == normTarget || withinOneEdit(normAttempt, normTarget))) {
            return "Close spelling: you wrote \"$cleanAttempt\", expected \"$cleanTarget\" for \"$headword\"$posPart.$exPart"
        }
        val otherSenses = acceptedTargetAnswers(preview)
        if (otherSenses.any { it.equals(cleanAttempt, ignoreCase = true) }) {
            return "Context match: \"$cleanAttempt\" is a related meaning of \"$headword\", while this sentence uses \"$cleanTarget\"$hintPart.$exPart"
        }
        return "You answered \"$cleanAttempt\". \"$headword\"$posPart means \"$preview\" — here the target is \"$cleanTarget\"$hintPart.$exPart"
    }

    fun evaluateAnswer(
        existing: WordProgressSnapshot?,
        entryId: Long,
        isCorrect: Boolean,
        usedHintOrNearMiss: Boolean,
        responseMs: Long,
        wasRetriedInRound: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): AnswerEvaluation {
        val base = existing ?: WordProgressSnapshot(entryId = entryId)
        val wasUnlearned = base.lastReviewedAtMs == null

        if (!isCorrect) {
            val nextStability = max(0.25, base.stabilityDays * 0.35)
            return AnswerEvaluation(
                updated = base.copy(
                    masteryStage = max(0, base.masteryStage - 1),
                    stabilityDays = nextStability,
                    lapses = base.lapses + 1,
                    // Keep a brand-new card unlearned until its first correct answer.
                    lastReviewedAtMs = base.lastReviewedAtMs,
                    nextReviewAtMs = nowMs + (0.25 * DAY_MS).toLong(),
                ),
                xpAwarded = 0,
                newlyLearned = false,
            )
        }

        val xp: Int
        val nextStability: Double
        val nextStage: Int
        when {
            wasRetriedInRound || usedHintOrNearMiss -> {
                nextStability = if (base.stabilityDays < 0.5) 0.5 else max(1.0, base.stabilityDays * 1.35)
                nextStage = base.masteryStage
                xp = 5
            }
            responseMs < 5_000L -> {
                val seed = if (base.stabilityDays <= 0.0) 1.0 else base.stabilityDays
                nextStability = max(1.5, seed * 2.4)
                nextStage = min(4, base.masteryStage + 1)
                xp = 15
            }
            else -> {
                val seed = if (base.stabilityDays <= 0.0) 1.0 else base.stabilityDays
                nextStability = max(1.0, seed * 1.85)
                nextStage = min(4, base.masteryStage + 1)
                xp = 10
            }
        }

        return AnswerEvaluation(
            updated = base.copy(
                masteryStage = nextStage,
                stabilityDays = nextStability,
                repetitions = base.repetitions + 1,
                lastReviewedAtMs = nowMs,
                nextReviewAtMs = nowMs + (nextStability * DAY_MS).toLong(),
            ),
            xpAwarded = xp,
            newlyLearned = wasUnlearned,
        )
    }

    fun evaluateClassicFlashcard(
        existing: WordProgressSnapshot?,
        entryId: Long,
        rating: ReviewRating,
        intervalDays: Int,
        nextDueMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<AnswerEvaluation, Boolean> {
        val base = existing ?: WordProgressSnapshot(entryId = entryId)
        val wasUnlearned = base.lastReviewedAtMs == null
        val isCorrect = rating != ReviewRating.AGAIN
        val nextStage: Int
        val nextStability: Double
        val nextLapses: Int
        val xp: Int
        when (rating) {
            ReviewRating.AGAIN -> {
                nextStage = max(0, base.masteryStage - 1)
                nextStability = max(0.25, base.stabilityDays * 0.5)
                nextLapses = base.lapses + 1
                xp = 0
            }
            ReviewRating.GOOD -> {
                nextStage = min(4, max(1, base.masteryStage + 1))
                nextStability = max(1.0, intervalDays.toDouble())
                nextLapses = base.lapses
                xp = 8
            }
            ReviewRating.EASY -> {
                nextStage = min(4, base.masteryStage + 1)
                nextStability = max(2.0, intervalDays.toDouble())
                nextLapses = base.lapses
                xp = 12
            }
        }
        val eval = AnswerEvaluation(
            updated = base.copy(
                masteryStage = nextStage,
                stabilityDays = nextStability,
                repetitions = base.repetitions + 1,
                lapses = nextLapses,
                lastReviewedAtMs = nowMs,
                nextReviewAtMs = nextDueMs,
                isKnownSkipped = false,
            ),
            xpAwarded = xp,
            newlyLearned = wasUnlearned,
        )
        return eval to isCorrect
    }

    fun reinsertIndex(remainingCount: Int): Int = min(3, max(0, remainingCount))

    private fun previewGlossTokens(preview: String): Set<String> =
        preview.split(',')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

    fun buildPlacementQuestions(pool: List<WordCardCandidate>): List<PlacementQuestion> {
        val usable = pool.filter { it.preview.isNotBlank() }
        val usesCurriculum = usable.any { it.curriculumRank != null }

        val tierBuckets: List<Pair<Int, List<WordCardCandidate>>> = if (usesCurriculum) {
            listOf(1 to 1..250, 2 to 251..1000, 3 to 1001..3000, 4 to 3001..Int.MAX_VALUE)
                .map { (tier, range) ->
                    tier to usable.filter { it.curriculumRank?.let(range::contains) == true }
                }
        } else {
            listOf(1 to 90..100, 2 to 80..89, 3 to 70..79, 4 to 40..69)
                .map { (tier, range) -> tier to usable.filter { it.frequency in range } }
        }

        val questions = ArrayList<PlacementQuestion>(12)
        val usedIds = HashSet<Long>()

        for ((tier, bucket) in tierBuckets) {
            val tierWords = bucket
                .filter { it.entryId !in usedIds }
                .shuffled()
            for (candidate in tierWords.take(3)) {
                usedIds += candidate.entryId
                val candidateTokens = previewGlossTokens(candidate.preview)
                val seenMeanings = HashSet<String>().apply { add(candidate.preview.lowercase()) }
                val distractors = ArrayList<String>(3)
                for (other in usable.shuffled()) {
                    if (other.entryId == candidate.entryId) continue
                    val otherTokens = previewGlossTokens(other.preview)
                    if (candidateTokens.any { it in otherTokens }) continue
                    val key = other.preview.lowercase()
                    if (seenMeanings.add(key)) {
                        distractors += other.preview
                        if (distractors.size == 3) break
                    }
                }
                val choices = (listOf(candidate.preview) + distractors).shuffled()
                questions += PlacementQuestion(
                    candidate = candidate,
                    tier = tier,
                    choices = choices,
                )
            }
        }
        return questions
    }

    fun evaluatePlacement(answers: List<PlacementAnswer>): PlacementResult {
        fun passedTier(tier: Int): Boolean {
            val group = answers.filter { it.question.tier == tier }
            if (group.isEmpty()) return false
            val right = group.count { it.isCorrect }
            val required = min(group.size, max(2, (group.size + 1) / 2))
            return right >= required
        }

        val level = when {
            passedTier(1) && passedTier(2) && passedTier(3) && passedTier(4) -> CefrLevel.B2
            passedTier(1) && passedTier(2) && passedTier(3) -> CefrLevel.B1
            passedTier(1) && passedTier(2) -> CefrLevel.A2
            passedTier(1) -> CefrLevel.A1
            else -> CefrLevel.A0
        }

        val correctCount = answers.count { it.isCorrect }
        val knownIds = answers.filter { it.isCorrect }.map { it.question.candidate.entryId }
        val focusIds = answers.filterNot { it.isCorrect }.map { it.question.candidate.entryId }
        val estimatedWords = level.baselineKnownWords + knownIds.size
        val coverage = textRecognitionPercent(estimatedWords.toDouble())

        return PlacementResult(
            cefrLevel = level,
            correctCount = correctCount,
            totalCount = answers.size,
            estimatedKnownWords = estimatedWords,
            textRecognitionPercent = coverage,
            knownEntryIds = knownIds,
            focusEntryIds = focusIds,
        )
    }

    fun formatStudyDuration(seconds: Int): String {
        val safe = max(0, seconds)
        if (safe < 60) return "${safe}s"
        val minutes = safe / 60
        if (minutes < 60) return "${minutes}m"
        val hours = minutes / 60
        val remMin = minutes % 60
        return if (remMin > 0) "${hours}h ${remMin}m" else "${hours}h"
    }

    fun dateKey(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().toString()

    /** All locally written daily keys use canonical Gregorian yyyy-MM-dd. */
    private fun canonicalDailyDate(key: String): LocalDate? {
        if (key.length != 10) return null
        val day = runCatching { LocalDate.parse(key) }.getOrNull() ?: return null
        return day.takeIf { it.year in 1..9999 && it.toString() == key }
    }

    /** Round sizing depends on rounds, not on lifetime XP/review statistics. */
    fun checkedCompletedRounds(logs: List<DailyStudySnapshot>): Int? {
        val seen = HashSet<String>()
        var result = 0L
        for (row in logs) {
            if (canonicalDailyDate(row.dateKey) == null || !seen.add(row.dateKey) || row.roundsCompleted < 0) return null
            result += row.roundsCompleted.toLong()
            if (result > Int.MAX_VALUE) return null
        }
        return result.toInt()
    }

    private data class CheckedDailyAggregate(
        val byKey: Map<String, DailyStudySnapshot>,
        val activeDates: Set<LocalDate>,
        val xp: Int,
        val seconds: Int,
        val reviews: Int,
        val correct: Int,
    )

    /** Refuse ambiguous/overflowed aggregate data; never normalize or repair stored rows. */
    private fun checkedDailyAggregate(logs: List<DailyStudySnapshot>): CheckedDailyAggregate? {
        val byKey = HashMap<String, DailyStudySnapshot>()
        val activeDates = HashSet<LocalDate>()
        var xp = 0L
        var seconds = 0L
        var reviews = 0L
        var correct = 0L
        var rounds = 0L
        for (row in logs) {
            val date = canonicalDailyDate(row.dateKey) ?: return null
            if (byKey.put(row.dateKey, row) != null || row.wordsReviewed < 0 || row.wordsLearned < 0 ||
                row.xpEarned < 0 || row.studySeconds < 0 || row.roundsCompleted < 0 ||
                row.correctReviews !in 0..row.wordsReviewed) return null
            xp += row.xpEarned.toLong()
            seconds += row.studySeconds.toLong()
            reviews += row.wordsReviewed.toLong()
            correct += row.correctReviews.toLong()
            rounds += row.roundsCompleted.toLong()
            if (xp > Int.MAX_VALUE || seconds > Int.MAX_VALUE || reviews > Int.MAX_VALUE ||
                correct > Int.MAX_VALUE || rounds > Int.MAX_VALUE) return null
            if (row.wordsReviewed > 0) activeDates += date
        }
        return CheckedDailyAggregate(byKey, activeDates, xp.toInt(), seconds.toInt(), reviews.toInt(), correct.toInt())
    }

    /** For weekly presentation without constructing an unrelated lifetime summary. */
    fun isDailyHistorySummarizable(logs: List<DailyStudySnapshot>): Boolean = checkedDailyAggregate(logs) != null

    fun computeSummary(
        progress: List<WordProgressSnapshot>,
        logs: List<DailyStudySnapshot>,
        dailyGoal: Int,
        lexiconStats: LexiconStats = LexiconStats.FALLBACK,
        placementLevel: CefrLevel? = null,
        placementBaselineWords: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): GamificationSummary? {
        val aggregate = checkedDailyAggregate(logs) ?: return null
        if (placementBaselineWords < 0 || lexiconStats.totalTajik < 0 || lexiconStats.tier90Count < 0 ||
            lexiconStats.tier80Count < 0 || lexiconStats.tier70Count < 0 || lexiconStats.tierOtherCount < 0) return null
        val totalXp = aggregate.xp
        val levelStep = 100
        val level = max(1, (totalXp / levelStep) + 1)
        val xpInCurrentLevel = totalXp % levelStep

        val activeDates = aggregate.activeDates

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val yesterday = today.minusDays(1)

        var currentStreak = 0
        if (today in activeDates || yesterday in activeDates) {
            var cursor = if (today in activeDates) today else yesterday
            while (cursor in activeDates) {
                currentStreak += 1
                cursor = cursor.minusDays(1)
            }
        }

        var longestStreak = currentStreak
        var running = 0
        var prevDate: LocalDate? = null
        for (date in activeDates.sorted()) {
            running = if (prevDate != null && prevDate.plusDays(1) == date) running + 1 else 1
            longestStreak = max(longestStreak, running)
            prevDate = date
        }

        val todayKey = today.toString()
        val todayLog = aggregate.byKey[todayKey]
        val todayReviewed = todayLog?.wordsReviewed ?: 0
        val todayLearned = todayLog?.wordsLearned ?: 0
        val totalStudySeconds = aggregate.seconds
        val totalReviews = aggregate.reviews
        val totalCorrect = aggregate.correct
        val accuracyPct = if (totalReviews > 0) {
            ((totalCorrect.toDouble() / totalReviews.toDouble()) * 100.0).roundToInt()
        } else {
            100
        }

        val activeProgress = progress.filterNot { it.isSuspended }
        val encountered = activeProgress.count { it.lastReviewedAtMs != null || it.isKnownSkipped }
        val mastered = activeProgress.count { it.masteryStage >= 4 || it.isKnownSkipped }
        val learning = max(0, encountered - mastered)
        val dueNow = activeProgress.count {
            !it.isKnownSkipped && it.lastReviewedAtMs != null && it.nextReviewAtMs <= nowMs
        }

        val weightedActiveKnown = activeProgress.sumOf { p ->
            when {
                p.isKnownSkipped || p.masteryStage >= 4 -> 1.0
                p.masteryStage >= 2 -> 0.75
                p.masteryStage == 1 -> 0.45
                p.lastReviewedAtMs != null -> 0.2
                else -> 0.0
            }
        }
        val effectiveKnown = placementBaselineWords.toDouble() + weightedActiveKnown
        if (!effectiveKnown.isFinite() || effectiveKnown < 0.0 ||
            effectiveKnown >= Int.MAX_VALUE.toDouble() + 0.5) return null
        val estimatedKnownWords = effectiveKnown.roundToInt()
        val coveragePct = textRecognitionPercent(effectiveKnown)

        val vocabCefr = when {
            estimatedKnownWords >= 7500 -> CefrLevel.C2
            estimatedKnownWords >= 5000 -> CefrLevel.C1
            estimatedKnownWords >= 3000 -> CefrLevel.B2
            estimatedKnownWords >= 1400 -> CefrLevel.B1
            estimatedKnownWords >= 450 -> CefrLevel.A2
            estimatedKnownWords >= 120 -> CefrLevel.A1
            else -> CefrLevel.A0
        }
        val cefrLevel = if (placementLevel != null && placementLevel.ordinal > vocabCefr.ordinal) {
            placementLevel
        } else {
            vocabCefr
        }

        var remainingCredit = estimatedKnownWords
        val t90Known = min(lexiconStats.tier90Count, remainingCredit)
        remainingCredit = max(0, remainingCredit - t90Known)
        val t80Known = min(lexiconStats.tier80Count, remainingCredit)
        remainingCredit = max(0, remainingCredit - t80Known)
        val t70Known = min(lexiconStats.tier70Count, remainingCredit)
        remainingCredit = max(0, remainingCredit - t70Known)
        val tOtherKnown = min(lexiconStats.tierOtherCount, remainingCredit)

        val tiers = listOf(
            FrequencyTierProgress("t90", "tier_90_label", t90Known, lexiconStats.tier90Count),
            FrequencyTierProgress("t80", "tier_80_label", t80Known, lexiconStats.tier80Count),
            FrequencyTierProgress("t70", "tier_70_label", t70Known, lexiconStats.tier70Count),
            FrequencyTierProgress("t40", "tier_40_label", tOtherKnown, lexiconStats.tierOtherCount),
        )

        val logByKey = aggregate.byKey
        val safeGoal = max(1, dailyGoal)
        val recent7 = (6 downTo 0).map { offset ->
            val day = today.minusDays(offset.toLong())
            val key = day.toString()
            val log = logByKey[key]
            val reviewed = log?.wordsReviewed ?: 0
            val label = day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).take(2)
            DailyActivityPoint(
                dateKey = key,
                shortLabel = label,
                wordsReviewed = reviewed,
                studySeconds = log?.studySeconds ?: 0,
                metGoal = reviewed >= safeGoal,
            )
        }

        val badges = listOf(
            AchievementBadge("first_word", "badge_first_word", encountered >= 1),
            AchievementBadge("ten_words", "badge_ten_words", encountered >= 10),
            AchievementBadge("streak_3", "badge_streak_3", longestStreak >= 3),
            AchievementBadge("streak_7", "badge_streak_7", longestStreak >= 7),
            AchievementBadge("master_25", "badge_master_25", mastered >= 25),
            AchievementBadge("reviews_100", "badge_reviews_100", totalReviews >= 100),
        )

        return GamificationSummary(
            totalXp = totalXp,
            level = level,
            xpInCurrentLevel = xpInCurrentLevel,
            xpForNextLevel = levelStep,
            currentStreakDays = currentStreak,
            longestStreakDays = longestStreak,
            activeDaysCount = activeDates.size,
            totalStudySeconds = totalStudySeconds,
            totalReviews = totalReviews,
            overallAccuracyPercent = accuracyPct,
            todayReviewed = todayReviewed,
            todayLearned = todayLearned,
            dailyGoal = safeGoal,
            encounteredCount = encountered,
            learningCount = learning,
            masteredCount = mastered,
            dueNowCount = dueNow,
            estimatedKnownWords = estimatedKnownWords,
            textRecognitionPercent = coveragePct,
            cefrLevel = cefrLevel,
            totalLexiconCount = lexiconStats.totalTajik,
            tierBreakdown = tiers,
            recent7Days = recent7,
            badges = badges,
        )
    }
}
