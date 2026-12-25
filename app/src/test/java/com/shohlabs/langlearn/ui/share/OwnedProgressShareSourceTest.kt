package com.shohlabs.langlearn.ui.share

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.Job
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Test

class OwnedProgressShareSourceTest {
    private fun content(name: String) = ShareCardContent(
        symbol = Icons.Filled.Share, headline = name, subtitle = null, stats = emptyList(),
        footerPills = emptyList(), shareUrl = "https://example.invalid", appTitle = "fixture",
    )

    @Test fun initiallyUnboundShareGateCannotAttachAnOldPayloadToSuccessorOwner() = runBlocking {
        val settings = SettingsRepository(MemoryStore())
        settings.updatePurchases(StudyPlan.PRO, false)
        val a = requireNotNull(settings.generalLearningOwnership.first())
        val gate = ShareCardGate(settings, this, ShareForegroundSession { true })
        gate.refreshForeground()
        val bProfile = requireNotNull(settings.addProfile("B", "", "", ProfileKind.ADULT))
        settings.switchProfile(bProfile.id)
        val b = requireNotNull(settings.generalLearningOwnership.first())
        assertNotEquals(a, b)
        // The child's first settled independent flow observation belongs to B.
        gate.observe(b, settings.practicePresentation.value)
        assertTrue(gate.canPresent)
        var built = 0
        gate.presentOwned(a, { true }) { built++; content("old A") }
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(0, built)
        assertNull(gate.presentation)

        gate.presentOwned(b, { true }) { built++; content("current B") }
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(1, built)
        assertEquals("current B", requireNotNull(gate.presentation).content.headline)
    }

    @Test fun replacedSourceBeforeAsyncAdmissionOrFinalActionCannotBuildOrDisclose() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val gate = ShareCardGate(settings, this, ShareForegroundSession { true })
        gate.observe(owner, settings.practicePresentation.value)
        gate.refreshForeground()
        var current = true
        var built = 0
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        store.beforeRead = { entered.complete(Unit); release.await() }
        gate.presentOwned(owner, { current }) { built++; content("old source") }
        entered.await()
        current = false // physical snapshot/receipt changed during actual Settings admission
        release.complete(Unit)
        coroutineContext[Job]!!.children.toList().joinAll()
        store.beforeRead = {}
        assertEquals(0, built)
        assertNull(gate.presentation)

        current = true
        gate.presentOwned(owner, { current }) { built++; content("fresh source") }
        coroutineContext[Job]!!.children.toList().joinAll()
        val shown = requireNotNull(gate.presentation)
        assertTrue(gate.isCurrent(shown))
        current = false
        var dispatched = 0
        gate.perform(shown) { dispatched++ }
        coroutineContext[Job]!!.children.toList().joinAll()
        assertFalse(gate.isCurrent(shown))
        assertEquals(0, dispatched)
        // A new explicitly owned source can be shared without reviving the old sheet.
        gate.presentOwned(owner, { true }) { built++; content("replacement") }
        coroutineContext[Job]!!.children.toList().joinAll()
        assertNotSame(shown, gate.presentation)
        assertEquals("replacement", requireNotNull(gate.presentation).content.headline)
    }

    @Test fun sourceRevocationWhileFinalActionWaitsIsRecheckedUnderSettingsFence() = runBlocking {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val gate = ShareCardGate(settings, this, ShareForegroundSession { true })
        gate.observe(owner, settings.practicePresentation.value)
        gate.refreshForeground()
        var current = true
        gate.presentOwned(owner, { current }) { content("source") }
        coroutineContext[Job]!!.children.toList().joinAll()
        val shown = requireNotNull(gate.presentation)
        var dispatched = 0
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        store.beforeRead = { entered.complete(Unit); release.await() }
        gate.perform(shown) { dispatched++ }
        entered.await()
        current = false
        release.complete(Unit)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(0, dispatched)
        assertFalse(gate.isCurrent(shown))
    }

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        var beforeRead: suspend () -> Unit = {}
        override val data: Flow<Preferences> = state.onStart { beforeRead() }
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }
}
