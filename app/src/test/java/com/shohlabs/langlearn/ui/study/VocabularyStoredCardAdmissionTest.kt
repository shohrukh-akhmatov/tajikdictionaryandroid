package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.domain.model.DictionaryMode
import org.junit.Assert.*
import org.junit.Test

class VocabularyStoredCardAdmissionTest {
    private fun card() = FlashcardEntity(
        entryId = 17L, lang = "tg", headword = "stored fixture", preview = "stored meaning",
        repetitions = 8, intervalDays = 21, easeFactor = 2.7, nextReviewAt = 998877L,
        masteryStage = 4, stabilityDays = 23.5, lapses = 3, lastReviewedAt = 12345L,
        isKnownSkipped = true, difficulty = 4.2, vocabState = "KNOWN",
        recognitionReps = 6, productionReps = 4, contextReps = 3, listeningReps = 2,
        formReps = 2, collocationReps = 1, calibratedGuesses = 5, overconfidentErrors = 1,
    )

    @Test fun rowSetMustBeExactDistinctAndNeverAmbientReplacement() {
        val a = card()
        val b = a.copy(entryId = 18L)
        assertTrue(vocabularyRowsMatch(listOf(a, b), listOf(b, a)))
        assertTrue(vocabularyRowsMatch(emptyList(), emptyList()))
        assertFalse(vocabularyRowsMatch(listOf(a), listOf(a.copy(preview = "new sense"))))
        assertFalse(vocabularyRowsMatch(listOf(a, a), listOf(a, a)))
        assertFalse(vocabularyRowsMatch(listOf(a, b), listOf(a, a)))
        assertFalse(vocabularyRowsMatch(listOf(a.copy(entryId = 0L)), listOf(a.copy(entryId = 0L))))
    }

    @Test fun existingActiveRowConfirmationNeverRestoresOrChangesStoredState() {
        val known = card()
        assertNull(vocabularyConfirmExisting(known, known, DictionaryMode.TJ_EN, 777L))
        val suspended = known.copy(isKnownSkipped = false, isSuspended = 1, vocabState = "SUSPENDED")
        assertNull(vocabularyConfirmExisting(suspended, suspended, DictionaryMode.TJ_EN, 888L))
        val automaticKnown = known.copy(isKnownSkipped = false)
        assertNull(vocabularyConfirmExisting(automaticKnown, automaticKnown, DictionaryMode.TJ_EN, 888L))
        val active = known.copy(isKnownSkipped = false, vocabState = "REVIEW")
        assertEquals(active, vocabularyConfirmExisting(active, active, DictionaryMode.TJ_EN, 999L))
        assertNull(vocabularyConfirmExisting(active, null, DictionaryMode.TJ_EN, 777L))
        assertNull(vocabularyConfirmExisting(active, active.copy(preview = "new sense"), DictionaryMode.TJ_EN, 777L))
        assertNull(vocabularyConfirmExisting(active, active.copy(nextReviewAt = 0L), DictionaryMode.TJ_EN, 777L))
        assertNull(vocabularyConfirmExisting(active, active, DictionaryMode.UZ_EN, 777L))
        val invalid = active.copy(vocabState = "UNKNOWN")
        assertNull(vocabularyConfirmExisting(invalid, invalid, DictionaryMode.TJ_EN, 777L))
        assertFalse(vocabularyCanConfirmPractice(active.copy(preview = ""), DictionaryMode.TJ_EN))
        assertFalse(vocabularyCanConfirmPractice(active.copy(lang = "unknown"), DictionaryMode.TJ_EN))
        assertFalse(vocabularyCanConfirmPractice(active.copy(stabilityDays = Double.NaN), DictionaryMode.TJ_EN))
    }

    @Test fun stageFourOnlyAndManualKnownSeparate() {
        val known = card()
        assertTrue(vocabularyIsKnown(known))
        assertFalse(vocabularyIsMastered(known))
        val active = known.copy(isKnownSkipped = false, vocabState = "REVIEW")
        assertTrue(vocabularyIsMastered(active))
        assertFalse(vocabularyIsMastered(active.copy(masteryStage = 3)))
        assertFalse(vocabularyIsMastered(active.copy(isSuspended = 1)))
        assertFalse(vocabularyIsKnown(known.copy(isSuspended = 1)))
    }
}
