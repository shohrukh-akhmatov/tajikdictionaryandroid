package com.shohlabs.langlearn.ui.today

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PrivateFirstResponseTest {
    @Test fun keepsOneImmutableFirstResponse() {
        val empty = PrivateFirstResponse.empty()
        val accepted = empty.submit("  first attempt  ")
        assertEquals("  first attempt  ", accepted.submitted)
        assertSame(accepted, accepted.submit("replacement"))
    }

    @Test fun authoredExampleRequiresSubmissionAndExplicitRequest() {
        val empty = PrivateFirstResponse.empty()
        assertNull(empty.requestReview("synthetic model").visibleReview("synthetic model"))
        val submitted = empty.submit("original")
        assertNull(submitted.visibleReview("synthetic model"))
        assertNull(submitted.requestReview<String>(null).visibleReview("synthetic model"))
        val reviewing = submitted.requestReview("synthetic model")
        assertEquals("synthetic model", reviewing.visibleReview("synthetic model"))
        assertEquals("original", reviewing.submit("retry").submitted)
        assertNull(PrivateFirstResponse.empty().visibleReview("synthetic model"))
    }

    @Test fun rejectsBlankAndOverLimitButAcceptsLimitExactly() {
        val empty = PrivateFirstResponse.empty()
        assertSame(empty, empty.submit(" \n "))
        assertSame(empty, empty.submit("😀".repeat(1001)))
        assertEquals(2000, empty.submit("😀".repeat(1000)).submitted?.length)
    }

    @Test fun freshDialogDoesNotInheritPreviousAnswer() {
        val accepted = PrivateFirstResponse.empty().submit("first")
        assertEquals("first", accepted.submitted)
        assertNull(PrivateFirstResponse.empty().submitted)
    }
}
