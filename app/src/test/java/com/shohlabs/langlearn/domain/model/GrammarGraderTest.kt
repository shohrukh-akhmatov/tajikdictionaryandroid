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
    @Test fun fullCorrectionRemainsStrictAndNeverAcceptsFragments() {
        val item = GrammarItem("dilnoza", GrammarItemType.ERROR_CORRECTION,
            "Dilnoza is engineer in Tashkent.", error = "is engineer",
            answers = listOf("Dilnoza is an engineer in Tashkent."))
        assertTrue(GrammarGrader.grade(item, textInput = "Dilnoza is an engineer in Tashkent").isCorrect)
        assertFalse(GrammarGrader.grade(item, textInput = item.prompt).isCorrect)
        for (fragment in listOf("an", "an engineer", "is an engineer", "is a engineer")) {
            assertFalse(GrammarGrader.grade(item, textInput = fragment).isCorrect)
        }
    }

    @Test fun orderWordsPunctuationSpacingAndUnavailableCommaOnly() {
        val item = GrammarItem("order", GrammarItemType.ORDER_WORDS, "Order the words",
            tokens = listOf("When", "I", "arrived", ",", "I", "called", "her"),
            answers = listOf("When I arrived, I called her."))
        val correct = item.tokens.indices.toList()
        assertTrue(GrammarGrader.isCompleteOrder(item, correct))
        assertEquals("When I arrived, I called her", GrammarGrader.renderOrderedTokens(item.tokens, correct))
        assertTrue(GrammarGrader.grade(item, textInput = "When I arrived , I called her").isCorrect)
        assertFalse(GrammarGrader.grade(item, textInput = "When I arrived I called her").isCorrect)
        assertFalse(GrammarGrader.grade(item, textInput = "When, I arrived I called her").isCorrect)
        assertFalse(GrammarGrader.grade(item, textInput = "When I called, I arrived her").isCorrect)
        assertFalse(GrammarGrader.isCompleteOrder(item, correct.dropLast(1)))
        assertFalse(GrammarGrader.isCompleteOrder(item, correct.dropLast(1) + 1))
        assertFalse(GrammarGrader.isCompleteOrder(item, correct.dropLast(1) + 99))
        val noComma = item.copy(tokens = item.tokens.filterNot { it == "," })
        assertTrue(GrammarGrader.grade(noComma, textInput = "When I arrived I called her").isCorrect)
        assertFalse(GrammarGrader.grade(noComma, textInput = "When, I arrived I called her").isCorrect)
        val number = item.copy(tokens = listOf("There", "were", "1000", "people"), answers = listOf("There were 1,000 people."))
        assertFalse(GrammarGrader.grade(number, textInput = "There were 1000 people").isCorrect)
        val lexical = item.copy(tokens = listOf("Choose", "AB"), answers = listOf("Choose A,B."))
        assertFalse(GrammarGrader.grade(lexical, textInput = "Choose AB").isCorrect)
        val numericLeading = number.copy(tokens = listOf("There", "were", "1", ",000", "people"))
        assertEquals("There were 1 ,000 people", GrammarGrader.renderOrderedTokens(numericLeading.tokens, numericLeading.tokens.indices.toList()))
        assertFalse(GrammarGrader.grade(numericLeading, textInput = "There were 1 ,000 people").isCorrect)
        val lexicalSemicolon = item.copy(tokens = listOf("A", ";B"), answers = listOf("A;B."))
        assertEquals("A ;B", GrammarGrader.renderOrderedTokens(lexicalSemicolon.tokens, listOf(0, 1)))
        assertFalse(GrammarGrader.grade(lexicalSemicolon, textInput = "A ;B").isCorrect)
        val dotNet = item.copy(tokens = listOf("Use", ".NET"), answers = listOf("Use .NET."))
        assertEquals("Use .NET", GrammarGrader.renderOrderedTokens(dotNet.tokens, listOf(0, 1)))
        assertTrue(GrammarGrader.grade(dotNet, textInput = "Use .NET").isCorrect)


        val semicolon = item.copy(tokens = listOf("I", "arrived", ";", "she", "left"), answers = listOf("I arrived; she left."))
        assertTrue(GrammarGrader.grade(semicolon, textInput = "I arrived ; she left").isCorrect)
        assertFalse(GrammarGrader.grade(semicolon, textInput = "I arrived she left").isCorrect)
        assertFalse(GrammarGrader.grade(semicolon, textInput = "I arrived, she left").isCorrect)
        // Comma flexibility is isolated to tiles, never to productive typed tasks.
        assertFalse(GrammarGrader.grade(noComma.copy(type = GrammarItemType.ERROR_CORRECTION),
            textInput = "When I arrived I called her").isCorrect)
        assertFalse(GrammarGrader.grade(noComma.copy(type = GrammarItemType.TRANSFORM),
            textInput = "When I arrived I called her").isCorrect)
    }
}
