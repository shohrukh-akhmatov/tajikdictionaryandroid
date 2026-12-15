package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceExplainerAnalyzerTest {

    @Test
    fun detectsPassiveConditionalAndInversionPatternsWithRealTopicIds() {
        val passive = SentenceExplainerAnalyzer.detectPatterns("The bridge was built in Dushanbe.")
        assertTrue(passive.any { it.topicId == "A2-U10-T01" })

        val cond = SentenceExplainerAnalyzer.detectPatterns("If I had time, I would visit Samarkand.")
        assertTrue(cond.any { it.topicId == "B1-U04-T01" })

        val inv = SentenceExplainerAnalyzer.detectPatterns("Seldom have researchers found such artifacts.")
        assertTrue(inv.any { it.topicId == "C1-U01-T01" })
    }

    @Test
    fun extractsContentTokensAndFiltersCommonStopwords() {
        val tokens = SentenceExplainerAnalyzer.extractLookupTokens("The fast train leaves the busy station.")
        assertTrue(tokens.any { "fast train" in it })
        assertTrue("station" in tokens)
        assertFalse("the" in tokens)
    }
}
