package com.shohlabs.langlearn.ui.reader

import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import org.junit.Assert.*
import org.junit.Test

class ReaderPairPolicyTest {
    @Test fun entrySourceUsesExactSelectedPairWithoutFallback() {
        for (dictionary in DictionaryMode.entries) for (study in DictionaryMode.entries) {
            assertEquals(dictionary, readerLaunchPair(ReaderLaunchSource.DICTIONARY, dictionary, study))
            assertEquals(study, readerLaunchPair(ReaderLaunchSource.STUDY, dictionary, study))
            assertEquals(dictionary == study, readerCanOpenFullEntry(study, dictionary))
        }
        assertNull(readerLaunchPair(ReaderLaunchSource.STUDY, DictionaryMode.UZ_EN, null))
        assertNull(readerLaunchPair(ReaderLaunchSource.DICTIONARY, null, DictionaryMode.TJ_EN))
        assertFalse(readerCanOpenFullEntry(DictionaryMode.TJ_EN, null))
    }
    @Test fun restoredOverrideNeverRevivesAnotherLaunchPairOrSource() {
        val saved = readerSelectionKey(ReaderLaunchSource.STUDY, DictionaryMode.UZ_EN, DictionaryMode.UZ_RU)
        assertEquals(DictionaryMode.UZ_RU, readerSelectedPair(ReaderLaunchSource.STUDY, DictionaryMode.UZ_EN, saved))
        assertEquals(DictionaryMode.TJ_EN, readerSelectedPair(ReaderLaunchSource.STUDY, DictionaryMode.TJ_EN, saved))
        assertEquals(DictionaryMode.UZ_EN, readerSelectedPair(ReaderLaunchSource.DICTIONARY, DictionaryMode.UZ_EN, saved))
        assertEquals(DictionaryMode.TJ_EN, readerSelectedPair(ReaderLaunchSource.STUDY, DictionaryMode.TJ_EN, "UZ_EN"))
        for (source in ReaderLaunchSource.entries) for (launch in DictionaryMode.entries) for (selected in DictionaryMode.entries) {
            assertEquals(selected, readerSelectedPair(source, launch, readerSelectionKey(source, launch, selected)))
        }
    }
    @Test fun privateTextUsesExplicitVoiceChoicesAndKnownSamplesUseOnlyTheirSource() {
        for (mode in DictionaryMode.entries) {
            assertEquals(listOf(mode.base, mode.partner), readerVoiceChoices(mode, null))
            assertEquals(listOf(mode.partner), readerVoiceChoices(mode, mode.partner))
            assertTrue(readerVoiceChoices(mode, Language.entries.first { it !in mode.languages }).isEmpty())
        }
    }
    @Test fun everyPairHasOnlyCompatibleExistingSampleAndGradedCorpus() {
        for (mode in DictionaryMode.entries) {
            val presets = readerSamplePassages(mode)
            assertTrue(presets.isNotEmpty())
            assertTrue(presets.all { it.language == mode.partner && it.text.isNotBlank() })
            assertEquals(mode.partner == Language.ENGLISH, readerAllowsGradedStories(mode))
            assertEquals(if (mode.partner == Language.ENGLISH) 2 else 1, presets.size)
        }
        assertEquals("Good morning, can I have tea and fresh bread please?", readerSamplePassages(DictionaryMode.TJ_EN).first().text)
        assertFalse(readerSamplePassages(DictionaryMode.TJ_EN).any { "Salom" in it.text })
        assertTrue(readerSamplePassages(DictionaryMode.UZ_EN).all { it.language == Language.ENGLISH })
    }
}
