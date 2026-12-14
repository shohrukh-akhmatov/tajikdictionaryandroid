package com.shohlabs.langlearn.data.grammar

import android.content.Context
import com.shohlabs.langlearn.core.json.MiniJson
import com.shohlabs.langlearn.domain.model.GrammarCourseIndex
import com.shohlabs.langlearn.domain.model.GrammarExerciseSet
import com.shohlabs.langlearn.domain.model.GrammarItem
import com.shohlabs.langlearn.domain.model.GrammarItemType
import com.shohlabs.langlearn.domain.model.GrammarLevelSummary
import com.shohlabs.langlearn.domain.model.GrammarTest
import com.shohlabs.langlearn.domain.model.GrammarTopicDetail
import com.shohlabs.langlearn.domain.model.GrammarTopicIndex
import com.shohlabs.langlearn.domain.model.GrammarUnitDetail
import com.shohlabs.langlearn.domain.model.GrammarUnitIndex
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.InputStreamReader

/**
 * Lazy repository for `shared/dist/grammar_course.json` (58 units, 233 topics, 5,798 items).
 *
 * Cold start / index load streams only TOC metadata via [MiniJson.Scanner.skipValue] so heavy
 * markdown sections and exercise items are never allocated until a unit or level test is opened.
 */
class GrammarRepository(
    private val openCourseStream: () -> InputStream,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val indexMutex = Mutex()
    private val cacheMutex = Mutex()

    @Volatile
    private var cachedIndex: GrammarCourseIndex? = null

    private val unitCache = object : LinkedHashMap<String, GrammarUnitDetail>(12, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GrammarUnitDetail>?): Boolean =
            size > MAX_CACHED_UNITS
    }

    private val levelTestCache = HashMap<String, GrammarTest>()

    suspend fun loadIndex(): GrammarCourseIndex = withContext(io) {
        cachedIndex?.let { return@withContext it }
        indexMutex.withLock {
            cachedIndex?.let { return@withLock it }
            val parsed = openCourseStream().use { stream ->
                parseIndex(MiniJson.Scanner(InputStreamReader(stream, Charsets.UTF_8)))
            }
            cachedIndex = parsed
            parsed
        }
    }

    suspend fun loadUnit(unitId: String): GrammarUnitDetail? = withContext(io) {
        cacheMutex.withLock {
            unitCache[unitId]?.let { return@withContext it }
        }
        val parsed = openCourseStream().use { stream ->
            parseSingleUnit(MiniJson.Scanner(InputStreamReader(stream, Charsets.UTF_8)), unitId)
        } ?: return@withContext null
        cacheMutex.withLock {
            unitCache[unitId] = parsed
        }
        parsed
    }

    suspend fun loadTopic(topicId: String): GrammarTopicDetail? {
        val idx = loadIndex()
        val topicMeta = idx.topicById[topicId] ?: return null
        return loadUnit(topicMeta.unitId)?.topic(topicId)
    }

    suspend fun loadLevelTest(levelId: String): GrammarTest? = withContext(io) {
        cacheMutex.withLock {
            levelTestCache[levelId]?.let { return@withContext it }
        }
        val parsed = openCourseStream().use { stream ->
            parseSingleLevelTest(MiniJson.Scanner(InputStreamReader(stream, Charsets.UTF_8)), levelId)
        } ?: return@withContext null
        cacheMutex.withLock {
            levelTestCache[levelId] = parsed
        }
        parsed
    }

    private fun parseIndex(scanner: MiniJson.Scanner): GrammarCourseIndex {
        var schemaVersion = 1
        var title = "English Grammar Course"
        var levels = emptyList<GrammarLevelSummary>()
        val units = ArrayList<GrammarUnitIndex>(64)
        var totalTopics = 0
        var totalItems = 0

        scanner.expect('{')
        if (!scanner.tryConsume('}')) {
            while (true) {
                val key = scanner.parseString()
                scanner.expect(':')
                when (key) {
                    "schema_version" -> schemaVersion = MiniJson.asInt(scanner.parseValue(), 1)
                    "course" -> {
                        val course = MiniJson.asObj(scanner.parseValue())
                        title = MiniJson.asStr(course["title"]) ?: title
                    }
                    "levels" -> {
                        val rawLevels = MiniJson.asArr(scanner.parseValue())
                        levels = rawLevels.map { parseLevelSummary(MiniJson.asObj(it)) }
                    }
                    "units" -> {
                        scanner.expect('[')
                        if (!scanner.tryConsume(']')) {
                            while (true) {
                                units.add(parseUnitIndex(scanner))
                                scanner.skipWhitespace()
                                if (scanner.tryConsume(']')) break
                                scanner.expect(',')
                            }
                        }
                    }
                    "stats" -> {
                        val stats = MiniJson.asObj(scanner.parseValue())
                        totalTopics = MiniJson.asInt(stats["topics"])
                        totalItems = MiniJson.asInt(stats["items"])
                    }
                    else -> scanner.skipValue()
                }
                scanner.skipWhitespace()
                if (scanner.tryConsume('}')) break
                scanner.expect(',')
            }
        }
        return GrammarCourseIndex(
            schemaVersion = schemaVersion,
            title = title,
            levels = levels,
            units = units,
            totalTopics = if (totalTopics > 0) totalTopics else units.sumOf { it.topics.size },
            totalItems = totalItems,
        )
    }

    private fun parseUnitIndex(scanner: MiniJson.Scanner): GrammarUnitIndex {
        var id = ""
        var level = ""
        var title = ""
        var theme = ""
        var prerequisites = emptyList<String>()
        var estimatedMinutes = 0
        val topics = ArrayList<GrammarTopicIndex>()

        scanner.expect('{')
        if (!scanner.tryConsume('}')) {
            while (true) {
                val key = scanner.parseString()
                scanner.expect(':')
                when (key) {
                    "id" -> id = scanner.parseString()
                    "level" -> level = scanner.parseString()
                    "title" -> title = scanner.parseString()
                    "theme" -> theme = MiniJson.asStr(scanner.parseValue()).orEmpty()
                    "prerequisites" -> prerequisites = MiniJson.asStrList(scanner.parseValue())
                    "estimated_minutes" -> estimatedMinutes = MiniJson.asInt(scanner.parseValue())
                    "topics" -> {
                        scanner.expect('[')
                        if (!scanner.tryConsume(']')) {
                            while (true) {
                                topics.add(parseTopicIndex(scanner))
                                scanner.skipWhitespace()
                                if (scanner.tryConsume(']')) break
                                scanner.expect(',')
                            }
                        }
                    }
                    else -> scanner.skipValue()
                }
                scanner.skipWhitespace()
                if (scanner.tryConsume('}')) break
                scanner.expect(',')
            }
        }
        return GrammarUnitIndex(
            id = id,
            level = level,
            title = title,
            theme = theme,
            prerequisites = prerequisites,
            estimatedMinutes = estimatedMinutes,
            topics = topics,
        )
    }

    private fun parseTopicIndex(scanner: MiniJson.Scanner): GrammarTopicIndex {
        var id = ""
        var unitId = ""
        var level = ""
        var title = ""
        var canDo = ""
        var objectives = emptyList<String>()
        var prerequisites = emptyList<String>()
        var recycles = emptyList<String>()
        var estimatedMinutes = 0
        var tags = emptyList<String>()

        scanner.expect('{')
        if (!scanner.tryConsume('}')) {
            while (true) {
                val key = scanner.parseString()
                scanner.expect(':')
                when (key) {
                    "id" -> id = scanner.parseString()
                    "unit" -> unitId = scanner.parseString()
                    "level" -> level = scanner.parseString()
                    "title" -> title = scanner.parseString()
                    "can_do" -> canDo = MiniJson.asStr(scanner.parseValue()).orEmpty()
                    "objectives" -> objectives = parseObjectives(scanner.parseValue())
                    "prerequisites" -> prerequisites = MiniJson.asStrList(scanner.parseValue())
                    "recycles" -> recycles = MiniJson.asStrList(scanner.parseValue())
                    "estimated_minutes" -> estimatedMinutes = MiniJson.asInt(scanner.parseValue())
                    "tags" -> tags = MiniJson.asStrList(scanner.parseValue())
                    else -> scanner.skipValue()
                }
                scanner.skipWhitespace()
                if (scanner.tryConsume('}')) break
                scanner.expect(',')
            }
        }
        return GrammarTopicIndex(
            id = id,
            unitId = unitId,
            level = level,
            title = title,
            canDo = canDo,
            objectives = objectives,
            prerequisites = prerequisites,
            recycles = recycles,
            estimatedMinutes = estimatedMinutes,
            tags = tags,
        )
    }

    private fun parseSingleUnit(scanner: MiniJson.Scanner, targetUnitId: String): GrammarUnitDetail? {
        scanner.expect('{')
        if (scanner.tryConsume('}')) return null
        while (true) {
            val key = scanner.parseString()
            scanner.expect(':')
            if (key == "units") {
                scanner.expect('[')
                if (!scanner.tryConsume(']')) {
                    while (true) {
                        val unitObj = scanUnitIfMatches(scanner, targetUnitId)
                        if (unitObj != null) {
                            return toUnitDetail(unitObj)
                        }
                        scanner.skipWhitespace()
                        if (scanner.tryConsume(']')) break
                        scanner.expect(',')
                    }
                }
                return null
            } else {
                scanner.skipValue()
            }
            scanner.skipWhitespace()
            if (scanner.tryConsume('}')) break
            scanner.expect(',')
        }
        return null
    }

    private fun scanUnitIfMatches(scanner: MiniJson.Scanner, targetUnitId: String): Map<String, Any?>? {
        scanner.expect('{')
        if (scanner.tryConsume('}')) return null
        val collected = LinkedHashMap<String, Any?>()
        var matched: Boolean? = null
        while (true) {
            val key = scanner.parseString()
            scanner.expect(':')
            if (key == "id") {
                val unitId = scanner.parseString()
                collected[key] = unitId
                matched = (unitId == targetUnitId)
            } else if (matched == false) {
                scanner.skipValue()
            } else {
                collected[key] = scanner.parseValue()
            }
            scanner.skipWhitespace()
            if (scanner.tryConsume('}')) break
            scanner.expect(',')
        }
        return if (matched == true) collected else null
    }

    private fun parseSingleLevelTest(scanner: MiniJson.Scanner, targetLevelId: String): GrammarTest? {
        scanner.expect('{')
        if (scanner.tryConsume('}')) return null
        while (true) {
            val key = scanner.parseString()
            scanner.expect(':')
            if (key == "level_tests") {
                scanner.expect('{')
                if (!scanner.tryConsume('}')) {
                    while (true) {
                        val lvl = scanner.parseString()
                        scanner.expect(':')
                        if (lvl == targetLevelId) {
                            val obj = MiniJson.asObj(scanner.parseValue())
                            return toTest(obj, fallbackTarget = lvl)
                        } else {
                            scanner.skipValue()
                        }
                        scanner.skipWhitespace()
                        if (scanner.tryConsume('}')) break
                        scanner.expect(',')
                    }
                }
                return null
            } else {
                scanner.skipValue()
            }
            scanner.skipWhitespace()
            if (scanner.tryConsume('}')) break
            scanner.expect(',')
        }
        return null
    }

    companion object {
        private const val MAX_CACHED_UNITS = 8

        fun fromAssets(context: Context): GrammarRepository {
            val appCtx = context.applicationContext
            return GrammarRepository(openCourseStream = { appCtx.assets.open("grammar_course.json") })
        }

        private fun parseObjectives(raw: Any?): List<String> {
            val map = raw as? Map<*, *> ?: return MiniJson.asStrList(raw)
            val orderedKeys = listOf("meaning" to "Meaning", "form" to "Form", "use" to "Use")
            val result = ArrayList<String>(map.size)
            for ((k, label) in orderedKeys) {
                val text = MiniJson.asStr(map[k])?.trim().orEmpty()
                if (text.isNotEmpty()) result.add("$label: $text")
            }
            for ((k, v) in map) {
                val key = k as? String ?: continue
                if (key == "meaning" || key == "form" || key == "use") continue
                val text = MiniJson.asStr(v)?.trim().orEmpty()
                if (text.isNotEmpty()) result.add("${key.replaceFirstChar { it.uppercase() }}: $text")
            }
            return result
        }

        private fun parseLevelSummary(obj: Map<String, Any?>): GrammarLevelSummary {
            val gse = MiniJson.asArr(obj["gse_range"]).map { MiniJson.asInt(it) }
            val range = (gse.getOrNull(0) ?: 10) to (gse.getOrNull(1) ?: 90)
            return GrammarLevelSummary(
                id = MiniJson.asStr(obj["id"]).orEmpty(),
                cefr = MiniJson.asStr(obj["cefr"]).orEmpty(),
                name = MiniJson.asStr(obj["name"]).orEmpty(),
                gseRange = range,
                description = MiniJson.asStr(obj["description"]).orEmpty(),
                exitCanDo = MiniJson.asStrList(obj["exit_can_do"]),
            )
        }

        private fun toUnitDetail(obj: Map<String, Any?>): GrammarUnitDetail {
            val rawTopics = MiniJson.asArr(obj["topics"]).map { MiniJson.asObj(it) }
            val topicDetails = rawTopics.map { toTopicDetail(it) }
            val index = GrammarUnitIndex(
                id = MiniJson.asStr(obj["id"]).orEmpty(),
                level = MiniJson.asStr(obj["level"]).orEmpty(),
                title = MiniJson.asStr(obj["title"]).orEmpty(),
                theme = MiniJson.asStr(obj["theme"]).orEmpty(),
                prerequisites = MiniJson.asStrList(obj["prerequisites"]),
                estimatedMinutes = MiniJson.asInt(obj["estimated_minutes"]),
                topics = topicDetails.map { it.index },
            )
            val reviewObj = obj["review"]?.let { MiniJson.asObj(it) }
            val unitTestObj = obj["unit_test"]?.let { MiniJson.asObj(it) }
            return GrammarUnitDetail(
                index = index,
                overviewMd = MiniJson.asStr(obj["overview_md"]).orEmpty(),
                reviewMd = MiniJson.asStr(obj["review_md"]).orEmpty(),
                checklistMd = MiniJson.asStr(obj["checklist_md"]).orEmpty(),
                topics = topicDetails,
                review = reviewObj?.let { toExerciseSet(it) },
                unitTest = unitTestObj?.let { toTest(it, fallbackTarget = index.id) },
            )
        }

        private fun toTopicDetail(obj: Map<String, Any?>): GrammarTopicDetail {
            val index = GrammarTopicIndex(
                id = MiniJson.asStr(obj["id"]).orEmpty(),
                unitId = MiniJson.asStr(obj["unit"]).orEmpty(),
                level = MiniJson.asStr(obj["level"]).orEmpty(),
                title = MiniJson.asStr(obj["title"]).orEmpty(),
                canDo = MiniJson.asStr(obj["can_do"]).orEmpty(),
                objectives = parseObjectives(obj["objectives"]),
                prerequisites = MiniJson.asStrList(obj["prerequisites"]),
                recycles = MiniJson.asStrList(obj["recycles"]),
                estimatedMinutes = MiniJson.asInt(obj["estimated_minutes"]),
                tags = MiniJson.asStrList(obj["tags"]),
            )
            val rawSections = MiniJson.asObj(obj["sections"])
            val sections = LinkedHashMap<String, String>(rawSections.size)
            for ((k, v) in rawSections) {
                MiniJson.asStr(v)?.let { sections[k] = it }
            }
            val practice = MiniJson.asArr(obj["practice"]).map { toExerciseSet(MiniJson.asObj(it)) }
            val testObj = obj["test"]?.let { MiniJson.asObj(it) }
            return GrammarTopicDetail(
                index = index,
                sections = sections,
                practice = practice,
                test = testObj?.let { toTest(it, fallbackTarget = index.id) },
            )
        }

        private fun toExerciseSet(obj: Map<String, Any?>): GrammarExerciseSet {
            val parentType = MiniJson.asStr(obj["type"])
            val items = MiniJson.asArr(obj["items"]).map { toItem(MiniJson.asObj(it), parentType) }
            return GrammarExerciseSet(
                id = MiniJson.asStr(obj["id"]).orEmpty(),
                topicId = MiniJson.asStr(obj["topic"]).orEmpty(),
                stage = MiniJson.asStr(obj["stage"]).orEmpty(),
                type = parentType.orEmpty(),
                instruction = MiniJson.asStr(obj["instruction"]).orEmpty(),
                items = items,
            )
        }

        private fun toTest(obj: Map<String, Any?>, fallbackTarget: String): GrammarTest {
            val scope = MiniJson.asStr(obj["scope"]).orEmpty()
            val targetId = MiniJson.asStr(obj["topic"])
                ?: MiniJson.asStr(obj["unit"])
                ?: MiniJson.asStr(obj["level"])
                ?: fallbackTarget
            val items = MiniJson.asArr(obj["items"]).map { toItem(MiniJson.asObj(it), null) }
            return GrammarTest(
                id = MiniJson.asStr(obj["id"]).orEmpty(),
                scope = scope,
                targetId = targetId,
                passMark = MiniJson.asDouble(obj["pass_mark"], 0.75),
                instruction = MiniJson.asStr(obj["instruction"]).orEmpty(),
                items = items,
                proseMd = MiniJson.asStr(obj["prose_md"]).orEmpty(),
            )
        }

        private fun toItem(obj: Map<String, Any?>, parentType: String?): GrammarItem {
            val resolvedType = GrammarItemType.fromWire(MiniJson.asStr(obj["type"]) ?: parentType)
            val rawPairs = MiniJson.asArr(obj["pairs"]).mapNotNull { entry ->
                val pair = MiniJson.asArr(entry)
                val l = MiniJson.asStr(pair.getOrNull(0)) ?: return@mapNotNull null
                val r = MiniJson.asStr(pair.getOrNull(1)) ?: return@mapNotNull null
                l to r
            }
            val rawBlanks = MiniJson.asArr(obj["blanks"]).map { MiniJson.asStrList(it) }
            val rawDistractor = MiniJson.asObj(obj["distractor_feedback"])
            val distractorMap = LinkedHashMap<String, String>(rawDistractor.size)
            for ((k, v) in rawDistractor) {
                MiniJson.asStr(v)?.let { distractorMap[k] = it }
            }
            val answerVal = obj["answer"]
            val mcqAnswer = if (resolvedType == GrammarItemType.MCQ) MiniJson.asStr(answerVal) else null
            val boolAnswer = if (resolvedType == GrammarItemType.TRUE_FALSE) MiniJson.asBool(answerVal) else null
            val listAnswers = if (resolvedType == GrammarItemType.TRANSFORM ||
                resolvedType == GrammarItemType.ORDER_WORDS ||
                resolvedType == GrammarItemType.ERROR_CORRECTION
            ) {
                MiniJson.asStrList(answerVal)
            } else {
                emptyList()
            }
            return GrammarItem(
                id = MiniJson.asStr(obj["id"]).orEmpty(),
                type = resolvedType,
                prompt = MiniJson.asStr(obj["prompt"]).orEmpty(),
                targets = MiniJson.asStr(obj["targets"]),
                feedback = MiniJson.asStr(obj["feedback"]),
                options = MiniJson.asStrList(obj["options"]),
                answer = mcqAnswer,
                distractorFeedback = distractorMap,
                boolAnswer = boolAnswer,
                pairs = rawPairs,
                blanks = rawBlanks,
                answers = listAnswers,
                cue = MiniJson.asStr(obj["cue"]),
                tokens = MiniJson.asStrList(obj["tokens"]),
                error = MiniJson.asStr(obj["error"]),
                minWords = MiniJson.asInt(obj["min_words"]),
                modelAnswers = MiniJson.asStrList(obj["model_answers"]),
                rubric = MiniJson.asStrList(obj["rubric"]),
                focus = MiniJson.asStrList(obj["focus"]),
            )
        }
    }
}
