package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class WritingAnalyzerTest {

    @Test
    fun verifiesInflectedTargetWordsCohesionAndL1GrammarIssues() {
        val draft = "However, I am agree that she improved her decisions because she practiced every day."
        val res = WritingAnalyzer.analyze(
            text = draft,
            targetWords = listOf("decision", "improve", "library"),
            minWords = 10,
            maxWords = 100,
        )
        assertTrue(res.wordCount >= 10)
        assertTrue("decision" in res.usedTargetWords)
        assertTrue("improve" in res.usedTargetWords)
        assertEquals(listOf("library"), res.missingTargetWords)
        assertTrue("however" in res.cohesionMarkersFound)
        assertTrue("because" in res.cohesionMarkersFound)
        assertTrue(res.issues.any { it.grammarTopicId == "A1-U01-T01" })
    }

    @Test
    fun exactAdvisoryPresenceUsesWholeTokensNotSubstringsOrGuessedForms() {
        assertTrue(WritingAnalyzer.containsExactTargetToken("A Decision, please.", "decision"))
        assertFalse(WritingAnalyzer.containsExactTargetToken("indecision decisions decision2 decision_id", "decision"))
        assertFalse(WritingAnalyzer.containsExactTargetToken("improved improving", "improve"))
        assertFalse(WritingAnalyzer.containsExactTargetToken("decision's", "decision"))
        assertFalse(WritingAnalyzer.containsExactTargetToken("super-market market_id market2", "market"))
        assertFalse(WritingAnalyzer.containsExactTargetToken("Kite", "kite"))
        assertTrue(WritingAnalyzer.containsExactTargetToken("The market.", "market"))
        val result = WritingAnalyzer.analyze("I improved my decision.", listOf("improve", "decision"),
            minWords = 5, exactTargetTokens = true)
        assertEquals(listOf("decision"), result.usedTargetWords)
        assertEquals(listOf("improve"), result.missingTargetWords)
    }

    @Test
    fun detectsUncountableAndPrepositionTransferTraps() {
        val draft = "We got useful informations that depend from the schedule."
        val res = WritingAnalyzer.analyze(text = draft, minWords = 5)
        val topics = res.issues.map { it.grammarTopicId }
        assertTrue("A1-U03-T02" in topics)
        assertTrue("B1-U09-T01" in topics)
    }
}
