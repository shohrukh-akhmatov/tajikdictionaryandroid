package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.SavedRowsBatch
import com.shohlabs.langlearn.data.user.WitnessedSavedPracticeResolution
import com.shohlabs.langlearn.data.user.resolveSavedPracticeWhileOriginal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.PlacementResult
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot

class LearnerProfilesSettingsTest {

    private val settings = SettingsRepository(InMemoryPreferences())

    @Test
    fun savedPracticeModeRejectsAbaAcrossWrappersButNotNoOpOrDictionaryMode() = runBlocking {
        val store = InMemoryPreferences()
        val reader = SettingsRepository(store)
        val writer = SettingsRepository(store)
        val rows = reader.savedRowsOrigin.first()
        val original = checkNotNull(reader.captureSavedPracticeMode(rows, DictionaryMode.TJ_EN))
        writer.setMode(DictionaryMode.UZ_RU)
        writer.setStudyMode(DictionaryMode.TJ_EN)
        var ran = false
        reader.withCurrentSavedPracticeMode(original) { ran = true }
        assertTrue(ran)
        writer.setStudyMode(DictionaryMode.TJ_RU)
        writer.setStudyMode(DictionaryMode.TJ_EN)
        assertEquals(rows, reader.savedRowsOrigin.first())
        assertEquals(DictionaryMode.TJ_EN, reader.studyMode.first())
        ran = false
        reader.withCurrentSavedPracticeMode(original) { ran = true }
        assertFalse(ran)
        val fresh = checkNotNull(reader.captureSavedPracticeMode(rows, DictionaryMode.TJ_EN))
        reader.withCurrentSavedPracticeMode(fresh) { ran = true }
        assertTrue(ran)
    }

    @Test
    fun savedPracticeModeFenceSerializesASetterFromAnotherWrapper() = runBlocking {
        val store = InMemoryPreferences()
        val reader = SettingsRepository(store)
        val writer = SettingsRepository(store)
        val rows = reader.savedRowsOrigin.first()
        val original = checkNotNull(reader.captureSavedPracticeMode(rows, DictionaryMode.TJ_EN))
        val inside = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val scoped = launch(start = CoroutineStart.UNDISPATCHED) {
            reader.withCurrentSavedPracticeMode(original) {
                inside.complete(Unit)
                release.await()
            }
        }
        check(inside.isCompleted)
        val contender = launch(start = CoroutineStart.UNDISPATCHED) { writer.setStudyMode(DictionaryMode.TJ_RU) }
        try {
            assertFalse(contender.isCompleted)
            assertEquals(DictionaryMode.TJ_EN, reader.studyMode.first())
        } finally {
            release.complete(Unit)
        }
        scoped.join()
        contender.join()
        assertEquals(DictionaryMode.TJ_RU, reader.studyMode.first())
        var staleRan = false
        reader.withCurrentSavedPracticeMode(original) { staleRan = true }
        assertFalse(staleRan)
    }

    @Test
    fun savedPracticeRevalidatesRelevantProgressAndProfileAroundResolution() = runBlocking {
        val other = checkNotNull(settings.addProfile("Other", "", "", switchToNew = false))
        val original = settings.savedRowsOrigin.first()
        var progress = emptyList<FlashcardEntity>()
        suspend fun snapshot(): SavedRowsBatch? {
            var rows: SavedRowsBatch? = null
            settings.withCurrentSavedRows(original) { rows = SavedRowsBatch(original, emptyList(), progress) }
            return rows
        }

        val resolved = WitnessedSavedPracticeResolution(emptyList(), setOf(161L))
        val unrelated = FlashcardEntity(99, "tg", "other", "other", 2, 3, 2.5, 50)
        assertEquals(resolved, resolveSavedPracticeWhileOriginal(original, ::snapshot) {
            progress = listOf(unrelated)
            resolved
        })
        assertNull(resolveSavedPracticeWhileOriginal(original, ::snapshot) {
            progress = listOf(unrelated, unrelated.copy(entryId = 161))
            resolved
        })
        assertNull(resolveSavedPracticeWhileOriginal(original, ::snapshot) {
            settings.switchProfile(other.id, nowMs = 42)
            settings.switchProfile(original.profileId, nowMs = 42)
            resolved
        })
        assertEquals(original.profileId, settings.savedRowsOrigin.first().profileId)
        assertNotEquals(original, settings.savedRowsOrigin.first())
    }

    @Test
    fun startsWithSingleDefaultProfile() = runBlocking {
        val profiles = settings.profiles.first()
        assertEquals(1, profiles.size)
        assertEquals(LearnerProfile.DEFAULT_PROFILE_ID, profiles.first().id)
        assertEquals(LearnerProfile.DEFAULT_PROFILE_ID, settings.activeProfileId.first())
    }

    @Test
    fun savedRowsOriginRejectsReactivationEvenAtIdenticalWallTime() = runBlocking {
        settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID, nowMs = 42)
        val first = settings.savedRowsOrigin.first()
        val child = settings.addProfile(
            name = "Zarina", avatar = "", colorHex = "", kind = ProfileKind.CHILD, nowMs = 42,
        )!!
        val second = settings.savedRowsOrigin.first()
        assertEquals(child.id, second.profileId)
        settings.switchProfile(first.profileId, nowMs = 42)
        val returned = settings.savedRowsOrigin.first()
        assertEquals(first.profileId, returned.profileId)
        assertNotEquals(first, returned)
        assertNotEquals(second, returned)
    }

    @Test
    fun restoringTheSameProfileInvalidatesItsLoadedSavedRows() = runBlocking {
        val first = settings.savedRowsOrigin.first()
        val restored = settings.activeProfile.first()
        val backup = settings.getProfileSettingsBackup(restored.id)
        settings.upsertImportedProfile(restored, backup, makeActive = true)
        val imported = settings.savedRowsOrigin.first()
        assertEquals(first.profileId, imported.profileId)
        assertNotEquals(first, imported)
        settings.withSavedRowsRestore { }
        assertNotEquals(imported, settings.savedRowsOrigin.first())
    }

    @Test
    fun scopedActionHoldsTheTransitionFenceWhileRunning() = runBlocking {
        val first = settings.savedRowsOrigin.first()
        val inside = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val scoped = launch {
            settings.withCurrentSavedRows(first) {
                inside.complete(Unit)
                release.await()
            }
        }
        inside.await()
        val contender = launch { settings.switchProfile(first.profileId, nowMs = 42) }
        yield()
        assertFalse(contender.isCompleted)
        release.complete(Unit)
        scoped.join()
        contender.join()
        assertNotEquals(first, settings.savedRowsOrigin.first())
        var incorrectlyOpened = false
        settings.withCurrentSavedRows(first) { incorrectlyOpened = true }
        assertFalse(incorrectlyOpened)
    }

    @Test
    fun canceledRestoreRevokesBothOuterAndInProgressOrigins() = runBlocking {
        val first = settings.savedRowsOrigin.first()
        val inside = CompletableDeferred<com.shohlabs.langlearn.data.user.SavedRowsOrigin>()
        val restore = launch {
            settings.withSavedRowsRestore {
                inside.complete(settings.savedRowsOrigin.first())
                CompletableDeferred<Unit>().await()
            }
        }
        val during = inside.await()
        restore.cancelAndJoin()
        val after = settings.savedRowsOrigin.first()
        assertNotEquals(first, during)
        assertNotEquals(during, after)
        assertNotEquals(first, after)
        var incorrectlyOpened = false
        settings.withCurrentSavedRows(first) { incorrectlyOpened = true }
        settings.withCurrentSavedRows(during) { incorrectlyOpened = true }
        assertFalse(incorrectlyOpened)
    }

    @Test
    fun enforcesMaxThreeProfilesLimitPerPhone() = runBlocking {
        // Default profile is #1; we can add #2 and #3, and #4 must be rejected (null).
        val p2 = settings.addProfile(name = "Zarina", avatar = "🦁", colorHex = "#1E6F9F", kind = ProfileKind.CHILD)
        assertNotNull(p2)
        assertEquals(2, settings.profiles.first().size)
        assertEquals(p2!!.id, settings.activeProfileId.first())
        assertEquals(5, settings.dailyGoal.first()) // Child default daily goal is 5

        val p3 = settings.addProfile(name = "Amir", avatar = "🚀", colorHex = "#7B1FA2", kind = ProfileKind.ADULT)
        assertNotNull(p3)
        assertEquals(3, settings.profiles.first().size)
        assertEquals(p3!!.id, settings.activeProfileId.first())
        assertEquals(10, settings.dailyGoal.first()) // Adult default daily goal is 10

        // 4th profile exceeds MAX_PROFILES (3) and must be rejected.
        val p4 = settings.addProfile(name = "Extra", avatar = "🐼", colorHex = "#E65100", kind = ProfileKind.ADULT)
        assertNull(p4)
        assertEquals(3, settings.profiles.first().size)
    }

    @Test
    fun perProfileLearningSettingsAreIsolatedAcrossLearners() = runBlocking {
        // Configure default profile #1
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setDailyGoal(15)
        settings.applyPlacement(
            PlacementResult(
                cefrLevel = CefrLevel.B1,
                estimatedKnownWords = 1800,
                textRecognitionPercent = 78.0,
                correctCount = 12,
                totalCount = 16,
                knownEntryIds = emptyList(),
                focusEntryIds = emptyList(),
            ),
        )

        // Add child profile #2 and switch to it
        val child = settings.addProfile(name = "Zarina", avatar = "🦋", colorHex = "#E65100", kind = ProfileKind.CHILD)!!
        assertEquals(child.id, settings.activeProfileId.first())
        assertEquals(5, settings.dailyGoal.first())
        assertFalse(settings.hasCompletedPlacement.first())
        assertNull(settings.placementLevel.first())

        // Change child's studyMode to TJ_EN
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())

        // Switch back to default profile #1: its settings must be intact
        settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
        assertEquals(DictionaryMode.TJ_RU, settings.studyMode.first())
        assertEquals(15, settings.dailyGoal.first())
        assertTrue(settings.hasCompletedPlacement.first())
        assertEquals(CefrLevel.B1, settings.placementLevel.first())
    }

    @Test
    fun updateDeleteAndStatsSnapshotsWorkCorrectly() = runBlocking {
        // Cannot delete the only profile
        assertFalse(settings.deleteProfile(LearnerProfile.DEFAULT_PROFILE_ID))

        val p2 = settings.addProfile(name = "Zarina", avatar = "🦁", colorHex = "#1E6F9F", kind = ProfileKind.CHILD)!!
        settings.updateProfile(id = p2.id, name = "Zarina Jan", avatar = "🦉", colorHex = "#2E7D32", kind = ProfileKind.ADULT)
        val updated = settings.activeProfile.first()
        assertEquals("Zarina Jan", updated.name)
        assertEquals("🦉", updated.avatar)
        assertEquals(ProfileKind.ADULT, updated.kind)

        settings.updateProfileStats(
            ProfileStatsSnapshot(
                profileId = p2.id,
                currentStreakDays = 4,
                longestStreakDays = 7,
                totalXp = 320,
                masteredCount = 12,
                knownWordsCount = 450,
                todayReviewed = 10,
                dailyGoal = 10,
                cefrCode = "A2",
                lastActiveDateKey = "2026-11-22",
            ),
        )
        assertEquals(320, settings.profileStats.first()[p2.id]?.totalXp)

        // Deleting active profile p2 switches back to the remaining profile and removes its stats
        assertTrue(settings.deleteProfile(p2.id))
        assertEquals(1, settings.profiles.first().size)
        assertEquals(LearnerProfile.DEFAULT_PROFILE_ID, settings.activeProfileId.first())
        assertNull(settings.profileStats.first()[p2.id])
    }
}
