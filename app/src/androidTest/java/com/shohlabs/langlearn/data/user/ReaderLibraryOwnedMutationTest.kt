package com.shohlabs.langlearn.data.user

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.LearnerProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderLibraryOwnedMutationTest {
    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    @Test fun staleMountChangedRowAndOtherStoreCannotDeleteButExactCurrentRowCan() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val a = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java).build()
        val b = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java).build()
        try {
            val settings = SettingsRepository(MemoryStore())
            val default = LearnerProfile.DEFAULT_PROFILE_ID
            val row = ReaderDocumentEntity("same", "title", "txt", "synthetic", updatedAtMs = 1)
            val changed = row.copy(bodyText = "changed")
            a.readerDocuments().insert(row)
            b.readerDocuments().insert(row.copy(bodyText = "other learner"))
            val repo = UserDataRepository(a, settings) { id -> if (id == default) a else b }
            repo.switchProfile(default)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            val receipt = requireNotNull(repo.captureLearnOwnerReceipt(owner))
            assertEquals(listOf(row), repo.readerDocumentsOwned(receipt) { true })
            assertTrue(repo.readerDocumentMatchesOwned(receipt, row) { true })
            assertFalse(repo.readerDocumentMatchesOwned(receipt, row) { false })
            a.readerDocuments().insert(changed)
            assertEquals(UserDataRepository.EntryDetailMutationOutcome.Denied,
                repo.deleteReaderDocumentOwned(receipt, row) { true })
            assertEquals(changed, a.readerDocuments().get(row.id))
            repo.switchProfile("other")
            assertEquals(UserDataRepository.EntryDetailMutationOutcome.Denied,
                repo.deleteReaderDocumentOwned(receipt, changed) { true })
            assertEquals("other learner", b.readerDocuments().get(row.id)?.bodyText)
            repo.switchProfile(default)
            assertEquals(UserDataRepository.EntryDetailMutationOutcome.Denied,
                repo.deleteReaderDocumentOwned(receipt, changed) { true })
            val fresh = requireNotNull(repo.captureLearnOwnerReceipt(owner))
            assertEquals(UserDataRepository.EntryDetailMutationOutcome.Committed,
                repo.deleteReaderDocumentOwned(fresh, changed) { true })
            assertNull(a.readerDocuments().get(row.id))
            assertEquals("other learner", b.readerDocuments().get(row.id)?.bodyText)
        } finally {
            a.close()
            b.close()
        }
    }
}
