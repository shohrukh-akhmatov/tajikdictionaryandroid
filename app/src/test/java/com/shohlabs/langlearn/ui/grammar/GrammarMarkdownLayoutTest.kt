package com.shohlabs.langlearn.ui.grammar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarMarkdownLayoutTest {

    @Test
    fun narrowTableFillsFullCardWidthWithoutTrailingGap() {
        val layout = computeGrammarTableLayout(
            headers = listOf("Pronoun", "Form"),
            rows = listOf(listOf("I", "am"), listOf("he / she", "is")),
            availableWidthDp = 320f,
        )
        assertFalse(layout.scrollable)
        assertEquals(2, layout.columnWidthsDp.size)
        assertEquals(318f, layout.totalWidthDp, 0.01f)
        assertEquals(layout.totalWidthDp, layout.columnWidthsDp.sum(), 0.01f)
    }

    @Test
    fun wideMultiColumnTableScrollsWithProportionalWidths() {
        val layout = computeGrammarTableLayout(
            headers = listOf("Subject pronoun", "Full form", "Short form", "Example sentence"),
            rows = listOf(
                listOf("he / she / it", "**is**", "**he's / she's**", "*He's from Dushanbe and works at a hospital.*"),
                listOf("we / they", "**are**", "**we're / they're**", "*They're my classmates in Khujand.*"),
            ),
            availableWidthDp = 300f,
        )
        assertTrue(layout.scrollable)
        assertTrue(layout.totalWidthDp > 300f)
        assertEquals(layout.totalWidthDp, layout.columnWidthsDp.sum(), 0.01f)
        // Example column should be wider than the short form column
        assertTrue(layout.columnWidthsDp[3] > layout.columnWidthsDp[1])
    }

    @Test
    fun horizontalRuleParsesAsDividerBlockInsteadOfRawText() {
        val md = """
            Key point one.

            ---

            Final note.
        """.trimIndent()
        val blocks = parseMarkdownBlocks(md)
        assertEquals(1, blocks.count { it is MdBlock.Divider })
        assertTrue(blocks.filterIsInstance<MdBlock.Paragraph>().none { it.text.contains("---") })
    }

    @Test
    fun learnerLanguageNoteWithCrossArrowIsNotClassifiedAsCommonMistake() {
        val l1Note = "**Tajik speakers:** English keeps *be* (✗ *I student* → ✓ *I am a student*)."
        assertFalse(isMistakeCalloutBullet(l1Note, prioritizeL1Notes = true))
        val mistake = "✗ *I student.* → ✓ *I am a student.*"
        assertTrue(isMistakeCalloutBullet(mistake, prioritizeL1Notes = false))
    }
}
