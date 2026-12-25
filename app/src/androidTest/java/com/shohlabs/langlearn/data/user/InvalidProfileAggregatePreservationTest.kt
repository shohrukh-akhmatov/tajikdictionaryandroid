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
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InvalidProfileAggregatePreservationTest {
    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    @Test fun impossibleHistoricalTotalCannotReplaceCachedSummaryOrRepairRows() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            UserDatabase::class.java).build()
        try {
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val inputs = requireNotNull(settings.profileStatsInputs.first())
            val id = inputs.owner.learner.profileId
            user.switchProfile(id)
            val signal = withTimeout(5_000) { user.observeProfileStatsInvalidations().filterNotNull().first() }
            val prior = ProfileStatsSnapshot(id, totalXp = 17)
            assertTrue(settings.updateMountedProfileStats(inputs, prior))
            val invalid = DailyStatsEntity("2026-12-25", 1, 0, 2, 1, correctReviews = 3)
            db.dailyStats().upsert(invalid)
            val preserved = settings.profileStats.first()
            assertFalse(user.refreshMountedProfileStats(inputs, signal.storeWitness, LexiconStats.FALLBACK))
            assertEquals(preserved, settings.profileStats.first())
            assertEquals(invalid, db.dailyStats().get(invalid.dateKey))
            assertEquals(17, settings.profileStats.first()[id]?.totalXp)
        } finally { db.close() }
    }
}
