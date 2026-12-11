package com.shohlabs.langlearn.data.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import com.shohlabs.langlearn.domain.model.DictionaryMode

/** `studyMode` (Learn) is a separate setting from the dictionary/search mode; same rules as iOS `SettingsStore`. */
class StudyModeSettingsTest {

    private val settings = SettingsRepository(InMemoryPreferences())

    @Test
    fun studyModeDefaultsToEnglish() = runBlocking {
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
        settings.setMode(DictionaryMode.TJ_RU)
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
    }

    @Test
    fun changingStudyModeLeavesDictionaryModeAlone() = runBlocking {
        settings.setMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
        assertEquals(DictionaryMode.TJ_RU, settings.mode.first())

        // Once chosen, the study mode no longer follows the dictionary mode.
        settings.setMode(DictionaryMode.TJ_EN)
        settings.setMode(DictionaryMode.TJ_RU)
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
    }

    @Test
    fun resolveStudyModeFallbacks() {
        assertEquals(DictionaryMode.TJ_EN, SettingsRepository.resolveStudyMode(null, "TJ_RU"))
        assertEquals(DictionaryMode.TJ_RU, SettingsRepository.resolveStudyMode("TJ_RU", "TJ_EN"))
        assertEquals(DictionaryMode.TJ_EN, SettingsRepository.resolveStudyMode("TJ_UZ", "TJ_UZ"))
        assertEquals(DictionaryMode.TJ_EN, SettingsRepository.resolveStudyMode("bogus", null))
        assertEquals(
            setOf(
                DictionaryMode.TJ_RU,
                DictionaryMode.TJ_EN,
                DictionaryMode.UZ_RU,
                DictionaryMode.UZ_EN,
                DictionaryMode.RU_EN,
            ),
            DictionaryMode.entries.toSet(),
        )
    }
}
