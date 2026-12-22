package com.shohlabs.langlearn.data.media

import android.content.Context
import com.shohlabs.langlearn.core.json.MiniJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.CodingErrorAction
import java.text.Normalizer

data class MediaToken(
    val word: String,
    val entryId: Long,
)

data class MediaCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val tokens: List<MediaToken>,
)

data class MediaQuestion(
    val id: String,
    val sequenceNo: Int,
    val skillFocus: String,
    val questionType: String,
    val segmentStartMs: Long,
    val segmentEndMs: Long,
    val prompt: String,
    val options: List<String>,
    val answer: String,
    val explanation: String,
    val gapAnswers: List<String> = emptyList(),
) {
    internal val isGapFill: Boolean get() = questionType == "gap_fill"

    internal fun isAnswered(response: String?): Boolean {
        if (response.isNullOrBlank()) return false
        return if (isGapFill) gapAnswers.isNotEmpty() else response in options
    }

    internal fun matches(response: String?): Boolean {
        if (!isAnswered(response)) return false
        val input = response?.trim() ?: return false
        val accepted = if (isGapFill) gapAnswers else listOf(answer)
        return accepted.any { it.isNotBlank() && it.trim().equals(input, ignoreCase = true) }
    }
}

data class MediaSeries(
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    val targetLang: String,
    val supportLang: String,
    val cefrLevel: String,
    val topic: String,
    val sortOrder: Int,
)

data class MediaLesson(
    val id: String,
    val seriesId: String,
    val sequenceNo: Int,
    val kind: String,
    val title: String,
    val objective: String,
    val cefrLevel: String,
    val durationSec: Int,
    val hlsUrl: String,
    val audioOnlyUrl: String,
    val cues: List<MediaCue>,
    val questions: List<MediaQuestion>,
)

data class MediaCatalog(
    val schemaVersion: Int,
    val series: List<MediaSeries>,
    val lessons: List<MediaLesson>,
) {
    fun lessonsForSeries(seriesId: String): List<MediaLesson> =
        lessons.filter { it.seriesId == seriesId }.sortedBy { it.sequenceNo }

    fun findLesson(lessonId: String): MediaLesson? =
        lessons.firstOrNull { it.id == lessonId }

    companion object {
        val Empty = MediaCatalog(schemaVersion = 1, series = emptyList(), lessons = emptyList())
    }
}

class MediaCatalogRepository(
    private val openCatalogStream: () -> InputStream,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    @Volatile
    private var cached: MediaCatalog? = null
    @Volatile private var strictCached: MediaCatalog? = null

    suspend fun loadCatalog(): MediaCatalog = withContext(io) {
        runCatching { readPackagedCatalog(strict = false) }.getOrDefault(MediaCatalog.Empty)
    }

    /** Watch needs to distinguish an unreadable/malformed bundle from an authentic empty catalog. */
    internal suspend fun readWatchCatalog(): MediaCatalog = withContext(io) {
        readPackagedCatalog(strict = true)
    }

    private fun readPackagedCatalog(strict: Boolean): MediaCatalog {
        (if (strict) strictCached else cached)?.let { return it }
        val (root, completeValue) = openCatalogStream().use { stream ->
            val reader = if (strict) {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                InputStreamReader(stream, decoder)
            } else {
                InputStreamReader(stream, Charsets.UTF_8)
            }
            val scanner = MiniJson.Scanner(reader, strict = strict)
            val parsedRoot = MiniJson.asObj(scanner.parseValue())
            scanner.skipWhitespace()
            parsedRoot to (scanner.peek() == -1)
        }
        val parsed = parseRoot(root, strictWatch = strict)
        val series = root["series"] as? List<*>
        val lessons = root["lessons"] as? List<*>
        val seriesIds = parsed.series.map { it.id }.toSet()
        val valid = completeValue && series != null && lessons != null &&
            series.size == parsed.series.size && lessons.size == parsed.lessons.size &&
            seriesIds.none { it.isBlank() } && seriesIds.size == parsed.series.size &&
            parsed.lessons.all { it.id.isNotBlank() && it.seriesId in seriesIds } &&
            parsed.lessons.map { it.id }.toSet().size == parsed.lessons.size
        if (strict) require(valid) { "Malformed packaged Watch catalog" }
        // Never let a legacy permissive read poison a later status-sensitive Watch read.
        if (valid && parsed.lessons.isNotEmpty()) {
            if (strict) strictCached = parsed
            cached = parsed
        }
        return parsed
    }

    companion object {
        private const val ASSET_NAME = "media_catalog_seed.json"

        fun fromAssets(context: Context): MediaCatalogRepository {
            val appCtx = context.applicationContext
            return MediaCatalogRepository(openCatalogStream = { appCtx.assets.open(ASSET_NAME) })
        }

        fun parse(jsonText: String): MediaCatalog = parseRoot(MiniJson.asObj(MiniJson.parse(jsonText)))

        /**
         * Watch answers are keyed by question ID, so one malformed or duplicate
         * ID must never let one response satisfy two independent questions.
         * Canonical equivalence matches the iOS String identity contract. Keep
         * valid source IDs unchanged; normalization is only a collision check.
         * An omitted question list or an explicit empty array remains valid.
         */
        private fun requireUniqueWatchQuestionIds(lesson: Map<String, Any?>) {
            if (!lesson.containsKey("questions")) return
            val questions = lesson["questions"] as? List<*>
                ?: throw IllegalArgumentException("Malformed packaged Watch question list")
            val seen = HashSet<String>()
            for (raw in questions) {
                val id = (raw as? Map<*, *>)?.get("id") as? String
                    ?: throw IllegalArgumentException("Missing packaged Watch question ID")
                // Explicit shared Unicode White_Space, including NEL/NBSP.
                val hasText = id.any { c ->
                    when (c.code) {
                        in 0x0009..0x000D, 0x0020, 0x0085, 0x00A0, 0x1680,
                        in 0x2000..0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> false
                        else -> true
                    }
                }
                require(hasText && '\u0000' !in id && Charsets.UTF_8.newEncoder().canEncode(id) &&
                    seen.add(Normalizer.normalize(id, Normalizer.Form.NFC))
                ) {
                    "Blank, invalid or duplicate packaged Watch question ID"
                }
            }
        }

        private fun parseRoot(root: Map<String, Any?>, strictWatch: Boolean = false): MediaCatalog {
            val schemaVersion = MiniJson.asInt(root["schema_version"], 1)

            val seriesList = MiniJson.asArr(root["series"]).mapNotNull { raw ->
                val o = raw as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val obj = o as Map<String, Any?>
                MediaSeries(
                    id = MiniJson.asStr(obj["id"]).orEmpty(),
                    slug = MiniJson.asStr(obj["slug"]).orEmpty(),
                    title = MiniJson.asStr(obj["title"]).orEmpty(),
                    description = MiniJson.asStr(obj["description"]).orEmpty(),
                    targetLang = MiniJson.asStr(obj["target_lang"]) ?: "en",
                    supportLang = MiniJson.asStr(obj["support_lang"]) ?: "tg",
                    cefrLevel = MiniJson.asStr(obj["cefr_level"]) ?: "A2",
                    topic = MiniJson.asStr(obj["topic"]).orEmpty(),
                    sortOrder = MiniJson.asInt(obj["sort_order"], 0),
                )
            }.sortedBy { it.sortOrder }

            val lessonsList = MiniJson.asArr(root["lessons"]).mapNotNull { raw ->
                val o = raw as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val obj = o as Map<String, Any?>
                if (strictWatch) requireUniqueWatchQuestionIds(obj)
                val cues = MiniJson.asArr(obj["cues"]).mapNotNull { cRaw ->
                    val cMap = cRaw as? Map<*, *> ?: return@mapNotNull null
                    @Suppress("UNCHECKED_CAST")
                    val cObj = cMap as Map<String, Any?>
                    val tokens = MiniJson.asArr(cObj["tokens"]).mapNotNull { tRaw ->
                        val tMap = tRaw as? Map<*, *> ?: return@mapNotNull null
                        @Suppress("UNCHECKED_CAST")
                        val tObj = tMap as Map<String, Any?>
                        val word = MiniJson.asStr(tObj["word"]).orEmpty()
                        val entryId = (tObj["entry_id"] as? Number)?.toLong() ?: 0L
                        if (word.isNotBlank()) MediaToken(word = word, entryId = entryId) else null
                    }
                    MediaCue(
                        startMs = (cObj["start_ms"] as? Number)?.toLong() ?: 0L,
                        endMs = (cObj["end_ms"] as? Number)?.toLong() ?: 0L,
                        text = MiniJson.asStr(cObj["text"]).orEmpty(),
                        tokens = tokens,
                    )
                }

                val questions = MiniJson.asArr(obj["questions"]).mapNotNull { qRaw ->
                    val qMap = qRaw as? Map<*, *> ?: return@mapNotNull null
                    @Suppress("UNCHECKED_CAST")
                    val qObj = qMap as Map<String, Any?>
                    val qType = MiniJson.asStr(qObj["question_type"]) ?: "mcq"
                    val prompt = MiniJson.asStr(qObj["prompt"]).orEmpty()
                    val gapAnswers = if (qType == "gap_fill") {
                        val singleBlank = MiniJson.asArr(qObj["blanks"]).singleOrNull() as? List<*>
                        val alternatives = singleBlank.orEmpty()
                            .mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
                        val valid = prompt.split("___").size == 2 &&
                            singleBlank != null && alternatives.isNotEmpty() && alternatives.size == singleBlank.size
                        if (strictWatch) require(valid) { "Malformed packaged Watch gap-fill question" }
                        if (!valid) return@mapNotNull null
                        alternatives
                    } else {
                        emptyList()
                    }
                    val boolAns = MiniJson.asBool(qObj["answer"])
                    val strAns = MiniJson.asStr(qObj["answer"])
                    val normalizedAnswer = when {
                        boolAns != null -> if (boolAns) "True" else "False"
                        strAns != null -> strAns
                        else -> ""
                    }
                    val options = MiniJson.asStrList(qObj["options"]).ifEmpty {
                        if (qType == "true_false") listOf("True", "False") else emptyList()
                    }
                    MediaQuestion(
                        id = MiniJson.asStr(qObj["id"]).orEmpty(),
                        sequenceNo = MiniJson.asInt(qObj["sequence_no"], 1),
                        skillFocus = MiniJson.asStr(qObj["skill_focus"]).orEmpty(),
                        questionType = qType,
                        segmentStartMs = (qObj["segment_start_ms"] as? Number)?.toLong() ?: 0L,
                        segmentEndMs = (qObj["segment_end_ms"] as? Number)?.toLong() ?: 0L,
                        prompt = prompt,
                        options = options,
                        answer = normalizedAnswer,
                        explanation = MiniJson.asStr(qObj["explanation"]).orEmpty(),
                        gapAnswers = gapAnswers,
                    )
                }.sortedBy { it.sequenceNo }

                MediaLesson(
                    id = MiniJson.asStr(obj["id"]).orEmpty(),
                    seriesId = MiniJson.asStr(obj["series_id"]).orEmpty(),
                    sequenceNo = MiniJson.asInt(obj["sequence_no"], 1),
                    kind = MiniJson.asStr(obj["kind"]) ?: "audio_dialogue",
                    title = MiniJson.asStr(obj["title"]).orEmpty(),
                    objective = MiniJson.asStr(obj["objective"]).orEmpty(),
                    cefrLevel = MiniJson.asStr(obj["cefr_level"]) ?: "A2",
                    durationSec = MiniJson.asInt(obj["duration_sec"], 60),
                    hlsUrl = MiniJson.asStr(obj["hls_url"]).orEmpty(),
                    audioOnlyUrl = MiniJson.asStr(obj["audio_only_url"]).orEmpty(),
                    cues = cues,
                    questions = questions,
                )
            }

            return MediaCatalog(
                schemaVersion = schemaVersion,
                series = seriesList,
                lessons = lessonsList,
            )
        }
    }
}
