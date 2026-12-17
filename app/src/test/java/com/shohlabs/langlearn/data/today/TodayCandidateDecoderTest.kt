package com.shohlabs.langlearn.data.today

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TodayCandidateDecoderTest {
    private val source = CandidateSource("lesson", "story", "item", listOf("b", "a", "c"))
    private val valid = """
        {
          "schema_version":1,"status":"candidate","active":false,"audio_credit":false,
          "mode":"text_only","id":"lesson","story":"story","grammar_item":"item",
          "questions":["b","a","c"],"forms":["x","y"],"reader":"sample",
          "support_tg":"hint","review":"check","write":"task",
          "probe":{"delay_days":7,"prompt":"task","conditions":"alone"},
          "recipe":{"guided":"g","retry":"r","continue":"c","retrieve":"t"},
          "rubric":[
            {"score":0,"next":"guided","criterion":"x","example":"x","feedback":"x"},
            {"score":1,"next":"retry","criterion":"x","example":"x","feedback":"x"},
            {"score":2,"next":"continue","criterion":"x","example":"x","feedback":"x","alternative":"y"}
          ]
        }
    """.trimIndent()

    private fun reject(old: String, replacement: String) {
        require(old in valid)
        assertNull("$old -> $replacement", TodayCandidateDecoder.decode(valid.replace(old, replacement), source))
    }

    @Test fun preservesRequiredOrder() {
        assertEquals(TodayCandidate("lesson", "story", "item", listOf("b", "a", "c"), CandidateOpeningPrompts("sample", "task", "hint")),
            TodayCandidateDecoder.decode(valid, source))
    }

    @Test fun rejectsMalformedOrAbsentInput() {
        for (input in listOf(null, "", "[]", "{}", "{", valid + "{}", "[".repeat(10000))) {
            assertNull(TodayCandidateDecoder.decode(input, source))
        }
        reject("sample", "\\sample")
        reject("sample", "a\nb")
        reject(":7,", ":07,")
        reject("\"active\":false", "\"active\":true,\"active\":false")
    }

    @Test fun enforcesInactiveTextContract() {
        reject(":1,", ":2,")
        reject(":1,", ":\"1\",")
        reject("candidate", "published")
        reject("text_only", "audio")
        reject("\"active\":false,", "")
        reject("\"active\":false", "\"active\":\"false\"")
        reject("\"active\":false", "\"active\":true")
        reject("\"audio_credit\":false", "\"audio_credit\":true")
        reject("\"audio_credit\":false", "\"audio_credit\":false,\"listening_credit\":true")
    }

    @Test fun checksBindingsAndQuestionMembership() {
        reject("lesson", "unknown")
        assertNull(TodayCandidateDecoder.decode(valid.replace("lesson", " lesson"), source.copy(lessonId = " lesson")))
        reject(":\"story\"", ":\"unknown\"")
        reject(":\"item\"", ":\"unknown\"")
        for (value in listOf("", ",\"a\"", ",\"z\"", ",\"c\",\"d\"", ",null", ",3")) {
            reject(",\"c\"]", "$value]")
        }
        assertNull(TodayCandidateDecoder.decode(valid, source.copy(storyQuestions = listOf("a","a","b","c"))))
        assertNull(TodayCandidateDecoder.decode(valid, source.copy(storyQuestions = listOf("a", "b", "c"))))
        assertNull(TodayCandidateDecoder.decode(valid, source.copy(storyQuestions = listOf("b", "a", "c", "d"))))
        reject("""["x","y"]""", """["x","x"]""")
    }

    @Test fun permitsOptionalNestedTajikTextWithoutExposingItAsAnOpeningHint() {
        val localized = valid
            .replace("\"conditions\":\"alone\"", "\"conditions\":\"alone\",\"prompt_tg\":\"later text\"")
            .replaceFirst("\"feedback\":\"x\"", "\"feedback\":\"x\",\"feedback_tg\":\"review text\"")
        assertEquals(TodayCandidateDecoder.decode(valid, source), TodayCandidateDecoder.decode(localized, source))
        assertNull(TodayCandidateDecoder.decode(localized.replace("\"later text\"", "false"), source))
        assertEquals(TodayCandidateDecoder.decode(valid, source), TodayCandidateDecoder.decode(localized.replace("\"review text\"", "\" \""), source))
    }

    @Test fun selectedLocalizedModelIsOptionalAndNeverChangesOpening() {
        val withModel = valid.replace("\"alternative\":\"y\"", "\"alternative\":\"y\",\"feedback_tg\":\"model note\"")
        val base = checkNotNull(TodayCandidateDecoder.decode(valid, source))
        val selected = checkNotNull(TodayCandidateDecoder.decode(withModel, source))
        assertEquals(base.opening, selected.opening)
        assertEquals(CandidateSelfReview("x", "model note"), selected.selfReview)
        for (bad in listOf("false", "null", "\" \"")) {
            val rejected = checkNotNull(TodayCandidateDecoder.decode(withModel.replace("\"model note\"", bad), source))
            assertEquals(base.opening, rejected.opening)
            assertNull(rejected.selfReview)
        }
    }

    @Test fun checksTaskAndReviewBounds() {
        for (value in listOf("6", "8", "7.0", "4294967303")) reject(":7,", ":$value,")
        reject("alone", " ")
        reject("sample", " ")
        reject("\"write\":\"task\"", "\"write\":false")
        reject("\"hint\"", "false")
        reject("\"score\":0", "\"score\":-1")
        reject("\"score\":1", "\"score\":2")
        reject("\"score\":2", "\"score\":3")
        reject("\"next\":\"retry\"", "\"next\":\"continue\"")
        reject("\"rubric\":[", "\"rubric\":[{},")
        reject("\"criterion\"", "\"missing\"")
        reject("\"retrieve\"", "\"missing\"")
    }
}
