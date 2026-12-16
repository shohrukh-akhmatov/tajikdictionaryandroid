package com.shohlabs.langlearn.data.reader

import android.content.Context
import com.shohlabs.langlearn.core.json.MiniJson
import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.domain.model.VocabState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.abs

data class GradedStoryQuestion(
    val id: String,
    val prompt: String,
    val options: List<String>,
    val answerIndex: Int,
    val explanation: String,
)

data class GradedStoryToken(
    val word: String,
    val entryId: Long,
    val freq: Int,
    val lemma: String,
)

data class GradedStory(
    val id: String,
    val level: String,
    val title: String,
    val genre: String,
    val text: String,
    val wordCount: Int,
    val targetWords: List<String>,
    val questions: List<GradedStoryQuestion>,
    val connectedSpeechNotes: List<String>,
    val tokens: List<GradedStoryToken>,
)

data class GradedStoryCoverage(
    val story: GradedStory,
    val knownPct: Int,
    val isIdealMatch: Boolean,
)

object KnownCoverageCalculator {
    private val STOP_WORDS = setOf(
        "a", "an", "the", "of", "to", "and", "or", "in", "on", "at", "for", "with", "from", "by",
        "as", "is", "are", "was", "were", "be", "been", "being", "it", "its", "he", "she", "they",
        "we", "you", "i", "me", "him", "her", "us", "them", "my", "your", "his", "our", "their",
        "this", "that", "these", "those", "not", "no", "do", "does", "did", "have", "has", "had",
        "can", "could", "will", "would", "but", "so", "if", "when", "where", "who", "what", "how",
    )

    fun knownKeySet(flashcards: List<FlashcardEntity>): Set<String> =
        flashcards.filter { card ->
            card.isKnownSkipped ||
                card.vocabState == VocabState.KNOWN.code ||
                card.vocabState == VocabState.REVIEW.code ||
                card.stabilityDays >= 5.0 ||
                card.masteryStage >= 2
        }.map { TextNormalizer.searchKey(it.headword) }
            .filter { it.isNotBlank() }
            .toHashSet()

    fun estimateCoveragePct(
        story: GradedStory,
        knownKeys: Set<String>,
        vocabFloorRank: Int,
    ): Int {
        val rawWords = story.text.split(Regex("\\s+"))
            .map { TextNormalizer.searchKey(it) }
            .filter { it.isNotBlank() }
        if (rawWords.isEmpty()) return 100

        val minFreqCutoff = when {
            vocabFloorRank >= 4500 -> 55
            vocabFloorRank >= 2500 -> 65
            vocabFloorRank >= 1200 -> 75
            vocabFloorRank >= 500 -> 85
            else -> 101
        }
        val knownTokenLemmas = story.tokens
            .filter { tok ->
                val key = TextNormalizer.searchKey(tok.lemma.ifBlank { tok.word })
                key in knownKeys || tok.freq >= minFreqCutoff
            }
            .map { TextNormalizer.searchKey(it.word) }
            .toHashSet()

        val knownCount = rawWords.count { w ->
            w.length <= 2 || w in STOP_WORDS || w in knownKeys || w in knownTokenLemmas
        }
        return ((knownCount * 100f) / rawWords.size).toInt().coerceIn(0, 100)
    }

    fun rankStories(
        stories: List<GradedStory>,
        flashcards: List<FlashcardEntity>,
        vocabFloorRank: Int,
    ): List<GradedStoryCoverage> {
        val known = knownKeySet(flashcards)
        return stories.map { story ->
            val pct = estimateCoveragePct(story, known, vocabFloorRank)
            GradedStoryCoverage(
                story = story,
                knownPct = pct,
                isIdealMatch = pct in 95..98,
            )
        }.sortedWith(
            compareByDescending<GradedStoryCoverage> { it.isIdealMatch }
                .thenBy { abs(it.knownPct - 96) }
                .thenBy { levelOrder(it.story.level) }
                .thenBy { it.story.id },
        )
    }

    private fun levelOrder(level: String): Int = when (level.uppercase()) {
        "A1" -> 1
        "A2" -> 2
        "B1" -> 3
        "B2" -> 4
        "C1" -> 5
        "C2" -> 6
        else -> 9
    }
}

class GradedReadersRepository(
    private val openStream: () -> InputStream,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    @Volatile
    private var cached: List<GradedStory>? = null

    suspend fun loadStories(): List<GradedStory> = withContext(io) {
        cached?.let { return@withContext it }
        val parsed = runCatching {
            openStream().use { stream ->
                parse(InputStreamReader(stream, Charsets.UTF_8).readText())
            }
        }.getOrDefault(emptyList())
        if (parsed.isNotEmpty()) cached = parsed
        parsed
    }

    companion object {
        private const val ASSET_NAME = "graded_readers.json"

        fun fromAssets(context: Context): GradedReadersRepository {
            val appCtx = context.applicationContext
            return GradedReadersRepository(openStream = { appCtx.assets.open(ASSET_NAME) })
        }

        fun parse(jsonText: String): List<GradedStory> {
            val root = MiniJson.asObj(MiniJson.parse(jsonText))
            return MiniJson.asArr(root["stories"]).mapNotNull { raw ->
                val map = raw as? Map<*, *> ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val obj = map as Map<String, Any?>
                val id = MiniJson.asStr(obj["id"]).orEmpty()
                val title = MiniJson.asStr(obj["title"]).orEmpty()
                val text = MiniJson.asStr(obj["text"]).orEmpty()
                if (id.isBlank() || title.isBlank() || text.isBlank()) return@mapNotNull null

                val questions = MiniJson.asArr(obj["questions"]).mapNotNull { qRaw ->
                    val qMap = qRaw as? Map<*, *> ?: return@mapNotNull null
                    @Suppress("UNCHECKED_CAST")
                    val qObj = qMap as Map<String, Any?>
                    val prompt = MiniJson.asStr(qObj["prompt"]).orEmpty()
                    val options = MiniJson.asStrList(qObj["options"])
                    if (prompt.isBlank() || options.isEmpty()) return@mapNotNull null
                    GradedStoryQuestion(
                        id = MiniJson.asStr(qObj["id"]).orEmpty(),
                        prompt = prompt,
                        options = options,
                        answerIndex = MiniJson.asInt(qObj["answer_index"], 0),
                        explanation = MiniJson.asStr(qObj["explanation"]).orEmpty(),
                    )
                }

                val tokens = MiniJson.asArr(obj["tokens"]).mapNotNull { tRaw ->
                    val tMap = tRaw as? Map<*, *> ?: return@mapNotNull null
                    @Suppress("UNCHECKED_CAST")
                    val tObj = tMap as Map<String, Any?>
                    val w = MiniJson.asStr(tObj["w"]).orEmpty()
                    if (w.isBlank()) return@mapNotNull null
                    GradedStoryToken(
                        word = w,
                        entryId = (tObj["id"] as? Number)?.toLong() ?: 0L,
                        freq = MiniJson.asInt(tObj["freq"], 0),
                        lemma = MiniJson.asStr(tObj["lemma"]).orEmpty(),
                    )
                }

                GradedStory(
                    id = id,
                    level = MiniJson.asStr(obj["level"]) ?: "A1",
                    title = title,
                    genre = MiniJson.asStr(obj["genre"]) ?: "story",
                    text = text,
                    wordCount = MiniJson.asInt(obj["word_count"], 0),
                    targetWords = MiniJson.asStrList(obj["target_words"]),
                    questions = questions,
                    connectedSpeechNotes = MiniJson.asStrList(obj["connected_speech_notes"]),
                    tokens = tokens,
                )
            }
        }
    }
}
