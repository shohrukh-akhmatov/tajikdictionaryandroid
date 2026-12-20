package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class PracticeBotOpeningTest {
    @Test fun selectedTopicTriesOtherEligibleLetters() {
        val weighted = listOf("a", "b", "c")
        val seen = mutableListOf<String>()
        val opener = selectPracticeBotOpening(
            weighted, 0, "animals",
            pick = { letter -> seen += letter; "zebra".takeIf { letter == "z" } },
            additionalLetters = { setOf("z") },
            neutralFallback = { error("must not use unfiltered lexicon") },
        )
        assertEquals("zebra", opener)
        assertEquals(listOf("a", "b", "c", "z"), seen)
    }

    @Test fun emptyTopicNeverUsesUnfilteredFallback() {
        val opener = selectPracticeBotOpening(
            listOf("a", "b"), 1, "empty topic",
            pick = { null as String? },
            additionalLetters = { emptySet() },
            neutralFallback = { error("must not use unfiltered lexicon") },
        )
        assertNull(opener)
    }

    @Test fun neutralRetainsExistingRandomLetterThenUnfilteredFallback() {
        val seen = mutableListOf<String>()
        val opener = selectPracticeBotOpening(
            listOf("a", "b"), 1, "",
            pick = { letter -> seen += letter; null },
            additionalLetters = { error("neutral doesn't enumerate more letters") },
            neutralFallback = { "fallback" },
        )
        assertEquals("fallback", opener)
        assertEquals(listOf("b"), seen)
    }

    @Test fun normalizedAllRemainsNeutralAndUsesTwoLetterLegacyFallback() {
        for (filter in listOf("", "  ", "all", " ALL ")) {
            val seen = mutableListOf<String>()
            assertFalse(hasSpecificDuelTopic(filter))
            val opener = selectPracticeBotOpening(
                listOf("a", "b"), 1, filter,
                pick = { letter -> seen += letter; null },
                additionalLetters = { error("neutral doesn't enumerate more letters") },
                neutralFallback = { "an" },
            )
            assertEquals("an", opener)
            assertEquals(listOf("b"), seen)
        }
        assertTrue(hasSpecificDuelTopic(" Animals "))
    }
}
