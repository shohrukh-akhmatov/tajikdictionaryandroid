package com.shohlabs.langlearn.data.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind

/** Weekly Challenges v1 per-profile settings (spec §7). */
class WeeklyChallengesSettingsTest {

    private val settings = SettingsRepository(InMemoryPreferences())

    @org.junit.Before
    fun enableMultiProfileAccess() = runBlocking {
        settings.updatePurchases(com.shohlabs.langlearn.domain.model.StudyPlan.PRO, false)
    }

    @Test
    fun senderTagIsStableNonZero24BitAndIsolatedPerProfile() = runBlocking {
        val first = settings.senderTag.first()
        assertTrue("senderTag must be nonzero", first != 0)
        assertTrue("senderTag must fit 24 bits: $first", first in 1..0xFFFFFF)

        // Stable on re-read and across the explicit ensure call.
        assertEquals(first, settings.senderTag.first())
        assertEquals(first, settings.ensureSenderTag())

        // A second profile gets its own persisted tag.
        val child = settings.addProfile(name = "Zarina", avatar = "🦊", colorHex = "#E65100", kind = ProfileKind.CHILD)!!
        val childTag = settings.senderTag.first()
        assertTrue(childTag in 1..0xFFFFFF)
        assertNotEquals(first, childTag)
        assertEquals(childTag, settings.ensureSenderTag())

        // Switching back restores the first profile's tag.
        settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
        assertEquals(first, settings.senderTag.first())

        // Persistence: a second repository over the same DataStore re-uses the stored tag instead of
        // generating a new one (it must be stable across restarts).
        val sharedStore = InMemoryPreferences()
        val generated = SettingsRepository(sharedStore).ensureSenderTag()
        assertEquals(generated, SettingsRepository(sharedStore).ensureSenderTag())

        // Generated values are always valid.
        repeat(100) {
            val tag = SettingsRepository.generateSenderTag()
            assertTrue(tag in 1..0xFFFFFF)
        }
    }

    @Test
    fun showNameOnShareCardsDefaultsTrueAndIsForcedFalseForChildren() = runBlocking {
        assertTrue(settings.showNameOnShareCards.first())

        settings.setShowNameOnShareCards(false)
        assertFalse(settings.showNameOnShareCards.first())
        settings.setShowNameOnShareCards(true)
        assertTrue(settings.showNameOnShareCards.first())
        settings.setShowNameOnShareCards(false)
        assertFalse(settings.showNameOnShareCards.first())

        // Child profiles never report their name, even after the setter.
        settings.addProfile(name = "Zarina", avatar = "🦊", colorHex = "#E65100", kind = ProfileKind.CHILD)
        assertFalse(settings.showNameOnShareCards.first())
        settings.setShowNameOnShareCards(true)
        assertFalse("child profiles must always hide the name", settings.showNameOnShareCards.first())

        // The adult profile keeps its own persisted value after switching back.
        settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
        assertFalse(settings.showNameOnShareCards.first())
    }

    @Test
    fun streakShieldsStartAtZeroAndAccumulatePerProfile() = runBlocking {
        assertEquals(0, settings.streakShieldsAvailable.first())

        settings.addStreakShield()
        assertEquals(1, settings.streakShieldsAvailable.first())

        settings.addStreakShield(2)
        assertEquals(3, settings.streakShieldsAvailable.first())

        // Non-positive counts are no-ops (never a negative shield balance).
        settings.addStreakShield(0)
        settings.addStreakShield(-5)
        assertEquals(3, settings.streakShieldsAvailable.first())

        // A new profile starts empty; deleting it also clears its scoped keys.
        val child = settings.addProfile(name = "Zarina", avatar = "🦊", colorHex = "#E65100", kind = ProfileKind.CHILD)!!
        assertEquals(0, settings.streakShieldsAvailable.first())
        settings.addStreakShield()
        assertEquals(1, settings.streakShieldsAvailable.first())

        settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
        assertEquals(3, settings.streakShieldsAvailable.first())

        // Child profile removal drops its shields (deleteProfile refuses to delete the only profile).
        assertTrue(settings.deleteProfile(child.id))
        settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
        assertEquals(3, settings.streakShieldsAvailable.first())
    }
}
