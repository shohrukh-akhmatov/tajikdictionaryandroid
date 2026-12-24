package com.shohlabs.langlearn.data.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import java.io.IOException

/** Onboarding shows only on a fresh install; anyone upgrading with saved settings skips it (iOS `SettingsStore`). */
class OnboardingSettingsTest {

    private fun fresh() = SettingsRepository(InMemoryPreferences())

    @Test
    fun freshInstallHasNotCompletedOnboarding() = runBlocking {
        assertFalse(fresh().hasCompletedOnboarding.first())
    }

    @Test
    fun anyLegacySettingCountsAsCompleted() = runBlocking {
        val legacyWrites: List<suspend SettingsRepository.() -> Unit> = listOf(
            { setMode(DictionaryMode.TJ_EN) },
            { setTheme(ThemeSetting.DARK) },
            { setSpeechRate(0.8f) },
            { setFontScale(FontScaleSetting.LARGE) },
            { setDailyGoal(15) },
            { applyPlacementBackup("A2", 70, 500) },
        )
        legacyWrites.forEach { write ->
            val settings = fresh()
            settings.write()
            assertTrue(settings.hasCompletedOnboarding.first())
        }
    }

    @Test
    fun studyModeAloneIsNotALegacyMarker() = runBlocking {
        val settings = fresh()
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertFalse(settings.hasCompletedOnboarding.first())
    }

    @Test
    fun explicitFlagWins() = runBlocking {
        val settings = fresh()
        settings.setDailyGoal(5)
        settings.setHasCompletedOnboarding(false)
        assertFalse(settings.hasCompletedOnboarding.first())
        settings.setHasCompletedOnboarding(true)
        assertTrue(settings.hasCompletedOnboarding.first())
    }

    private class CountingStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        override val data: Flow<Preferences> = state
        var writes = 0
        var loseAck = false
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock {
                val next = transform(state.value)
                state.value = next
                writes += 1
                if (loseAck) throw IOException("synthetic lost acknowledgement")
                next
            }
    }

    private suspend fun origin(settings: SettingsRepository): SettingsRepository.OnboardingOrigin {
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        return requireNotNull(settings.captureOnboardingOrigin(owner, settings.practicePresentation.value) { true })
    }

    @Test
    fun freshAccountlessChoicesAndCompletionAreOneFencedWrite() = runBlocking {
        val store = CountingStore()
        val settings = SettingsRepository(store)
        settings.setHasCompletedOnboarding(false)
        val before = origin(settings)
        assertFalse(before.dictionary.owner.registered)
        assertEquals(DictionaryMode.TJ_RU, before.dictionary.dictionaryMode)
        assertEquals(DictionaryMode.TJ_EN, before.dictionary.owner.mode)
        val count = store.writes
        val result = settings.finishOwnedOnboarding(before, SettingsRepository.OnboardingDraft(
            mode = DictionaryMode.TJ_RU, anchor = RoutineAnchor.COMMUTE, interfaceLanguage = AppLanguage.ENGLISH,
        )) { true }
        val committed = result as SettingsRepository.OnboardingCompletion.Committed
        assertEquals(count + 1, store.writes)
        assertTrue(settings.hasCompletedOnboarding.first())
        assertEquals(DictionaryMode.TJ_RU, settings.studyMode.first())
        assertEquals(RoutineAnchor.COMMUTE.code, settings.routineAnchor.first())
        assertEquals(AppLanguage.ENGLISH, settings.storedAppLanguageOrNull())
        assertFalse(committed.origin.dictionary.owner.registered)
        assertTrue(before.dictionary.owner.studyModeEpoch != committed.origin.dictionary.owner.studyModeEpoch)
        var callbacks = 0
        assertTrue(settings.withCurrentOnboardingCompletion(committed, { true }) { callbacks++ })
        assertEquals(1, callbacks)
        assertEquals(SettingsRepository.OnboardingCompletion.Denied,
            settings.finishOwnedOnboarding(before, SettingsRepository.OnboardingDraft()) { true })
        assertEquals(count + 1, store.writes)
    }

    @Test
    fun skipKeepsActualDefaultsAndRejectsNonEnglishPlacement() = runBlocking {
        val store = CountingStore()
        val settings = SettingsRepository(store)
        settings.setHasCompletedOnboarding(false)
        val before = origin(settings)
        val count = store.writes
        assertEquals(SettingsRepository.OnboardingCompletion.Denied, settings.finishOwnedOnboarding(
            before, SettingsRepository.OnboardingDraft(mode = DictionaryMode.TJ_RU, startPlacement = true),
        ) { true })
        assertEquals(count, store.writes)
        val committed = settings.finishOwnedOnboarding(before, SettingsRepository.OnboardingDraft()) { true }
            as SettingsRepository.OnboardingCompletion.Committed
        assertFalse(committed.startPlacement)
        assertEquals(before.modeRaw, committed.origin.modeRaw)
        assertEquals(before.studyRaw, committed.origin.studyRaw)
        assertEquals(before.anchorRaw, committed.origin.anchorRaw)
        assertNull(committed.appliedLanguage)
        assertEquals(count + 1, store.writes)
    }

    @Test
    fun staleDictionaryAndStudyModeAbaAndRetiredPhysicalVisitCannotFinish() = runBlocking {
        val settings = SettingsRepository(CountingStore())
        settings.setHasCompletedOnboarding(false)
        val old = origin(settings)
        settings.setMode(DictionaryMode.TJ_EN)
        settings.setMode(DictionaryMode.TJ_RU)
        assertEquals(SettingsRepository.OnboardingCompletion.Denied,
            settings.finishOwnedOnboarding(old, SettingsRepository.OnboardingDraft()) { true })
        val second = origin(settings)
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertEquals(SettingsRepository.OnboardingCompletion.Denied,
            settings.finishOwnedOnboarding(second, SettingsRepository.OnboardingDraft()) { true })
        val fresh = origin(settings)
        assertEquals(SettingsRepository.OnboardingCompletion.Denied,
            settings.finishOwnedOnboarding(fresh, SettingsRepository.OnboardingDraft()) { false })
        assertFalse(settings.hasCompletedOnboarding.first())
    }

    @Test
    fun lostCommitAcknowledgementRetiresOriginalDraftAndCannotClaimDismissal() = runBlocking {
        val store = CountingStore()
        val settings = SettingsRepository(store)
        settings.setHasCompletedOnboarding(false)
        val original = origin(settings)
        store.loseAck = true
        val result = settings.finishOwnedOnboarding(original, SettingsRepository.OnboardingDraft(
            mode = DictionaryMode.TJ_RU, interfaceLanguage = AppLanguage.TAJIK,
        )) { true }
        assertEquals(SettingsRepository.OnboardingCompletion.Unconfirmed, result)
        assertTrue(settings.hasCompletedOnboarding.first()) // mock commit occurred despite lost ACK
        val count = store.writes
        store.loseAck = false
        assertEquals(SettingsRepository.OnboardingCompletion.Denied,
            settings.finishOwnedOnboarding(original, SettingsRepository.OnboardingDraft()) { true })
        assertEquals(count, store.writes)
    }

    @Test
    fun exactConfirmedPlacementReceiptCannotDismissAfterOriginChanges() = runBlocking {
        val settings = SettingsRepository(CountingStore())
        settings.setHasCompletedOnboarding(false)
        val before = origin(settings)
        val committed = settings.finishOwnedOnboarding(before,
            SettingsRepository.OnboardingDraft(startPlacement = true)) { true }
            as SettingsRepository.OnboardingCompletion.Committed
        assertTrue(committed.startPlacement)
        var called = false
        assertFalse(settings.withCurrentOnboardingCompletion(committed, { false }) { called = true })
        settings.setMode(DictionaryMode.TJ_EN)
        assertFalse(settings.withCurrentOnboardingCompletion(committed, { true }) { called = true })
        assertFalse(called)
    }
}
