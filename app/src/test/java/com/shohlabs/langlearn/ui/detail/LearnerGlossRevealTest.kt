package com.shohlabs.langlearn.ui.detail

import com.shohlabs.langlearn.domain.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnerGlossRevealTest {
    @Test
    fun learnerOnlyGlossIsDeduplicatedAndRevealsInOneGeneralCard() {
        val glosses = listOf(
            mapOf(Language.TAJIK.code to "маъно", Language.RUSSIAN.code to "other"),
            mapOf(Language.TAJIK.code to " маъно "),
            mapOf(Language.TAJIK.code to "дуюм"),
            mapOf(Language.TAJIK.code to " "),
        )
        val hints = generalLearnerGlossHints(glosses, Language.TAJIK, hasTargetGroup = false)
        assertEquals(listOf("маъно", "дуюм"), hints)
        val many = (1..10).map { mapOf(Language.TAJIK.code to "hint $it") }
        assertEquals((1..6).map { "hint $it" }, generalLearnerGlossHints(many, Language.TAJIK, false))
        assertEquals(EntryTranslationCardState.REVEAL, entryTranslationCardState(false, hints.isNotEmpty(), false))
        assertEquals(EntryTranslationCardState.GENERAL_HINTS, entryTranslationCardState(false, hints.isNotEmpty(), true))
        // Other genuine language groups coexist with target-specific unaligned hints.
        assertEquals(EntryTranslationCardState.REVEAL, entryTranslationCardState(true, hints.isNotEmpty(), false))
        assertEquals(EntryTranslationCardState.ENTRY_GROUPS, entryTranslationCardState(true, hints.isNotEmpty(), true))
    }

    @Test
    fun targetLanguageOnlyAndBlankValuesNeverCreateEmptyReveal() {
        val glosses = listOf(
            mapOf(Language.RUSSIAN.code to "other"),
            mapOf(Language.TAJIK.code to " ", Language.RUSSIAN.code to "other"),
        )
        assertTrue(generalLearnerGlossHints(glosses, Language.TAJIK, hasTargetGroup = false).isEmpty())
        for (revealed in listOf(false, true)) {
            assertEquals(EntryTranslationCardState.HIDDEN, entryTranslationCardState(false, false, revealed))
        }
    }

    @Test
    fun relatedPreviewOnlyCanBeRevealedWithoutLeavingEmptyCard() {
        assertEquals(EntryTranslationCardState.REVEAL, entryTranslationCardState(false, false, false, hasRelatedPreviews = true))
        assertEquals(EntryTranslationCardState.HIDDEN, entryTranslationCardState(false, false, true, hasRelatedPreviews = true))
        assertEquals(EntryTranslationCardState.HIDDEN, entryTranslationCardState(false, false, false, hasRelatedPreviews = false))
        assertEquals(EntryTranslationCardState.ENTRY_GROUPS, entryTranslationCardState(true, false, true, hasRelatedPreviews = true))
    }

    @Test
    fun actualEntryTranslationsTakePriorityWithoutRepeatingImportedGlosses() {
        val glosses = listOf(mapOf(Language.TAJIK.code to "маъно"))
        assertTrue(generalLearnerGlossHints(glosses, Language.TAJIK, hasTargetGroup = true).isEmpty())
        for (hasHints in listOf(false, true)) {
            assertEquals(EntryTranslationCardState.REVEAL, entryTranslationCardState(true, hasHints, false))
            assertEquals(EntryTranslationCardState.ENTRY_GROUPS, entryTranslationCardState(true, hasHints, true))
        }
    }
}
