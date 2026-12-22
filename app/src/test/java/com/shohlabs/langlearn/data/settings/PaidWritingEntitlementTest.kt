package com.shohlabs.langlearn.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.StudyPlan
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaidWritingEntitlementTest {
    @Test
    fun verifiedPlanChangesRetirePaidReceiptWithoutChangingLearnerOrMode() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        assertNull(settings.paidWritingEntitlement.first())
        settings.updatePurchases(StudyPlan.PLUS, null)
        val plus = settings.paidWritingEntitlement.first()!!
        assertTrue(settings.withCurrentPaidWritingEntitlement(plus) {})
        settings.updatePurchases(StudyPlan.PLUS, true)
        assertEquals(plus, settings.paidWritingEntitlement.first())
        settings.updatePurchases(StudyPlan.FREE, null)
        assertNull(settings.paidWritingEntitlement.first())
        assertFalse(settings.withCurrentPaidWritingEntitlement(plus) { error("downgraded") })
        settings.updatePurchases(StudyPlan.PLUS, null)
        val again = settings.paidWritingEntitlement.first()!!
        assertEquals(plus.owner, again.owner)
        assertNotEquals(plus.epoch, again.epoch)
        assertFalse(settings.withCurrentPaidWritingEntitlement(plus) { error("paid ABA") })
        settings.updatePurchases(StudyPlan.PRO, null)
        val pro = settings.paidWritingEntitlement.first()!!
        assertEquals(StudyPlan.PRO, pro.plan)
        assertFalse(settings.withCurrentPaidWritingEntitlement(again) { error("changed plan") })
        assertTrue(settings.withCurrentPaidWritingEntitlement(pro) {})
    }

    @Test
    fun adFreeClockAndLifetimePurchaseDoNotGrantPlus() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setAdFreeUntilEpochMs(Long.MAX_VALUE)
        settings.updatePurchases(StudyPlan.AD_FREE, true)
        assertNull(settings.paidWritingEntitlement.first())
        settings.updatePurchases(null, true)
        assertNull(settings.paidWritingEntitlement.first())
    }

    @Test
    fun legacyCacheIsSupportedButMalformedOrContradictoryPlanCannotAuthorize() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val legacy = booleanPreferencesKey("plus_active_v2")
        val canonical = stringPreferencesKey("study_plan_v3")
        store.edit { it[legacy] = true }
        val old = settings.paidWritingEntitlement.first()!!
        assertEquals(StudyPlan.PLUS, old.plan)
        store.edit { it[canonical] = "not-a-plan" }
        assertNull(settings.paidWritingEntitlement.first())
        assertFalse(settings.withCurrentPaidWritingEntitlement(old) { error("malformed plan") })
        store.edit { it[canonical] = StudyPlan.FREE.name }
        assertNull(settings.paidWritingEntitlement.first())
        store.edit { it[canonical] = StudyPlan.PLUS.name; it[legacy] = false }
        assertNull(settings.paidWritingEntitlement.first())
        settings.updatePurchases(StudyPlan.PLUS, null)
        val canonicalPaid = settings.paidWritingEntitlement.first()!!
        assertNotEquals(old, canonicalPaid)
        assertFalse(settings.withCurrentPaidWritingEntitlement(old) { error("old legacy receipt") })
        assertTrue(settings.withCurrentPaidWritingEntitlement(canonicalPaid) {})
    }

    @Test
    fun delayedLocalReadCannotPublishAfterDowngradeEvenWithSameOwner() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.updatePurchases(StudyPlan.PLUS, null)
        val receipt = settings.paidWritingEntitlement.first()!!
        // Model the repository's lock order; the actual Room integration is separately tested.
        val repositoryMutex = Mutex()
        val readStarted = CompletableDeferred<Unit>()
        val releaseRead = CompletableDeferred<Unit>()
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            repositoryMutex.withLock {
                assertTrue(settings.withCurrentPaidWritingEntitlement(receipt) {})
                readStarted.complete(Unit)
                releaseRead.await()
                settings.withCurrentPaidWritingEntitlement(receipt) { error("stale paid result") }
            }
        }
        readStarted.await()
        // A verified account update is independent of the held Room/repository mutex.
        settings.updatePurchases(StudyPlan.FREE, null)
        settings.updatePurchases(StudyPlan.PLUS, null)
        releaseRead.complete(Unit)
        assertFalse(result.await())
        val fresh = settings.paidWritingEntitlement.first()!!
        assertTrue(settings.withCurrentPaidWritingEntitlement(fresh) {})
    }

    @Test
    fun queuedPaidAdmissionWaitsForSharedTransitionAndRejectsPreviousOwner() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.updatePurchases(StudyPlan.PLUS, null)
        val before = settings.paidWritingEntitlement.first()!!
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val transition = launch(start = CoroutineStart.UNDISPATCHED) {
            settings.withSavedRowsRestore {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        val refresh = async(start = CoroutineStart.UNDISPATCHED) {
            settings.updatePurchases(StudyPlan.FREE, null)
            true
        }
        val stale = async(start = CoroutineStart.UNDISPATCHED) {
            settings.withCurrentPaidWritingEntitlement(before) { error("previous owner") }
        }
        assertFalse(refresh.isCompleted)
        assertFalse(stale.isCompleted)
        release.complete(Unit)
        transition.join()
        assertTrue(refresh.await())
        assertFalse(stale.await())
        assertNull(settings.paidWritingEntitlement.first())
        settings.updatePurchases(StudyPlan.PLUS, null)
        val restored = settings.paidWritingEntitlement.first()!!
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertFalse(settings.withCurrentPaidWritingEntitlement(restored) { error("mode ABA") })
        assertFalse(SettingsRepository(InMemoryPreferences()).withCurrentPaidWritingEntitlement(before) {})
    }

    @Test
    fun unknownKnownPlanEditRetiresReceiptUntilSuccessfulVerifiedRecovery() = runBlocking {
        val backing = InMemoryPreferences()
        var failBefore = false
        var failAfter = false
        val store = object : DataStore<Preferences> {
            override val data = backing.data
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                if (failBefore) {
                    failBefore = false
                    throw IOException("before")
                }
                val committed = backing.updateData(transform)
                if (failAfter) {
                    failAfter = false
                    throw IOException("after")
                }
                return committed
            }
        }
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PLUS, null)
        val initial = settings.paidWritingEntitlement.first()!!
        failBefore = true
        assertTrue(runCatching { settings.updatePurchases(StudyPlan.FREE, null) }.isFailure)
        assertNull(settings.paidWritingEntitlement.first())
        assertFalse(settings.withCurrentPaidWritingEntitlement(initial) { error("unknown update") })
        settings.updatePurchases(null, true)
        assertNull(settings.paidWritingEntitlement.first())
        settings.updatePurchases(StudyPlan.PLUS, null)
        val recovered = settings.paidWritingEntitlement.first()!!
        assertNotEquals(initial.epoch, recovered.epoch)
        assertFalse(settings.withCurrentPaidWritingEntitlement(initial) { error("recovered old receipt") })
        failAfter = true
        assertTrue(runCatching { settings.updatePurchases(StudyPlan.PRO, null) }.isFailure)
        assertNull(settings.paidWritingEntitlement.first())
        assertFalse(settings.withCurrentPaidWritingEntitlement(recovered) { error("lost acknowledgement") })
        settings.updatePurchases(StudyPlan.PRO, null)
        val final = settings.paidWritingEntitlement.first()!!
        assertEquals(StudyPlan.PRO, final.plan)
        assertTrue(settings.withCurrentPaidWritingEntitlement(final) {})
    }

    @Test
    fun paidAndLearningInputsMustMatchTheSameCommittedSnapshot() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.updatePurchases(StudyPlan.PLUS, null)
        val paid = settings.paidWritingEntitlement.first()!!
        val original = settings.readWordGameLaunchSettings(paid.owner)!!
        assertTrue(settings.withCurrentPaidWritingEntitlement(paid, original) {})
        settings.setDailyGoal(original.dailyGoal + 1)
        assertEquals(paid, settings.paidWritingEntitlement.first())
        assertFalse(settings.withCurrentPaidWritingEntitlement(paid, original) { error("stale goal") })
        val afterGoal = settings.readWordGameLaunchSettings(paid.owner)!!
        assertTrue(settings.withCurrentPaidWritingEntitlement(paid, afterGoal) {})
        settings.setAiMemoryEnabled(!afterGoal.aiMemoryEnabled)
        assertFalse(settings.withCurrentPaidWritingEntitlement(paid, afterGoal) { error("stale learning inputs") })
        val afterMemory = settings.readWordGameLaunchSettings(paid.owner)!!
        assertFalse(settings.withCurrentPaidWritingEntitlement(paid,
            afterMemory.copy(owner = paid.owner.copy(studyModeEpoch = "not-current"))) {
            error("unmatched learning owner")
        })
        assertTrue(settings.withCurrentPaidWritingEntitlement(paid, afterMemory) {})
        assertTrue(settings.withCurrentPaidWritingEntitlement(paid) {}) // Original action-only API.
    }
}
