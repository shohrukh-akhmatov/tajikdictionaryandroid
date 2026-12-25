package com.shohlabs.langlearn.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyOnlyActionTest {
    @Test fun freshRequiredConsentTakesPriorityOverPrivacyOptions() {
        assertEquals(PrivacyOnlyAction.CONSENT_FORM, privacyOnlyNextAction(true, true, PrivacyOptionsStatus.REQUIRED))
        assertEquals(PrivacyOnlyAction.CONSENT_FORM, privacyOnlyNextAction(true, true, PrivacyOptionsStatus.NOT_REQUIRED))
    }

    @Test fun privacyOptionsOnlyWhenRequiredByFreshStatus() {
        assertEquals(PrivacyOnlyAction.PRIVACY_OPTIONS, privacyOnlyNextAction(false, true, PrivacyOptionsStatus.REQUIRED))
        assertEquals(PrivacyOnlyAction.NOT_REQUIRED, privacyOnlyNextAction(false, true, PrivacyOptionsStatus.NOT_REQUIRED))
        assertEquals(PrivacyOnlyAction.UNAVAILABLE, privacyOnlyNextAction(false, true, PrivacyOptionsStatus.UNKNOWN))
        assertEquals(PrivacyOnlyAction.UNAVAILABLE, privacyOnlyNextAction(false, false, PrivacyOptionsStatus.NOT_REQUIRED))
    }

    @Test fun cancelOrCompetingLaunchRetiresTicketAndLateCompletionCannotRetireNewAction() {
        val visit = PrivacyOnlyVisit()
        val first = visit.begin()
        assertTrue(visit.current(first))
        visit.retire()
        assertFalse(visit.current(first))
        val second = visit.begin()
        assertFalse(visit.finish(first))
        assertTrue(visit.current(second))
        assertTrue(visit.finish(second))
        assertFalse(visit.current(second))
    }
}
