package com.shohlabs.langlearn.ui.share

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import androidx.lifecycle.Lifecycle
import org.junit.Assert.*
import org.junit.Test

class ShareCardLeaseTest {
    private val identity = Any()
    private fun owner(profileId: String = "a", epoch: String = "1",
                      kind: ProfileKind = ProfileKind.ADULT, registered: Boolean = true,
                      createdAt: Long = 1L) =
        PracticeOwnership(SavedRowsOrigin(profileId, epoch), DictionaryMode.TJ_EN,
            "mode", kind, createdAt, registered, identity)

    @Test fun adultCurrentOnlyUnknownChildAndUnregisteredDenied() {
        val adult = owner()
        val frame = PracticePresentation()
        val lease = ShareCardLease(adult, frame)
        assertTrue(lease.admits(adult, frame))
        assertFalse(lease.admits(null, frame))
        val child = owner(kind = ProfileKind.CHILD)
        assertFalse(ShareCardLease(child, frame).admits(child, frame))
        val unregistered = owner(registered = false)
        assertFalse(ShareCardLease(unregistered, frame).admits(unregistered, frame))
        assertFalse(lease.admits(child, frame))
    }

    @Test fun profileAwayBackFrameAndSameIdReplacementCannotReuseShare() {
        val adult = owner()
        val frame = PracticePresentation()
        val lease = ShareCardLease(adult, frame)
        assertFalse(lease.admits(owner(profileId = "b", epoch = "2"), frame))
        assertFalse(lease.admits(owner(epoch = "3"), frame))
        assertFalse(lease.admits(owner(createdAt = 2L), frame))
        assertFalse(lease.admits(adult, PracticePresentation()))
        assertFalse(lease.admits(adult.copy(settingsIdentity = Any()), frame))
        val nextFrame = PracticePresentation()
        assertTrue(ShareCardLease(owner(epoch = "3"), nextFrame).admits(owner(epoch = "3"), nextFrame))
    }

    @Test fun backgroundCannotReuseDelayedActionOrPreviewAfterResume() {
        var activityResumed = false
        var mountedResumed = false
        val session = ShareForegroundSession { activityResumed && mountedResumed }
        session.refresh()
        assertNull(session.capture())
        activityResumed = true
        session.refresh()
        assertNull(session.capture())
        mountedResumed = true
        session.refresh()
        val first = requireNotNull(session.capture())
        assertTrue(session.admits(first))
        session.refresh() // duplicate resume does not invalidate current action
        assertSame(first, session.capture())

        // Activity is no longer RESUMED even before an observer runs.
        activityResumed = false
        assertFalse(session.admits(first))
        assertNull(session.capture())
        session.onLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        activityResumed = true
        session.onLifecycleEvent(Lifecycle.Event.ON_RESUME)
        val second = requireNotNull(session.capture())
        assertNotSame(first, second)
        assertFalse(session.admits(first))
        assertTrue(session.admits(second))

        // Navigation owner also revokes an otherwise foreground Activity.
        mountedResumed = false
        assertFalse(session.admits(second))
        session.onLifecycleEvent(Lifecycle.Event.ON_STOP)
        mountedResumed = true
        session.onLifecycleEvent(Lifecycle.Event.ON_RESUME)
        val third = requireNotNull(session.capture())
        assertFalse(session.admits(second))
        assertTrue(session.admits(third))

        session.onLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        assertFalse(session.admits(third))
        assertNull(session.capture())
    }
}
