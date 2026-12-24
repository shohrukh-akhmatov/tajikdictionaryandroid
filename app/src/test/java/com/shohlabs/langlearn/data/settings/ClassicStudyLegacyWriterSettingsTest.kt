package com.shohlabs.langlearn.data.settings

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.domain.model.DictionaryMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ClassicStudyLegacyWriterSettingsTest {
    @Test
    fun exactGeneralAccountlessOwnerAdmitsOnlyUnmarkedStudyEntryAndRetiresAba() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val original = requireNotNull(settings.generalLearningOwnership.first())
        assertFalse(original.registered)
        settings.setMode(DictionaryMode.UZ_RU)
        assertEquals(original, settings.generalLearningOwnership.first())
        assertEquals("admitted", settings.withCurrentWordGameWriterOwnership(
            original, null, legacyStudyEntryId = 7L,
        ) { "admitted" })

        val key = stringPreferencesKey("deleted_fav_ids_${original.learner.profileId}")
        store.edit { it[key] = "7:100" }
        assertNull(settings.withCurrentWordGameWriterOwnership(original, null, legacyStudyEntryId = 7L) {
            error("marked entry admitted")
        })
        assertEquals("other", settings.withCurrentWordGameWriterOwnership(
            original, null, legacyStudyEntryId = 8L,
        ) { "other" })
        for (raw in listOf("7:broken", "8,8", "07", "")) {
            store.edit { it[key] = raw }
            assertNull(settings.withCurrentWordGameWriterOwnership(original, null, legacyStudyEntryId = 8L) {
                error("malformed marker admitted")
            })
        }
        store.edit { it.remove(key) }
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertNull(settings.withCurrentWordGameWriterOwnership(original, null, legacyStudyEntryId = 7L) {
            error("retired study owner admitted")
        })
        val current = requireNotNull(settings.generalLearningOwnership.first())
        assertEquals("fresh", settings.withCurrentWordGameWriterOwnership(
            current, null, legacyStudyEntryId = 7L,
        ) { "fresh" })
    }

    @Test
    fun studyEntryCannotBorrowQualifiedOrDictionaryWriterFlags() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        assertNull(settings.withCurrentWordGameWriterOwnership(
            owner, null, legacyStudyEntryId = 7L, qualifiedFavoriteEntryId = 7L,
        ) { error("mixed qualified admission") })
        assertNull(settings.withCurrentWordGameWriterOwnership(
            owner, null, legacyStudyEntryId = 7L, legacyEntryId = 7L,
        ) { error("mixed dictionary admission") })
        assertNull(settings.withCurrentWordGameWriterOwnership(
            owner, null, legacyStudyEntryId = 0L,
        ) { error("invalid numeric identity") })
        assertEquals("existing path", settings.withCurrentWordGameWriterOwnership(owner, null) { "existing path" })
    }

    @Test
    fun freshGradeRequiresSettledCurrentOwnerAndExactTombstoneAbsence() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val identity = owner.learner.profileId.map { it.code.toString(16).padStart(4, '0') }.joinToString("")
        val uncertain = androidx.datastore.preferences.core.booleanPreferencesKey("english_practice_owned_v2_identity_uncertain_$identity")
        val tombstone = stringPreferencesKey("deleted_fav_ids_${owner.learner.profileId}")
        assertEquals("fresh", settings.withCurrentWordGameWriterOwnership(owner, null,
            legacyStudyEntryId = 7L, requireSettledPracticeOwner = true) { "fresh" })
        store.edit { it[uncertain] = true }
        assertEquals(owner, settings.generalLearningOwnership.first())
        assertNull(settings.withCurrentWordGameWriterOwnership(owner, null,
            legacyStudyEntryId = 7L, requireSettledPracticeOwner = true) { error("unsettled fresh owner") })
        assertEquals("legacy review", settings.withCurrentWordGameWriterOwnership(owner, null) { "legacy review" })
        store.edit { it.remove(uncertain); it[tombstone] = "7:100" }
        assertNull(settings.withCurrentWordGameWriterOwnership(owner, null,
            legacyStudyEntryId = 7L, requireSettledPracticeOwner = true) { error("deleted identity resurrected") })
        store.edit { it.remove(tombstone) }
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertNull(settings.withCurrentWordGameWriterOwnership(owner, null,
            legacyStudyEntryId = 7L, requireSettledPracticeOwner = true) { error("retired mode epoch") })
    }
}
