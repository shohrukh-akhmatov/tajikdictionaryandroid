package com.shohlabs.langlearn.ui.history

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.HistoryEntity
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.UserDatabase
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OwnedHistoryRemovalTest {
    private fun database() =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java).build()

    private fun row(id: Long, count: Int = 1, viewedAt: Long = 100L) =
        HistoryEntity(id, "en", "synthetic", "fixture", viewedAt, count)

    private suspend fun mount(user: UserDataRepository, settings: SettingsRepository): LearnOwnerReceipt {
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        user.switchProfile(owner.learner.profileId)
        return requireNotNull(user.captureLearnOwnerReceipt(owner))
    }

    @Test fun oneExactDeletePreservesOtherRowAndConfirmsCommit() = runBlocking {
        val db = database()
        try {
            val first = row(1L); val second = row(2L)
            db.history().upsert(first); db.history().upsert(second)
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            assertEquals(HistoryRemovalOutcome.CONFIRMED,
                removeOwnedHistory(user, receipt, listOf(first), false) { true })
            assertNull(db.history().get(first.entryId))
            assertEquals(listOf(second), db.history().getAll())
        } finally { db.close() }
    }

    @Test fun changedSameIdAndStaleClearSnapshotCannotDeleteLaterRows() = runBlocking {
        val db = database()
        try {
            val old = row(1L)
            db.history().upsert(old)
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val changed = old.copy(lookupCount = 2, viewedAt = 200L)
            db.history().upsert(changed)
            assertEquals(HistoryRemovalOutcome.UNAVAILABLE,
                removeOwnedHistory(user, receipt, listOf(old), false) { true })
            assertEquals(changed, db.history().get(old.entryId))
            val second = row(2L)
            db.history().upsert(second)
            assertEquals(HistoryRemovalOutcome.UNAVAILABLE,
                removeOwnedHistory(user, receipt, listOf(changed), true) { true })
            assertEquals(listOf(changed, second), historySnapshot(db.history().getAll()))
            assertEquals(HistoryRemovalOutcome.CONFIRMED,
                removeOwnedHistory(user, receipt, listOf(second, changed), true) { true })
            assertTrue(db.history().getAll().isEmpty())
        } finally { db.close() }
    }

    @Test fun staleRenderedVisitAndStudyModeAbaCannotDelete() = runBlocking {
        val db = database()
        try {
            val old = row(7L)
            db.history().upsert(old)
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            assertEquals(HistoryRemovalOutcome.UNAVAILABLE,
                removeOwnedHistory(user, receipt, listOf(old), false) { false })
            settings.setStudyMode(DictionaryMode.TJ_RU)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            assertEquals(HistoryRemovalOutcome.UNAVAILABLE,
                removeOwnedHistory(user, receipt, listOf(old), false) { true })
            assertEquals(old, db.history().get(old.entryId))
        } finally { db.close() }
    }

    @Test fun revocationDuringDeleteRollsBackAndLostAckNeverConfirms() = runBlocking {
        val db = database()
        try {
            val old = row(8L)
            db.history().upsert(old)
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            var count = 0
            assertEquals(HistoryRemovalOutcome.UNCONFIRMED,
                removeOwnedHistory(user, receipt, listOf(old), false) { ++count < 4 })
            assertEquals(old, db.history().get(old.entryId)) // actual transaction rollback
            count = 0
            assertEquals(HistoryRemovalOutcome.UNCONFIRMED,
                removeOwnedHistory(user, receipt, listOf(old), false) { ++count < 6 })
            assertNull(db.history().get(old.entryId)) // committed, but acknowledgement lost
        } finally { db.close() }
    }

    @Test fun invalidDuplicateOrOversizedSnapshotsCannotBecomeClearAuthority() {
        assertNull(historySnapshot(listOf(row(1L), row(1L))))
        assertNull(historySnapshot(listOf(row(0L))))
        assertNull(historySnapshot((1L..201L).map { row(it) }))
        assertFalse(historySnapshot(listOf(row(1L), row(2L))).isNullOrEmpty())
    }

    @Test fun accountlessMountedOwnerAdmitsCurrentVisitAndRetirementDenies() = runBlocking {
        val db = database()
        try {
            db.history().upsert(row(21L))
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            // The genuine initial local profile need not have a registry entry.
            assertFalse(receipt.settingsOwner.registered)
            val frame = settings.practicePresentation.value
            val witness = requireNotNull(user.currentLearnStoreWitness())
            val visit = HistoryPaneVisit(receipt.settingsOwner, frame, witness, user) { owner, renderedFrame ->
                owner == receipt.settingsOwner && renderedFrame === frame
            }
            visit.receipt = receipt
            val ticket = Any()
            visit.install(ticket)
            assertTrue(visit.current(ticket))
            visit.retire()
            assertFalse(visit.current(ticket))
            assertEquals(HistoryRemovalOutcome.UNAVAILABLE,
                removeOwnedHistory(user, receipt, listOf(row(21L)), false) { visit.current(ticket) })
            assertEquals(row(21L), db.history().get(21L))
        } finally { db.close() }
    }

    @Test fun physicalSameIdClearAndAttachmentReplacementRetireOldVisit() = runBlocking {
        val db = database()
        try {
            val old = row(22L)
            db.history().upsert(old)
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val frame = settings.practicePresentation.value
            val witness = requireNotNull(user.currentLearnStoreWitness())
            val visit = HistoryPaneVisit(receipt.settingsOwner, frame, witness, user) { owner, renderedFrame ->
                owner == receipt.settingsOwner && renderedFrame === frame
            }
            visit.receipt = receipt
            val ticket = Any()
            visit.install(ticket)
            assertTrue(visit.current(ticket))
            user.deleteProfileData(null, LearnerProfile.DEFAULT_PROFILE_ID)
            // Even the same numeric row and fields in the replacement activation
            // cannot be removed by the old physical store receipt.
            db.history().upsert(old)
            assertFalse(visit.current(ticket))
            assertEquals(HistoryRemovalOutcome.UNAVAILABLE,
                removeOwnedHistory(user, receipt, listOf(old), false) { visit.current(ticket) })
            assertEquals(old, db.history().get(old.entryId))
            val next = mount(user, settings)
            val nextFrame = settings.practicePresentation.value
            val nextVisit = HistoryPaneVisit(next.settingsOwner, nextFrame,
                requireNotNull(user.currentLearnStoreWitness()), user) { owner, renderedFrame ->
                owner == next.settingsOwner && renderedFrame === nextFrame
            }
            nextVisit.receipt = next
            val nextTicket = Any()
            nextVisit.install(nextTicket)
            assertTrue(nextVisit.current(nextTicket))
            user.attachSettings(SettingsRepository(MemoryStore()))
            assertFalse(next.settingsAttachment.isCurrent.value)
            assertFalse(nextVisit.current(nextTicket))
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
