package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import org.junit.Assert.*
import org.junit.Test

class ListeningQuizRetryAndClueTest {
    @Test fun transientFailureKeepsExplicitRetryButMissingAssetDoesNot() {
        assertEquals(R.string.listening_play_audio,
            listeningClipActionLabel(true, false, false, false, false))
        assertEquals(R.string.search_retry,
            listeningClipActionLabel(true, false, false, true, false))
        assertEquals(R.string.listening_clip_preparing,
            listeningClipActionLabel(true, true, false, true, false))
        assertEquals(R.string.listening_clip_playing,
            listeningClipActionLabel(true, false, true, false, false))
        assertEquals(R.string.listening_clip_replay,
            listeningClipActionLabel(true, false, false, false, true))
        assertNull(listeningClipActionLabel(false, false, false, true, false))
    }

    @Test fun retryDoesNotAdmitAssessmentUntilExactNewFullClipCompletes() {
        val evidence = ListeningClipEvidence()
        val old = requireNotNull(evidence.begin())
        evidence.fail(old)
        assertFalse(evidence.canGrade())
        assertFalse(evidence.complete(old))
        val fresh = requireNotNull(evidence.begin())
        assertFalse(evidence.complete(old))
        assertFalse(evidence.grade())
        evidence.fail(old)
        assertTrue(evidence.complete(fresh))
        assertTrue(evidence.grade())
        assertNull(evidence.begin())
    }

    private fun card(lang: Language, headword: String, preview: String) =
        WordCardCandidate(1L, lang, headword, preview, null, 90, null, null, null)

    @Test fun noClozeClueUsesOppositeExactLanguageNotTheHeardAnswer() {
        val water = card(Language.TAJIK, "об", "water")
        assertEquals("об", listeningFallbackClue(water, DictionaryMode.TJ_EN, Language.ENGLISH, "water"))
        assertEquals("water", listeningFallbackClue(water, DictionaryMode.TJ_EN, Language.TAJIK, "об"))
        assertNull(listeningFallbackClue(water, DictionaryMode.TJ_EN, Language.RUSSIAN, "вода"))
        assertNull(listeningFallbackClue(water, DictionaryMode.UZ_EN, Language.ENGLISH, "water"))
        assertNull(listeningFallbackClue(card(Language.UZBEK, "internet", "internet"),
            DictionaryMode.UZ_EN, Language.ENGLISH, "Internet."))
        assertNull(listeningFallbackClue(card(Language.UZBEK, "internet", "web, internet"),
            DictionaryMode.UZ_EN, Language.UZBEK, "internet"))
    }
}
