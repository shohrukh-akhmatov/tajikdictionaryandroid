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
class WordGameSourceInvalidationTest {
    private fun database(): UserDatabase =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java).build()

    private fun card(id: Long) =
        FlashcardEntity(id, "tg", "word-$id", "fixture", 0, 0, 2.5, id)

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    @Test fun coldMountedStoreEmitsAndSamePrimaryKeyChangesRefreshExactSnapshot() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            user.switchProfile(owner.learner.profileId)
            // No warmup DAO read: the Room tracker must enable the original cold-start path.
            val signals = Channel<WordGameSourceInvalidation>(Channel.BUFFERED)
            val collector = launch { user.observeWordGameSourceInvalidations(true).filterNotNull().collect { signals.send(it) } }
            try {
                val initial = withTimeout(5_000) { signals.receive() }
                assertTrue(db.isOpen)
                assertSame(user.currentLearnStoreWitness(), initial.storeWitness)
                val receipt = requireNotNull(user.captureLearnOwnerReceipt(owner))
                assertTrue(requireNotNull(user.readWordGameLaunchSnapshot(receipt, true)).rows.flashcards.isEmpty())
                db.flashcards().upsert(card(7L))
                val inserted = withTimeout(5_000) { signals.receive() }
                assertNotSame(initial, inserted)
                assertSame(initial.storeWitness, inserted.storeWitness)
                db.flashcards().upsert(card(7L).copy(repetitions = 2))
                val updated = withTimeout(5_000) { signals.receive() }
                assertNotSame(inserted, updated)
                val snapshot = requireNotNull(user.readWordGameLaunchSnapshot(receipt, true))
                assertEquals(listOf(card(7L).copy(repetitions = 2)), snapshot.rows.flashcards)
                val day = DailyStatsEntity("2026-12-25", 1, 1, 0, 1)
                db.dailyStats().upsert(day)
                val logAdded = withTimeout(5_000) { signals.receive() }
                assertNotSame(updated, logAdded)
                db.dailyStats().upsert(day.copy(wordsReviewed = 2))
                val logUpdated = withTimeout(5_000) { signals.receive() }
                assertNotSame(logAdded, logUpdated)
                assertEquals(listOf(day.copy(wordsReviewed = 2)), requireNotNull(user.readWordGameLaunchSnapshot(receipt, true)).rows.dailyStats)
            } finally { collector.cancelAndJoin(); signals.close() }
        } finally { db.close() }
    }

    @Test fun favoritesAreOptionalAndResubscriptionHasAFreshInitialSignal() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            user.switchProfile(owner.learner.profileId)
            val all = Channel<WordGameSourceInvalidation>(Channel.BUFFERED)
            val studyOnly = Channel<WordGameSourceInvalidation>(Channel.BUFFERED)
            val a = launch { user.observeWordGameSourceInvalidations(true).filterNotNull().collect { all.send(it) } }
            val b = launch { user.observeWordGameSourceInvalidations(false).filterNotNull().collect { studyOnly.send(it) } }
            val before = try {
                val withSaved = withTimeout(5_000) { all.receive() }
                val withoutSaved = withTimeout(5_000) { studyOnly.receive() }
                val favorite = FavoriteEntity(7L, "tg", "word-7", "fixture", 1L)
                db.favorites().upsert(favorite)
                val changed = withTimeout(5_000) { all.receive() }
                assertNotSame(withSaved, changed)
                // Same tracked database event has reached the included collector;
                // the excluded favorites table must not wake the study-only collector.
                assertNull(withTimeoutOrNull(500) { studyOnly.receive() })
                val receipt = requireNotNull(user.captureLearnOwnerReceipt(owner))
                assertEquals(listOf(favorite), requireNotNull(user.readWordGameLaunchSnapshot(receipt, true)).rows.savedFavorites)
                assertNull(requireNotNull(user.readWordGameLaunchSnapshot(receipt, false)).rows.savedFavorites)
                withoutSaved
            } finally { a.cancelAndJoin(); b.cancelAndJoin(); all.close(); studyOnly.close() }

            // A stopped screen may miss events. A new collector cannot reuse an old signal.
            db.flashcards().upsert(card(9L))
            val resumed = withTimeout(5_000) { user.observeWordGameSourceInvalidations(false).filterNotNull().first() }
            assertNotSame(before, resumed)
            assertSame(before.storeWitness, resumed.storeWitness)
            assertEquals(listOf(card(9L)), requireNotNull(user.readWordGameLaunchSnapshot(
                requireNotNull(user.captureLearnOwnerReceipt(owner)), false)).rows.flashcards)
        } finally { db.close() }
    }

    @Test fun learnerStoreAbaRetiresOldSignalAndOriginalReceipt() = runBlocking {
        val first = database()
        val second = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            settings.updatePurchases(StudyPlan.PRO, false)
            val user = UserDataRepository(first, settings) { second }
            val guest = requireNotNull(settings.generalLearningOwnership.first())
            user.switchProfile(guest.learner.profileId)
            val signals = Channel<WordGameSourceInvalidation>(Channel.BUFFERED)
            val collector = launch { user.observeWordGameSourceInvalidations(false).filterNotNull().collect { signals.send(it) } }
            try {
                val original = withTimeout(5_000) { signals.receive() }
                val receipt = requireNotNull(user.captureLearnOwnerReceipt(guest))
                val child = requireNotNull(settings.addProfile("Child", "", "", ProfileKind.CHILD))
                user.switchProfile(child.id)
                val changed = withTimeout(5_000) { signals.receive() }
                assertNotSame(original.storeWitness, changed.storeWitness)
                assertSame(user.currentLearnStoreWitness(), changed.storeWitness)
                assertNull(user.readWordGameLaunchSnapshot(receipt, false))
                settings.switchProfile(guest.learner.profileId)
                user.switchProfile(guest.learner.profileId)
                val returned = withTimeout(5_000) { signals.receive() }
                assertNotSame(original.storeWitness, returned.storeWitness)
                assertNotSame(changed.storeWitness, returned.storeWitness)
                assertSame(user.currentLearnStoreWitness(), returned.storeWitness)
                assertNull(user.readWordGameLaunchSnapshot(receipt, false))
            } finally { collector.cancelAndJoin(); signals.close() }
        } finally { first.close(); second.close() }
    }
}
