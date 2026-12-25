package com.shohlabs.langlearn.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.StudyAllowance
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Test

class SentenceCheckAllowanceTest {
    private val day = 25_000L
    private val allowance = StudyAllowance.SENTENCES

    private suspend fun visit(settings: SettingsRepository): SentenceCheckVisit =
        SentenceCheckVisit(requireNotNull(settings.sentenceCheckAccess.first()))

    @Test fun draftAbaIncompleteAndReplayCannotSpendOrPublish() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val visit = visit(settings)
        val a = requireNotNull(visit.begin("Did it work? Yes!"))
        visit.invalidateDraft()
        val b = requireNotNull(visit.begin("Different."))
        visit.invalidateDraft()
        val nextA = requireNotNull(visit.begin("Did it work? Yes!"))
        val before = store.data.first()
        assertFalse(settings.withCurrentSentenceCheckVisit(visit, nextA, true) { error("unconfirmed") })
        for (old in listOf(a, b)) {
            assertEquals(SentenceCheckAllowance.STALE, settings.consumeSentenceCheckForOwner(visit, old, 2, 2, day, true))
            assertFalse(settings.withCurrentSentenceCheckVisit(visit, old) { error("stale draft") })
        }
        assertEquals(SentenceCheckAllowance.STALE, settings.consumeSentenceCheckForOwner(visit, nextA, 2, 1, day, true))
        assertEquals(SentenceCheckAllowance.STALE, settings.consumeSentenceCheckForOwner(visit, nextA, 1, 1, day, true))
        assertEquals(before, store.data.first())
        assertEquals(SentenceCheckAllowance.ADMITTED, settings.consumeSentenceCheckForOwner(visit, nextA, 2, 2, day, true))
        assertEquals(1, settings.remainingAllowance(allowance, day))
        assertEquals(SentenceCheckAllowance.STALE, settings.consumeSentenceCheckForOwner(visit, nextA, 2, 2, day, true))
        var publishes = 0
        assertTrue(settings.withCurrentSentenceCheckVisit(visit, nextA, true) { publishes++ })
        assertFalse(settings.withCurrentSentenceCheckVisit(visit, nextA, true) { publishes++ })
        assertEquals(1, publishes)
        assertEquals(1, settings.remainingAllowance(allowance, day))
    }

    @Test fun unlimitedPolicyIsReadOnlyAndLimitDoesNotDebit() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val unlimited = visit(settings)
        val attempt = requireNotNull(unlimited.begin("One. Two."))
        val before = store.data.first()
        val writes = store.writes
        assertEquals(SentenceCheckAllowance.ADMITTED,
            settings.consumeSentenceCheckForOwner(unlimited, attempt, 2, 2, day, false))
        assertTrue(settings.withCurrentSentenceCheckVisit(unlimited, attempt, true) {})
        assertEquals(before, store.data.first())
        assertEquals(writes, store.writes)
        val limited = visit(settings)
        val over = requireNotNull(limited.begin("One. Two. Three. Four."))
        assertEquals(SentenceCheckAllowance.LIMIT,
            settings.consumeSentenceCheckForOwner(limited, over, 4, 4, day, true))
        assertFalse(settings.withCurrentSentenceCheckVisit(limited, over, true) { error("no paid results") })
        assertTrue(settings.withCurrentSentenceCheckVisit(limited, over) {})
        assertEquals(before, store.data.first())
    }

    @Test fun editWhileWaitingForTransformDoesNotResetOrDebit() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        assertTrue(settings.consumeAllowance(allowance, todayEpoch = day - 1))
        val visit = visit(settings)
        val old = requireNotNull(visit.begin("One. Two."))
        val before = store.data.first()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        store.beforeTransform = { entered.complete(Unit); release.await() }
        val pending = async { settings.consumeSentenceCheckForOwner(visit, old, 2, 2, day, true) }
        entered.await()
        visit.invalidateDraft()
        requireNotNull(visit.begin("One. Two."))
        release.complete(Unit)
        assertEquals(SentenceCheckAllowance.STALE, pending.await())
        assertEquals(before, store.data.first())
    }

    @Test fun lostDebitAcknowledgementRetiresAllDraftsAndDoesNotDoubleCharge() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        val visit = visit(settings)
        val first = requireNotNull(visit.begin("One. Two."))
        store.afterTransform = { throw IllegalStateException("lost acknowledgement") }
        assertEquals(SentenceCheckAllowance.UNCONFIRMED,
            settings.consumeSentenceCheckForOwner(visit, first, 2, 2, day, true))
        store.afterTransform = {}
        assertTrue(visit.unconfirmed.value)
        visit.invalidateDraft()
        assertNull(visit.begin("One. Two."))
        assertEquals(SentenceCheckAllowance.UNCONFIRMED,
            settings.consumeSentenceCheckForOwner(visit, first, 2, 2, day, true))
        assertFalse(settings.withCurrentSentenceCheckVisit(visit, first, true) { error("unknown result") })
        assertEquals(1, settings.remainingAllowance(allowance, day))
    }

    @Test fun sameModeOrPlanReturnNeverRemintsOriginalAccess() = runBlocking {
        val settings = SettingsRepository(MemoryStore())
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val old = visit(settings)
        val a = requireNotNull(old.begin("One."))
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertEquals(SentenceCheckAllowance.STALE,
            settings.consumeSentenceCheckForOwner(old, a, 1, 1, day, true))
        val originalPlan = visit(settings)
        val b = requireNotNull(originalPlan.begin("One."))
        settings.updatePurchases(StudyPlan.PLUS, null)
        settings.updatePurchases(StudyPlan.FREE, null)
        assertEquals(SentenceCheckAllowance.STALE,
            settings.consumeSentenceCheckForOwner(originalPlan, b, 1, 1, day, true))
        assertFalse(settings.withCurrentSentenceCheckVisit(originalPlan, b) { error("old plan") })
        assertEquals(3, settings.remainingAllowance(allowance, day))
    }

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        var beforeTransform: suspend () -> Unit = {}
        var afterTransform: suspend () -> Unit = {}
        var writes = 0
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock {
                beforeTransform()
                transform(state.value).also { state.value = it; writes++; afterTransform() }
            }
    }
}
