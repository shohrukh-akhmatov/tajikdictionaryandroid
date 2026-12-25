package com.shohlabs.langlearn.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordGameBenefitAdmissionTest {
    private val day = LocalDate.of(2026, 12, 21)
    private val stamp = 10_000L
    private fun receipt(owner: String, date: LocalDate, id: Long, at: Long, unaided: Boolean = true) =
        QualifiedPracticeReceipt("wg_${date}_${id}_${if (unaided) 1 else 0}",
            QualifiedPracticeActivity.WORD_GAME, owner, id, unaided, at, date.toString(),
            QualifiedPracticeReceipt.isoWeekKeyOf(date))

    private fun capped(date: LocalDate, at: Long): PracticeMilestones =
        (1L..50L).fold(PracticeMilestones.empty(date, 5)) { state, id ->
            state.record(date, at + id, id, true, 5)
        }

    @Test fun formerAdmissionFillsJournalWhileNewNoOpDoesNotAndNextDayCanApply() {
        val prior = capped(day, stamp)
        val original = PendingPracticeReceiptJournal("guest")
        var legacy = original
        for (id in 51L..114L) {
            val r = receipt("guest", day, id, stamp + id)
            assertTrue(original.skipsNewWordGameBenefit(r, prior, 5, day, r.completedAtEpochMs))
            legacy = legacy.admit(r).journal
            val (after, retained) = legacy.replayOnto(prior, 5, true, day, r.completedAtEpochMs)
            assertEquals(prior, after)
            assertEquals(legacy, retained)
        }
        val tomorrow = day.plusDays(1)
        val next = receipt("guest", tomorrow, 1L, stamp + PracticeMilestones.DAY_MS)
        assertEquals(PendingPracticeAdmission.FULL, legacy.admit(next).disposition)
        assertFalse(original.skipsNewWordGameBenefit(next, prior, 5, tomorrow, next.completedAtEpochMs))
        val admitted = original.admit(next)
        assertEquals(PendingPracticeAdmission.ADDED, admitted.disposition)
        val (projected, retained) = admitted.journal.replayOnto(prior, 5, true, tomorrow, next.completedAtEpochMs)
        assertEquals(tomorrow, projected.day)
        assertEquals(setOf(1L), projected.items)
        assertTrue(retained.pending.isEmpty())
    }

    @Test fun onlyNewValidCurrentDayNoBenefitIsSkippable() {
        val prior = PracticeMilestones.empty(day, 5).record(day, stamp, 1, false, 5)
        val duplicate = receipt("guest", day, 1, stamp + 1)
        val journal = PendingPracticeReceiptJournal("guest")
        assertTrue(journal.skipsNewWordGameBenefit(duplicate, prior, 5, day, stamp + 1))
        assertFalse(journal.skipsNewWordGameBenefit(duplicate.copy(itemId = 2), prior, 5, day, stamp + 1))
        assertFalse(journal.skipsNewWordGameBenefit(duplicate.copy(ownerId = "another"), prior, 5, day, stamp + 1))
        assertFalse(journal.skipsNewWordGameBenefit(duplicate.copy(verifiedDurable = false), prior, 5, day, stamp + 1))
        assertFalse(journal.skipsNewWordGameBenefit(duplicate.copy(activityKind = QualifiedPracticeActivity.GRAMMAR), prior, 5, day, stamp + 1))
        assertFalse(journal.skipsNewWordGameBenefit(duplicate.copy(completedAtEpochMs = stamp - 1), prior, 5, day, stamp - 1))
        assertFalse(journal.skipsNewWordGameBenefit(duplicate, prior, 5, day, stamp + 2))
        assertFalse(journal.skipsNewWordGameBenefit(duplicate, prior, 0, day, stamp + 1))
        assertFalse(journal.enqueue(duplicate).skipsNewWordGameBenefit(duplicate, prior, 5, day, stamp + 1))
    }

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    private fun pendingKey(owner: PracticeOwnership) = stringPreferencesKey(
        "practice_milestones_pending_v1_${owner.kind.name}_${owner.createdAtMs}_${owner.learner.profileId}",
    )
    private fun milestoneKey(owner: PracticeOwnership) = stringPreferencesKey(
        "practice_milestones_v1_${owner.kind.name}_${owner.createdAtMs}_${owner.learner.profileId}",
    )

    @Test fun settingsCapAndDuplicateNeverAlterAlreadyUnresolvedBytesOrClaimSuccess() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val now = System.currentTimeMillis()
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
        val unresolved = receipt(owner.learner.profileId, today.minusDays(1), 500L, now - PracticeMilestones.DAY_MS)
        val pending = PendingPracticeReceiptJournal(owner.learner.profileId, listOf(unresolved)).encode()
        val prior = capped(today, now - 1000L).encode()
        store.edit { it[pendingKey(owner)] = pending; it[milestoneKey(owner)] = prior }
        for (id in 51L..116L) {
            assertEquals(PracticeJournalWrite.HELD, settings.recordCompletedItem(owner, null, id, true, today.toString()) { true })
        }
        assertEquals(PracticeJournalWrite.HELD, settings.recordCompletedItem(owner, null, 1L, false, today.toString()) { true })
        assertEquals(prior, store.data.first()[milestoneKey(owner)])
        assertEquals(pending, store.data.first()[pendingKey(owner)])
        // A stale route cannot use this no-op to claim confirmed success.
        assertEquals(PracticeJournalWrite.HELD, settings.recordCompletedItem(owner, null, 1L, false, today.toString()) { false })
        assertEquals(pending, store.data.first()[pendingKey(owner)])
    }

    @Test fun settingsFreshDayAppliesNewItemWithoutRemovingOldUnknownReceipt() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val now = System.currentTimeMillis()
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
        val yesterday = today.minusDays(1)
        val old = receipt(owner.learner.profileId, yesterday, 500L, now - PracticeMilestones.DAY_MS)
        val pending = PendingPracticeReceiptJournal(owner.learner.profileId, listOf(old)).encode()
        store.edit {
            it[pendingKey(owner)] = pending
            it[milestoneKey(owner)] = capped(yesterday, now - PracticeMilestones.DAY_MS).encode()
        }
        assertEquals(PracticeJournalWrite.CONFIRMED, settings.recordCompletedItem(owner, null, 1L, true, today.toString()) { true })
        val result = requireNotNull(store.data.first()[milestoneKey(owner)]?.let(PracticeMilestones::decode))
        assertEquals(today, result.day)
        assertEquals(setOf(1L), result.items)
        assertEquals(pending, store.data.first()[pendingKey(owner)])
    }
}
