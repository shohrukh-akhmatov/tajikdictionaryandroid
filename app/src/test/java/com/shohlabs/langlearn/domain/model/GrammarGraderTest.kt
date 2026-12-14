package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.json.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GrammarGraderTest {

    private fun vectorsFile(): File = listOf(
        "../shared/spec/grammar_grader_vectors.json",
        "shared/spec/grammar_grader_vectors.json",
    ).map(::File).first { it.exists() }

    @Test
    fun matchesAllSharedGoldenVectors() {
        val root = MiniJson.asObj(MiniJson.parse(vectorsFile().readText(Charsets.UTF_8)))
        val cases = MiniJson.asArr(root["cases"])
        assertTrue("Expected at least 40 golden cases, found ${cases.size}", cases.size >= 40)

        for (rawCase in cases) {
            val c = MiniJson.asObj(rawCase)
            val id = MiniJson.asStr(c["id"]).orEmpty()
            val type = GrammarItemType.fromWire(MiniJson.asStr(c["type"]))
            val itemObj = MiniJson.asObj(c["item"])
            val expected = MiniJson.asBool(c["expectedCorrect"])!!

            val item = GrammarItem(
                id = id,
                type = type,
                prompt = MiniJson.asStr(itemObj["prompt"]).orEmpty(),
                options = MiniJson.asStrList(itemObj["options"]),
                answer = if (type == GrammarItemType.MCQ) MiniJson.asStr(itemObj["answer"]) else null,
                boolAnswer = if (type == GrammarItemType.TRUE_FALSE) MiniJson.asBool(itemObj["answer"]) else null,
                pairs = MiniJson.asArr(itemObj["pairs"]).mapNotNull { entry ->
                    val pair = MiniJson.asArr(entry)
                    val l = MiniJson.asStr(pair.getOrNull(0)) ?: return@mapNotNull null
                    val r = MiniJson.asStr(pair.getOrNull(1)) ?: return@mapNotNull null
                    l to r
                },
                blanks = MiniJson.asArr(itemObj["blanks"]).map { MiniJson.asStrList(it) },
                answers = if (type == GrammarItemType.TRANSFORM ||
                    type == GrammarItemType.ORDER_WORDS ||
                    type == GrammarItemType.ERROR_CORRECTION
                ) {
                    MiniJson.asStrList(itemObj["answer"])
                } else {
                    emptyList()
                },
                tokens = MiniJson.asStrList(itemObj["tokens"]),
                error = MiniJson.asStr(itemObj["error"]),
            )

            val result = GrammarGrader.grade(
                item = item,
                textInput = MiniJson.asStr(c["input"]).orEmpty(),
                blankInputs = MiniJson.asStrList(c["inputBlanks"]),
                pairInputs = MiniJson.asArr(c["inputPairs"]).mapNotNull { entry ->
                    val pair = MiniJson.asArr(entry)
                    val l = MiniJson.asStr(pair.getOrNull(0)) ?: return@mapNotNull null
                    val r = MiniJson.asStr(pair.getOrNull(1)) ?: return@mapNotNull null
                    l to r
                },
            )
            assertEquals("Vector $id failed", expected, result.isCorrect)
        }
    }

    @Test
    fun freeWriteEvaluatesWordCountAsSelfCheckOnly() {
        val item = GrammarItem(
            id = "fw-1",
            type = GrammarItemType.FREE_WRITE,
            prompt = "Write 3 sentences.",
            minWords = 6,
            modelAnswers = listOf("I am Farrukh. I live in Dushanbe."),
            rubric = listOf("Uses I am"),
        )
        val tooShort = GrammarGrader.grade(item, textInput = "I am Farrukh.")
        assertTrue(tooShort.isSelfCheck)
        assertFalse(tooShort.isCorrect)

        val ok = GrammarGrader.grade(item, textInput = "I am Farrukh and I live here.")
        assertTrue(ok.isSelfCheck)
        assertTrue(ok.isCorrect)
        assertEquals(7, ok.wordCount)
    }
}
