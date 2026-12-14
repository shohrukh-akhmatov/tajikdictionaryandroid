package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.domain.model.GrammarItem
import com.shohlabs.langlearn.domain.model.GrammarItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarTeachingComplianceTest {

    @Test
    fun parseMarkdownBlocksConvertsDiscoverNoticingQuestionsToTapRevealCards() {
        val md = """
            Read the short chat:

            > **Malika:** Hello! **I'm** Malika.

            1. Which form of *be* goes with **I**?
               → **am** (*I am*, short form *I'm*).
            2. Which form goes with **he**? -> **is**
            3. Plain numbered instruction without answer
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        val noticing = blocks.filterIsInstance<MdBlock.NoticingQuestion>()
        val numbered = blocks.filterIsInstance<MdBlock.NumberedItem>()

        assertEquals(2, noticing.size)
        assertEquals(1, noticing[0].number)
        assertEquals("Which form of *be* goes with **I**?", noticing[0].question)
        assertEquals("**am** (*I am*, short form *I'm*).", noticing[0].answer)

        assertEquals(2, noticing[1].number)
        assertEquals("Which form goes with **he**?", noticing[1].question)
        assertEquals("**is**", noticing[1].answer)

        assertEquals(1, numbered.size)
        assertEquals(3, numbered[0].number)
        assertEquals("Plain numbered instruction without answer", numbered[0].raw)
    }

    @Test
    fun buildSubmittedAnswerFormatsNonTextInputsForAppealsAndErrorLogs() {
        val gapItem = GrammarItem(id = "g1", type = GrammarItemType.GAP_FILL, prompt = "I ___ happy.")
        assertEquals(
            "am | from",
            buildSubmittedAnswer(gapItem, textAnswer = "", blankAnswers = listOf(" am ", "from"), matchedPairs = emptyMap()),
        )

        val matchItem = GrammarItem(id = "m1", type = GrammarItemType.MATCH, prompt = "Match")
        assertEquals(
            "he -> is; we -> are",
            buildSubmittedAnswer(matchItem, textAnswer = "", blankAnswers = emptyList(), matchedPairs = mapOf("we" to "are", "he" to "is")),
        )

        val orderItem = GrammarItem(id = "o1", type = GrammarItemType.ORDER_WORDS, prompt = "Order")
        assertTrue(
            buildSubmittedAnswer(orderItem, textAnswer = "I am from Dushanbe.", blankAnswers = emptyList(), matchedPairs = emptyMap())
                .contains("Dushanbe"),
        )
    }
}
