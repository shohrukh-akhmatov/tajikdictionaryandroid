package com.shohlabs.langlearn.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterstitialPacingTest {
    @Test
    fun adultAdmissionRetiresOnChildSwitchAndDoesNotReviveFromABA() {
        val oldChild = AdsManager.isChildProfileActive
        val first = AdsManager.AdultAuthority { true }
        val next = AdsManager.AdultAuthority { true }
        val unresolved = AdsManager.AdultAuthority { false }
        try {
            AdsManager.isChildProfileActive = false
            AdsManager.bindAdultAuthority(unresolved)
            assertFalse(AdsManager.admitsAdSdkStart(unresolved))
            AdsManager.bindAdultAuthority(first)
            assertTrue(AdsManager.admitsAdSdkStart(first))
            AdsManager.isChildProfileActive = true
            assertFalse(AdsManager.admitsAdSdkStart(first))
            AdsManager.isChildProfileActive = false
            AdsManager.bindAdultAuthority(first)
            assertFalse(AdsManager.admitsAdSdkStart(first))
            AdsManager.bindAdultAuthority(next)
            assertTrue(AdsManager.admitsAdSdkStart(next))
            AdsManager.releaseAdultAuthority(first) // cannot revoke a newer owner
            assertTrue(AdsManager.admitsAdSdkStart(next))
        } finally {
            AdsManager.releaseAdultAuthority(next)
            AdsManager.releaseAdultAuthority(first)
            AdsManager.isChildProfileActive = oldChild
        }
    }

    @Test
    fun ownerPredicateIsCheckedOnEveryAdmission() {
        val oldChild = AdsManager.isChildProfileActive
        var current = true
        val owner = AdsManager.AdultAuthority { current }
        try {
            AdsManager.isChildProfileActive = false
            AdsManager.bindAdultAuthority(owner)
            assertTrue(AdsManager.admitsAdSdkStart(owner))
            current = false
            assertFalse(AdsManager.admitsAdSdkStart(owner))
            current = true
            AdsManager.bindAdultAuthority(owner)
            assertFalse(AdsManager.admitsAdSdkStart(owner))
            AdsManager.releaseAdultAuthority(owner)
        } finally {
            AdsManager.releaseAdultAuthority(owner)
            AdsManager.isChildProfileActive = oldChild
        }
    }

    @Test
    fun staleBindCannotRevokeCurrentAdultAndFocusIsNotIdentity() {
        val oldChild = AdsManager.isChildProfileActive
        var firstCurrent = true
        var focused = true
        val a = AdsManager.AdultAuthority { firstCurrent }
        val b = AdsManager.AdultAuthority(stillCurrent = { true }, mayDispatch = { focused })
        val unknown = AdsManager.AdultAuthority { false }
        try {
            AdsManager.isChildProfileActive = false
            AdsManager.bindAdultAuthority(a)
            firstCurrent = false
            AdsManager.bindAdultAuthority(b)
            AdsManager.bindAdultAuthority(a)
            AdsManager.bindAdultAuthority(unknown)
            assertTrue(AdsManager.admitsAdSdkStart(b))
            focused = false
            assertFalse(AdsManager.admitsAdSdkStart(b))
            focused = true
            assertTrue(AdsManager.admitsAdSdkStart(b))
        } finally {
            AdsManager.releaseAdultAuthority(a)
            AdsManager.releaseAdultAuthority(b)
            AdsManager.isChildProfileActive = oldChild
        }
    }

    @Test
    fun sdkLegNeverRetriesAmbiguousDispatchOrAcceptsLateAcknowledgement() {
        val unknown = AdsManager.SdkInitLeg()
        assertTrue(unknown.result == null)
        unknown.begin()
        unknown.finish(false)
        unknown.finish(true)
        assertFalse(unknown.acknowledged)
        assertTrue(unknown.result?.isCompleted == true)
        val other = AdsManager.SdkInitLeg()
        assertTrue(other.result == null)
        other.begin()
        other.finish(true)
        other.finish(false)
        assertTrue(other.acknowledged)
        val skipped = AdsManager.SdkInitLeg()
        skipped.skipIfUndispatched()
        assertTrue(skipped.ready)
        assertFalse(skipped.acknowledged)
        assertEquals(AdsManager.SdkInitLeg.State.SKIPPED, skipped.state)
    }

}
