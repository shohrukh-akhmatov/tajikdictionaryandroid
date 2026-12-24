package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.PartOfSpeech
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WordGameCandidateAdmissionTest {
    private fun flashcard(
        entryId: Long,
        lang: String = "tg",
        headword: String = "китоб",
        preview: String = "book",
        lastReviewedAt: Long? = 1_000L,
        isKnownSkipped: Boolean = false,
        isSuspended: Int = 0,
        vocabState: String = "LEARNING",
    ) = FlashcardEntity(
        entryId = entryId,
        lang = lang,
        headword = headword,
        preview = preview,
        repetitions = 1,
        intervalDays = 1,
        easeFactor = 2.5,
        nextReviewAt = 2_000L,
        lastReviewedAt = lastReviewedAt,
        isKnownSkipped = isKnownSkipped,
        isSuspended = isSuspended,
        vocabState = vocabState,
    )

    private fun candidate(
        entryId: Long,
        language: Language = Language.TAJIK,
        headword: String = "китоб",
        preview: String = "book",
    ) = WordCardCandidate(
        entryId = entryId,
        language = language,
        headword = headword,
        preview = preview,
        pos = PartOfSpeech.NOUN,
        frequency = 1,
        topic = null,
        exampleTg = null,
        examplePartner = null,
    )

    @Test
    fun studiedActiveAndDueFiltersExcludeSuspendedSkippedAndOtherBaseLanguages() {
        val rows = listOf(
            flashcard(1L, lang = "tg", lastReviewedAt = 100L),
            flashcard(2L, lang = "tg", isSuspended = 1, lastReviewedAt = 100L),
            flashcard(3L, lang = "tg", vocabState = "SUSPENDED", lastReviewedAt = 100L),
            flashcard(4L, lang = "tg", isKnownSkipped = true, lastReviewedAt = 100L),
            flashcard(5L, lang = "ru", lastReviewedAt = 100L),
            flashcard(6L, lang = "tg", lastReviewedAt = null),
        )

        assertEquals(setOf(1L, 2L, 3L, 4L, 5L), wordGameStudiedOrSkippedIds(rows))
        assertEquals(listOf(1L), wordGameActiveIds(rows, DictionaryMode.TJ_EN))
        assertEquals(listOf(5L), wordGameActiveIds(rows, DictionaryMode.RU_EN))
        assertEquals(listOf(1L, 6L), wordGameDueOrWeakIds(rows, DictionaryMode.TJ_EN))
        assertEquals(listOf(5L), wordGameDueOrWeakIds(rows, DictionaryMode.RU_EN))
    }

    @Test
    fun candidateRejectionReportsExactReasonAndAdmitsNewOrMatchingRows() {
        val storedById = listOf(
            flashcard(10L, lang = "tg", headword = "китоб", preview = "book"),
            flashcard(11L, lang = "tg", headword = "қалам", preview = "pen", isSuspended = 1),
            flashcard(12L, lang = "tg", headword = "об", preview = "water", vocabState = "SUSPENDED"),
            flashcard(13L, lang = "tg", headword = "хона", preview = "house", isKnownSkipped = true),
            flashcard(14L, lang = "ru", headword = "дом", preview = "house"),
        ).associateBy { it.entryId }

        assertNull(wordGameCandidateRejection(candidate(99L, headword = "нав", preview = "new"), DictionaryMode.TJ_EN, storedById))
        assertNull(wordGameCandidateRejection(candidate(10L, headword = "китоб", preview = "book"), DictionaryMode.TJ_EN, storedById))
        assertEquals(WordGameCandidateRejection.INVALID_ID, wordGameCandidateRejection(candidate(0L), DictionaryMode.TJ_EN, storedById))
        assertEquals(WordGameCandidateRejection.WRONG_BASE_LANGUAGE, wordGameCandidateRejection(candidate(99L, language = Language.RUSSIAN), DictionaryMode.TJ_EN, storedById))
        assertEquals(WordGameCandidateRejection.SUSPENDED, wordGameCandidateRejection(candidate(11L, headword = "қалам", preview = "pen"), DictionaryMode.TJ_EN, storedById))
        assertEquals(WordGameCandidateRejection.SUSPENDED, wordGameCandidateRejection(candidate(12L, headword = "об", preview = "water"), DictionaryMode.TJ_EN, storedById))
        assertEquals(WordGameCandidateRejection.KNOWN_SKIPPED, wordGameCandidateRejection(candidate(13L, headword = "хона", preview = "house"), DictionaryMode.TJ_EN, storedById))
        assertEquals(WordGameCandidateRejection.LANG_MISMATCH, wordGameCandidateRejection(candidate(14L, language = Language.TAJIK, headword = "дом", preview = "house"), DictionaryMode.TJ_EN, storedById))
        assertEquals(WordGameCandidateRejection.HEADWORD_MISMATCH, wordGameCandidateRejection(candidate(10L, headword = "китоби", preview = "book"), DictionaryMode.TJ_EN, storedById))
        assertEquals(WordGameCandidateRejection.PREVIEW_MISMATCH, wordGameCandidateRejection(candidate(10L, headword = "китоб", preview = "книга"), DictionaryMode.TJ_EN, storedById))
    }
}
