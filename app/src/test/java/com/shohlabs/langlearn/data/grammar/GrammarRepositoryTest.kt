package com.shohlabs.langlearn.data.grammar

import com.shohlabs.langlearn.domain.model.GrammarGrader
import com.shohlabs.langlearn.domain.model.GrammarItemType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GrammarRepositoryTest {

    private fun courseFile(): File = listOf(
        "../shared/dist/grammar_course.json",
        "shared/dist/grammar_course.json",
    ).map(::File).first { it.exists() }

    @Test
    fun loadsCompleteCourseIndexAndLazyUnitPayloads() = runBlocking {
        val file = courseFile()
        val repo = GrammarRepository(openCourseStream = { file.inputStream() }, io = Dispatchers.IO)

        val t0 = System.nanoTime()
        val index = repo.loadIndex()
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000
        assertEquals(7, index.levels.size)
        assertEquals(58, index.units.size)
        assertEquals(233, index.totalTopics)
        assertEquals(5798, index.totalItems)
        assertTrue("Expected fast index parse, took ${elapsedMs}ms", elapsedMs < 2000)

        val unit0 = repo.loadUnit("A0-U01")
        assertNotNull(unit0)
        assertEquals(4, unit0!!.topics.size)
        assertNotNull(unit0.review)
        assertNotNull(unit0.unitTest)

        // Check inferred item types from exercise set parent type (e.g. gap_fill, free_write)
        val t01 = unit0.topic("A0-U01-T01")!!
        assertEquals(3, t01.index.objectives.size)
        assertTrue(t01.index.objectives.any { it.startsWith("Meaning:") })
        assertTrue(t01.index.objectives.any { it.startsWith("Form:") })
        assertTrue(t01.index.objectives.any { it.startsWith("Use:") })
        val p2 = t01.practice.first { it.id == "A0-U01-T01-P2" }
        assertTrue(p2.items.all { it.type == GrammarItemType.GAP_FILL })
        val p4 = t01.practice.first { it.id == "A0-U01-T01-P4" }
        assertTrue(p4.items.all { it.type == GrammarItemType.FREE_WRITE })

        // Verify every model answer in unit0's test passes GrammarGrader
        for (item in unit0.unitTest!!.items) {
            val pass = when (item.type) {
                GrammarItemType.MCQ -> GrammarGrader.grade(item, textInput = item.answer.orEmpty()).isCorrect
                GrammarItemType.TRUE_FALSE -> GrammarGrader.grade(item, textInput = item.boolAnswer.toString()).isCorrect
                GrammarItemType.MATCH -> GrammarGrader.grade(item, pairInputs = item.pairs).isCorrect
                GrammarItemType.GAP_FILL -> GrammarGrader.grade(item, blankInputs = item.blanks.map { it.first() }).isCorrect
                GrammarItemType.TRANSFORM, GrammarItemType.ORDER_WORDS, GrammarItemType.ERROR_CORRECTION ->
                    GrammarGrader.grade(item, textInput = item.answers.first()).isCorrect
                GrammarItemType.FREE_WRITE -> true
            }
            assertTrue("Expected primary answer for ${item.id} (${item.type}) to grade true", pass)
        }

        val c2LevelTest = repo.loadLevelTest("C2")
        assertNotNull(c2LevelTest)
        assertTrue(c2LevelTest!!.items.isNotEmpty())
    }
    @Test
    fun actualA0UnitErrorCorrectionRequiresFullSentence() = runBlocking {
        val repo = GrammarRepository(openCourseStream = { courseFile().inputStream() }, io = Dispatchers.IO)
        val item = requireNotNull(repo.loadUnit("A0-U02")?.unitTest).items.single { it.id == "A0-U02-UNIT-TEST-02" }
        assertEquals(GrammarItemType.ERROR_CORRECTION, item.type)
        assertTrue(item.options.isEmpty())
        assertTrue(GrammarGrader.grade(item, textInput = "Dilnoza is an engineer in Tashkent.").isCorrect)
        assertFalse(GrammarGrader.grade(item, textInput = item.prompt).isCorrect)
        assertFalse(GrammarGrader.grade(item, textInput = "is an engineer").isCorrect)
        assertFalse(GrammarGrader.grade(item, textInput = "is a engineer").isCorrect)
    }
}
