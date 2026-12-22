package com.shohlabs.langlearn.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LaunchRequestLocalNavigationTest {
    @Test
    fun externalSocialValuesCannotBecomeLocalOrPendingRoutes() {
        val requests = listOf(
            LaunchRequest(referralCode = "REFERRAL", seq = 1),
            LaunchRequest(challengeCode = "CHALLENGE", seq = 2),
            LaunchRequest(duelInviteCode = "DUEL", seq = 3),
            LaunchRequest(referralCode = " ", seq = 4),
            LaunchRequest(duelInviteCode = "DUEL", seq = 0),
        )
        requests.forEach { request ->
            assertEquals(LaunchRequest(seq = request.seq), request.localNavigationOnly())
        }
    }

    @Test
    fun mixedSocialIngressDiscardsEveryLocalFieldAndKeepsSequence() {
        val local = LaunchRequest(
            query = "apple",
            entryId = 5,
            openPractice = true,
            openSearch = true,
            grammarTargetId = "A1-T01",
            watchLessonId = "W01",
            seq = 9,
        )
        listOf(
            local.copy(referralCode = "r"),
            local.copy(challengeCode = "c"),
            local.copy(duelInviteCode = "d"),
        ).forEach { assertEquals(LaunchRequest(seq = 9), it.localNavigationOnly()) }
        assertSame(local, local.localNavigationOnly())
    }

    @Test
    fun ordinaryLocalNavigationsRemainUnchanged() {
        listOf(
            LaunchRequest(),
            LaunchRequest(query = "test", seq = 3),
            LaunchRequest(entryId = 42, seq = 4),
            LaunchRequest(openPractice = true, seq = 5),
            LaunchRequest(openSearch = true, seq = 6),
            LaunchRequest(grammarTargetId = "A2-T01", seq = 7),
            LaunchRequest(watchLessonId = "W2", seq = 8),
        ).forEach { assertSame(it, it.localNavigationOnly()) }
    }
}
