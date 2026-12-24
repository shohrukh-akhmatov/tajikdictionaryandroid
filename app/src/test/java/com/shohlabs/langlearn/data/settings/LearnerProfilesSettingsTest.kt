package com.shohlabs.langlearn.data.settings

import kotlinx.coroutines.CompletableDeferred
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

    @org.junit.Before
    fun enableMultiProfileAccess() = runBlocking {
        settings.updatePurchases(com.shohlabs.langlearn.domain.model.StudyPlan.PRO, false)
    }

    @Test
    fun profileEditorCreatesOnlyGeneralProfilesAndPreservesLegacyRestriction() = runBlocking {
        val create = requireNotNull(settings.profileManagementOptions.first()?.add)
        assertTrue(settings.confirmProfileEditor(create))
        assertTrue(settings.saveProfileEditor(create, "New learner", "", ""))
        assertFalse(settings.saveProfileEditor(create, "Duplicate", "", ""))
        val general = settings.activeProfile.first()
        assertEquals(ProfileKind.ADULT, general.kind)
        val editGeneral = requireNotNull(settings.captureProfileEditor(general))
        assertTrue(settings.saveProfileEditor(editGeneral, "Renamed learner", "", ""))
        assertEquals(ProfileKind.ADULT, settings.activeProfile.first().kind)

        // This is an existing legacy learner fixture, not a creation option in the UI.
        val child = settings.addProfile("Legacy learner", "", "", ProfileKind.CHILD)!!
        assertNull(settings.captureProfileEditor(null))
        val editChild = requireNotNull(settings.captureProfileEditor(child))
        assertFalse(editChild.mayDelete)
        assertFalse(settings.deleteProfileFromEditor(editChild))
        assertTrue(settings.saveProfileEditor(editChild, "Renamed restricted learner", "", ""))
        val renamed = settings.activeProfile.first()
        assertEquals(child.id, renamed.id)
        assertEquals(child.createdAtMs, renamed.createdAtMs)
        assertEquals(ProfileKind.CHILD, renamed.kind)
        assertFalse(settings.showNameOnShareCards.first())
        val backup = settings.getProfileSettingsBackup(child.id)
        val merged = requireNotNull(settings.upsertImportedProfile(renamed.copy(kind = ProfileKind.ADULT), backup))
        assertEquals(ProfileKind.CHILD, merged.kind)
        assertTrue(settings.activeProfile.first().isChild)
        assertEquals(3, settings.profiles.first().size)
    }

    @Test
    fun profileEditorRejectsInactiveRoleAbaAndSameIdentityRestore() = runBlocking {
        val active = settings.activeProfile.first()
        val child = settings.addProfile("Legacy learner", "", "", ProfileKind.CHILD, switchToNew = false)!!
        val beforeRoleAba = requireNotNull(settings.profileManagementOptions.first()?.edit?.get(child))
        assertTrue(settings.confirmProfileEditor(beforeRoleAba))
        settings.updateProfile(child.id, child.name, child.avatar, child.colorHex, ProfileKind.ADULT)
        settings.updateProfile(child.id, child.name, child.avatar, child.colorHex, ProfileKind.CHILD)
        assertEquals(active.id, settings.activeProfile.first().id)
        assertFalse(settings.confirmProfileEditor(beforeRoleAba))
        assertFalse(settings.saveProfileEditor(beforeRoleAba, "Stale", "", ""))
        assertFalse(settings.deleteProfileFromEditor(beforeRoleAba))
        val beforeRestore = requireNotNull(settings.captureProfileEditor(child))
        settings.upsertImportedProfile(child, settings.getProfileSettingsBackup(child.id))
        assertFalse(settings.confirmProfileEditor(beforeRestore))
        assertFalse(settings.saveProfileEditor(beforeRestore, "Stale restore", "", ""))
        val beforeSwitch = requireNotNull(settings.captureProfileEditor(child))
        settings.switchProfile(child.id, nowMs = 42)
        settings.switchProfile(active.id, nowMs = 42)
        assertFalse(settings.saveProfileEditor(beforeSwitch, "Stale switch", "", ""))
        assertEquals(child, settings.profiles.first().single { it.id == child.id })
        val beforePlanAba = requireNotNull(settings.profileManagementOptions.first()?.add)
        settings.updatePurchases(com.shohlabs.langlearn.domain.model.StudyPlan.FREE, false)
        settings.updatePurchases(com.shohlabs.langlearn.domain.model.StudyPlan.PRO, false)
        assertFalse(settings.confirmProfileEditor(beforePlanAba))
        assertFalse(settings.saveProfileEditor(beforePlanAba, "Stale plan", "", ""))

        settings.switchProfile(child.id)
        val switchRequest = requireNotNull(settings.profileManagementOptions.first()?.select?.get(active.id))
        assertTrue(switchRequest.needsParent)
        assertFalse(settings.switchProfileFromSheet(switchRequest))
        assertTrue(settings.activeProfile.first().isChild)
        settings.switchProfile(active.id)
        settings.switchProfile(child.id)
        assertFalse(settings.confirmProfileSwitch(switchRequest))
        assertFalse(settings.switchProfileFromSheet(switchRequest, parentConfirmed = true))
        val current = requireNotNull(settings.profileManagementOptions.first()?.select?.get(active.id))
        assertTrue(settings.switchProfileFromSheet(current, parentConfirmed = true))
        assertFalse(settings.switchProfileFromSheet(current, parentConfirmed = true))
        assertEquals(active.id, settings.activeProfile.first().id)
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
    fun dailyGoalLadderRetainsCurrentAndPersistsSelections() = runBlocking {
        val ladder = listOf(5, 10, 15, 25, 35, 50)
        for (goal in ladder) assertEquals(ladder, SettingsRepository.dailyGoalOptions(goal))
        assertEquals(listOf(5, 10, 15, 20, 25, 35, 50), SettingsRepository.dailyGoalOptions(20))
        assertEquals(listOf(5, 10, 15, 17, 25, 35, 50), SettingsRepository.dailyGoalOptions(17))
        assertEquals(ladder, SettingsRepository.dailyGoalOptions(0))

        val prefs = InMemoryPreferences()
        for (goal in listOf(20, 17, 50)) {
            SettingsRepository(prefs).setDailyGoal(goal)
            val restored = SettingsRepository(prefs).dailyGoal.first()
            assertEquals(goal, restored)
            assertTrue(restored in SettingsRepository.dailyGoalOptions(restored))
        }
        assertEquals(ladder, SettingsRepository.dailyGoalOptions(SettingsRepository(prefs).dailyGoal.first()))
    }

    @Test
    fun dailyGoalMenuRejectsStaleProfileAndReactivation() = runBlocking {
        settings.setDailyGoal(17)
        val selection = settings.dailyGoalSelection.first()
        val original = selection.first
        assertEquals(17, selection.second)
        val child = settings.addProfile(name = "Second", avatar = "", colorHex = "", kind = ProfileKind.CHILD)!!
        assertEquals(child.id, settings.activeProfileId.first())
        val childSelection = settings.dailyGoalSelection.first()
        assertEquals(child.id, childSelection.first.profileId)
        assertEquals(5, childSelection.second)
        settings.withCurrentSavedRows(original) { settings.setDailyGoal(50) }
        assertEquals(5, settings.dailyGoal.first())

        settings.switchProfile(original.profileId)
        assertEquals(17, settings.dailyGoal.first())
        settings.withCurrentSavedRows(original) { settings.setDailyGoal(35) }
        assertEquals(17, settings.dailyGoal.first())

        val current = settings.savedRowsOrigin.first()
        assertNotEquals(original, current)
        settings.withCurrentSavedRows(current) { settings.setDailyGoal(50) }
        assertEquals(50, settings.dailyGoal.first())
    }

    @Test
    fun sprinterPaceCapsFiftyAndAvoidsLongOverflow() {
        val vectors = listOf(
            0L to 50L, 1L to 50L, 2L to 50L, 3L to 40L, 4L to 30L,
            8L to 15L, 14L to 9L, 30L to 5L, -10L to 50L, Long.MAX_VALUE to 5L,
        )
        for ((days, pace) in vectors) assertEquals(pace, SettingsRepository.sprinterDailyPace(days))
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
