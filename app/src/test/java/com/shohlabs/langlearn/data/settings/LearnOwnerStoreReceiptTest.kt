package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.data.user.LearnSettingsAttachments
import com.shohlabs.langlearn.data.user.LearnStoreActivations
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnOwnerStoreReceiptTest {
    // Equal labels/paths aren't the same mounted object.
    private data class FakeDb(val label: String)
    private data class FakeSettings(val label: String)

    @Test
    fun realActivationRequiresAnOpenUniqueRegisteredStoreAndExplicitSwitch() {
        val db = FakeDb("same")
        val equalButDistinct = db.copy()
        val registry = linkedMapOf("a" to db)
        val activations = LearnStoreActivations<FakeDb>()
        assertNull(activations.current("a", db, true, registry))
        activations.didSwitch("a", db)
        assertNull(activations.current("a", db, false, registry))
        assertNull(activations.current("a", equalButDistinct, true, registry))
        assertNull(activations.current("b", db, true, registry))
        assertNull(activations.current("a", db, true, emptyMap()))
        assertNull(activations.current("a", db, true, mapOf("a" to equalButDistinct)))
        val initial = requireNotNull(activations.current("a", db, true, registry))
        registry["b"] = equalButDistinct
        assertSame(initial, activations.current("a", db, true, registry))
        registry["alias"] = db
        assertNull(activations.current("a", db, true, registry))
        registry.remove("alias")
        activations.revokeForClear(db) // Production also revokes a mounted alias on close.
        assertNotSame(initial, activations.current("a", db, true, registry))
    }

    @Test
    fun activationIsRetiredByRealSwitchFailedSwitchAndSameStoreClear() {
        val first = FakeDb("first")
        val second = FakeDb("second")
        val registry = mapOf("a" to first, "b" to second)
        val activations = LearnStoreActivations<FakeDb>()
        activations.didSwitch("a", first)
        val original = requireNotNull(activations.current("a", first, true, registry))
        activations.willSwitch("a")
        activations.didSwitch("a", first)
        activations.revokeForClear(second)
        assertSame(original, activations.current("a", first, true, registry))

        activations.willSwitch("b") // Factory may fail before didSwitch. Never revive old activation.
        assertNull(activations.current("a", first, true, registry))
        activations.willSwitch("a")
        activations.didSwitch("a", first)
        val afterFailedSwitch = requireNotNull(activations.current("a", first, true, registry))
        assertNotSame(original, afterFailedSwitch)
        activations.willSwitch("b")
        activations.didSwitch("b", second)
        assertNull(activations.current("a", first, true, registry))
        activations.willSwitch("a")
        activations.didSwitch("a", first)
        val afterAba = requireNotNull(activations.current("a", first, true, registry))
        assertNotSame(afterFailedSwitch, afterAba)
        activations.revokeForClear(first)
        assertNotSame(afterAba, activations.current("a", first, true, registry))
    }

    @Test
    fun attachmentUsesReferenceIdentityAndRetiresAbaWithoutAcceptingEqualObject() {
        val attachments = LearnSettingsAttachments<FakeSettings>()
        val absent = attachments.current()
        assertNull(absent.settings)
        val a = FakeSettings("same")
        val b = a.copy()
        attachments.attach(a)
        val first = attachments.current()
        assertSame(a, first.settings)
        assertFalse(attachments.withCurrent(absent) { error("previous attachment") })
        attachments.attach(a)
        assertSame(first, attachments.current())
        attachments.attach(b)
        val other = attachments.current()
        assertNotSame(first, other)
        assertFalse(attachments.withCurrent(first) { error("foreign attachment") })
        attachments.attach(a)
        val again = attachments.current()
        assertNotSame(first, again)
        assertSame(a, again.settings)
        assertFalse(attachments.withCurrent(first) { error("attachment ABA") })
        assertFalse(attachments.withCurrent(other) { error("stale attachment") })
        var calls = 0
        assertTrue(attachments.withCurrent(again) { calls++ })
        assertEquals(1, calls)
    }

    @Test
    fun oldAttachmentObservableRevokesSynchronouslyAndNeverRevivesAcrossAba() {
        val attachments = LearnSettingsAttachments<FakeSettings>()
        val a = FakeSettings("equal")
        val b = a.copy()
        val absent = attachments.current()
        assertTrue(absent.isCurrent.value)
        attachments.attach(a)
        val first = attachments.current()
        assertFalse(absent.isCurrent.value)
        assertTrue(first.isCurrent.value)
        attachments.attach(a)
        assertSame(first, attachments.current())
        assertTrue(first.isCurrent.value)
        attachments.attach(b)
        val different = attachments.current()
        assertFalse(first.isCurrent.value)
        assertTrue(different.isCurrent.value)
        attachments.attach(a)
        val again = attachments.current()
        assertFalse(first.isCurrent.value)
        assertFalse(different.isCurrent.value)
        assertTrue(again.isCurrent.value)
    }

    @Test
    fun frozenSettingsOwnerDoesNotAdoptDifferentStudyModeOrLearner() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val original = requireNotNull(settings.generalLearningOwnership.first())
        assertEquals(LearnerProfile.DEFAULT_PROFILE_ID, original.learner.profileId)
        assertTrue(settings.withCurrentGeneralLearningOwnership(original) {})
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertFalse(settings.withCurrentGeneralLearningOwnership(original) { error("study ABA") })

        settings.updatePurchases(com.shohlabs.langlearn.domain.model.StudyPlan.PRO, false)
        val child = requireNotNull(settings.addProfile("Child", "", "", kind = ProfileKind.CHILD))
        val childOwner = requireNotNull(settings.generalLearningOwnership.first())
        assertEquals(child.id, childOwner.learner.profileId)
        assertEquals(ProfileKind.CHILD, childOwner.kind)
        assertFalse(settings.withCurrentGeneralLearningOwnership(original) { error("wrong learner") })
        settings.switchProfile(original.learner.profileId)
        assertFalse(settings.withCurrentGeneralLearningOwnership(childOwner) { error("stale child") })
        assertFalse(settings.withCurrentGeneralLearningOwnership(original) { error("learner ABA") })
    }

    @Test
    fun queuedSettingsAdmissionCannotAdoptSameIdRestore() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val restore = launch(start = CoroutineStart.UNDISPATCHED) {
            settings.withSavedRowsRestore {
                held.complete(Unit)
                release.await()
            }
        }
        held.await()
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            settings.withCurrentGeneralLearningOwnership(owner) { error("old renderer") }
        }
        release.complete(Unit)
        restore.join()
        assertFalse(pending.await())
        assertTrue(settings.withCurrentGeneralLearningOwnership(
            requireNotNull(settings.generalLearningOwnership.first()),
        ) {})
    }
}
