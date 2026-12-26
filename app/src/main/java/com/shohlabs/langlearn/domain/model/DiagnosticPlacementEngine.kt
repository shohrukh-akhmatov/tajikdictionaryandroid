package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.json.MiniJson
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class DiagnosticMode { QUICK, FULL }

enum class DiagnosticRoutingPolicy(val version: Int) {
    LEGACY(1),
    ANCHORED(2),
    SECTIONED(3),
    PROGRESSIVE_LISTENING(4);

    val isSectioned: Boolean get() = this == SECTIONED || this == PROGRESSIVE_LISTENING

    companion object {
        fun fromVersion(version: Int): DiagnosticRoutingPolicy =
            entries.first { it.version == version }
    }
}

enum class DiagnosticAnchor(val label: String, val startBand: Int) {
    STARTER("Just starting", 0),
    BASICS("Basics (A1–A2)", 1),
    INTERMEDIATE("Intermediate (B1–B2)", 3),
    ADVANCED("Advanced / IELTS 7+ (B2–C1)", 4),
}

enum class DiagnosticFieldStatus {
    STRONG,
    NEEDS_REVIEW,
    WEAK_POINT,
    ASSUMED_MASTERED,
    NOT_TESTED,
}

data class DiagnosticGrammarField(
    val id: String,
    val name: String,
    val units: List<String>,
) {
    val maxBand: Int
        get() = units.maxOfOrNull { levelBand(it.substringBefore('-')) } ?: 0
}

data class DiagnosticBlankSpec(
    val role: String,
    val fieldId: String? = null,
    val targets: String? = null,
    val cefr: String? = null,
    val examTags: List<String> = emptyList(),
    val cueEn: String = "",
    val cueTg: String = "",
    val cueRu: String = "",
    val cueUz: String = "",
    val firstLetterHint: String = "",
    val accepted: List<String> = emptyList(),
    val typoTolerance: Boolean = false,
) {
    fun localizedCue(appLanguage: String): String = when (appLanguage.lowercase()) {
        "tg" -> cueTg.ifBlank { cueEn }
        "ru" -> cueRu.ifBlank { cueEn }
        "uz" -> cueUz.ifBlank { cueEn }
        else -> cueEn.ifBlank { cueTg }
    }
}

sealed interface DiagnosticItem {
    val id: String
    val level: String
    val band: Int get() = levelBand(level)
}

data class DiagnosticDualClozeItem(
    override val id: String,
    override val level: String,
    val prompt: String,
    val blanks: List<DiagnosticBlankSpec>,
) : DiagnosticItem

data class DiagnosticMorphologyItem(
    override val id: String,
    override val level: String,
    val fieldId: String,
    val targets: String,
    val prompt: String,
    val cueEn: String,
    val accepted: List<String>,
) : DiagnosticItem

data class DiagnosticVocabProbe(
    override val id: String,
    override val level: String,
    val freqBand: String,
    val examTags: List<String>,
    val prompt: String,
    val cueTg: String,
    val cueRu: String,
    val cueUz: String,
    val firstLetterHint: String,
    val accepted: List<String>,
    val typoTolerance: Boolean,
    val collocationLocked: Boolean,
) : DiagnosticItem {
    fun localizedCue(appLanguage: String): String = when (appLanguage.lowercase()) {
        "tg" -> cueTg
        "ru" -> cueRu
        "uz" -> cueUz
        else -> cueTg.ifBlank { cueRu }
    }
}

data class DiagnosticListeningItem(
    override val id: String,
    override val level: String,
    val audioFile: String,
    val promptWithBlank: String,
    val cueTg: String,
    val cueRu: String,
    val cueUz: String,
    val firstLetterHint: String,
    val accepted: List<String>,
) : DiagnosticItem {
    fun localizedCue(appLanguage: String): String = when (appLanguage.lowercase()) {
        "tg" -> cueTg
        "ru" -> cueRu
        "uz" -> cueUz
        else -> cueTg.ifBlank { cueRu }
    }
}

data class DiagnosticPayload(
    val schemaVersion: Int,
    val grammarFields: List<DiagnosticGrammarField>,
    val dualClozeItems: List<DiagnosticDualClozeItem>,
    val morphologyItems: List<DiagnosticMorphologyItem>,
    val examVocabProbes: List<DiagnosticVocabProbe>,
    val listeningItems: List<DiagnosticListeningItem>,
) {
    val dualById: Map<String, DiagnosticDualClozeItem> by lazy { dualClozeItems.associateBy { it.id } }
    val morphById: Map<String, DiagnosticMorphologyItem> by lazy { morphologyItems.associateBy { it.id } }
    val vocabById: Map<String, DiagnosticVocabProbe> by lazy { examVocabProbes.associateBy { it.id } }
    val listeningById: Map<String, DiagnosticListeningItem> by lazy { listeningItems.associateBy { it.id } }
}

data class DiagnosticRecordedResponse(
    val itemId: String,
    val singleInput: String = "",
    val blankInputs: List<String> = emptyList(),
)

data class DiagnosticFieldAssessment(
    val field: DiagnosticGrammarField,
    val correct: Int,
    val total: Int,
    val status: DiagnosticFieldStatus,
)

data class DiagnosticReport(
    val grammarLevel: CefrLevel,
    val vocabLevel: CefrLevel,
    val listeningLevel: CefrLevel?,
    val listeningSkipped: Boolean,
    val ieltsHigh: Boolean,
    val highCeilingReached: Boolean,
    val fieldAssessments: List<DiagnosticFieldAssessment>,
    val weakFields: List<String>,
    val weakGrammarUnitIds: List<String>,
    val testedOutGrammarUnitIds: List<String>,
    val vocabFloorRank: Int,
) {
    val grammarHeadline: String
        get() = if (grammarLevel >= CefrLevel.C1) {
            "Wide Grammar Command (${grammarLevel.code})"
        } else {
            "${grammarLevel.code} · Grammar Foundation"
        }

    val vocabHeadline: String
        get() = if (ieltsHigh) {
            "High / Exam-Level Vocabulary (IELTS & TOEFL breadth)"
        } else {
            "${vocabLevel.code} · Vocabulary Breadth"
        }
}

internal fun levelBand(code: String): Int = when (code.uppercase()) {
    "A0" -> 0
    "A1" -> 1
    "A2" -> 2
    "B1" -> 3
    "B2" -> 4
    "C1" -> 5
    "C2" -> 6
    else -> 0
}

internal fun bandToCefr(band: Int): CefrLevel = when (band.coerceIn(0, 6)) {
    0 -> CefrLevel.A0
    1 -> CefrLevel.A1
    2 -> CefrLevel.A2
    3 -> CefrLevel.B1
    4 -> CefrLevel.B2
    5 -> CefrLevel.C1
    else -> CefrLevel.C2
}

object DiagnosticAnswerGrader {
    private val WHITESPACE_RE = Regex("\\s+")
    private val UK_US_PAIRS = mapOf(
        "practise" to "practice", "practice" to "practise",
        "colour" to "color", "color" to "colour",
        "favour" to "favor", "favor" to "favour",
        "organise" to "organize", "organize" to "organise",
        "realise" to "realize", "realize" to "realise",
        "recognise" to "recognize", "recognize" to "recognise",
        "recognising" to "recognizing", "recognizing" to "recognising",
        "authorise" to "authorize", "authorize" to "authorise",
        "urbanisation" to "urbanization", "urbanization" to "urbanisation",
        "centre" to "center", "center" to "centre",
        "travelling" to "traveling", "traveling" to "travelling",
        "cancelled" to "canceled", "canceled" to "cancelled",
        "programme" to "program", "program" to "programme",
        "notarised" to "notarized", "notarized" to "notarised",
        "minimise" to "minimize", "minimize" to "minimise",
    )

    fun normalize(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.trim()) {
            sb.append(
                when (ch) {
                    '\u2019', '\u2018', '\u02BB', '\u02BC', '`' -> '\''
                    else -> ch
                },
            )
        }
        var end = sb.length
        while (end > 0) {
            val c = sb[end - 1]
            if (c == '.' || c == '!' || c == '?' || c.isWhitespace()) end-- else break
        }
        return WHITESPACE_RE.replace(sb.substring(0, end).trim(), " ").lowercase()
    }

    fun levenshteinAtMostOne(a: String, b: String): Boolean {
        if (a == b) return true
        if (abs(a.length - b.length) > 1) return false
        if (a.length == b.length) {
            var diffs = 0
            for (i in a.indices) {
                if (a[i] != b[i] && ++diffs > 1) return false
            }
            return true
        }
        val (shorter, longer) = if (a.length < b.length) a to b else b to a
        var i = 0
        var j = 0
        var edits = 0
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++
                j++
            } else {
                if (++edits > 1) return false
                j++
            }
        }
        return true
    }

    fun gradeBlank(rawInput: String, accepted: List<String>, typoTolerance: Boolean): Boolean {
        val norm = normalize(rawInput)
        if (norm.isEmpty()) return false
        val normAccepted = accepted.map(::normalize)
        if (norm in normAccepted) return true
        val ukUs = UK_US_PAIRS[norm]
        if (ukUs != null && ukUs in normAccepted) return true
        if (typoTolerance && norm.length >= 5 && ' ' !in norm) {
            return normAccepted.any { acc ->
                acc.length >= 5 && ' ' !in acc && levenshteinAtMostOne(norm, acc)
            }
        }
        return false
    }
}

object DiagnosticLoader {
    /** A malformed required answer must not become an unanswerable exercise
     * or an empty first-letter hint. Keep admitted answer spelling unchanged. */
    private fun requiredAccepted(raw: Any?): List<String> {
        val values = MiniJson.asArr(raw)
        require(values.isNotEmpty()) { "Diagnostic item has no accepted answer" }
        return values.map { value ->
            val text = value as? String ?: throw IllegalArgumentException("Invalid diagnostic answer")
            require(text.isNotBlank() && DiagnosticAnswerGrader.normalize(text).isNotEmpty()) {
                "Empty diagnostic answer"
            }
            text
        }
    }

    fun parse(stream: InputStream): DiagnosticPayload =
        stream.use { parse(InputStreamReader(it, Charsets.UTF_8).readText()) }

    fun parse(jsonText: String): DiagnosticPayload {
        val root = MiniJson.asObj(MiniJson.parse(jsonText))
        val fields = MiniJson.asArr(root["grammar_fields"]).map { raw ->
            val o = MiniJson.asObj(raw)
            DiagnosticGrammarField(
                id = MiniJson.asStr(o["id"]).orEmpty(),
                name = MiniJson.asStr(o["name"]).orEmpty(),
                units = MiniJson.asStrList(o["units"]),
            )
        }
        val duals = MiniJson.asArr(root["dual_cloze_items"]).map { raw ->
            val o = MiniJson.asObj(raw)
            val blanks = MiniJson.asArr(o["blanks"]).map { bRaw ->
                val b = MiniJson.asObj(bRaw)
                DiagnosticBlankSpec(
                    role = MiniJson.asStr(b["role"]).orEmpty(),
                    fieldId = MiniJson.asStr(b["field_id"]),
                    targets = MiniJson.asStr(b["targets"]),
                    cefr = MiniJson.asStr(b["cefr"]),
                    examTags = MiniJson.asStrList(b["exam_tags"]),
                    cueEn = MiniJson.asStr(b["cue_en"]).orEmpty(),
                    cueTg = MiniJson.asStr(b["cue_tg"]).orEmpty(),
                    cueRu = MiniJson.asStr(b["cue_ru"]).orEmpty(),
                    cueUz = MiniJson.asStr(b["cue_uz"]).orEmpty(),
                    firstLetterHint = MiniJson.asStr(b["first_letter_hint"]).orEmpty(),
                    accepted = requiredAccepted(b["accepted"]),
                    typoTolerance = MiniJson.asBool(b["typo_tolerance"]) ?: false,
                )
            }
            require(blanks.isNotEmpty()) { "Diagnostic item has no required blanks" }
            DiagnosticDualClozeItem(
                id = MiniJson.asStr(o["id"]).orEmpty(),
                level = MiniJson.asStr(o["level"]).orEmpty(),
                prompt = MiniJson.asStr(o["prompt"]).orEmpty(),
                blanks = blanks,
            )
        }
        val morphs = MiniJson.asArr(root["morphology_items"]).map { raw ->
            val o = MiniJson.asObj(raw)
            DiagnosticMorphologyItem(
                id = MiniJson.asStr(o["id"]).orEmpty(),
                level = MiniJson.asStr(o["level"]).orEmpty(),
                fieldId = MiniJson.asStr(o["field_id"]).orEmpty(),
                targets = MiniJson.asStr(o["targets"]).orEmpty(),
                prompt = MiniJson.asStr(o["prompt"]).orEmpty(),
                cueEn = MiniJson.asStr(o["cue_en"]).orEmpty(),
                accepted = requiredAccepted(o["accepted"]),
            )
        }
        val vocabs = MiniJson.asArr(root["exam_vocab_probes"]).map { raw ->
            val o = MiniJson.asObj(raw)
            DiagnosticVocabProbe(
                id = MiniJson.asStr(o["id"]).orEmpty(),
                level = MiniJson.asStr(o["level"]).orEmpty(),
                freqBand = MiniJson.asStr(o["freq_band"]).orEmpty(),
                examTags = MiniJson.asStrList(o["exam_tags"]),
                prompt = MiniJson.asStr(o["prompt"]).orEmpty(),
                cueTg = MiniJson.asStr(o["cue_tg"]).orEmpty(),
                cueRu = MiniJson.asStr(o["cue_ru"]).orEmpty(),
                cueUz = MiniJson.asStr(o["cue_uz"]).orEmpty(),
                firstLetterHint = MiniJson.asStr(o["first_letter_hint"]).orEmpty(),
                accepted = requiredAccepted(o["accepted"]),
                typoTolerance = MiniJson.asBool(o["typo_tolerance"]) ?: true,
                collocationLocked = MiniJson.asBool(o["collocation_locked"]) ?: false,
            )
        }
        val listens = MiniJson.asArr(root["listening_items"]).map { raw ->
            val o = MiniJson.asObj(raw)
            DiagnosticListeningItem(
                id = MiniJson.asStr(o["id"]).orEmpty(),
                level = MiniJson.asStr(o["level"]).orEmpty(),
                audioFile = MiniJson.asStr(o["audio_file"]).orEmpty(),
                promptWithBlank = MiniJson.asStr(o["prompt_with_blank"]).orEmpty(),
                cueTg = MiniJson.asStr(o["cue_tg"]).orEmpty(),
                cueRu = MiniJson.asStr(o["cue_ru"]).orEmpty(),
                cueUz = MiniJson.asStr(o["cue_uz"]).orEmpty(),
                firstLetterHint = MiniJson.asStr(o["first_letter_hint"]).orEmpty(),
                accepted = requiredAccepted(o["accepted"]),
            )
        }
        // All modality maps and adaptive response receipts share this ID
        // namespace; a repeated ID must never silently overwrite another item.
        val itemIds = HashSet<String>()
        val groups: List<List<DiagnosticItem>> = listOf(duals, morphs, vocabs, listens)
        for (group in groups) {
            for (item in group) {
                require(item.id.isNotBlank() && itemIds.add(item.id)) {
                    "Missing or duplicate diagnostic item ID"
                }
            }
        }
        return DiagnosticPayload(
            schemaVersion = MiniJson.asInt(root["schema_version"], 1),
            grammarFields = fields,
            dualClozeItems = duals,
            morphologyItems = morphs,
            examVocabProbes = vocabs,
            listeningItems = listens,
        )
    }
}

object DiagnosticPlacementEngine {

    private val IRT_GRID = DoubleArray(25) { idx -> -3.0 + idx * 0.25 } // -3.0 (A0) .. +3.0 (C2)

    private class GrammarIrtEstimator {
        // Mild Gaussian prior centered around A1-A2 (-1.5)
        private val posterior = DoubleArray(IRT_GRID.size) { idx ->
            val t = IRT_GRID[idx]
            exp(-0.5 * ((t + 1.2) / 1.8) * ((t + 1.2) / 1.8))
        }.also { normalize(it) }

        var observations = 0
            private set

        fun update(band: Int, correct: Boolean) {
            observations++
            val b = (band.coerceIn(0, 6) - 3).toDouble()
            val a = 1.45
            for (i in IRT_GRID.indices) {
                val pRaw = 1.0 / (1.0 + exp(-a * (IRT_GRID[i] - b)))
                val p = 0.04 + 0.92 * pRaw // 4% guess/slip bounds
                posterior[i] *= if (correct) p else (1.0 - p)
            }
            normalize(posterior)
        }

        fun eapTheta(): Double {
            var sum = 0.0
            for (i in IRT_GRID.indices) sum += IRT_GRID[i] * posterior[i]
            return sum
        }

        fun standardError(): Double {
            val mean = eapTheta()
            var variance = 0.0
            for (i in IRT_GRID.indices) {
                val d = IRT_GRID[i] - mean
                variance += d * d * posterior[i]
            }
            return sqrt(variance)
        }

        fun estimatedBand(): Int = (eapTheta() + 3.0).roundToInt().coerceIn(0, 6)

        fun fisherInformation(band: Int): Double {
            val theta = eapTheta()
            val b = (band.coerceIn(0, 6) - 3).toDouble()
            val a = 1.45
            val p = 1.0 / (1.0 + exp(-a * (theta - b)))
            return a * a * p * (1.0 - p)
        }

        private fun normalize(arr: DoubleArray) {
            val s = arr.sum()
            if (s > 0.0) {
                for (i in arr.indices) arr[i] /= s
            } else {
                val u = 1.0 / arr.size
                for (i in arr.indices) arr[i] = u
            }
        }
    }

    private class VocabBayesianEstimator {
        // Discrete Bayesian posterior over CEFR bands 0..6 (A0..C2)
        private val posterior = doubleArrayOf(0.16, 0.22, 0.20, 0.16, 0.12, 0.08, 0.06)

        var observations = 0
            private set

        fun update(band: Int, correct: Boolean) {
            observations++
            val b = band.coerceIn(0, 6).toDouble()
            val slope = 1.35
            var sum = 0.0
            for (k in 0..6) {
                val pRaw = 1.0 / (1.0 + exp(-slope * (k - b)))
                val p = 0.03 + 0.94 * pRaw
                posterior[k] *= if (correct) p else (1.0 - p)
                sum += posterior[k]
            }
            if (sum > 0.0) {
                for (k in 0..6) posterior[k] /= sum
            } else {
                val u = 1.0 / 7.0
                for (k in 0..6) posterior[k] = u
            }
        }

        fun expectedBand(): Double {
            var mean = 0.0
            for (k in 0..6) mean += k * posterior[k]
            return mean
        }

        fun standardDeviation(): Double {
            val mean = expectedBand()
            var variance = 0.0
            for (k in 0..6) {
                val d = k - mean
                variance += d * d * posterior[k]
            }
            return sqrt(variance)
        }

        fun estimatedBand(): Int = expectedBand().roundToInt().coerceIn(0, 6)
    }

    /**
     * Evaluates recorded responses using 1PL-IRT (EAP) for grammar and Bayesian posterior for vocabulary.
     */
    fun evaluate(
        payload: DiagnosticPayload,
        mode: DiagnosticMode,
        responses: List<DiagnosticRecordedResponse>,
        skipListening: Boolean,
    ): DiagnosticReport {
        val gCorrect = IntArray(7)
        val gTotal = IntArray(7)
        val vCorrect = IntArray(7)
        val vTotal = IntArray(7)
        val lCorrect = IntArray(7)
        val lTotal = IntArray(7)
        val fieldCorrect = HashMap<String, Int>()
        val fieldTotal = HashMap<String, Int>()
        var examCorrect = 0
        var examTotal = 0

        for (resp in responses) {
            payload.dualById[resp.itemId]?.let { it ->
                val band = it.band
                it.blanks.forEachIndexed { idx, blank ->
                    val ans = resp.blankInputs.getOrElse(idx) { "" }
                    val ok = DiagnosticAnswerGrader.gradeBlank(ans, blank.accepted, blank.typoTolerance)
                    if (blank.role == "grammar") {
                        gTotal[band]++
                        if (ok) gCorrect[band]++
                        blank.fieldId?.let { fid ->
                            fieldTotal[fid] = (fieldTotal[fid] ?: 0) + 1
                            if (ok) fieldCorrect[fid] = (fieldCorrect[fid] ?: 0) + 1
                        }
                    } else {
                        vTotal[band]++
                        if (ok) vCorrect[band]++
                        if (blank.examTags.isNotEmpty()) {
                            examTotal++
                            if (ok) examCorrect++
                        }
                    }
                }
                return@let
            }

            payload.morphById[resp.itemId]?.let { it ->
                val band = it.band
                val ok = DiagnosticAnswerGrader.gradeBlank(resp.singleInput, it.accepted, typoTolerance = false)
                gTotal[band]++
                if (ok) gCorrect[band]++
                fieldTotal[it.fieldId] = (fieldTotal[it.fieldId] ?: 0) + 1
                if (ok) fieldCorrect[it.fieldId] = (fieldCorrect[it.fieldId] ?: 0) + 1
                return@let
            }

            payload.vocabById[resp.itemId]?.let { it ->
                val band = it.band
                val ok = DiagnosticAnswerGrader.gradeBlank(resp.singleInput, it.accepted, it.typoTolerance)
                vTotal[band]++
                if (ok) vCorrect[band]++
                if (it.examTags.isNotEmpty()) {
                    examTotal++
                    if (ok) examCorrect++
                }
                return@let
            }

            payload.listeningById[resp.itemId]?.let { it ->
                val band = it.band
                val ok = DiagnosticAnswerGrader.gradeBlank(resp.singleInput, it.accepted, typoTolerance = true)
                lTotal[band]++
                if (ok) lCorrect[band]++
                return@let
            }
        }

        fun highestPassedBand(correct: IntArray, total: IntArray): Int {
            var highest = 0
            for (b in 0..6) {
                val t = total[b]
                if (t == 0) continue
                val c = correct[b]
                val threshold = if (b >= 5 && t >= 2) 0.6 else 0.5
                if (c > 0 && (c.toDouble() / t) >= threshold) {
                    highest = b
                }
            }
            return highest
        }

        // Reported CEFR bands must stay on the shared golden-vector contract
        // (shared/spec/placement_vectors.json). The IRT/Bayesian estimators above are
        // used only by AdaptiveStepper to choose the next item; they must not inflate
        // the final level for spiky profiles.
        val gBand = highestPassedBand(gCorrect, gTotal)
        val vBand = highestPassedBand(vCorrect, vTotal)
        val listenTotalCount = lTotal.sum()
        val actuallySkipped = skipListening || listenTotalCount == 0
        val listeningLevel = if (actuallySkipped) null else bandToCefr(maxOf(1, highestPassedBand(lCorrect, lTotal)))

        val ieltsHigh = (examTotal >= 3 && (examCorrect.toDouble() / examTotal) >= 0.75) ||
            (vBand >= 5 && examCorrect >= 2)
        val highCeiling = gBand >= 5 || vBand >= 5

        val assessments = ArrayList<DiagnosticFieldAssessment>(payload.grammarFields.size)
        val weakFields = ArrayList<String>()
        val weakUnits = ArrayList<String>()
        val testedOutUnits = ArrayList<String>()

        for (field in payload.grammarFields) {
            val c = fieldCorrect[field.id] ?: 0
            val t = fieldTotal[field.id] ?: 0
            val status = when {
                t > 0 -> {
                    val ratio = c.toDouble() / t
                    when {
                        c == t || (t >= 3 && ratio >= 0.75) -> DiagnosticFieldStatus.STRONG
                        ratio >= 0.50 -> DiagnosticFieldStatus.NEEDS_REVIEW
                        else -> DiagnosticFieldStatus.WEAK_POINT
                    }
                }
                mode == DiagnosticMode.FULL && gBand >= 2 && field.maxBand < gBand ->
                    DiagnosticFieldStatus.ASSUMED_MASTERED
                else -> DiagnosticFieldStatus.NOT_TESTED
            }
            assessments.add(DiagnosticFieldAssessment(field, c, t, status))
            if (status == DiagnosticFieldStatus.WEAK_POINT) {
                weakFields.add(field.id)
                weakUnits.addAll(field.units.filter { levelBand(it.substringBefore('-')) <= maxOf(1, gBand) })
            } else if (status == DiagnosticFieldStatus.STRONG || status == DiagnosticFieldStatus.ASSUMED_MASTERED) {
                testedOutUnits.addAll(field.units.filter { levelBand(it.substringBefore('-')) < gBand })
            }
        }

        val vocabCefr = bandToCefr(vBand)
        val floorRank = when (vocabCefr) {
            CefrLevel.A0 -> 1
            CefrLevel.A1 -> 250
            CefrLevel.A2 -> 800
            CefrLevel.B1 -> 1800
            CefrLevel.B2 -> 3200
            CefrLevel.C1 -> 5000
            CefrLevel.C2 -> 6500
        }

        return DiagnosticReport(
            grammarLevel = bandToCefr(gBand),
            vocabLevel = vocabCefr,
            listeningLevel = listeningLevel,
            listeningSkipped = actuallySkipped,
            ieltsHigh = ieltsHigh,
            highCeilingReached = highCeiling,
            fieldAssessments = assessments,
            weakFields = weakFields,
            weakGrammarUnitIds = weakUnits.distinct(),
            testedOutGrammarUnitIds = testedOutUnits.distinct(),
            vocabFloorRank = floorRank,
        )
    }

    /**
     * Legacy Bayesian/IRT selector is frozen for existing drafts. New sessions use
     * independent anchored two-up/two-down routing; scoring and stopping remain unchanged.
     */
    class AdaptiveStepper(
        private val payload: DiagnosticPayload,
        val mode: DiagnosticMode,
        anchor: DiagnosticAnchor = DiagnosticAnchor.BASICS,
        initialResponses: List<DiagnosticRecordedResponse> = emptyList(),
        val routingPolicy: DiagnosticRoutingPolicy = DiagnosticRoutingPolicy.SECTIONED,
        val quickPrefixCount: Int = 0,
    ) {
        init {
            require(routingPolicy != DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING ||
                (mode == DiagnosticMode.FULL && initialResponses.isEmpty()))
            require(quickPrefixCount == 0 || (quickPrefixCount == 9 &&
                mode == DiagnosticMode.FULL && routingPolicy.isSectioned &&
                initialResponses.isEmpty()))
        }
        private class DirectionalBand(anchorBand: Int, private val floor: Int = 0) {
            var target = anchorBand.coerceIn(floor, 6)
                private set
            private var direction = 0
            private var streak = 0

            fun observe(actualBand: Int, correct: Boolean?, allowFallbackRebase: Boolean = true) {
                // A sparse pool may force a nearby band; do not count evidence
                // at different difficulty levels as confirmation.
                if (correct == null) {
                    direction = 0
                    streak = 0
                    return
                }
                if (actualBand != target) {
                    direction = 0
                    streak = 0
                    if (!allowFallbackRebase) return
                    target = actualBand.coerceIn(floor, 6)
                }
                val nextDirection = if (correct) 1 else -1
                streak = if (direction == nextDirection) streak + 1 else 1
                direction = nextDirection
                if (streak == 2) {
                    target = (target + direction).coerceIn(floor, 6)
                    direction = 0
                    streak = 0
                }
            }
        }

        private val grammarRoute = DirectionalBand(anchor.startBand)
        private val vocabRoute = DirectionalBand(anchor.startBand)
        // Initialized only when Full enters its audio section. Grammar is a
        // selection hint, never listening evidence or a reported proficiency.
        private val listeningRoute by lazy { DirectionalBand(grammarRoute.target, floor = 1) }
        private val progressiveListening = routingPolicy == DiagnosticRoutingPolicy.PROGRESSIVE_LISTENING
        private val answeredIds = LinkedHashSet<String>(initialResponses.map { it.itemId })
        private val responses = ArrayList<DiagnosticRecordedResponse>(initialResponses)
        private val grammarIrt = GrammarIrtEstimator()
        private val vocabBayes = VocabBayesianEstimator()
        private var currentBand = anchor.startBand.coerceIn(0, 6)
        private var consecutiveWrongItems = 0
        private var consecutiveWrongBlanks = 0
        private var grammarConsecutiveWrong = 0
        private var vocabConsecutiveWrong = 0
        private var grammarCapped = false
        private var vocabCapped = false
        private var stepsTaken = 0
        private var listeningSkipped = false

        private val sectioned = routingPolicy.isSectioned
        val totalTargetItems: Int = if (mode == DiagnosticMode.QUICK) 9 else if (sectioned) 28 else 26

        fun skipListening(): Boolean {
            if (sectioned && (mode != DiagnosticMode.FULL || !sectionCountsComplete() ||
                    nextItem() !is DiagnosticListeningItem)) return false
            listeningSkipped = true
            return true
        }

        private fun sectionCountsComplete(): Boolean {
            val offered = responses.takeLast(stepsTaken)
            val grammar = offered.count { it.itemId in payload.dualById || it.itemId in payload.morphById }
            val vocab = offered.count { it.itemId in payload.vocabById }
            val listening = offered.count { it.itemId in payload.listeningById }
            return if (mode == DiagnosticMode.QUICK) grammar == 4 && vocab == 5 && listening == 0 && stepsTaken == 9
                else grammar == 12 && vocab == 10 && listening in 0..6 && stepsTaken == 22 + listening
        }

        /** A missing next item is not proof that an approved diagnostic finished. */
        fun canFinish(): Boolean {
            if (!sectioned) return nextItem() == null
            if (!sectionCountsComplete()) return false
            return if (mode == DiagnosticMode.QUICK) true
                else stepsTaken == totalTargetItems || listeningSkipped
        }

        fun recordedResponses(): List<DiagnosticRecordedResponse> = responses.toList()

        private fun hasSectionedCapacity(): Boolean {
            // Reject an incomplete bank before a new versioned round is offered.
            // The immutable loaded bank and globally unique IDs make this sufficient
            // for all later choices, regardless of the adaptive target band.
            val grammar = (payload.dualClozeItems + payload.morphologyItems).count { it.id !in answeredIds }
            val vocab = payload.examVocabProbes.count { it.id !in answeredIds }
            val listening = payload.listeningItems.count { it.id !in answeredIds && (!progressiveListening || it.band in 1..6) }
            return if (mode == DiagnosticMode.QUICK) grammar >= 4 && vocab >= 5
                else grammar >= 12 && vocab >= 10 && listening >= 6
        }

        private fun shouldStopEarly(): Boolean {
            if (stepsTaken < 3) return false
            val grammarConverged = grammarCapped || (grammarIrt.observations >= 4 && grammarIrt.standardError() < 0.70)
            val vocabConverged = vocabCapped || (vocabBayes.observations >= 4 && vocabBayes.standardDeviation() < 0.70)
            if (grammarConverged && vocabConverged && (mode == DiagnosticMode.QUICK || listeningSkipped || responses.count { it.itemId in payload.listeningById } >= 3)) {
                return true
            }
            return false
        }

        fun nextItem(): DiagnosticItem? {
            if (stepsTaken >= totalTargetItems || listeningSkipped || (!sectioned && shouldStopEarly())) return null
            if (sectioned && stepsTaken == 0 && !hasSectionedCapacity()) return null
            val defaultWantVocab = when {
                quickPrefixCount == 9 -> stepsTaken in 4..8 || stepsTaken in 17..21
                mode == DiagnosticMode.QUICK -> stepsTaken >= 4
                else -> stepsTaken in 12..(if (sectioned) 21 else 19)
            }
            val wantListening = mode == DiagnosticMode.FULL && !listeningSkipped && stepsTaken >= (if (sectioned) 22 else 20)
            val wantVocab = when {
                sectioned -> defaultWantVocab
                grammarCapped && !vocabCapped -> true
                vocabCapped && !grammarCapped -> false
                else -> defaultWantVocab
            }

            val candidates: List<DiagnosticItem> = when {
                wantListening -> payload.listeningItems
                wantVocab -> payload.examVocabProbes
                else -> if (stepsTaken % 3 == 2) payload.morphologyItems else payload.dualClozeItems
            }

            val unused = candidates.filter { it.id !in answeredIds }
            val pool = unused.ifEmpty {
                when {
                    wantListening -> emptyList()
                    wantVocab -> payload.examVocabProbes.filter { it.id !in answeredIds }
                    else -> (payload.dualClozeItems + payload.morphologyItems).filter { it.id !in answeredIds }
                }
            }
            if (routingPolicy != DiagnosticRoutingPolicy.LEGACY && !wantListening) {
                val target = if (wantVocab) vocabRoute.target else grammarRoute.target
                if (wantVocab) return pool.minByOrNull { abs(it.band - target) }
                // Prefer the scheduled grammar type, but use the other type to
                // confirm at the same band if the preferred pool is exhausted.
                val alternate = (if (stepsTaken % 3 == 2) payload.dualClozeItems
                    else payload.morphologyItems).filter { it.id !in answeredIds }
                val grammarPool: List<DiagnosticItem> = (pool + alternate).distinctBy { it.id }
                return grammarPool.minByOrNull { abs(it.band - target) }
            }

            if (pool.isEmpty()) return null
            if (wantListening && progressiveListening) {
                return pool.filter { it.band in 1..6 }.minByOrNull { abs(it.band - listeningRoute.target) }
            }

            return if (stepsTaken == 0) {
                pool.minByOrNull { abs(it.band - currentBand) }
            } else if (wantVocab && !wantListening) {
                // Bayesian: pick vocabulary item closest to posterior expected band
                val targetBand = vocabBayes.expectedBand()
                pool.minByOrNull { abs(it.band - targetBand) }
            } else if (!wantListening) {
                // 1PL-IRT: pick grammar item maximizing Fisher Information at current EAP theta
                pool.maxByOrNull { grammarIrt.fisherInformation(it.band) }
            } else {
                pool.minByOrNull { abs(it.band - currentBand) }
            }
        }

        fun submitResponse(item: DiagnosticItem, response: DiagnosticRecordedResponse, listeningPlaybackAdmitted: Boolean = false) {
            if (progressiveListening && nextItem() != item) return
            if (item.id != response.itemId || !answeredIds.add(item.id)) return
            responses.add(response)
            stepsTaken++

            var allCorrect = true

            when (item) {
                is DiagnosticDualClozeItem -> {
                    var grammarObserved: Boolean? = null
                    var vocabObserved: Boolean? = null
                    item.blanks.forEachIndexed { idx, b ->
                        val input = response.blankInputs.getOrElse(idx) { "" }
                        val answered = input.isNotBlank()
                        val ok = DiagnosticAnswerGrader.gradeBlank(input, b.accepted, b.typoTolerance)
                        if (b.role == "grammar") {
                            if (!sectioned || answered) grammarIrt.update(item.band, ok)
                            if (answered) grammarObserved = ok
                        } else {
                            if (!sectioned || answered) vocabBayes.update(item.band, ok)
                            if (answered) vocabObserved = ok
                        }
                        if (sectioned && !answered) {
                            consecutiveWrongBlanks = 0
                            if (b.role == "grammar") grammarConsecutiveWrong = 0 else vocabConsecutiveWrong = 0
                        } else if (ok) {
                            consecutiveWrongBlanks = 0
                            if (b.role == "grammar") grammarConsecutiveWrong = 0 else vocabConsecutiveWrong = 0
                        } else {
                            allCorrect = false
                            consecutiveWrongBlanks++
                            if (b.role == "grammar") grammarConsecutiveWrong++ else vocabConsecutiveWrong++
                        }
                    }
                    if (routingPolicy != DiagnosticRoutingPolicy.LEGACY) {
                        grammarRoute.observe(item.band, grammarObserved)
                        vocabRoute.observe(item.band, vocabObserved, allowFallbackRebase = false)
                    }
                }
                is DiagnosticMorphologyItem -> {
                    val ok = DiagnosticAnswerGrader.gradeBlank(response.singleInput, item.accepted, false)
                    if (!sectioned || response.singleInput.isNotBlank()) grammarIrt.update(item.band, ok)
                    if (routingPolicy != DiagnosticRoutingPolicy.LEGACY) {
                        grammarRoute.observe(item.band, ok.takeIf { response.singleInput.isNotBlank() })
                    }
                    if (sectioned && response.singleInput.isBlank()) {
                        consecutiveWrongBlanks = 0
                        grammarConsecutiveWrong = 0
                    } else if (ok) {
                        consecutiveWrongBlanks = 0
                        grammarConsecutiveWrong = 0
                    } else {
                        allCorrect = false
                        consecutiveWrongBlanks++
                        grammarConsecutiveWrong++
                    }
                }
                is DiagnosticVocabProbe -> {
                    val ok = DiagnosticAnswerGrader.gradeBlank(response.singleInput, item.accepted, item.typoTolerance)
                    if (!sectioned || response.singleInput.isNotBlank()) vocabBayes.update(item.band, ok)
                    if (routingPolicy != DiagnosticRoutingPolicy.LEGACY) {
                        vocabRoute.observe(item.band, ok.takeIf { response.singleInput.isNotBlank() })
                    }
                    if (sectioned && response.singleInput.isBlank()) {
                        consecutiveWrongBlanks = 0
                        vocabConsecutiveWrong = 0
                    } else if (ok) {
                        consecutiveWrongBlanks = 0
                        vocabConsecutiveWrong = 0
                    } else {
                        allCorrect = false
                        consecutiveWrongBlanks++
                        vocabConsecutiveWrong++
                    }
                }
                is DiagnosticListeningItem -> {
                    val ok = DiagnosticAnswerGrader.gradeBlank(response.singleInput, item.accepted, false)
                    if (progressiveListening) {
                        listeningRoute.observe(item.band, ok.takeIf {
                            listeningPlaybackAdmitted && DiagnosticAnswerGrader.normalize(response.singleInput).isNotEmpty()
                        })
                    }
                    if (ok) {
                        consecutiveWrongBlanks = 0
                    } else {
                        allCorrect = false
                        consecutiveWrongBlanks++
                    }
                }
            }

            if (!sectioned && (grammarConsecutiveWrong >= 3 || (grammarIrt.estimatedBand() == 0 && grammarConsecutiveWrong >= 2))) {
                grammarCapped = true
            }
            if (!sectioned && (vocabConsecutiveWrong >= 3 || (vocabBayes.estimatedBand() == 0 && vocabConsecutiveWrong >= 2))) {
                vocabCapped = true
            }

            consecutiveWrongItems = if (allCorrect) 0 else consecutiveWrongItems + 1
            currentBand = ((grammarIrt.estimatedBand() + vocabBayes.estimatedBand()) / 2).coerceIn(0, 6)
        }
    }
}
