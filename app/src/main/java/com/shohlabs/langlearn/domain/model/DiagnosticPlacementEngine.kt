package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.json.MiniJson
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.abs

enum class DiagnosticMode { QUICK, FULL }

enum class DiagnosticAnchor(val label: String, val startBand: Int) {
    STARTER("Just starting (A0)", 0),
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
                    accepted = MiniJson.asStrList(b["accepted"]),
                    typoTolerance = MiniJson.asBool(b["typo_tolerance"]) ?: false,
                )
            }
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
                accepted = MiniJson.asStrList(o["accepted"]),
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
                accepted = MiniJson.asStrList(o["accepted"]),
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
                accepted = MiniJson.asStrList(o["accepted"]),
            )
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

    /**
     * Evaluates recorded responses identically to `build_placement_diagnostic.py#score_diagnostic_vector`.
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
     * Adaptive 2-Up / 1-Down staircase selector with 1-probe slip confirmation and Quick -> Full
     * deduplication (`alreadyAnsweredIds`).
     */
    class AdaptiveStepper(
        private val payload: DiagnosticPayload,
        val mode: DiagnosticMode,
        anchor: DiagnosticAnchor,
        initialResponses: List<DiagnosticRecordedResponse> = emptyList(),
    ) {
        private val answeredIds = LinkedHashSet<String>(initialResponses.map { it.itemId })
        private val responses = ArrayList<DiagnosticRecordedResponse>(initialResponses)
        private var currentBand = anchor.startBand.coerceIn(0, 6)
        private var consecutiveCorrect = 0
        private var pendingSlipBand: Int? = null
        private var stepsTaken = 0
        private var listeningSkipped = false

        val totalTargetItems: Int = if (mode == DiagnosticMode.QUICK) 9 else 26

        fun skipListening() {
            listeningSkipped = true
        }

        fun recordedResponses(): List<DiagnosticRecordedResponse> = responses.toList()

        fun nextItem(): DiagnosticItem? {
            if (stepsTaken >= totalTargetItems) return null
            val wantVocab = if (mode == DiagnosticMode.QUICK) {
                stepsTaken >= 4
            } else {
                stepsTaken in 12..19
            }
            val wantListening = mode == DiagnosticMode.FULL && !listeningSkipped && stepsTaken >= 20

            val candidates: List<DiagnosticItem> = when {
                wantListening -> payload.listeningItems
                wantVocab -> payload.examVocabProbes
                else -> if (stepsTaken % 3 == 2) payload.morphologyItems else payload.dualClozeItems
            }

            val unused = candidates.filter { it.id !in answeredIds }
            if (unused.isEmpty()) {
                val fallbackPool = (payload.dualClozeItems + payload.morphologyItems + payload.examVocabProbes)
                    .filter { it.id !in answeredIds }
                return fallbackPool.minByOrNull { abs(it.band - currentBand) }
            }
            return unused.minByOrNull { abs(it.band - currentBand) }
        }

        fun submitResponse(item: DiagnosticItem, response: DiagnosticRecordedResponse) {
            answeredIds.add(item.id)
            responses.add(response)
            stepsTaken++

            val isCorrect = when (item) {
                is DiagnosticDualClozeItem -> item.blanks.indices.all { idx ->
                    val b = item.blanks[idx]
                    DiagnosticAnswerGrader.gradeBlank(response.blankInputs.getOrElse(idx) { "" }, b.accepted, b.typoTolerance)
                }
                is DiagnosticMorphologyItem ->
                    DiagnosticAnswerGrader.gradeBlank(response.singleInput, item.accepted, false)
                is DiagnosticVocabProbe ->
                    DiagnosticAnswerGrader.gradeBlank(response.singleInput, item.accepted, item.typoTolerance)
                is DiagnosticListeningItem ->
                    DiagnosticAnswerGrader.gradeBlank(response.singleInput, item.accepted, true)
            }

            if (isCorrect) {
                pendingSlipBand = null
                consecutiveCorrect++
                if (consecutiveCorrect >= 2 || (item.band == 4 && stepsTaken <= 4)) {
                    currentBand = minOf(6, currentBand + 1)
                    consecutiveCorrect = 0
                }
            } else {
                consecutiveCorrect = 0
                if (pendingSlipBand == null && currentBand > 0) {
                    // 1-probe slip confirmation: stay at currentBand instead of dropping immediately.
                    pendingSlipBand = currentBand
                } else {
                    pendingSlipBand = null
                    currentBand = maxOf(0, currentBand - 1)
                }
            }
        }
    }
}
