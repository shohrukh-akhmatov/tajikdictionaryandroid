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
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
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
    fun untouchedIntroGetsEnglishTajikButExistingModesAndLegacyImplicitDefaultArePreserved() = runBlocking {
        val settings = fresh()
        assertTrue(settings.beginFreshOnboarding())
        assertFalse(settings.hasCompletedOnboarding.first())
        assertEquals(DictionaryMode.TJ_EN, settings.mode.first())
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
        val initial = origin(settings)
        assertEquals(DictionaryMode.TJ_EN.name, initial.modeRaw)
        assertNull(initial.studyRaw)
        val done = settings.finishOwnedOnboarding(initial, SettingsRepository.OnboardingDraft()) { true }
            as SettingsRepository.OnboardingCompletion.Committed
        assertEquals(initial.modeRaw, done.origin.modeRaw)
        assertEquals(initial.studyRaw, done.origin.studyRaw)
        assertFalse(settings.beginFreshOnboarding())
        val old = fresh()
        old.setTheme(ThemeSetting.DARK)
        assertFalse(old.beginFreshOnboarding())
        assertEquals(DictionaryMode.TJ_RU, old.mode.first())
        val completed = fresh()
        completed.setHasCompletedOnboarding(true)
        assertFalse(completed.beginFreshOnboarding())
        assertEquals(DictionaryMode.TJ_RU, completed.mode.first())
        val returning = fresh()
        returning.setMode(DictionaryMode.UZ_RU)
        returning.setStudyMode(DictionaryMode.RU_EN)
        returning.setHasCompletedOnboarding(false)
        assertTrue(returning.beginFreshOnboarding())
        assertEquals(DictionaryMode.UZ_RU, returning.mode.first())
        assertEquals(DictionaryMode.RU_EN, returning.studyMode.first())
        val studyOnly = fresh()
        studyOnly.setStudyMode(DictionaryMode.UZ_EN)
        assertTrue(studyOnly.beginFreshOnboarding())
        assertEquals(DictionaryMode.TJ_RU, studyOnly.mode.first())
        assertEquals(DictionaryMode.UZ_EN, studyOnly.studyMode.first())
    }

    @Test
    fun startupLanguageDefaultsOnlyForAbsentPreferenceAndPreservesPreviousChoice() = runBlocking {
        for (tag in listOf("en", "en-US", "EN_GB", "tg-TJ", "ru", "de", "uz-Latn", null)) {
            val settings = fresh()
            val expected = AppLanguage.defaultFromSystemLanguage(tag)
            assertEquals(expected, settings.initializeStartupLanguage(null, tag))
            assertEquals(expected, settings.storedAppLanguageOrNull())
            val changedSystem = if (expected == AppLanguage.ENGLISH) "ru" else "en"
            assertEquals(expected, settings.initializeStartupLanguage(null, changedSystem))
            assertEquals(expected, settings.storedAppLanguageOrNull())
        }
        val old = fresh()
        old.setAppLanguage(AppLanguage.TAJIK)
        assertEquals(AppLanguage.TAJIK, old.initializeStartupLanguage(null, "en-US"))
        assertEquals(AppLanguage.TAJIK, old.storedAppLanguageOrNull())
        assertEquals(AppLanguage.UZBEK, old.initializeStartupLanguage("uz-Latn", "en"))
        assertEquals(AppLanguage.UZBEK, old.storedAppLanguageOrNull())
    }

    @Test
    fun actualBeginDoesNotReseedLegacyPendingOrPreviouslyChosenPreferences() = runBlocking {
        val legacyPending = fresh()
        legacyPending.setHasCompletedOnboarding(false)
        assertTrue(legacyPending.beginFreshOnboarding())
        assertEquals(DictionaryMode.TJ_RU, legacyPending.mode.first())
        val pending = origin(legacyPending)
        assertNull(pending.modeRaw)
        assertNull(pending.notificationIntroEligible)
        val legacyDone = legacyPending.finishOwnedOnboarding(pending, SettingsRepository.OnboardingDraft()) { true }
            as SettingsRepository.OnboardingCompletion.Committed
        assertNull(legacyDone.freshReminderChoice)
        val optedOut = fresh()
        optedOut.setNotificationsEnabled(false)
        assertTrue(optedOut.beginFreshOnboarding())
        assertEquals(DictionaryMode.TJ_RU, optedOut.mode.first())
        assertNull(origin(optedOut).notificationIntroEligible)
        val oldLanguage = fresh()
        oldLanguage.setAppLanguage(AppLanguage.TAJIK)
        assertEquals(AppLanguage.TAJIK, oldLanguage.initializeStartupLanguage(null, "en-US"))
        assertTrue(oldLanguage.beginFreshOnboarding())
        assertEquals(DictionaryMode.TJ_RU, oldLanguage.mode.first())
        assertEquals(AppLanguage.TAJIK, oldLanguage.storedAppLanguageOrNull())
        assertNull(origin(oldLanguage).notificationIntroEligible)
        val explicitPlatformLanguage = fresh()
        explicitPlatformLanguage.initializeStartupLanguage("en-US", "ru")
        assertTrue(explicitPlatformLanguage.beginFreshOnboarding())
        assertEquals(DictionaryMode.TJ_RU, explicitPlatformLanguage.mode.first())
        assertNull(origin(explicitPlatformLanguage).notificationIntroEligible)
    }

    @Test
    fun modernInterruptedIntroRetainsExactSeedAndAutomaticLanguageProvenance() = runBlocking {
        val settings = fresh()
        assertEquals(AppLanguage.RUSSIAN, settings.initializeStartupLanguage(null, "tg-TJ"))
        // AppCompat recreates with the same explicit locale that startup just applied.
        assertEquals(AppLanguage.RUSSIAN, settings.initializeStartupLanguage("ru", "tg-TJ"))
        assertTrue(settings.beginFreshOnboarding())
        val first = origin(settings)
        assertEquals(DictionaryMode.TJ_EN, first.dictionary.dictionaryMode)
        assertEquals(true, first.notificationIntroEligible)
        assertTrue(settings.beginFreshOnboarding())
        assertEquals(first, origin(settings))
        val done = settings.finishOwnedOnboarding(first, SettingsRepository.OnboardingDraft()) { true }
            as SettingsRepository.OnboardingCompletion.Committed
        assertTrue(done.freshReminderChoice != null)
        assertNull(done.origin.notificationIntroEligible)
        val laterManualSameLanguage = fresh()
        laterManualSameLanguage.initializeStartupLanguage(null, "en")
        laterManualSameLanguage.setAppLanguage(AppLanguage.ENGLISH)
        assertTrue(laterManualSameLanguage.beginFreshOnboarding())
        assertEquals(DictionaryMode.TJ_RU, laterManualSameLanguage.mode.first())
        assertNull(origin(laterManualSameLanguage).notificationIntroEligible)
    }

    @Test
    fun onlyEmptyCanonicalDerivedStartupSummaryCanCoexistWithFreshSeed() = runBlocking {
        for (xp in listOf(0, 42)) {
            val store = InMemoryPreferences()
            val settings = SettingsRepository(store)
            val id = LearnerProfile.DEFAULT_PROFILE_ID
            val summary = ProfileStatsSnapshot(profileId = id, totalXp = xp)
            store.edit { it[stringPreferencesKey("profile_stats_json")] = FavoritesBackup.encodeProfileStats(mapOf(id to summary)) }
            settings.initializeStartupLanguage(null, "en")
            assertTrue(settings.beginFreshOnboarding())
            val observed = origin(settings)
            assertEquals(if (xp == 0) DictionaryMode.TJ_EN else DictionaryMode.TJ_RU, observed.dictionary.dictionaryMode)
            assertEquals(if (xp == 0) true else null, observed.notificationIntroEligible)
        }
    }

    @Test
    fun notificationPermissionOnlyBelongsToFreshCompletedIntroAndUntouchedReminder() = runBlocking {
        val settings = fresh()
        assertTrue(settings.beginFreshOnboarding())
        val before = origin(settings)
        val choiceBefore = requireNotNull(settings.ambientReminderChoices.first())
        var dispatched = false
        assertFalse(settings.admitAmbientReminderChoice(choiceBefore, before.dictionary.owner, before.presentation,
            { true }, onlyUntouchedOnboardingPrompt = true) { dispatched = true })
        assertFalse(dispatched)
        val completed = settings.finishOwnedOnboarding(before, SettingsRepository.OnboardingDraft()) { true }
            as SettingsRepository.OnboardingCompletion.Committed
        val choice = requireNotNull(completed.freshReminderChoice)
        val owner = completed.origin.dictionary.owner
        val frame = completed.origin.presentation
        assertNull(completed.origin.notificationIntroEligible)
        assertTrue(settings.admitAmbientReminderChoice(choice, owner, frame, { true }, onlyUntouchedOnboardingPrompt = true) { dispatched = true })
        assertTrue(dispatched)
        assertFalse(settings.notificationsEnabled.first()) // prompt or denial does not enable reminders
        assertFalse(settings.applyAmbientReminderChoice(choice, owner, frame, { false }, enabled = true, onlyUntouchedOnboardingGrant = true))
        assertFalse(settings.notificationsEnabled.first())
        assertTrue(settings.applyAmbientReminderChoice(choice, owner, frame, { true }, enabled = true, onlyUntouchedOnboardingGrant = true))
        assertTrue(settings.notificationsEnabled.first())
        assertFalse(settings.applyAmbientReminderChoice(choice, owner, frame, { true }, enabled = true, onlyUntouchedOnboardingGrant = true))
        val optedOut = fresh()
        assertTrue(optedOut.beginFreshOnboarding())
        val older = origin(optedOut)
        val optedResult = optedOut.finishOwnedOnboarding(older, SettingsRepository.OnboardingDraft()) { true }
            as SettingsRepository.OnboardingCompletion.Committed
        val oldChoice = requireNotNull(optedResult.freshReminderChoice)
        optedOut.setNotificationsEnabled(false)
        assertFalse(optedOut.admitAmbientReminderChoice(oldChoice, optedResult.origin.dictionary.owner, optedResult.origin.presentation,
            { true }, onlyUntouchedOnboardingPrompt = true) { throw AssertionError("stale prompt") })
        val explicitChoice = requireNotNull(optedOut.ambientReminderChoices.first())
        assertFalse(optedOut.applyAmbientReminderChoice(explicitChoice, optedResult.origin.dictionary.owner, optedResult.origin.presentation,
            { true }, enabled = true, onlyUntouchedOnboardingGrant = true))
        assertFalse(optedOut.notificationsEnabled.first())
        val legacy = fresh()
        legacy.setHasCompletedOnboarding(false)
        val legacyResult = legacy.finishOwnedOnboarding(origin(legacy), SettingsRepository.OnboardingDraft()) { true }
            as SettingsRepository.OnboardingCompletion.Committed
        assertNull(legacyResult.freshReminderChoice)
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
