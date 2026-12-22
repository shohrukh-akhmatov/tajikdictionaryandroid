package com.shohlabs.langlearn.data.settings

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QualifiedStoreRegistryAdmissionTest {
    private val registryKey = stringPreferencesKey("profiles_json")
    private val activeKey = stringPreferencesKey("active_profile_id")

    @Test fun explicitRegisteredCurrentOwnerAndExactRawObservationOnly() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val implicit = requireNotNull(settings.generalLearningOwnership.first())
        assertNull(settings.readQualifiedStoreRegistry(implicit))
        assertNull(store.data.first()[registryKey])
        assertNull(store.data.first()[activeKey])

        settings.updatePurchases(StudyPlan.PRO, null)
        val child = requireNotNull(settings.addProfile("Child fixture", "", "", ProfileKind.CHILD, nowMs = 42L))
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val original = requireNotNull(settings.readQualifiedStoreRegistry(owner))
        assertEquals(child.id, owner.learner.profileId)
        assertEquals(ProfileKind.CHILD, owner.kind)
        assertEquals(42L, owner.createdAtMs)
        assertEquals(store.data.first()[registryKey], original.rawRegistry)
        assertEquals(2, original.registeredProfiles.size)
        assertEquals(owner, original.owner)
        assertEquals(original, settings.readQualifiedStoreRegistry(owner))

        // An unrelated registry display edit is not necessarily an owner transition,
        // but an earlier exact registry observation cannot validate afterward.
        settings.updateProfile(child.id, "Renamed fixture", "", "", ProfileKind.CHILD)
        val current = requireNotNull(settings.generalLearningOwnership.first())
        val changed = requireNotNull(settings.readQualifiedStoreRegistry(current))
        assertNotEquals(original, changed)
        assertEquals(store.data.first()[registryKey], changed.rawRegistry)

        store.edit { it.remove(activeKey) }
        assertNull(settings.readQualifiedStoreRegistry(current))
        assertNull(store.data.first()[activeKey])
    }

    @Test fun malformedDuplicateOrUnknownRegistryIsNotRepairedOrAdmitted() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, null)
        val profile = requireNotNull(settings.addProfile("Registered", "", "", nowMs = 42L))
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val raw = requireNotNull(store.data.first()[registryKey])
        val decoder = FavoritesBackup.decodeProfileList(raw)
        val duplicate = FavoritesBackup.encodeProfileList(decoder + profile)
        for (invalid in listOf("", "[]", raw + "{}", duplicate, "[{\"id\":\"wrong\"}]")) {
            store.edit { it[registryKey] = invalid }
            assertNull(settings.readQualifiedStoreRegistry(owner))
            assertEquals(invalid, store.data.first()[registryKey])
        }
        store.edit {
            it[registryKey] = raw
            it[activeKey] = "unknown"
        }
        assertNull(settings.readQualifiedStoreRegistry(owner))
        assertEquals("unknown", store.data.first()[activeKey])
        assertEquals(raw, store.data.first()[registryKey])
    }

    @Test fun outOfCanonicalCreationDomainActiveOrPeerDeniedWithoutLegacyRewrite() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, null)
        val profile = requireNotNull(settings.addProfile("Registered", "", "", nowMs = 42L))
        val original = requireNotNull(store.data.first()[registryKey])
        val profiles = FavoritesBackup.decodeProfileList(original)
        val expected = requireNotNull(settings.generalLearningOwnership.first())
        for (targetId in listOf(profile.id, "default")) {
            val raw = FavoritesBackup.encodeProfileList(profiles.map {
                if (it.id == targetId) it.copy(createdAtMs = Long.MAX_VALUE) else it
            })
            store.edit { it[registryKey] = raw }
            // Legacy generic lookup still resolves the original raw value;
            // only the new qualified-store admission rejects unsafe domains.
            val current = requireNotNull(settings.generalLearningOwnership.first())
            assertEquals(if (targetId == profile.id) Long.MAX_VALUE else 42L, current.createdAtMs)
            assertNull(settings.readQualifiedStoreRegistry(current))
            assertEquals(raw, store.data.first()[registryKey])
        }
        store.edit { it[registryKey] = original }
        assertTrue(settings.readQualifiedStoreRegistry(expected) != null)
    }

    @Test fun ownerAbaAndAmbiguousSameIdRestoreDenyOldOrFreshGenericReceipt() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, null)
        val first = requireNotNull(settings.addProfile("First learner", "", "", nowMs = 42L))
        val frozen = requireNotNull(settings.generalLearningOwnership.first())
        assertTrue(settings.readQualifiedStoreRegistry(frozen) != null)
        settings.addProfile("Second learner", "", "", nowMs = 43L)
        settings.switchProfile(first.id, nowMs = 1000L)
        assertNull(settings.readQualifiedStoreRegistry(frozen))
        val current = requireNotNull(settings.generalLearningOwnership.first())
        assertTrue(settings.readQualifiedStoreRegistry(current) != null)

        // Existing raw same-ID merge can retain local creation time while marking
        // ambiguous registration. Even a newly observed general Learn owner is
        // not sufficient for qualified migration admission.
        requireNotNull(settings.upsertImportedProfile(
            first.copy(createdAtMs = 999L), FavoritesBackup.ProfileSettingsBackup(), makeActive = true,
        ))
        assertNull(settings.readQualifiedStoreRegistry(current))
        val afterRestore = requireNotNull(settings.generalLearningOwnership.first())
        assertEquals(first.createdAtMs, afterRestore.createdAtMs)
        assertNull(settings.readQualifiedStoreRegistry(afterRestore))
    }
}
