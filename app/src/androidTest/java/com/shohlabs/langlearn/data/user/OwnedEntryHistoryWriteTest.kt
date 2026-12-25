package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.dictionary.DictionaryDatabase
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OwnedEntryHistoryWriteTest {
    private fun database() =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java).build()

    private fun newDictionary() =
        DictionaryRepository(DictionaryDatabase(ApplicationProvider.getApplicationContext<Context>()))

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    private data class Mounted(
        val receipt: LearnOwnerReceipt,
        val origin: DictionaryStudyOrigin,
        val frame: PracticePresentation,
    )

    private suspend fun mount(user: UserDataRepository, settings: SettingsRepository): Mounted {
        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        user.switchProfile(origin.owner.learner.profileId)
        return Mounted(requireNotNull(user.captureLearnOwnerReceipt(origin.owner)), origin, settings.practicePresentation.value)
    }

    private suspend fun write(
        user: UserDataRepository,
        mounted: Mounted,
        dictionary: DictionaryRepository,
        entryId: Long = 7L,
        preview: String = "проверка",
        admit: () -> Boolean = { true },
    ): Boolean = user.recordViewOwned(
        mounted.receipt, mounted.origin, mounted.frame, dictionary, entryId, Language.TAJIK,
        "санҷиш", preview, admit,
    )

    @Test fun validCrossModeViewIncrementsExactSnapshotAndPreservesOtherRows() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            settings.setMode(DictionaryMode.TJ_RU)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            val user = UserDataRepository(db, initialSettings = settings)
            val dictionary = newDictionary()
            user.attachDictionary(dictionary)
            db.history().getAll() // Open only the synthetic Room fixture, not the dictionary asset.
            val mounted = mount(user, settings)
            assertNotEquals(mounted.origin.dictionaryMode, mounted.origin.owner.mode)
            val favorite = FavoriteEntity(7L, "tg", "санҷиш", "saved preview", 1L)
            db.favorites().upsert(favorite)
            assertTrue(write(user, mounted, dictionary))
            assertTrue(write(user, mounted, dictionary))
            val history = requireNotNull(db.history().get(7L))
            assertEquals(2, history.lookupCount)
            assertEquals("проверка", history.preview)
            assertEquals(favorite, db.favorites().get(7L))
            assertTrue(db.flashcards().getAll().isEmpty())
            // Old numeric identity cannot silently become a different historical sense.
            assertFalse(write(user, mounted, dictionary, preview = "different"))
            assertEquals(history, db.history().get(7L))
        } finally { db.close() }
    }

    @Test fun staleDictionaryAbaUnknownOriginWrongDictionaryAndRetiredRouteDenied() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val dictionary = newDictionary()
            user.attachDictionary(dictionary)
            db.history().getAll()
            val origin = mount(user, settings)
            assertFalse(write(user, origin.copy(origin = origin.origin.copy(dictionaryModeEpoch = "unverified")), dictionary))
            assertFalse(write(user, origin, newDictionary()))
            assertFalse(write(user, origin, dictionary, admit = { false }))
            settings.setMode(DictionaryMode.TJ_EN)
            settings.setMode(origin.origin.dictionaryMode)
            assertFalse(write(user, origin, dictionary))
            assertTrue(db.history().getAll().isEmpty())
            val current = mount(user, settings)
            assertTrue(write(user, current, dictionary))
            val existing = requireNotNull(db.history().get(7L))
            // Retire the route after the DAO writes, before final admission/readback.
            var checks = 0
            assertFalse(write(user, current, dictionary, admit = { ++checks < 5 }))
            assertEquals(existing, db.history().get(7L))
        } finally { db.close() }
    }

    @Test fun delayedOldLearnerViewCannotWriteAfterSwitchOrReturn() = runBlocking {
        val first = database()
        val second = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            settings.updatePurchases(StudyPlan.PRO, false)
            val user = UserDataRepository(first, settings) { second }
            val dictionary = newDictionary()
            user.attachDictionary(dictionary)
            first.history().getAll()
            val original = mount(user, settings)
            val child = requireNotNull(settings.addProfile("Child", "", "", ProfileKind.CHILD))
            user.switchProfile(child.id)
            second.history().getAll()
            assertFalse(write(user, original, dictionary))
            assertTrue(second.history().getAll().isEmpty())
            settings.switchProfile(original.origin.owner.learner.profileId)
            user.switchProfile(original.origin.owner.learner.profileId)
            assertFalse(write(user, original, dictionary))
            assertTrue(first.history().getAll().isEmpty())
            assertTrue(second.history().getAll().isEmpty())
        } finally { first.close(); second.close() }
    }

    @Test fun existingRecentCapIsKeptButOversizedLegacyRowsAreNotPruned() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val dictionary = newDictionary()
            user.attachDictionary(dictionary)
            db.withTransaction {
                for (id in 1L..200L) db.history().upsert(HistoryEntity(id, "tg", "old-$id", "", 1L))
            }
            val mounted = mount(user, settings)
            assertTrue(write(user, mounted, dictionary, entryId = 999L))
            assertEquals(200, db.history().getAll().size)
            assertEquals(1, requireNotNull(db.history().get(999L)).lookupCount)
            db.history().upsert(HistoryEntity(1000L, "tg", "legacy extra", "", 2L))
            val old = db.history().getAll().sortedBy { it.entryId }
            assertEquals(201, old.size)
            assertFalse(write(user, mounted, dictionary, entryId = 1001L))
            assertNull(db.history().get(1001L))
            assertEquals(old, db.history().getAll().sortedBy { it.entryId })
        } finally { db.close() }
    }
}
