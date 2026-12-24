package com.shohlabs.langlearn.data.referrals

import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReferralWireAndConsentTest {
    @Test fun decodesExactWireFixtureResponsesAndRejectsInvalidPayloads() {
        val visit = ReferralWire.decode(
            ReferralOperation.RECORD_LINK_VISIT,
            """{"status":"no_reward","reason":"visit_only_no_benefit","bonusDays":0}""".toByteArray(),
        )
        assertEquals(ReferralReply.NoRewardVisit, visit)

        // Any non-zero visit reward must fail closed.
        assertEquals(
            ReferralReply.Unknown,
            ReferralWire.decode(
                ReferralOperation.RECORD_LINK_VISIT,
                """{"status":"no_reward","reason":"visit_only_no_benefit","bonusDays":7}""".toByteArray(),
            ),
        )

        val attrReq = ReferralAttributeRequest(
            requestId = "fix-attr-1", inviterUid = "inv", inviterBindingEpoch = "ei",
            inviteeConsentConfirmed = true,
        )
        assertNotNull(ReferralWire.encodeAttributeRequest(attrReq))
        assertNull(ReferralWire.encodeAttributeRequest(attrReq.copy(termsVersion = "wrong-v1")))

        val attrResp = ReferralWire.decode(
            ReferralOperation.ATTRIBUTE_REFERRAL,
            """{"status":"pending","attributionId":"ref-0000000000000001","termsVersion":"referrals-7plus7-v1","expiresAtMs":1768471200000}""".toByteArray(),
        )
        assertTrue(attrResp is ReferralReply.Attribution)
        assertEquals(ReferralStatusKind.PENDING, (attrResp as ReferralReply.Attribution).status)

        val miss = ReferralWire.decode(
            ReferralOperation.LOOKUP_ATTRIBUTION,
            """{"status":"unknown"}""".toByteArray(),
        )
        assertEquals(ReferralReply.Unknown, miss)

        val status = ReferralWire.decode(
            ReferralOperation.GET_OWNER_STATUS,
            """{"status":"ok","termsVersion":"referrals-7plus7-v1","rewardedThisMonth":0,"monthlyLimit":5,"bonusDaysThisYear":0,"annualBonusDayLimit":60,"entries":[{"attributionId":"ref-0000000000000001","role":"invitee","status":"pending","reason":null,"qualifiedCount":0,"requiredCount":5,"bonusDaysGranted":0,"updatedAtMs":1767261600000}]}""".toByteArray(),
        )
        assertTrue(status is ReferralReply.OwnerStatus)
        val ownerStatus = status as ReferralReply.OwnerStatus
        assertEquals(5, ownerStatus.monthlyLimit)
        assertEquals(60, ownerStatus.annualBonusDayLimit)
        assertEquals(1, ownerStatus.entries.size)
        assertEquals("ref-0000000000000001", ownerStatus.entries[0].attributionId)
        assertEquals("invitee", ownerStatus.entries[0].role)
        assertEquals(ReferralStatusKind.PENDING, ownerStatus.entries[0].status)
        assertNull(ownerStatus.entries[0].reason)
        assertEquals(0, ownerStatus.entries[0].qualifiedCount)
        assertEquals(5, ownerStatus.entries[0].requiredCount)
        assertEquals(0, ownerStatus.entries[0].bonusDaysGranted)

        val spaced = ReferralWire.decode(
            ReferralOperation.GET_OWNER_STATUS,
            """{"status":"ok","termsVersion":"referrals-7plus7-v1","rewardedThisMonth":1,"monthlyLimit":5,"bonusDaysThisYear":7,"annualBonusDayLimit":60,"entries" : [{"attributionId":"ref-0000000000000002","role":"inviter","status":"granted","reason":"ok","qualifiedCount":5,"requiredCount":5,"bonusDaysGranted":7,"updatedAtMs":1767261600000}]}""".toByteArray(),
        )
        assertTrue(spaced is ReferralReply.OwnerStatus)
        assertEquals("ok", (spaced as ReferralReply.OwnerStatus).entries[0].reason)

        assertEquals(
            ReferralReply.Unavailable,
            ReferralWire.decode(ReferralOperation.GET_OWNER_STATUS, """{"status":"unavailable"}""".toByteArray()),
        )
        assertEquals(
            ReferralReply.Unknown,
            ReferralWire.decode(ReferralOperation.GET_OWNER_STATUS, """{"status":"maintenance"}""".toByteArray()),
        )
        assertEquals(
            ReferralReply.Unknown,
            ReferralWire.decode(
                ReferralOperation.GET_OWNER_STATUS,
                """{"status":"ok","termsVersion":"referrals-7plus7-v1","rewardedThisMonth":0,"monthlyLimit":5,"bonusDaysThisYear":0,"annualBonusDayLimit":60,"entries":[{"attributionId":"ref-0000000000000003","role":"invitee","status":"rejected","reason":"bad reason!","qualifiedCount":0,"requiredCount":5,"bonusDaysGranted":0,"updatedAtMs":1767261600000}]}""".toByteArray(),
            ),
        )
    }

    @Test fun retiredRewardsStayDisabledEvenWithVerifiedConsentAndProvider() {
        assertFalse(
            ReferralConsentGate.canShareOrAccept(
                serviceAvailable = true, ownerRegistered = true, profileKind = ProfileKind.ADULT,
                termsShownBeforeAction = true, explicitConsentConfirmed = true,
                termsVersion = ReferralWire.TERMS_VERSION,
            ),
        )
        assertFalse(
            ReferralConsentGate.canShareOrAccept(
                serviceAvailable = false, ownerRegistered = true, profileKind = ProfileKind.ADULT,
                termsShownBeforeAction = true, explicitConsentConfirmed = true,
                termsVersion = ReferralWire.TERMS_VERSION,
            ),
        )
        assertFalse(
            ReferralConsentGate.canShareOrAccept(
                serviceAvailable = true, ownerRegistered = true, profileKind = ProfileKind.CHILD,
                termsShownBeforeAction = true, explicitConsentConfirmed = true,
                termsVersion = ReferralWire.TERMS_VERSION,
            ),
        )
        assertFalse(
            ReferralConsentGate.canShareOrAccept(
                serviceAvailable = true, ownerRegistered = true, profileKind = ProfileKind.ADULT,
                termsShownBeforeAction = false, explicitConsentConfirmed = true,
                termsVersion = ReferralWire.TERMS_VERSION,
            ),
        )
        assertFalse(
            ReferralConsentGate.canShareOrAccept(
                serviceAvailable = true, ownerRegistered = true, profileKind = ProfileKind.ADULT,
                termsShownBeforeAction = true, explicitConsentConfirmed = false,
                termsVersion = ReferralWire.TERMS_VERSION,
            ),
        )
    }
}
