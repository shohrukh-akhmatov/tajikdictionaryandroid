package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.StudyPlan
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaidWritingSnapshotTest {
    private fun database() = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java).build()

    @Test fun actualPaidSnapshotAndGrammarCallbackRejectDowngradeAndPlanAba() = runBlocking {
        val db = database()
        try {
            db.flashcards().getAll()
            val settings = SettingsRepository(MemoryStore())
            settings.updatePurchases(StudyPlan.PRO, null)
            val user = UserDataRepository(db, initialSettings = settings)
            val paid = requireNotNull(settings.paidWritingEntitlement.first())
            user.switchProfile(paid.owner.learner.profileId)
            val receipt = requireNotNull(user.captureLearnOwnerReceipt(paid.owner))
            assertTrue(user.withCurrentPaidWritingOwnerReceipt(receipt, paid) {})
            var captured: WordGameLaunchSnapshot? = null
            assertTrue(user.withCurrentPaidWritingLaunchSnapshot(receipt, paid) { captured = it })
            val snapshot = requireNotNull(captured)
            var nav = 0
            assertTrue(user.withUnchangedPaidWritingSnapshot(snapshot, paid) { nav++ })
            settings.updatePurchases(StudyPlan.FREE, null)
            assertFalse(user.withCurrentPaidWritingOwnerReceipt(receipt, paid) { error("stale entitlement") })
            assertFalse(user.withCurrentPaidWritingLaunchSnapshot(receipt, paid) { error("stale snapshot") })
            assertFalse(user.withUnchangedPaidWritingSnapshot(snapshot, paid) { nav++ })
            settings.updatePurchases(StudyPlan.PRO, null)
            val successor = requireNotNull(settings.paidWritingEntitlement.first())
            assertNotEquals(paid, successor)
            assertFalse(user.withUnchangedPaidWritingSnapshot(snapshot, paid) { nav++ })
            assertEquals(1, nav)
            assertTrue(user.withCurrentPaidWritingLaunchSnapshot(receipt, successor) { assertNotNull(it) })
            assertTrue(db.dailyStats().getAll().isEmpty())
            assertTrue(db.errorEvents().getAll().isEmpty())
        } finally { db.close() }
    }

    @Test fun actualRoomReadMaySuspendWhileDowngradeCommitsButNeverPublishesOldPaidSnapshot() = runBlocking {
        val armed = AtomicBoolean(false)
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java)
            .setQueryCallback(object : RoomDatabase.QueryCallback {
                override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) {
                    if (sqlQuery.trim().equals("SELECT * FROM flashcards", ignoreCase = true) &&
                        armed.compareAndSet(true, false)
                    ) {
                        entered.complete(Unit)
                        check(release.await(10, TimeUnit.SECONDS))
                    }
                }
            }, Executor { it.run() }).build()
        try {
            db.flashcards().getAll()
            val settings = SettingsRepository(MemoryStore())
            settings.updatePurchases(StudyPlan.PRO, null)
            val user = UserDataRepository(db, initialSettings = settings)
            val paid = requireNotNull(settings.paidWritingEntitlement.first())
            user.switchProfile(paid.owner.learner.profileId)
            val receipt = requireNotNull(user.captureLearnOwnerReceipt(paid.owner))
            var captured: WordGameLaunchSnapshot? = null
            assertTrue(user.withCurrentPaidWritingLaunchSnapshot(receipt, paid) { captured = it })
            val expected = requireNotNull(captured)
            armed.set(true)
            var published = false
            val pending = async { user.withUnchangedPaidWritingSnapshot(expected, paid) { published = true } }
            try {
                withTimeout(5_000) { entered.await() }
                // This completes while Room is suspended only if the Settings
                // paid fence is NOT held across the DAO read.
                withTimeout(5_000) { settings.updatePurchases(StudyPlan.FREE, null) }
            } finally { release.countDown() }
            assertFalse(pending.await())
            assertFalse(published)
            assertTrue(db.dailyStats().getAll().isEmpty())
        } finally { release.countDown(); db.close() }
    }

    @Test fun paidReceiptDoesNotAuthorizeChangedLearningInputOrReplacedStore() = runBlocking {
        val db = database()
        try {
            db.flashcards().getAll()
            val settings = SettingsRepository(MemoryStore())
            settings.updatePurchases(StudyPlan.PRO, null)
            val user = UserDataRepository(db, initialSettings = settings)
            val paid = requireNotNull(settings.paidWritingEntitlement.first())
            user.switchProfile(paid.owner.learner.profileId)
            val receipt = requireNotNull(user.captureLearnOwnerReceipt(paid.owner))
            var captured: WordGameLaunchSnapshot? = null
            assertTrue(user.withCurrentPaidWritingLaunchSnapshot(receipt, paid) { captured = it })
            val first = requireNotNull(captured)
            settings.setDailyGoal(if (settings.dailyGoal.first() == 5) 10 else 5)
            assertFalse(user.withUnchangedPaidWritingSnapshot(first, paid) { error("changed input") })
            assertTrue(user.withCurrentPaidWritingLaunchSnapshot(receipt, paid) { captured = it })
            val second = requireNotNull(captured)
            settings.setStudyMode(DictionaryMode.TJ_RU)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            assertFalse(user.withUnchangedPaidWritingSnapshot(second, paid) { error("old mode epoch") })
            val successor = requireNotNull(settings.paidWritingEntitlement.first())
            user.switchProfile(successor.owner.learner.profileId)
            val freshReceipt = requireNotNull(user.captureLearnOwnerReceipt(successor.owner))
            assertTrue(user.withCurrentPaidWritingLaunchSnapshot(freshReceipt, successor) { captured = it })
            val third = requireNotNull(captured)
            user.deleteProfileData(null, LearnerProfile.DEFAULT_PROFILE_ID)
            assertFalse(user.withUnchangedPaidWritingSnapshot(third, successor) { error("cleared store") })
            assertFalse(user.withCurrentPaidWritingOwnerReceipt(freshReceipt, successor) { error("stale store") })
        } finally { db.close() }
    }

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }
}
