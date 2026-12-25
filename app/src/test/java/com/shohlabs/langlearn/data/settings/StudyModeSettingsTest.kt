package com.shohlabs.langlearn.data.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.StudyPlan
import com.shohlabs.langlearn.ui.study.StudyLanguageSelectionGate

/** `studyMode` (Learn) is a separate setting from the dictionary/search mode; same rules as iOS `SettingsStore`. */
class StudyModeSettingsTest {

    private val settings = SettingsRepository(InMemoryPreferences())

    @Test
    fun studyModeDefaultsToEnglish() = runBlocking {
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
        settings.setMode(DictionaryMode.TJ_RU)
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
    }

    @Test
    fun changingStudyModeLeavesDictionaryModeAlone() = runBlocking {
        settings.setMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
        assertEquals(DictionaryMode.TJ_RU, settings.mode.first())

        // Once chosen, the study mode no longer follows the dictionary mode.
        settings.setMode(DictionaryMode.TJ_EN)
        settings.setMode(DictionaryMode.TJ_RU)
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
    }

    @Test
    fun ownedModeChangeIsAcknowledgedAndOldEpochDoesNotFollowAba() = runBlocking {
        val original = settings.generalLearningOwnership.first()!!
        val frame = settings.practicePresentation.value
        settings.setMode(DictionaryMode.UZ_RU)
        val changed = checkNotNull(settings.setStudyModeOwned(original, frame, DictionaryMode.TJ_RU) { true })
        assertEquals(DictionaryMode.TJ_RU, changed.mode)
        assertEquals(original.learner, changed.learner)
        assertNotEquals(original.studyModeEpoch, changed.studyModeEpoch)
        assertEquals(changed, settings.generalLearningOwnership.first())
        assertEquals(DictionaryMode.UZ_RU, settings.mode.first())
        val newFrame = settings.practicePresentation.value
        assertNotNull(settings.setStudyModeOwned(changed, newFrame, DictionaryMode.TJ_EN) { true })
        assertNull(settings.setStudyModeOwned(original, frame, DictionaryMode.RU_EN) { true })
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
    }

    @Test
    fun queuedModeChangeCannotFollowRetiredSelection() = runBlocking {
        val original = settings.generalLearningOwnership.first()!!
        val frame = settings.practicePresentation.value
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var current = true
        val holding = launch {
            settings.withCurrentSavedRows(original.learner) {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        val result = CompletableDeferred<PracticeOwnership?>()
        val queued = launch {
            result.complete(settings.setStudyModeOwned(original, frame, DictionaryMode.UZ_EN) { current })
        }
        yield()
        assertFalse(result.isCompleted)
        current = false
        release.complete(Unit)
        holding.join()
        queued.join()
        assertNull(result.await())
        assertEquals(original, settings.generalLearningOwnership.first())
    }

    @Test
    fun staleProfileAndWrongFrameCannotChangeAnotherLearner() = runBlocking {
        settings.updatePurchases(StudyPlan.PRO, false)
        val original = settings.generalLearningOwnership.first()!!
        val firstFrame = settings.practicePresentation.value
        val replacement = settings.addProfile("Other", "", "")!!
        settings.switchProfile(replacement.id)
        val current = settings.generalLearningOwnership.first()!!
        assertEquals(replacement.id, current.learner.profileId)
        assertNull(settings.setStudyModeOwned(original, firstFrame, DictionaryMode.UZ_EN) { true })
        assertNull(settings.setStudyModeOwned(current, firstFrame, DictionaryMode.UZ_EN) { true })
        assertEquals(current, settings.generalLearningOwnership.first())
        assertTrue(settings.practicePresentation.value.allows(current))
    }

    @Test
    fun oldDropdownAndQueuedSelectionAreRetiredOnPauseAndRemount() {
        val gate = StudyLanguageSelectionGate()
        val first = gate.mount()
        val firstRequest = checkNotNull(gate.begin(first))
        assertNull(gate.begin(first))
        assertTrue(gate.permits(first, firstRequest))
        gate.retire()
        val second = gate.mount()
        assertFalse(gate.isCurrent(first))
        assertFalse(gate.permits(first, firstRequest))
        assertNull(gate.begin(first))
        val secondRequest = checkNotNull(gate.begin(second))
        gate.finish(first, firstRequest)
        assertTrue(gate.permits(second, secondRequest))
    }

    @Test
    fun resolveStudyModeFallbacks() {
        assertEquals(DictionaryMode.TJ_EN, SettingsRepository.resolveStudyMode(null, "TJ_RU"))
        assertEquals(DictionaryMode.TJ_RU, SettingsRepository.resolveStudyMode("TJ_RU", "TJ_EN"))
        assertEquals(DictionaryMode.TJ_EN, SettingsRepository.resolveStudyMode("TJ_UZ", "TJ_UZ"))
        assertEquals(DictionaryMode.TJ_EN, SettingsRepository.resolveStudyMode("bogus", null))
        assertEquals(
            setOf(
                DictionaryMode.TJ_RU,
                DictionaryMode.TJ_EN,
                DictionaryMode.UZ_RU,
                DictionaryMode.UZ_EN,
                DictionaryMode.RU_EN,
            ),
            DictionaryMode.entries.toSet(),
        )
    }
}
