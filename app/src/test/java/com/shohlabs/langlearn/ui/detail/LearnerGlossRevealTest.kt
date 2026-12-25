package com.shohlabs.langlearn.ui.detail

import com.shohlabs.langlearn.domain.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnerGlossRevealTest {
    @Test
    fun learnerOnlyGlossCanBeRevealedAndLeavesNoEmptyCard() {
        val gloss = selectedLearnerGloss(
            mapOf(Language.TAJIK.code to "маъно"),
            Language.TAJIK, Language.RUSSIAN,
        )
        assertEquals("маъно", gloss)
        assertTrue(showsTranslationCard(false, gloss != null, false))
        // SUPPORT starts revealed; a later manual reveal has the same card state.
        assertFalse(showsTranslationCard(false, gloss != null, true))
    }

    @Test
    fun exactSelectionPrecedenceAndBlankHandlingArePreserved() {
        val glosses = linkedMapOf(
            Language.ENGLISH.code to "first",
            Language.RUSSIAN.code to "preferred",
            Language.TAJIK.code to "base",
        )
        assertEquals("base", selectedLearnerGloss(glosses, Language.TAJIK, Language.RUSSIAN))
        assertEquals("preferred", selectedLearnerGloss(glosses, Language.UZBEK, Language.RUSSIAN))
        assertEquals("first", selectedLearnerGloss(glosses, Language.UZBEK, Language.UZBEK))
        val blank = selectedLearnerGloss(
            glosses + (Language.TAJIK.code to " "),
            Language.TAJIK, Language.RUSSIAN,
        )
        assertNull(blank)
        assertNull(selectedLearnerGloss(emptyMap(), Language.TAJIK, Language.RUSSIAN))
        assertFalse(showsTranslationCard(false, blank != null, false))
    }

    @Test
    fun ordinaryTranslationGroupsKeepTheirExistingRevealAndContentCard() {
        for (hasGloss in listOf(false, true)) {
            assertTrue(showsTranslationCard(true, hasGloss, false))
            assertTrue(showsTranslationCard(true, hasGloss, true))
        }
        assertFalse(showsTranslationCard(false, false, true))
    }
}
