package com.shohlabs.langlearn.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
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
import java.io.IOException

class LearnerPreferencesOwnershipTest {
    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        var beforeTransform: (() -> Unit)? = null
        var fail = false
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock {
                beforeTransform?.invoke()
                if (fail) throw IOException("synthetic")
                transform(state.value).also { state.value = it }
            }
    }

    private suspend fun snapshot(settings: SettingsRepository) =
        requireNotNull(settings.learnerPreferences.first())

    @Test fun committedGuestChangesKeepLegacyKeysAndNormalization() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        store.edit {
            it[intPreferencesKey("weekly_goal_days_v2")] = 5
            it[stringPreferencesKey("if_then_plan_v2")] = "old plan"
        }
        val original = snapshot(settings)
        assertEquals(5, original.weeklyDays)
        assertEquals("old plan", original.ifThenPlan)
        assertTrue(settings.updateLearnerPreference(original, LearnerPreferenceChange.WeeklyDays(99)) { true })
        assertEquals(7, snapshot(settings).weeklyDays)
        val plan = "a".repeat(130)
        assertTrue(settings.updateLearnerPreference(original, LearnerPreferenceChange.IfThenPlan("  $plan  ")) { true })
        assertEquals(plan.take(120), snapshot(settings).ifThenPlan)
        assertTrue(settings.updateLearnerPreference(original, LearnerPreferenceChange.Immersion("BRIDGE")) { true })
        assertEquals("BRIDGE", snapshot(settings).immersionLevel)
        assertTrue(settings.updateLearnerPreference(original, LearnerPreferenceChange.IfThenPlan("")) { true })
        assertEquals("", snapshot(settings).ifThenPlan)
        assertEquals(7, settings.weeklyGoalDays.first())
        assertEquals("BRIDGE", settings.immersionLevel.first())
        assertEquals("", settings.ifThenPlan.first())
    }

    @Test fun otherLearnerAndAbaCannotAcceptOldPlanWeeklyOrImmersion() = runBlocking {
        val settings = SettingsRepository(MemoryStore())
        settings.updatePurchases(StudyPlan.PRO, false)
        val first = snapshot(settings)
        assertTrue(settings.updateLearnerPreference(first, LearnerPreferenceChange.IfThenPlan("first")) { true })
        val child = requireNotNull(settings.addProfile("Child", "", "", ProfileKind.CHILD))
        val second = snapshot(settings)
        assertEquals(child.id, second.owner.learner.profileId)
        assertEquals("", second.ifThenPlan)
        for (change in listOf(LearnerPreferenceChange.IfThenPlan("cross"), LearnerPreferenceChange.WeeklyDays(7),
            LearnerPreferenceChange.Immersion("BRIDGE"))) {
            assertFalse(settings.updateLearnerPreference(first, change) { true })
        }
        assertEquals(second, snapshot(settings))
        settings.switchProfile(first.owner.learner.profileId)
        val restored = snapshot(settings)
        assertEquals("first", restored.ifThenPlan)
        assertNotEquals(first.owner, restored.owner)
        assertFalse(settings.updateLearnerPreference(first, LearnerPreferenceChange.IfThenPlan("ABA")) { true })
        assertEquals("first", snapshot(settings).ifThenPlan)
        settings.setStudyMode(DictionaryMode.TJ_RU)
        assertFalse(settings.updateLearnerPreference(restored, LearnerPreferenceChange.WeeklyDays(7)) { true })
    }

    @Test fun routeRetirementAndUnconfirmedStoreDoNotSignalSuccess() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        val original = snapshot(settings)
        var current = true
        store.beforeTransform = { current = false }
        assertFalse(settings.updateLearnerPreference(original, LearnerPreferenceChange.IfThenPlan("stale")) { current })
        store.beforeTransform = null
        assertEquals("", snapshot(settings).ifThenPlan)
        store.fail = true
        assertFalse(settings.updateLearnerPreference(original, LearnerPreferenceChange.WeeklyDays(7)) { true })
        store.fail = false
        assertEquals(original.weeklyDays, snapshot(settings).weeklyDays)
    }
}
