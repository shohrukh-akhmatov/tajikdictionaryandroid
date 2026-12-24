package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ProfileStatsOwnershipTest {
    @Test
    fun staleProfileAndSameIdAbaCannotOverwriteAnotherSummary() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val a = requireNotNull(settings.profileStatsInputs.first())
        val aId = a.owner.learner.profileId
        val original = ProfileStatsSnapshot(aId, totalXp = 17)
        assertTrue(settings.updateMountedProfileStats(a, original))
        settings.updatePurchases(StudyPlan.PRO, false)
        val bProfile = requireNotNull(settings.addProfile("Other", "", ""))
        val b = requireNotNull(settings.profileStatsInputs.first())
        assertEquals(bProfile.id, b.owner.learner.profileId)
        assertFalse(settings.updateMountedProfileStats(a, original.copy(profileId = bProfile.id)))
        assertFalse(settings.updateMountedProfileStats(a, original.copy(totalXp = 88)))
        val bSummary = ProfileStatsSnapshot(bProfile.id, totalXp = 43)
        assertTrue(settings.updateMountedProfileStats(b, bSummary))
        settings.switchProfile(aId)
        val aAgain = requireNotNull(settings.profileStatsInputs.first())
        assertEquals(aId, aAgain.owner.learner.profileId)
        assertNotEquals(a.owner, aAgain.owner)
        assertFalse(settings.updateMountedProfileStats(a, original.copy(totalXp = 88)))
        assertTrue(settings.updateMountedProfileStats(aAgain, original.copy(totalXp = 19)))
        assertEquals(19, settings.profileStats.first()[aId]?.totalXp)
        assertEquals(43, settings.profileStats.first()[bProfile.id]?.totalXp)
        assertTrue(settings.deleteProfile(bProfile.id))
        assertFalse(settings.updateMountedProfileStats(b, bSummary))
        assertFalse(settings.profileStats.first().containsKey(bProfile.id))
    }

    @Test
    fun changedSummaryInputRejectsQueuedSnapshotEvenForSameProfile() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val a = requireNotNull(settings.profileStatsInputs.first())
        val snapshot = ProfileStatsSnapshot(a.owner.learner.profileId, totalXp = 17)
        settings.setDailyGoal(a.dailyGoal + 1)
        val current = requireNotNull(settings.profileStatsInputs.first())
        assertNotEquals(a, current)
        assertFalse(settings.updateMountedProfileStats(a, snapshot))
        assertTrue(settings.updateMountedProfileStats(current, snapshot.copy(dailyGoal = current.dailyGoal)))
        assertEquals(current.dailyGoal, settings.profileStats.first()[snapshot.profileId]?.dailyGoal)
    }
}
