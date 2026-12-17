package com.shohlabs.langlearn.ui.today

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test

class PrivatePreviewInputTest {
    @Test fun pendingAndResolvedAbsenceAreDistinct() {
        assertNotEquals(PrivatePreviewLoad.Loading, PrivatePreviewLoad.resolved<String>(null))
        assertEquals(PrivatePreviewLoad.Absent, PrivatePreviewLoad.resolved<String>(null))
        assertEquals(PrivatePreviewLoad.Available("loaded"), PrivatePreviewLoad.resolved("loaded"))
    }

    @Test fun overLimitPasteKeepsPreviousDraftAndSignalsRejection() {
        val atLimit = PrivatePreviewDraft().edit("😀".repeat(1000))
        assertFalse(atLimit.overLimit)
        assertEquals(2000, atLimit.text.length)
        val rejected = atLimit.edit(atLimit.text + "a")
        assertTrue(rejected.overLimit)
        assertEquals(atLimit.text, rejected.text)
        assertEquals(PrivatePreviewDraft("revised"), rejected.edit("revised"))
    }

    @Test fun submitRechecksLivePasteRejectionAndKeepsFirstValidSubmission() {
        val ready = PrivatePreviewAttempt.open().edit("  original answer  ")
        val rejected = ready.edit("a".repeat(2001))
        assertSame(rejected, rejected.submit())
        assertNull(rejected.response.submitted)
        assertNull(rejected.requestReview("sample").response.visibleReview("sample"))

        val accepted = rejected.edit("  original answer  ").submit()
        assertEquals("  original answer  ", accepted.response.submitted)
        assertSame(accepted, accepted.edit("revised").submit())
        assertNull(accepted.response.visibleReview("sample"))
        assertEquals("sample", accepted.requestReview("sample").response.visibleReview("sample"))
    }

    @Test fun reopenKeepsImmutableAnswerButRejectsAllOldDialogCallbacks() {
        val first = PrivatePreviewAttempt.open().edit("original").submit().requestReview("sample")
        val reopened = PrivatePreviewAttempt.open(first.response.submitted)
        assertNotEquals(first.session, reopened.session)
        assertEquals("original", reopened.response.submitted)
        assertNull(reopened.response.visibleReview("sample"))
        assertSame(reopened, PrivatePreviewAttempt.update(reopened, first.session) {
            error("stale dialog callback must never enter the live transform")
        })
        assertEquals(
            "sample",
            PrivatePreviewAttempt.update(reopened, reopened.session) { it.requestReview("sample") }
                ?.response?.visibleReview("sample"),
        )
        assertNull(PrivatePreviewAttempt.update(null, first.session) {
            error("a closed dialog must never enter the live transform")
        })
    }

    @Test fun ownerRetainsFirstCommitAcrossLazyItemRecreationAndRejectsOldItem() {
        val owner = PrivatePreviewCommitMemory()
        val route = PrivateTodayRoute("profile", "digest", Any())
        val firstItem = Any()
        owner.attach(route, firstItem)
        assertNull(owner.first(route, firstItem))
        val unsent = PrivatePreviewAttempt.open().edit("unsubmitted draft")
        owner.detach(firstItem)
        owner.attach(route, firstItem)
        assertEquals("unsubmitted draft", unsent.draft.text)
        assertEquals(PrivatePreviewDraft(), PrivatePreviewAttempt.open(owner.first(route, firstItem)).draft)
        assertFalse(owner.commit(route, firstItem, " "))
        assertTrue(owner.commit(route, firstItem, "  original  "))
        assertFalse(owner.commit(route, firstItem, "replacement"))
        owner.detach(firstItem)
        assertNull(owner.first(route, firstItem))
        assertFalse(owner.commit(route, firstItem, "stale callback"))
        val secondItem = Any()
        owner.attach(route, secondItem)
        assertEquals("  original  ", owner.first(route, secondItem))
        owner.detach(firstItem)
        assertTrue(owner.isCurrent(route, secondItem))
        assertFalse(owner.commit(route, firstItem, "late replacement"))
        val reopened = PrivatePreviewAttempt.open(owner.first(route, secondItem))
        assertEquals("  original  ", reopened.response.submitted)
        assertEquals(PrivatePreviewDraft(), reopened.draft)
        assertNull(reopened.response.visibleReview("sample"))
    }

    @Test fun ownerDiscardsOldRouteAndCannotBeRevivedAfterExit() {
        val owner = PrivatePreviewCommitMemory()
        val route = PrivateTodayRoute("profile", "digest", Any())
        val item = Any()
        owner.attach(route, item)
        assertTrue(owner.commit(route, item, "old response"))
        val newRevision = route.copy(revision = "new digest")
        owner.attach(newRevision, item)
        assertNull(owner.first(newRevision, item))
        assertTrue(owner.commit(newRevision, item, "next response"))
        val newActivation = newRevision.copy(activationToken = Any())
        owner.attach(newActivation, item)
        assertNull(owner.first(newActivation, item))
        owner.clearAndClose()
        owner.attach(newActivation, item)
        assertFalse(owner.isCurrent(newActivation, item))
        assertFalse(owner.commit(newActivation, item, "closed"))
    }

    @Test fun onlyExactBytesAtOrBelowLimitPass() {
        val hashOfAbc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertArrayEquals("abc".toByteArray(), "abc".byteInputStream().readPrivatePreviewVerified(3, hashOfAbc))
        assertNull("abc".byteInputStream().readPrivatePreviewVerified(2, hashOfAbc))
        assertNull("ABC".byteInputStream().readPrivatePreviewVerified(3, hashOfAbc))
        assertNull("abc\n".byteInputStream().readPrivatePreviewVerified(8, hashOfAbc))
    }
}
