package com.shohlabs.langlearn.data.referrals

import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudRestoreConsentGateTest {
    @Test fun cloudRestoreRequiresPlusOrProAdultConsentSameOwnerAndFreshReadback() {
        for (plan in listOf(StudyPlan.PLUS, StudyPlan.PRO)) {
            assertTrue(
                CloudRestoreAdmission.canRestoreFromCloud(
                    plan = plan, profileKind = ProfileKind.ADULT,
                    explicitConsentConfirmed = true, sameOwnerVerified = true, freshReadbackVerified = true,
                ),
            )
        }
        for (plan in listOf(StudyPlan.FREE, StudyPlan.AD_FREE)) {
            assertFalse(
                CloudRestoreAdmission.canRestoreFromCloud(
                    plan = plan, profileKind = ProfileKind.ADULT,
                    explicitConsentConfirmed = true, sameOwnerVerified = true, freshReadbackVerified = true,
                ),
            )
        }
        assertFalse(
            CloudRestoreAdmission.canRestoreFromCloud(
                plan = StudyPlan.PLUS, profileKind = ProfileKind.CHILD,
                explicitConsentConfirmed = true, sameOwnerVerified = true, freshReadbackVerified = true,
            ),
        )
        assertFalse(
            CloudRestoreAdmission.canRestoreFromCloud(
                plan = StudyPlan.PLUS, profileKind = ProfileKind.ADULT,
                explicitConsentConfirmed = false, sameOwnerVerified = true, freshReadbackVerified = true,
            ),
        )
        assertFalse(
            CloudRestoreAdmission.canRestoreFromCloud(
                plan = StudyPlan.PLUS, profileKind = ProfileKind.ADULT,
                explicitConsentConfirmed = true, sameOwnerVerified = false, freshReadbackVerified = true,
            ),
        )
        assertFalse(
            CloudRestoreAdmission.canRestoreFromCloud(
                plan = StudyPlan.PLUS, profileKind = ProfileKind.ADULT,
                explicitConsentConfirmed = true, sameOwnerVerified = true, freshReadbackVerified = false,
            ),
        )
    }

    @Test fun localExportAndEssentialLearningRemainFreeAndAccountless() {
        assertTrue(CloudRestoreAdmission.isLocalExportFreeAndAccountless(isSignedIn = false))
        assertTrue(CloudRestoreAdmission.isEssentialLearningFreeWithoutAdsOrPlus(isSignedIn = false))
    }
}
