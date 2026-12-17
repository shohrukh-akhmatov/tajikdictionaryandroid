package com.shohlabs.langlearn.data.today

import com.shohlabs.langlearn.core.json.MiniJson
import java.io.StringReader

/** Trusted lesson binding and question IDs from its bundled A2 story, in reader order. */
internal data class CandidateSource(
    val lessonId: String,
    val storyId: String,
    val grammarItemId: String,
    val storyQuestions: List<String>,
)

/** Validated references and opening prompts. Decoding neither selects a lesson nor grants credit. */
internal data class TodayCandidate(
    val lessonId: String,
    val storyId: String,
    val grammarItemId: String,
    val requiredQuestions: List<String>,
    val opening: CandidateOpeningPrompts,
    val selfReview: CandidateSelfReview? = null,
)

internal data class CandidateOpeningPrompts(val reader: String, val writePrompt: String, val supportTg: String)

/** Authored feedback describes this example, never the learner’s response. */
internal data class CandidateSelfReview(val example: String, val exampleFeedbackTg: String)

/** Vetted D7 delayed transfer prompt metadata decoded from the staged candidate asset. */
internal data class CandidateDelayedProbe(
    val delayDays: Long,
    val prompt: String,
    val conditions: String,
)

internal object TodayCandidateDecoder {
    // Future caller supplies assets.open(ASSET_NAME) and references from the same bundle.
    const val ASSET_NAME = "today_a2.v1.json"

    fun decode(json: String?, source: CandidateSource): TodayCandidate? {
        if (json == null) return null
        return try {
            val scanner = MiniJson.Scanner(StringReader(json), strict = true)
            val root = MiniJson.asObj(scanner.parseValue())
            scanner.skipWhitespace()
            require(scanner.peek() == -1)
            validate(root, source)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    /** Decodes the vetted 7-day transfer probe only when the full candidate envelope validates. */
    fun decodeDelayedProbe(json: String?, source: CandidateSource): CandidateDelayedProbe? {
        if (json == null) return null
        return try {
            val scanner = MiniJson.Scanner(StringReader(json), strict = true)
            val root = MiniJson.asObj(scanner.parseValue())
            scanner.skipWhitespace()
            require(scanner.peek() == -1)
            validate(root, source)
            val probe = MiniJson.asObj(root["probe"])
            CandidateDelayedProbe(
                delayDays = probe["delay_days"] as Long,
                prompt = probe.text("prompt"),
                conditions = probe.text("conditions"),
            )
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    private fun validate(root: Map<String, Any?>, source: CandidateSource): TodayCandidate {
        require(root.keys == setOf(
            "schema_version", "status", "active", "mode", "audio_credit", "id", "story",
            "grammar_item", "questions", "reader", "forms", "support_tg", "write", "review",
            "probe", "recipe", "rubric",
        ))
        require(root["schema_version"] == 1L && root["status"] == "candidate")
        require(root["active"] == false && root["audio_credit"] == false && root["mode"] == "text_only")
        for (id in listOf(source.lessonId, source.storyId, source.grammarItemId)) {
            require(id.isNotBlank() && id.none(Char::isWhitespace))
        }
        require(root.text("id") == source.lessonId && root.text("story") == source.storyId)
        require(root.text("grammar_item") == source.grammarItemId)

        val questions = MiniJson.asArr(root["questions"]).map {
            require(it is String && it.isNotBlank() && it.none(Char::isWhitespace))
            require(source.storyQuestions.count { id -> id == it } == 1)
            it
        }
        require(questions.size == 3 && questions.distinct().size == 3 && questions == source.storyQuestions)

        root.checkText("reader", "support_tg", "write", "review")
        val forms = MiniJson.asArr(root["forms"])
        require(forms.size == 2 && forms.distinct().size == 2 && forms.all { it is String && it.isNotBlank() })
        val probe = MiniJson.asObj(root["probe"])
        require(probe["delay_days"] == 7L)
        probe.checkText("prompt", "conditions")
        if ("prompt_tg" in probe) probe.text("prompt_tg")

        val actions = listOf("guided", "retry", "continue")
        val recipe = MiniJson.asObj(root["recipe"])
        (actions + "retrieve").forEach { recipe.text(it) }
        val rubric = MiniJson.asArr(root["rubric"])
        require(rubric.size == actions.size)
        var localizationValid = true
        var selfReview: CandidateSelfReview? = null
        rubric.forEachIndexed { index, value ->
            val row = MiniJson.asObj(value)
            require(row["score"] == index.toLong() && row["next"] == actions[index])
            row.checkText("criterion", "example", "feedback")
            val feedbackTg = (row["feedback_tg"] as? String)?.takeIf { it.isNotBlank() }
            if ("feedback_tg" in row && feedbackTg == null) localizationValid = false
            if (index == 2 && feedbackTg != null) {
                selfReview = CandidateSelfReview(row.text("example"), feedbackTg)
            }
            if (index == 2 || "alternative" in row) row.text("alternative")
        }
        return TodayCandidate(source.lessonId, source.storyId, source.grammarItemId, questions,
            CandidateOpeningPrompts(root.text("reader"), root.text("write"), root.text("support_tg")),
            selfReview.takeIf { localizationValid })
    }

    private fun Map<String, Any?>.text(key: String): String =
        requireNotNull((get(key) as? String)?.takeIf { it.isNotBlank() })

    private fun Map<String, Any?>.checkText(vararg keys: String) = keys.forEach { text(it) }
}
