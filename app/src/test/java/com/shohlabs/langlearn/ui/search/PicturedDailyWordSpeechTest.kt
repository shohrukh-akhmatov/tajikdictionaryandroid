package com.shohlabs.langlearn.ui.search

import com.shohlabs.langlearn.domain.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PicturedDailyWordSpeechTest {
    @Test fun exactBundledHeadwordRemainsAvailableWithoutLanguageWideSyntheticVoice() {
        val calls = mutableListOf<Pair<Language, String>>()
        val chosen = picturedDailyWordSpeech("об", Language.TAJIK, "water, liquid", Language.ENGLISH) { language, text ->
            calls += language to text
            // Only the exact bundled headword is available.
            language == Language.TAJIK && text == "об"
        }
        assertEquals(PicturedDailyWordSpeech(Language.TAJIK, "об", false), chosen)
        assertEquals(listOf(Language.TAJIK to "об"), calls)
    }

    @Test fun fallbackChecksAndSpeaksSameFirstMeaningAndLanguage() {
        val calls = mutableListOf<Pair<Language, String>>()
        val chosen = picturedDailyWordSpeech("об", Language.TAJIK, " water , liquid", Language.ENGLISH) { language, text ->
            calls += language to text
            language == Language.ENGLISH && text == "water"
        }
        assertEquals(PicturedDailyWordSpeech(Language.ENGLISH, "water", true), chosen)
        assertEquals(listOf(Language.TAJIK to "об", Language.ENGLISH to "water"), calls)
    }

    @Test fun blankMeaningAndUnavailableVoicesDoNotCreateASpeechAction() {
        val calls = mutableListOf<Pair<Language, String>>()
        assertNull(picturedDailyWordSpeech("", Language.TAJIK, " , second", Language.ENGLISH) { language, text ->
            calls += language to text
            true
        })
        assertEquals(emptyList<Pair<Language, String>>(), calls)
        assertNull(picturedDailyWordSpeech("об", Language.TAJIK, "water", Language.ENGLISH) { _, _ -> false })
    }
}
