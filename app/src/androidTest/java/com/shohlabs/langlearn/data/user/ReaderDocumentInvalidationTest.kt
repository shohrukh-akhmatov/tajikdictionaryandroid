package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderDocumentInvalidationTest {
    private fun database(): UserDatabase =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java).build()

    private fun document(id: String, body: String) =
        ReaderDocumentEntity(id, "title", "txt", body, updatedAtMs = 1L)

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    @Test fun coldMountAndSameIdBodyChangeTriggerExactOwnedRead() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            user.switchProfile(owner.learner.profileId)
            val signals = Channel<ReaderDocumentInvalidation>(Channel.BUFFERED)
            val collector = launch { user.observeReaderDocumentInvalidations().filterNotNull().collect { signals.send(it) } }
            try {
                // No warmup DAO read: even the initial Reader mount can obtain a signal.
                val initial = withTimeout(5_000) { signals.receive() }
                assertTrue(db.isOpen)
                assertSame(user.currentLearnStoreWitness(), initial.storeWitness)
                val receipt = requireNotNull(user.captureLearnOwnerReceipt(owner))
                assertEquals(emptyList<ReaderDocumentEntity>(), user.readerDocumentsOwned(receipt) { true })
                val original = document("1", "original")
                db.readerDocuments().insert(original)
                val inserted = withTimeout(5_000) { signals.receive() }
                assertNotSame(initial, inserted)
                assertSame(initial.storeWitness, inserted.storeWitness)
                assertEquals(listOf(original), user.readerDocumentsOwned(receipt) { true })
                val modified = original.copy(bodyText = "changed")
                db.readerDocuments().insert(modified)
                val updated = withTimeout(5_000) { signals.receive() }
                assertNotSame(inserted, updated)
                assertEquals(listOf(modified), user.readerDocumentsOwned(receipt) { true })
                db.readerDocuments().deleteById(original.id)
                val deleted = withTimeout(5_000) { signals.receive() }
                assertNotSame(updated, deleted)
                assertEquals(emptyList<ReaderDocumentEntity>(), user.readerDocumentsOwned(receipt) { true })
            } finally { collector.cancelAndJoin(); signals.close() }
        } finally { db.close() }
    }

    @Test fun unrelatedTableDoesNotInvalidateAndNewCollectorSeesCurrentDocuments() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            user.switchProfile(owner.learner.profileId)
            val signals = Channel<ReaderDocumentInvalidation>(Channel.BUFFERED)
            val collector = launch { user.observeReaderDocumentInvalidations().filterNotNull().collect { signals.send(it) } }
            val initial = try {
                val before = withTimeout(5_000) { signals.receive() }
                db.favorites().upsert(FavoriteEntity(7L, "tg", "word", "fixture", 1L))
                assertNull(withTimeoutOrNull(500) { signals.receive() })
                before
            } finally { collector.cancelAndJoin(); signals.close() }
            val added = document("2", "saved while collector was stopped")
            db.readerDocuments().insert(added)
            val resumed = withTimeout(5_000) { user.observeReaderDocumentInvalidations().filterNotNull().first() }
            assertNotSame(initial, resumed)
            assertSame(initial.storeWitness, resumed.storeWitness)
            val receipt = requireNotNull(user.captureLearnOwnerReceipt(owner))
            assertEquals(listOf(added), user.readerDocumentsOwned(receipt) { true })
        } finally { db.close() }
    }

    @Test fun physicalStoreAbaCannotReadOldOwnerDocumentsUsingOldReceipt() = runBlocking {
        val first = database()
        val second = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            settings.updatePurchases(StudyPlan.PRO, false)
            val user = UserDataRepository(first, settings) { second }
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            user.switchProfile(owner.learner.profileId)
            val signals = Channel<ReaderDocumentInvalidation>(Channel.BUFFERED)
            val collector = launch { user.observeReaderDocumentInvalidations().filterNotNull().collect { signals.send(it) } }
            try {
                val original = withTimeout(5_000) { signals.receive() }
                val receipt = requireNotNull(user.captureLearnOwnerReceipt(owner))
                val child = requireNotNull(settings.addProfile("Child", "", "", ProfileKind.CHILD))
                user.switchProfile(child.id)
                val changed = withTimeout(5_000) { signals.receive() }
                assertNotSame(original.storeWitness, changed.storeWitness)
                assertSame(user.currentLearnStoreWitness(), changed.storeWitness)
                assertNull(user.readerDocumentsOwned(receipt) { true })
                settings.switchProfile(owner.learner.profileId)
                user.switchProfile(owner.learner.profileId)
                val returned = withTimeout(5_000) { signals.receive() }
                assertNotSame(original.storeWitness, returned.storeWitness)
                assertNotSame(changed.storeWitness, returned.storeWitness)
                assertSame(user.currentLearnStoreWitness(), returned.storeWitness)
                assertNull(user.readerDocumentsOwned(receipt) { true })
            } finally { collector.cancelAndJoin(); signals.close() }
        } finally { first.close(); second.close() }
    }
}
