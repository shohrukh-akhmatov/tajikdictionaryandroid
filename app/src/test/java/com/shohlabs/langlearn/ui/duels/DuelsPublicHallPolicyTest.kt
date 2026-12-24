package com.shohlabs.langlearn.ui.duels

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuelsPublicHallPolicyTest {
    private val instance = Any()
    private fun owner(kind: ProfileKind, registered: Boolean) = PracticeOwnership(
        learner = SavedRowsOrigin("fixture", "generation"),
        mode = DictionaryMode.TJ_EN,
        studyModeEpoch = "mode",
        kind = kind,
        createdAtMs = 1L,
        registered = registered,
        settingsIdentity = instance,
    )

    @Test
    fun hallRequiresRegisteredAdultAndUnknownOrChildIsDenied() {
        for (childUi in listOf(false, true)) {
            assertFalse(allowsAdultHubOwner(null, childUi, registeredOnly = true))
            for (kind in ProfileKind.entries) {
                for (registered in listOf(false, true)) {
                    val candidate = owner(kind, registered)
                    assertEquals(!childUi && kind == ProfileKind.ADULT && registered,
                        allowsAdultHubOwner(candidate, childUi, registeredOnly = true))
                    assertEquals(!childUi && kind == ProfileKind.ADULT,
                        allowsAdultHubOwner(candidate, childUi, registeredOnly = false))
                }
            }
        }
    }

    @Test
    fun explicitControlsOnlyInResumedChainOutsideAnyMatchOrQueue() {
        for (segment in DuelsSegment.entries) {
            for (inMatch in listOf(false, true)) {
                for (queueing in listOf(false, true)) {
                    for (resumed in listOf(false, true)) {
                        assertEquals(segment == DuelsSegment.CHAIN && !inMatch && !queueing && resumed,
                            permitsExplicitHubAction(segment, inMatch, queueing, resumed))
                    }
                }
            }
        }
    }

    @Test
    fun retainedHubCallbacksCannotSurviveQueueMatchSegmentOrLifecycleAba() {
        val visit = ExplicitHubVisit()
        val rendered = visit.token
        assertFalse(visit.beforeChange(false, false))
        assertSame(rendered, visit.token)

        assertTrue(visit.beforeChange(false, true))
        val queue = visit.token
        assertNotSame(rendered, queue)
        assertTrue(visit.beforeChange(true, false))
        assertNotSame(rendered, visit.token)
        assertNotSame(queue, visit.token)

        val returned = visit.token
        val bot = Any()
        assertTrue(visit.beforeChange<Any?>(null, bot))
        assertTrue(visit.beforeChange<Any?>(bot, null))
        assertNotSame(returned, visit.token)

        val chain = visit.token
        assertTrue(visit.beforeChange(DuelsSegment.CHAIN, DuelsSegment.LEAGUES))
        assertTrue(visit.beforeChange(DuelsSegment.LEAGUES, DuelsSegment.CHAIN))
        assertNotSame(chain, visit.token)

        val resumed = visit.token
        visit.retire()
        assertNotSame(resumed, visit.token)
        val current = visit.token
        assertFalse(visit.beforeChange(DuelsSegment.CHAIN, DuelsSegment.CHAIN))
        assertSame(current, visit.token)
    }

    @Test
    fun collapsedLegacyEmptyResultIsUnconfirmedAndHallUrlHasNoIdentity() {
        assertEquals(ExplicitMatchesStatus.UNCONFIRMED, explicitMatchesStatus(false))
        assertEquals(ExplicitMatchesStatus.AVAILABLE, explicitMatchesStatus(true))
        val uri = URI(PUBLIC_CHAMPIONS_HALL_URL)
        assertEquals("https", uri.scheme)
        assertEquals("jahon.web.app", uri.host)
        assertEquals("/champions", uri.path)
        assertNull(uri.rawQuery)
        assertNull(uri.fragment)
        assertNull(uri.userInfo)
        assertTrue(uri.port == -1)
    }
    @Test
    fun rankedRequiresBothProvidersAndOriginalMount() {
        for (queue in listOf(false, true)) for (events in listOf(false, true)) for (mount in listOf(false, true)) {
            assertEquals(queue && events && mount, permitsRankedHubStart(queue, events, mount))
        }
    }

    @Test
    fun hallOnlyCurrentRegisteredAdultIdleLobbyOutsideMatchesOrQueue() {
        val adult = owner(ProfileKind.ADULT, true)
        assertTrue(permitsPublicHallAction(DuelsSegment.CHAIN, adult, false, false, false, true))
        assertFalse(permitsPublicHallAction(DuelsSegment.CHAMPIONSHIP, adult, false, false, false, true))
        assertFalse(permitsPublicHallAction(DuelsSegment.CHAIN, owner(ProfileKind.CHILD, true), false, false, false, true))
        assertFalse(permitsPublicHallAction(DuelsSegment.CHAIN, owner(ProfileKind.ADULT, false), false, false, false, true))
        assertFalse(permitsPublicHallAction(DuelsSegment.CHAIN, adult, true, false, false, true))
        assertFalse(permitsPublicHallAction(DuelsSegment.CHAIN, adult, false, true, false, true))
        assertFalse(permitsPublicHallAction(DuelsSegment.CHAIN, adult, false, false, true, true))
        assertFalse(permitsPublicHallAction(DuelsSegment.CHAIN, adult, false, false, false, false))
    }

    @Test
    fun idleBannerAndHallDenyEveryPendingQueuePrivateAndLifecycleCombination() {
        for (match in listOf(false, true))
            for (queue in listOf(false, true))
                for (recovery in listOf(false, true))
                    for (privateIdle in listOf(false, true))
                        for (invite in listOf(false, true))
                            for (resumed in listOf(false, true)) {
                                assertEquals(!match && !queue && !recovery && privateIdle && !invite && resumed,
                                    permitsIdleDuelLobby(match, queue, recovery, privateIdle, invite, resumed))
                            }
    }

    @Test
    fun publicHallCacheTtlIsBoundedAndNeverAcceptsClockRegression() {
        assertFalse(publicHallCacheFresh(null, 0L))
        assertFalse(publicHallCacheFresh(-1L, 0L))
        assertFalse(publicHallCacheFresh(100L, 99L))
        assertTrue(publicHallCacheFresh(100L, 100L))
        assertTrue(publicHallCacheFresh(100L, 600_099L))
        assertFalse(publicHallCacheFresh(100L, 600_100L))
        assertFalse(publicHallCacheFresh(100L, Long.MAX_VALUE))
        assertTrue(publicHallCacheFresh(Long.MAX_VALUE - 1L, Long.MAX_VALUE))
    }
}
