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
            """{"status":"ok","termsVersion":"referrals-7plus7-v1","rewardedThisMonth":0,"monthlyLimit":5,"bonusDaysThisYear":0,"annualBonusDayLimit":60,"entries":[]}""".toByteArray(),
        )
        assertTrue(status is ReferralReply.OwnerStatus)
        assertEquals(5, (status as ReferralReply.OwnerStatus).monthlyLimit)
        assertEquals(60, status.annualBonusDayLimit)
    }

    @Test fun consentGateExcludesChildMissingProviderAndUndisclosedTerms() {
        assertTrue(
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
