package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.LexiconStats
import com.shohlabs.langlearn.domain.model.StudyPlan
import com.shohlabs.langlearn.domain.model.WeeklyChallengeEngine
import java.time.LocalDate
import java.util.Date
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileStatsInvalidationTest {
    private fun database(): UserDatabase =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java).build()

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    @Test fun coldMountAndSameIdChangesRefreshExactSummaryWithoutAmbientRows() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val inputs = requireNotNull(settings.profileStatsInputs.first())
            val profile = inputs.owner.learner.profileId
            user.switchProfile(profile)
            val signals = Channel<ProfileStatsInvalidation>(Channel.BUFFERED)
            val collector = launch { user.observeProfileStatsInvalidations().filterNotNull().collect { signals.send(it) } }
            try {
                suspend fun refresh(signal: ProfileStatsInvalidation) {
                    assertTrue(user.refreshMountedProfileStats(inputs, signal.storeWitness, LexiconStats.FALLBACK))
                }
                val initial = withTimeout(5_000) { signals.receive() }
                assertTrue(db.isOpen)
                assertSame(user.currentLearnStoreWitness(), initial.storeWitness)
                refresh(initial)
                assertEquals(0, settings.profileStats.first()[profile]?.totalXp)
                val card = FlashcardEntity(7L, "tg", "word", "fixture", 0, 0, 2.5, 1L)
                db.flashcards().upsert(card)
                val cardInserted = withTimeout(5_000) { signals.receive() }
                assertNotSame(initial, cardInserted)
                refresh(cardInserted)
                db.flashcards().upsert(card.copy(masteryStage = 4))
                val cardUpdated = withTimeout(5_000) { signals.receive() }
                assertNotSame(cardInserted, cardUpdated)
                refresh(cardUpdated)
                assertEquals(1, settings.profileStats.first()[profile]?.masteredCount)
                val log = DailyStatsEntity(LocalDate.now().toString(), 1, 1, 23, 1)
                db.dailyStats().upsert(log)
                val logInserted = withTimeout(5_000) { signals.receive() }
                refresh(logInserted)
                assertEquals(23, settings.profileStats.first()[profile]?.totalXp)
                db.dailyStats().upsert(log.copy(xpEarned = 27))
                val logUpdated = withTimeout(5_000) { signals.receive() }
                assertNotSame(logInserted, logUpdated)
                refresh(logUpdated)
                assertEquals(27, settings.profileStats.first()[profile]?.totalXp)
                val week = WeeklyChallengeEngine.weekForLocalDate(Date())
                val weekly = WeeklyChallengeEntity(week.key, 5, 80, 1, 1, 12, 1L)
                db.weeklyChallenges().upsert(weekly)
                val weeklyInserted = withTimeout(5_000) { signals.receive() }
                refresh(weeklyInserted)
                assertEquals(5, settings.profileStats.first()[profile]?.weeklyScore)
                db.weeklyChallenges().upsert(weekly.copy(bestScore = 9))
                val weeklyUpdated = withTimeout(5_000) { signals.receive() }
                assertNotSame(weeklyInserted, weeklyUpdated)
                refresh(weeklyUpdated)
                assertEquals(9, settings.profileStats.first()[profile]?.weeklyScore)
                db.favorites().upsert(FavoriteEntity(7L, "tg", "word", "fixture", 1L))
                assertNull(withTimeoutOrNull(500) { signals.receive() })
            } finally { collector.cancelAndJoin(); signals.close() }
        } finally { db.close() }
    }

    @Test fun staleMountedSignalCannotRefreshSummaryAfterProfileAba() = runBlocking {
        val first = database()
        val second = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            settings.updatePurchases(StudyPlan.PRO, false)
            val user = UserDataRepository(first, settings) { second }
            val a = requireNotNull(settings.profileStatsInputs.first())
            user.switchProfile(a.owner.learner.profileId)
            val signals = Channel<ProfileStatsInvalidation>(Channel.BUFFERED)
            val collector = launch { user.observeProfileStatsInvalidations().filterNotNull().collect { signals.send(it) } }
            try {
                val initial = withTimeout(5_000) { signals.receive() }
                assertTrue(user.refreshMountedProfileStats(a, initial.storeWitness, LexiconStats.FALLBACK))
                val child = requireNotNull(settings.addProfile("Other", "", ""))
                user.switchProfile(child.id)
                val changed = withTimeout(5_000) { signals.receive() }
                assertNotSame(initial.storeWitness, changed.storeWitness)
                assertFalse(user.refreshMountedProfileStats(a, initial.storeWitness, LexiconStats.FALLBACK))
                val b = requireNotNull(settings.profileStatsInputs.first())
                assertTrue(user.refreshMountedProfileStats(b, changed.storeWitness, LexiconStats.FALLBACK))
                settings.switchProfile(a.owner.learner.profileId)
                user.switchProfile(a.owner.learner.profileId)
                val returned = withTimeout(5_000) { signals.receive() }
                assertNotSame(initial.storeWitness, returned.storeWitness)
                val current = requireNotNull(settings.profileStatsInputs.first())
                assertFalse(user.refreshMountedProfileStats(a, returned.storeWitness, LexiconStats.FALLBACK))
                assertFalse(user.refreshMountedProfileStats(current, initial.storeWitness, LexiconStats.FALLBACK))
                assertTrue(user.refreshMountedProfileStats(current, returned.storeWitness, LexiconStats.FALLBACK))
            } finally { collector.cancelAndJoin(); signals.close() }
        } finally { first.close(); second.close() }
    }
}
