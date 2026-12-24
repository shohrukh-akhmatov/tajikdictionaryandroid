package com.shohlabs.langlearn.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeOwnershipSettingsTest {
    @Test
    fun defaultGuestAndSameEffectiveModeRemainCurrentAcrossDictionaryChanges() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val first = settings.practiceOwnership.first()!!
        assertEquals(LearnerProfile.DEFAULT_PROFILE_ID, first.learner.profileId)
        assertEquals(ProfileKind.ADULT, first.kind)
        assertEquals(DictionaryMode.TJ_EN, first.mode)
        assertFalse(first.registered)
        settings.setMode(DictionaryMode.UZ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertEquals(first, settings.practiceOwnership.first())
        assertTrue(settings.withCurrentPracticeOwnership(first) { assertEquals(first, it) })
    }

    @Test
    fun untouchedDefaultAdultAdmitsAdultFeaturesWithoutForgingSyntheticOrChild() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val fresh = settings.practiceOwnership.first()!!
        assertFalse(fresh.registered)
        assertTrue(fresh.untouchedDefaultAdult)
        assertTrue(fresh.admitsAdultFeature)

        val synthetic = fresh.copy(untouchedDefaultAdult = false)
        assertFalse(synthetic.admitsAdultFeature)

        val child = fresh.copy(kind = ProfileKind.CHILD, registered = true, untouchedDefaultAdult = false)
        assertFalse(child.admitsAdultFeature)

        // Setting activeProfileId without profiles_json is not untouched.
        store.edit { it[stringPreferencesKey("active_profile_id")] = LearnerProfile.DEFAULT_PROFILE_ID }
        val partial = settings.practiceOwnership.first()!!
        assertFalse(partial.registered)
        assertFalse(partial.untouchedDefaultAdult)
        assertFalse(partial.admitsAdultFeature)
    }

    @Test
    fun practiceModeAbaRetiresOldReceiptWithoutChangingSavedRowsEpoch() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val first = settings.practiceOwnership.first()!!
        settings.setStudyMode(DictionaryMode.TJ_RU)
        val second = settings.practiceOwnership.first()!!
        assertNotEquals(first.studyModeEpoch, second.studyModeEpoch)
        assertEquals(first.learner, second.learner)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val restored = settings.practiceOwnership.first()!!
        assertEquals(first.mode, restored.mode)
        assertNotEquals(first.studyModeEpoch, restored.studyModeEpoch)
        assertNotEquals(second.studyModeEpoch, restored.studyModeEpoch)
        assertFalse(settings.withCurrentPracticeOwnership(first) { error("stale owner") })
        assertFalse(settings.withCurrentPracticeOwnership(second) { error("stale mode") })
        assertTrue(settings.withCurrentPracticeOwnership(restored) {})
    }

    @Test
    fun activeChildAllowedButRoleAndProfileAbaRetireReceipts() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.updatePurchases(StudyPlan.PRO, false)
        val guest = settings.practiceOwnership.first()!!
        val child = settings.addProfile("Child", "", "", ProfileKind.CHILD)!!
        val firstChild = settings.practiceOwnership.first()!!
        assertEquals(ProfileKind.CHILD, firstChild.kind)
        assertTrue(settings.withCurrentPracticeOwnership(firstChild) {})
        settings.updateProfile(child.id, child.name, child.avatar, child.colorHex, ProfileKind.ADULT)
        settings.updateProfile(child.id, child.name, child.avatar, child.colorHex, ProfileKind.CHILD)
        val returnedChild = settings.practiceOwnership.first()!!
        assertEquals(ProfileKind.CHILD, returnedChild.kind)
        assertFalse(settings.withCurrentPracticeOwnership(firstChild) { error("role ABA") })
        settings.switchProfile(guest.learner.profileId)
        assertFalse(settings.withCurrentPracticeOwnership(guest) { error("profile ABA") })
        assertFalse(settings.withCurrentPracticeOwnership(returnedChild) { error("wrong learner") })
    }

    @Test
    fun sameIdRestoreAndCanceledRestoreRetireOldAndInProgressReceipts() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val first = settings.practiceOwnership.first()!!
        val during = CompletableDeferred<PracticeOwnership>()
        val restore = launch {
            settings.withSavedRowsRestore {
                during.complete(settings.practiceOwnership.first()!!)
                CompletableDeferred<Unit>().await()
            }
        }
        val intermediate = during.await()
        restore.cancelAndJoin()
        val after = settings.practiceOwnership.first()!!
        assertEquals(first.learner.profileId, after.learner.profileId)
        assertNotEquals(first.learner.epoch, after.learner.epoch)
        assertFalse(settings.withCurrentPracticeOwnership(first) { error("pre-restore owner") })
        assertFalse(settings.withCurrentPracticeOwnership(intermediate) { error("restore epoch") })
        assertTrue(settings.withCurrentPracticeOwnership(after) {})
        val same = settings.activeProfile.first()
        val backup = settings.getProfileSettingsBackup(same.id)
        settings.upsertImportedProfile(same, backup, makeActive = true)
        assertFalse(settings.withCurrentPracticeOwnership(after) { error("same-ID import") })
    }

    @Test
    fun queuedAdmissionRechecksAfterRestoreRatherThanOpeningOldOwner() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val first = settings.practiceOwnership.first()!!
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val restore = launch {
            settings.withSavedRowsRestore {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        val done = CompletableDeferred<Boolean>()
        val queued = launch {
            done.complete(settings.withCurrentPracticeOwnership(first) { error("stale owner after restore") })
        }
        yield()
        assertFalse(done.isCompleted)
        release.complete(Unit)
        restore.join()
        queued.join()
        assertFalse(done.await())
    }

    @Test
    fun strictRegistryAllowsKnownLegacyDisplayFieldsAndRejectsMalformedIdentity() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val profiles = stringPreferencesKey("profiles_json")
        val active = stringPreferencesKey("active_profile_id")
        val valid = """[{"id":"learner","kind":"CHILD","createdAt":42,"colorHex":"#fff"}]"""
        store.edit { it[profiles] = valid; it[active] = "learner" }
        val receipt = settings.practiceOwnership.first()!!
        assertEquals(ProfileKind.CHILD, receipt.kind)
        assertEquals(42L, receipt.createdAtMs)
        assertTrue(receipt.registered)
        val bad = listOf(
            "broken",
            "[]",
            """[{"id":"learner","kind":"unknown","createdAt":42}]""",
            """[{"id":"learner","kind":"child","createdAt":-1}]""",
            """[{"id":"learner","kind":"child","createdAt":42},{"id":"learner","kind":"adult","createdAt":43}]""",
            """[{"id":"learner","kind":"child","kind":"adult","createdAt":42}]""",
            "$valid trailing",
        )
        for (raw in bad) {
            store.edit { it[profiles] = raw }
            assertNull(settings.practiceOwnership.first())
            assertFalse(settings.withCurrentPracticeOwnership(receipt) { error("invalid registry") })
        }
        store.edit { it[profiles] = valid; it[active] = "missing" }
        assertNull(settings.practiceOwnership.first())
        store.edit { it.remove(profiles); it[active] = "missing" }
        assertNull(settings.practiceOwnership.first())
        val modeKey = stringPreferencesKey("study_mode_learner")
        store.edit { it[profiles] = valid; it[active] = "learner"; it[modeKey] = "unknown" }
        assertNull(settings.practiceOwnership.first())
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertNotNull(settings.practiceOwnership.first())
        assertFalse(settings.withCurrentPracticeOwnership(receipt) { error("unknown mode repaired") })
    }

    @Test
    fun repositoryIdentityAndUnknownReadDenyEvenWithSameProfileAndMode() = runBlocking {
        var fail = false
        val store = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                if (fail) throw IOException("unavailable")
                emit(emptyPreferences())
            }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                error("write not expected")
        }
        val settings = SettingsRepository(store)
        val first = settings.practiceOwnership.first()!!
        val other = SettingsRepository(store)
        assertNotEquals(first, other.practiceOwnership.first())
        assertFalse(other.withCurrentPracticeOwnership(first) { error("wrong repository") })
        fail = true
        assertNull(settings.practiceOwnership.first())
        assertFalse(settings.withCurrentPracticeOwnership(first) { error("read unavailable") })
    }

    @Test
    fun separateEpochKeyIsInjectiveAndClearedOnProfileDeletion() = runBlocking {
        val values = listOf("", "a", "a0", "a_0", "a-b", "a\u0000", "\uD800", "\uDC00")
            .map { SettingsRepository.practiceStudyModeEpochKeyName(it) }
        assertEquals(values.size, values.toSet().size)
        assertTrue(values.all { it.startsWith("practice_study_mode_epoch_v1_") })
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, false)
        val profile = settings.addProfile("Learner", "", "")!!
        val initialMode = settings.practiceOwnership.first()!!.mode
        settings.setStudyMode(if (initialMode == DictionaryMode.TJ_EN) DictionaryMode.TJ_RU else DictionaryMode.TJ_EN)
        val epochKey = stringPreferencesKey(SettingsRepository.practiceStudyModeEpochKeyName(profile.id))
        assertNotNull(store.data.first()[epochKey])
        assertTrue(settings.deleteProfile(profile.id))
        assertNull(store.data.first()[epochKey])
    }

    @Test
    fun modeTransitionUsesSameFenceAndCanceledAdmissionDoesNotInvokeAction() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val first = settings.practiceOwnership.first()!!
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val held = launch {
            settings.withCurrentSavedRows(first.learner) {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        val contender = launch { settings.setStudyMode(DictionaryMode.TJ_RU) }
        yield()
        assertFalse(contender.isCompleted)
        release.complete(Unit)
        held.join()
        contender.join()
        val current = settings.practiceOwnership.first()!!
        assertEquals(DictionaryMode.TJ_RU, current.mode)
        assertFalse(settings.withCurrentPracticeOwnership(first) { error("old mode") })
        var called = false
        val canceled = launch {
            coroutineContext.cancel()
            settings.withCurrentPracticeOwnership(current) { called = true }
        }
        canceled.join()
        assertFalse(called)
    }
}
