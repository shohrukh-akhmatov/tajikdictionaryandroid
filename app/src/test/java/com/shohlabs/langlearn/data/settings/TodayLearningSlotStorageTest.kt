package com.shohlabs.langlearn.data.settings

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LearningSlotKey
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.TodayLearningSlot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayLearningSlotStorageTest {
    @Test
    fun restartSwitchCorruptionAndDeletionAreScoped() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val key = LearningSlotKey(settings.activeProfileId.first(), "sample")
        val other = key.copy(fixtureId = "other")
        check(settings.updateSlot(key) { it.edit("first").submitFirst(1234) })
        check(settings.updateSlot(other) { it.edit("other") })
        val restarted = SettingsRepository(store)
        check(restarted.updateSlot(key) { it.edit("revision").submitFirst(5678) })
        val expected = TodayLearningSlot(key).edit("first").submitFirst(1234).edit("revision")
        check(restarted.loadSlot(key) == expected)

        val profile = checkNotNull(restarted.addProfile("Beta", "B", "#112233"))
        val beta = key.copy(profileId = profile.id)
        check(restarted.loadSlot(beta) == TodayLearningSlot(beta))
        check(restarted.loadSlot(key) == TodayLearningSlot(key))
        check(!restarted.updateSlot(key) { it.edit("stale") })
        check(restarted.updateSlot(beta) { it.edit("beta") })
        restarted.switchProfile(key.profileId)
        check(restarted.loadSlot(key) == expected)
        check(restarted.loadSlot(other).draft == "other")
        check(restarted.loadSlot(beta) == TodayLearningSlot(beta))
        check(restarted.deleteProfile(profile.id))
        val betaKey = stringPreferencesKey(TodayLearningSlotCodec.name(beta))
        check(store.data.first()[betaKey] == null)
        check(restarted.loadSlot(key) == expected)
    }

    @Test
    fun unreadableActiveRecordSurvivesAttemptedEdit() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val key = LearningSlotKey(settings.activeProfileId.first(), "sample")
        val pref = stringPreferencesKey(TodayLearningSlotCodec.name(key))
        val codec = TodayLearningSlotCodec
        val mismatched = codec.encode(TodayLearningSlot(key.copy(fixtureId = "other")))
        val future = codec.encode(TodayLearningSlot(key)).replace("slot_v1", "slot_v2")
        for (raw in listOf("broken", "{\"firstAttempt\":\"corrupt\"", mismatched, future)) {
            store.edit { it[pref] = raw }
            check(settings.loadSlotStatus(key) == SlotLoadResult.Corrupt)
            check(settings.loadSlot(key) == TodayLearningSlot(key))
            check(!settings.updateSlot(key) { error("Invalid record reached editor") })
            check(store.data.first()[pref] == raw)
        }
        val incompatible = intPreferencesKey(pref.name)
        store.edit { it[incompatible] = 42 }
        check(settings.loadSlotStatus(key) == SlotLoadResult.Corrupt)
        check(settings.loadSlot(key) == TodayLearningSlot(key))
        check(!settings.updateSlot(key) { it.edit("replacement") })
        check(store.data.first()[incompatible] == 42)
    }

    @Test
    fun profileActivationGenerationAdvancesMonotonicallyAcrossLifecycleMutations() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val secondFacade = SettingsRepository(store)
        val distinctStoreSettings = SettingsRepository(InMemoryPreferences())

        assertEquals(settings.storeInstanceId, secondFacade.storeInstanceId)
        assertNotEquals(settings.storeInstanceId, distinctStoreSettings.storeInstanceId)

        var previousGen = settings.profileActivationGeneration.value
        assertTrue(previousGen > 0L)

        // Create profile
        val profileB = checkNotNull(settings.addProfile("Beta", "B", "#112233"))
        assertTrue(settings.profileActivationGeneration.value > previousGen)
        assertEquals(settings.profileActivationGeneration.value, secondFacade.profileActivationGeneration.value)
        previousGen = settings.profileActivationGeneration.value

        // Switch A -> B -> A (each switch increments generation)
        settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
        val genAtA = settings.profileActivationGeneration.value
        assertTrue(genAtA > previousGen)

        settings.switchProfile(profileB.id)
        val genAtB = settings.profileActivationGeneration.value
        assertTrue(genAtB > genAtA)

        settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
        val genBackToA = settings.profileActivationGeneration.value
        assertTrue(genBackToA > genAtB)

        // In-place eligibility change (ADULT -> CHILD -> ADULT)
        settings.updateProfile(
            id = LearnerProfile.DEFAULT_PROFILE_ID,
            name = LearnerProfile.DEFAULT_NAME,
            avatar = LearnerProfile.DEFAULT_AVATAR,
            colorHex = LearnerProfile.DEFAULT_COLOR,
            kind = ProfileKind.CHILD,
        )
        val genAfterEligibility = settings.profileActivationGeneration.value
        assertTrue(genAfterEligibility > genBackToA)

        // Restore via upsertImportedProfile
        val restored = settings.upsertImportedProfile(
            incoming = LearnerProfile.defaultProfile().copy(kind = ProfileKind.ADULT),
            settingsBackup = FavoritesBackup.ProfileSettingsBackup(),
            makeActive = true,
        )
        check(restored != null)
        val genAfterRestore = settings.profileActivationGeneration.value
        assertTrue(genAfterRestore > genAfterEligibility)

        // Delete profile
        assertTrue(settings.deleteProfile(profileB.id))
        assertTrue(settings.profileActivationGeneration.value > genAfterRestore)
    }
}
