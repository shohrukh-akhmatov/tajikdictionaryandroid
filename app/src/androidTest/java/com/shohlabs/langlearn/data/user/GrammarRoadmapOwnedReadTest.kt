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
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GrammarRoadmapOwnedReadTest {
    private fun database(): UserDatabase =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java).build()

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    private fun attempt(id: String, scope: String, target: String, score: Int, passed: Boolean,
                        correct: Int = score, total: Int = 100) =
        GrammarTestAttemptEntity(id = id, scope = scope, targetId = target, scorePct = score,
            correctCount = correct, totalCount = total, passed = passed, createdAtMs = 1L)

    @Test fun coldMountReadsOnlyExactProjectionAndTracksSameIdChanges() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            user.switchProfile(owner.learner.profileId)
            val signals = Channel<GrammarRoadmapInvalidation>(Channel.BUFFERED)
            val collector = launch { user.observeGrammarRoadmapInvalidations().filterNotNull().collect { signals.send(it) } }
            try {
                val initial = withTimeout(5_000) { signals.receive() }
                assertSame(user.currentLearnStoreWitness(), initial.storeWitness)
                val receipt = requireNotNull(user.captureLearnOwnerReceipt(owner))
                val empty = requireNotNull(user.readGrammarRoadmapSnapshot(receipt))
                assertSame(receipt, empty.receipt)
                assertTrue(empty.progress.isEmpty())
                assertTrue(empty.passedLevels.isEmpty())

                val legacy = GrammarTopicProgressEntity("topic", "unit", "A1",
                    testedOut = true, passed = true, bestScorePct = 100, nextReviewAtMs = 50L)
                db.grammarTopicProgress().upsert(legacy)
                val inserted = withTimeout(5_000) { signals.receive() }
                assertSame(initial.storeWitness, inserted.storeWitness)
                val corrected = requireNotNull(user.readGrammarRoadmapSnapshot(receipt)).progress.single()
                assertFalse(corrected.passed)
                assertEquals(0, corrected.bestScorePct)
                assertEquals(0L, corrected.nextReviewAtMs)

                db.grammarTestAttempts().upsert(attempt("topic-test", "topic", "topic", 80, true))
                val passedSignal = withTimeout(5_000) { signals.receive() }
                assertNotSame(inserted, passedSignal)
                val earned = requireNotNull(user.readGrammarRoadmapSnapshot(receipt)).progress.single()
                assertTrue(earned.passed)
                assertEquals(80, earned.bestScorePct)
                assertEquals(50L, earned.nextReviewAtMs)

                db.grammarTestAttempts().upsert(attempt("topic-test", "topic", "topic", 25, false))
                withTimeout(5_000) { signals.receive() }
                val updated = requireNotNull(user.readGrammarRoadmapSnapshot(receipt)).progress.single()
                assertFalse(updated.passed)
                assertEquals(25, updated.bestScorePct)
                assertEquals(0L, updated.nextReviewAtMs)
                assertEquals(legacy, db.grammarTopicProgress().get("topic")) // Projection never repairs persisted rows.

                db.grammarTestAttempts().upsert(attempt("level", "level", "A1", 90, true))
                withTimeout(5_000) { signals.receive() }
                assertEquals(setOf("A1"), requireNotNull(user.readGrammarRoadmapSnapshot(receipt)).passedLevels)
                db.grammarTestAttempts().upsert(attempt("invalid", "level", "B1", 100, true, 0, 0))
                withTimeout(5_000) { signals.receive() }
                assertEquals(setOf("A1"), requireNotNull(user.readGrammarRoadmapSnapshot(receipt)).passedLevels)
                db.grammarTestAttempts().upsert(attempt("duplicate", "level", "A1", 95, true))
                withTimeout(5_000) { signals.receive() }
                assertEquals(setOf("A1"), requireNotNull(user.readGrammarRoadmapSnapshot(receipt)).passedLevels)
                db.favorites().upsert(FavoriteEntity(7L, "tg", "word", "fixture", 1L))
                assertNull(withTimeoutOrNull(500) { signals.receive() })
            } finally { collector.cancelAndJoin(); signals.close() }
        } finally { db.close() }
    }

    @Test fun oldReceiptCannotReadAnotherLearnerOrSameIdReturn() = runBlocking {
        val first = database()
        val second = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            settings.updatePurchases(StudyPlan.PRO, false)
            val user = UserDataRepository(first, settings) { second }
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            user.switchProfile(owner.learner.profileId)
            val initial = withTimeout(5_000) { user.observeGrammarRoadmapInvalidations().filterNotNull().first() }
            val receipt = requireNotNull(user.captureLearnOwnerReceipt(owner))
            first.grammarTopicProgress().upsert(GrammarTopicProgressEntity("one", "unit", "A0"))
            assertEquals("one", requireNotNull(user.readGrammarRoadmapSnapshot(receipt)).progress.single().topicId)

            val other = requireNotNull(settings.addProfile("Other", "", "", ProfileKind.CHILD))
            user.switchProfile(other.id)
            val changed = withTimeout(5_000) { user.observeGrammarRoadmapInvalidations().filterNotNull().first() }
            assertNotSame(initial.storeWitness, changed.storeWitness)
            assertNull(user.readGrammarRoadmapSnapshot(receipt))

            settings.switchProfile(owner.learner.profileId)
            user.switchProfile(owner.learner.profileId)
            val returned = withTimeout(5_000) { user.observeGrammarRoadmapInvalidations().filterNotNull().first() }
            assertNotSame(initial.storeWitness, returned.storeWitness)
            assertNull(user.readGrammarRoadmapSnapshot(receipt))
            val newOwner = requireNotNull(settings.generalLearningOwnership.first())
            val newReceipt = requireNotNull(user.captureLearnOwnerReceipt(newOwner))
            assertEquals("one", requireNotNull(user.readGrammarRoadmapSnapshot(newReceipt)).progress.single().topicId)
        } finally { first.close(); second.close() }
    }
}
