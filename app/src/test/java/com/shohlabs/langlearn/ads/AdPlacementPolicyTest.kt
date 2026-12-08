package com.shohlabs.langlearn.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.shohlabs.langlearn.ui.bannerPlacementForRoute

class AdPlacementPolicyTest {

    @Test
    fun `settings and trainer sessions never show banner ads`() {
        val suppressedRoutes = listOf(
            null,
            "settings",
            "game",
            "game?source=smart",
            "game?source={source}&topic={topic}&roundSize={roundSize}&starter={starter}",
            "study",
            "study?topic=food",
            "study?topic={topic}",
            "placement",
        )
        for (route in suppressedRoutes) {
            assertNull("Expected no banner for route=$route", bannerPlacementForRoute(route, showOnboarding = false, isChildProfile = false))
        }
    }

    @Test
    fun `onboarding and child profiles suppress all banner ads`() {
        assertNull(bannerPlacementForRoute("search", showOnboarding = true, isChildProfile = false))
        assertNull(bannerPlacementForRoute("entry/42", showOnboarding = true, isChildProfile = false))
        assertNull(bannerPlacementForRoute("search", showOnboarding = false, isChildProfile = true))
        assertNull(bannerPlacementForRoute("entry/42", showOnboarding = false, isChildProfile = true))
    }

    @Test
    fun `every other page shows banner and word detail shows entry banner`() {
        val regularRoutes = listOf("search", "topic/{topic}", "learn", "progress", "favorites", "history", "grammar", "vocabulary")
        for (route in regularRoutes) {
            assertEquals("Expected BANNER for route=$route", AdPlacement.BANNER, bannerPlacementForRoute(route, showOnboarding = false, isChildProfile = false))
        }
        assertEquals(AdPlacement.ENTRY_BANNER, bannerPlacementForRoute("entry/123", showOnboarding = false, isChildProfile = false))
        assertEquals(AdPlacement.ENTRY_BANNER, bannerPlacementForRoute("entry/{entryId}", showOnboarding = false, isChildProfile = false))
    }
}
