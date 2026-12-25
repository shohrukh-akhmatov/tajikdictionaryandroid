package com.shohlabs.langlearn.ui.history

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.HistoryDao
import com.shohlabs.langlearn.data.user.HistoryEntity
import com.shohlabs.langlearn.data.user.UserDatabase
import com.shohlabs.langlearn.data.user.UserDataRepository
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryBoundedProjectionTest {
    private fun database() =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java).build()

    private fun history(id: Long, viewedAt: Long = 100L) =
        HistoryEntity(id, "en", "word-$id", "preview-$id", viewedAt)

    private fun favorite(id: Long) =
        FavoriteEntity(id, "en", "word-$id", "preview-$id", 1L)

    @Test fun boundedProjectionAndOverflowWitnessPreserveEveryStoredRow() = runBlocking {
        val db = database()
        try {
            db.withTransaction {
                for (id in 1L..220L) {
                    db.history().upsert(history(id))
                    db.favorites().upsert(favorite(id))
                }
                for (id in 1000L..2999L) db.favorites().upsert(favorite(id))
                // Exact identity remains in the projection for the UI's existing strict match.
                db.favorites().upsert(favorite(2L).copy(preview = "different sense"))
            }
            val recentMatches = db.favorites().getForRecentHistory()
            assertEquals((1L..200L).toList(), recentMatches.map { it.entryId })
            assertEquals("different sense", recentMatches.first { it.entryId == 2L }.preview)
            assertEquals(recentMatches, db.favorites().observeForRecentHistory().first())

            val admitted = db.history().getForAdmission()
            assertEquals(HistoryDao.MAX_HISTORY_ADMISSION_ROWS, admitted.size)
            assertNull(historySnapshot(admitted))
            // An oversized existing legacy history is held, not misrepresented or pruned.
            assertFalse(db.withTransaction {
                applyHistoryRemoval(db.history(), admitted.take(HistoryDao.MAX_HISTORY), all = true) { true }
            })
            assertEquals(220, db.history().getAll().size)
            assertEquals(2220, db.favorites().getAll().size)

            db.history().upsert(history(220L, viewedAt = 200L))
            val changed = db.favorites().observeForRecentHistory().first()
            assertEquals((1L..199L).toList() + 220L, changed.map { it.entryId })
            assertEquals(220, db.history().getAll().size)
            assertEquals(2220, db.favorites().getAll().size)
        } finally { db.close() }
    }

    @Test fun liveOwnedInvalidationObservesOverflowEvenWhenTop200DoesNotChange() = runBlocking {
        val db = database()
        try {
            db.withTransaction {
                for (id in 1L..200L) db.history().upsert(history(id))
            }
            val user = UserDataRepository(db)
            val arrivals = Channel<List<HistoryEntity>>(Channel.BUFFERED)
            val collector = launch { user.historyPaneRows.collect { arrivals.send(it) } }
            try {
                val original = withTimeout(5_000) { arrivals.receive() }
                assertEquals(200, original.size)
                db.history().upsert(history(201L, viewedAt = 50L))
                val overflow = withTimeout(5_000) { arrivals.receive() }
                assertEquals(201, overflow.size)
                assertEquals(original, overflow.take(200))
                assertNull(historySnapshot(overflow))
                db.history().delete(201L) // explicit fixture cleanup, not app pruning
                assertEquals(original, withTimeout(5_000) { arrivals.receive() })
            } finally {
                collector.cancelAndJoin()
                arrivals.close()
            }
        } finally { db.close() }
    }

    @Test fun normalHistoryAndEmptyHistoryWithoutLoadingUnrelatedFavorites() = runBlocking {
        val db = database()
        try {
            db.favorites().upsert(favorite(99L))
            assertTrue(db.favorites().observeForRecentHistory().first().isEmpty())
            assertTrue(db.history().getForAdmission().isEmpty())
            val first = history(1L)
            val second = history(2L)
            db.history().upsert(first)
            db.history().upsert(second)
            db.favorites().upsert(favorite(2L))
            assertEquals(listOf(first, second), historySnapshot(db.history().getForAdmission()))
            assertEquals(listOf(favorite(2L)), db.favorites().getForRecentHistory())

            assertTrue(db.withTransaction { applyHistoryRemoval(db.history(), listOf(first), all = false) { true } })
            assertEquals(listOf(second), db.history().getForAdmission())
            assertEquals(listOf(favorite(2L), favorite(99L)), db.favorites().getAll().sortedBy { it.entryId })
        } finally { db.close() }
    }
}
