package com.shohlabs.langlearn.ui.you

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouOnlinePrivacyTest {
    private val adult = LearnerProfile.defaultProfile().copy(
        id = "verified", kind = ProfileKind.ADULT, createdAtMs = 100L,
    )
    private val settings = Any()
    private val committed = PracticeOwnership(
        learner = SavedRowsOrigin(adult.id, "activation"),
        mode = DictionaryMode.TJ_EN,
        studyModeEpoch = "mode",
        kind = adult.kind,
        createdAtMs = adult.createdAtMs,
        registered = true,
        settingsIdentity = settings,
    )
    private val frame = PracticePresentation(savedEpoch = "activation")

    @Test
    fun exactRegisteredAdultSeesOnlyInformationalUnavailableNotice() {
        assertTrue(showUnavailableOnlineProfileFeatures(committed, adult, frame, frame))
        assertFalse(showUnavailableOnlineProfileFeatures(null, adult, frame, frame))
        assertFalse(showUnavailableOnlineProfileFeatures(committed.copy(registered = false), adult, frame, frame))
    }

    @Test
    fun childOrMismatchCannotSeeOnlineSectionsEvenWithAdultCachedProfile() {
        val child = adult.copy(kind = ProfileKind.CHILD)
        val childOwner = committed.copy(kind = ProfileKind.CHILD)
        assertFalse(showUnavailableOnlineProfileFeatures(childOwner, child, frame, frame))
        assertFalse(showUnavailableOnlineProfileFeatures(childOwner, adult, frame, frame))
        assertFalse(showUnavailableOnlineProfileFeatures(committed, child, frame, frame))
        assertFalse(showUnavailableOnlineProfileFeatures(committed, adult.copy(id = "other"), frame, frame))
        assertFalse(showUnavailableOnlineProfileFeatures(committed, adult.copy(createdAtMs = 101L), frame, frame))
    }

    @Test
    fun retiredFrameAndSameIdRestoreCannotReuseNoticeGate() {
        val replacement = PracticePresentation(savedEpoch = "activation")
        assertFalse(showUnavailableOnlineProfileFeatures(committed, adult, frame, replacement))
        val restoredFrame = PracticePresentation(savedEpoch = "restored")
        assertFalse(showUnavailableOnlineProfileFeatures(committed, adult, restoredFrame, restoredFrame))
        val restored = committed.copy(learner = SavedRowsOrigin(adult.id, "restored"))
        assertTrue(showUnavailableOnlineProfileFeatures(restored, adult, restoredFrame, restoredFrame))
        val blocked = PracticePresentation(blocked = true)
        assertFalse(showUnavailableOnlineProfileFeatures(restored, adult, blocked, blocked))
    }
}
