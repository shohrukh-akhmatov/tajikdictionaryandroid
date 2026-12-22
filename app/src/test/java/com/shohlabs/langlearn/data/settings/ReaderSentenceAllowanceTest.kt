package com.shohlabs.langlearn.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.StudyAllowance
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderSentenceAllowanceTest {
    private val day = 25_000L
    private val allowance = StudyAllowance.TRANSLATIONS

    private suspend fun visit(settings: SettingsRepository): ReaderSentenceVisit {
        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        return ReaderSentenceVisit(origin, settings.practicePresentation.value, "A sample sentence.", DictionaryMode.TJ_EN)
    }

    @Test fun sameTokenAbaAndDuplicateAttemptCannotDebitOrPublish() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.setMode(DictionaryMode.TJ_EN)
        val visit = visit(settings)
        val firstA = requireNotNull(visit.begin("sample"))
        val b = requireNotNull(visit.begin("sentence"))
        val nextA = requireNotNull(visit.begin("sample"))
        val before = store.data.first()
        for (old in listOf(firstA, b)) {
            assertEquals(ReaderTranslationAllowance.STALE, settings.consumeReaderTranslationForOrigin(visit, old, day))
            assertFalse(settings.withCurrentReaderSentence(visit, old) { error("old selection") })
        }
        assertEquals(before, store.data.first())
        assertEquals(ReaderTranslationAllowance.ADMITTED, settings.consumeReaderTranslationForOrigin(visit, nextA, day))
        assertEquals(allowance.dailyBaseLimit - 1, settings.remainingAllowance(allowance, day))
        assertEquals(ReaderTranslationAllowance.STALE, settings.consumeReaderTranslationForOrigin(visit, nextA, day))
        assertTrue(settings.withCurrentReaderSentence(visit, nextA) {})
        visit.revoke()
        assertNull(visit.begin("sample"))
        assertFalse(settings.withCurrentReaderSentence(visit, nextA) { error("retired") })
    }

    @Test fun revokeWhileWaitingForActualEditLeavesDayAndCountersUntouched() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.setMode(DictionaryMode.TJ_EN)
        assertTrue(settings.consumeAllowance(allowance, todayEpoch = day - 1))
        val visit = visit(settings)
        val token = requireNotNull(visit.begin("sample"))
        val before = store.data.first()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        store.beforeTransform = { entered.complete(Unit); release.await() }
        val pending = async { settings.consumeReaderTranslationForOrigin(visit, token, day) }
        entered.await()
        visit.revoke()
        release.complete(Unit)
        assertEquals(ReaderTranslationAllowance.STALE, pending.await())
        assertEquals(before, store.data.first())
    }

    @Test fun sameModeAndRestoreAbaNeverAdmitOldVisit() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.setMode(DictionaryMode.TJ_EN)
        val old = visit(settings)
        val token = requireNotNull(old.begin("sample"))
        settings.setMode(DictionaryMode.TJ_RU)
        settings.setMode(DictionaryMode.TJ_EN)
        val before = store.data.first()
        assertEquals(ReaderTranslationAllowance.STALE, settings.consumeReaderTranslationForOrigin(old, token, day))
        assertEquals(before, store.data.first())
        val restored = visit(settings)
        val next = requireNotNull(restored.begin("sample"))
        settings.withSavedRowsRestore {}
        val afterRestore = store.data.first()
        assertEquals(ReaderTranslationAllowance.STALE, settings.consumeReaderTranslationForOrigin(restored, next, day))
        assertFalse(settings.withCurrentReaderSentence(restored, next) { error("old restore") })
        assertEquals(afterRestore, store.data.first())
    }

    @Test fun limitDoesNotAuthorizeSameAttemptAfterPlusAndFreshTapPreservesPolicy() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.setMode(DictionaryMode.TJ_EN)
        assertTrue(settings.consumeAllowance(allowance, allowance.dailyBaseLimit, day))
        val visit = visit(settings)
        val attempted = requireNotNull(visit.begin("sample"))
        assertEquals(ReaderTranslationAllowance.LIMIT, settings.consumeReaderTranslationForOrigin(visit, attempted, day))
        settings.updatePurchases(StudyPlan.PLUS, null)
        val before = store.data.first()
        assertEquals(ReaderTranslationAllowance.STALE, settings.consumeReaderTranslationForOrigin(visit, attempted, day))
        val fresh = requireNotNull(visit.begin("sample"))
        assertEquals(ReaderTranslationAllowance.ADMITTED, settings.consumeReaderTranslationForOrigin(visit, fresh, day))
        assertEquals(before, store.data.first())
    }

    @Test fun lostAcknowledgementIsUnconfirmedAndNoAutomaticSecondDebit() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.setMode(DictionaryMode.TJ_EN)
        val visit = visit(settings)
        val token = requireNotNull(visit.begin("sample"))
        store.afterTransform = { throw IllegalStateException("synthetic lost acknowledgement") }
        assertEquals(ReaderTranslationAllowance.UNCONFIRMED, settings.consumeReaderTranslationForOrigin(visit, token, day))
        store.afterTransform = {}
        assertEquals(allowance.dailyBaseLimit - 1, settings.remainingAllowance(allowance, day))
        assertEquals(ReaderTranslationAllowance.UNCONFIRMED, settings.consumeReaderTranslationForOrigin(visit, token, day))
        assertEquals(allowance.dailyBaseLimit - 1, settings.remainingAllowance(allowance, day))
    }

    @Test fun lostAcknowledgementFromSupersededAFreezesEntireMountedVisitBeforeQueuedB() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.setMode(DictionaryMode.TJ_EN)
        val visit = visit(settings)
        val a = requireNotNull(visit.begin("sample"))
        val admitted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        store.afterTransform = {
            admitted.complete(Unit)
            release.await()
            throw IllegalStateException("synthetic A commit with missing acknowledgement")
        }
        val pendingA = async { settings.consumeReaderTranslationForOrigin(visit, a, day) }
        admitted.await()
        val b = requireNotNull(visit.begin("sentence"))
        store.afterTransform = {}
        val pendingB = async(start = CoroutineStart.UNDISPATCHED) { settings.consumeReaderTranslationForOrigin(visit, b, day) }
        release.complete(Unit)
        assertEquals(ReaderTranslationAllowance.UNCONFIRMED, pendingA.await())
        assertEquals(ReaderTranslationAllowance.UNCONFIRMED, pendingB.await())
        assertTrue(visit.isUnconfirmed())
        assertNull(visit.begin("sample"))
        assertEquals(allowance.dailyBaseLimit - 1, settings.remainingAllowance(allowance, day))
        assertFalse(settings.withCurrentReaderSentence(visit, a) { error("old result") })
        assertFalse(settings.withCurrentReaderSentence(visit, b) { error("superseding result") })
        assertTrue(settings.withCurrentReaderSentenceUnconfirmed(visit) {})
        visit.revoke()
        assertFalse(settings.withCurrentReaderSentenceUnconfirmed(visit) { error("departed notice") })
    }

    @Test fun canceledAdmittedAcknowledgementSignalsIndependentVisitObserverAndDeniesRetry() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.setMode(DictionaryMode.TJ_EN)
        val visit = visit(settings)
        val attempt = requireNotNull(visit.begin("sample"))
        // Mimics the mounted LaunchedEffect: separate from the lookup coroutine.
        var notices = 0
        val mountedObserver = async(start = CoroutineStart.UNDISPATCHED) {
            visit.unconfirmedSignal.first { it }
            settings.withCurrentReaderSentenceUnconfirmed(visit) { notices++ }
        }
        store.afterTransform = { throw CancellationException("synthetic canceled postcommit acknowledgement") }
        val lookup = async { settings.consumeReaderTranslationForOrigin(visit, attempt, day) }
        assertTrue(runCatching { lookup.await() }.exceptionOrNull() is CancellationException)
        store.afterTransform = {}
        assertTrue(mountedObserver.await())
        assertEquals(1, notices)
        assertTrue(visit.unconfirmedSignal.value)
        assertNull(visit.begin("sentence"))
        assertFalse(settings.withCurrentReaderSentence(visit, attempt) { error("canceled result") })
        assertEquals(ReaderTranslationAllowance.UNCONFIRMED, settings.consumeReaderTranslationForOrigin(visit, attempt, day))
        assertEquals(allowance.dailyBaseLimit - 1, settings.remainingAllowance(allowance, day))
        settings.setMode(DictionaryMode.TJ_RU)
        settings.setMode(DictionaryMode.TJ_EN)
        assertFalse(settings.withCurrentReaderSentenceUnconfirmed(visit) { error("stale owner notice") })
        visit.revoke()
        assertFalse(settings.withCurrentReaderSentenceUnconfirmed(visit) { error("departed notice") })
    }

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        var beforeTransform: suspend () -> Unit = {}
        var afterTransform: suspend () -> Unit = {}
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock {
                beforeTransform()
                transform(state.value).also { state.value = it; afterTransform() }
            }
    }
}
