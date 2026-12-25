package com.shohlabs.langlearn.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Test

class SprinterPlanOwnershipTest {
    private class Store : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        var beforeTransform: (() -> Unit)? = null
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            lock.withLock {
                beforeTransform?.invoke()
                transform(state.value).also { state.value = it }
            }
    }

    private suspend fun snapshot(settings: SettingsRepository) = requireNotNull(settings.sprinterPlan.first())

    @Test fun coherentLegacyDefaultPairAndExactPreimageRequiredForClear() = runBlocking {
        val store = Store()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, false)
        val original = SprinterPlanValue("ielts", 21_000L)
        store.edit {
            it[stringPreferencesKey("sprinter_exam_tag_v2")] = original.examTag
            it[longPreferencesKey("sprinter_target_epoch_day_v2")] = original.targetEpochDay
        }
        val first = snapshot(settings)
        assertEquals(original, first.value)
        val secondValue = original.copy(targetEpochDay = 21_014L)
        assertTrue(settings.updateSprinterPlan(first, secondValue) { true })
        val second = snapshot(settings)
        assertEquals(secondValue, second.value)
        assertFalse(settings.updateSprinterPlan(first, null) { true })
        assertEquals(secondValue, snapshot(settings).value)
        assertTrue(settings.updateSprinterPlan(second, null) { true })
        assertNull(snapshot(settings).value)
    }

    @Test fun originalLearnerAndModeAbaAndRetiredVisitCannotMutate() = runBlocking {
        val store = Store()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, false)
        val first = snapshot(settings)
        val plan = SprinterPlanValue("ielts", 21_000L)
        assertTrue(settings.updateSprinterPlan(first, plan) { true })
        val original = snapshot(settings)
        val other = requireNotNull(settings.addProfile("Second", "", "", ProfileKind.CHILD))
        assertEquals(other.id, snapshot(settings).owner.learner.profileId)
        assertNull(snapshot(settings).value)
        assertFalse(settings.updateSprinterPlan(original, null) { true })
        settings.switchProfile(original.owner.learner.profileId)
        val returned = snapshot(settings)
        assertEquals(plan, returned.value)
        assertFalse(settings.updateSprinterPlan(original, null) { true })
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertFalse(settings.updateSprinterPlan(returned, null) { true })
        val coherent = snapshot(settings)
        var current = true
        store.beforeTransform = { current = false }
        assertFalse(settings.updateSprinterPlan(coherent, null) { current })
        store.beforeTransform = null
        assertEquals(plan, snapshot(settings).value)
    }

    @Test fun partialScopedPairIsNotMixedWithLegacyDataAndUnsupportedTagIsDenied() = runBlocking {
        val store = Store()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, false)
        val empty = snapshot(settings)
        assertFalse(settings.updateSprinterPlan(empty, SprinterPlanValue("torfl_patent", 21_000L)) { true })
        val id = empty.owner.learner.profileId
        val tag = stringPreferencesKey("sprinter_exam_tag_v2_$id")
        val legacyTag = stringPreferencesKey("sprinter_exam_tag_v2")
        val oldDay = longPreferencesKey("sprinter_target_epoch_day_v2")
        store.edit {
            it[tag] = "ielts"
            it[legacyTag] = "torfl_patent"
            it[oldDay] = 21_000L
        }
        assertNull(settings.sprinterPlan.first())
        assertFalse(settings.updateSprinterPlan(empty, null) { true })
        assertEquals("ielts", store.data.first()[tag])
        assertEquals("torfl_patent", store.data.first()[legacyTag])
        assertEquals(21_000L, store.data.first()[oldDay])
    }
}
