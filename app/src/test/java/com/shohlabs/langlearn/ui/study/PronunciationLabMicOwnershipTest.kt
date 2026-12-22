package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PronunciationLabMicOwnershipTest {
    @Test
    fun revokedPermissionSlotCannotBeReassignedBeforeOldOsCallbackDrains() {
        val gate = ShadowMicOwnership<String>()
        val old = gate.begin(gate.visit, "A/first-epoch")!!
        assertTrue(gate.awaitPermission(old))
        gate.revoke() // tab/clip/profile exit, even when same clip is revisited
        assertNull(gate.begin(gate.visit, "A/new-epoch"))
        assertFalse(gate.admitRecording(old))
        assertNull(gate.receivePermission())
        val current = gate.begin(gate.visit, "A/new-epoch")!!
        assertTrue(gate.awaitPermission(current))
        assertSame(current, gate.receivePermission())
        assertTrue(gate.admitRecording(current))
    }

    @Test
    fun staleRenderedRecordCannotMintReceiptForLaterVisit() {
        val gate = ShadowMicOwnership<String>()
        val renderedVisit = gate.visit
        gate.revoke()
        gate.revoke()
        assertNull(gate.begin(renderedVisit, "same-profile-same-clip"))
        assertNotNull(gate.begin(gate.visit, "same-profile-same-clip"))
    }

    @Test
    fun staleReceiptCannotConsumeNewPermissionOrStartOldTake() {
        val gate = ShadowMicOwnership<String>()
        val old = gate.begin(gate.visit, "old")!!
        assertTrue(gate.awaitPermission(old))
        gate.revoke()
        assertNull(gate.receivePermission())
        val current = gate.begin(gate.visit, "new")!!
        assertTrue(gate.awaitPermission(current))
        gate.abandon(old)
        assertFalse(gate.admitRecording(old))
        assertSame(current, gate.receivePermission())
        assertTrue(gate.admitRecording(current))
    }

    @Test
    fun oldStopOrTimeoutCannotFinishNewRecordingAfterAbaOrSameVisitRestart() {
        val gate = ShadowMicOwnership<String>()
        val old = gate.begin(gate.visit, "A")!!
        assertTrue(gate.admitRecording(old))
        assertTrue(gate.finishRecording(old))
        val sameVisit = gate.begin(gate.visit, "A")!!
        assertTrue(gate.admitRecording(sameVisit))
        assertFalse(gate.finishRecording(old))
        gate.revoke()
        gate.revoke()
        val current = gate.begin(gate.visit, "A")!!
        assertTrue(gate.admitRecording(current))
        assertFalse(gate.finishRecording(sameVisit))
        assertTrue(gate.finishRecording(current))
    }

    @Test
    fun pendingGrantDenialOrLaunchFailureReleasesOnlyMatchingRequest() {
        val gate = ShadowMicOwnership<String>()
        val denied = gate.begin(gate.visit, "A")!!
        assertTrue(gate.awaitPermission(denied))
        gate.abandon(denied) // finally must leave outstanding OS slot intact
        assertNull(gate.begin(gate.visit, "A"))
        assertSame(denied, gate.receivePermission())
        gate.abandon(denied)
        val failed = gate.begin(gate.visit, "A")!!
        assertTrue(gate.awaitPermission(failed))
        gate.failPermissionLaunch(failed)
        val retry = gate.begin(gate.visit, "A")!!
        assertTrue(gate.admitRecording(retry))
        assertTrue(gate.finishRecording(retry))
    }

    @Test
    fun oneRequestAtATimeAndRevocationClearsUnstartedAction() {
        val gate = ShadowMicOwnership<String>()
        val old = gate.begin(gate.visit, "A")!!
        assertNull(gate.begin(gate.visit, "A"))
        gate.revoke()
        val current = gate.begin(gate.visit, "B")!!
        assertFalse(gate.isCurrentRequest(old))
        gate.abandon(old)
        assertTrue(gate.isCurrentRequest(current))
        assertTrue(gate.admitRecording(current))
    }
}
