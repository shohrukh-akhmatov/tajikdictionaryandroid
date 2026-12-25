package com.shohlabs.langlearn.ads

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BannerLoadPacingTest {
    private var nowMs = 1_000L

    @Before
    fun setUp() {
        BannerLoadPacing.resetForTests()
        nowMs = 1_000L
        BannerLoadPacing.clock = { nowMs }
    }

    @After
    fun tearDown() {
        BannerLoadPacing.resetForTests()
    }

    @Test
    fun `first load is allowed for each placement`() {
        assertTrue(BannerLoadPacing.shouldAllowLoad(AdPlacement.DICTIONARY_HOME_WORD))
        assertTrue(BannerLoadPacing.shouldAllowLoad(AdPlacement.SEARCH_RESULTS))
    }

    @Test
    fun `reload within cooldown is blocked only for the dispatched placement`() {
        BannerLoadPacing.recordDispatched(AdPlacement.DICTIONARY_HOME_WORD)

        nowMs += BannerLoadPacing.MIN_RELOAD_INTERVAL_MILLIS - 1L
        assertFalse(BannerLoadPacing.shouldAllowLoad(AdPlacement.DICTIONARY_HOME_WORD))
        assertTrue(BannerLoadPacing.shouldAllowLoad(AdPlacement.DICTIONARY_HOME_WEEKLY_GOAL))
        assertTrue(BannerLoadPacing.shouldAllowLoad(AdPlacement.SEARCH_RESULTS))
    }

    @Test
    fun `reload is allowed once cooldown elapses`() {
        BannerLoadPacing.recordDispatched(AdPlacement.SEARCH_RESULTS)

        nowMs += BannerLoadPacing.MIN_RELOAD_INTERVAL_MILLIS
        assertTrue(BannerLoadPacing.shouldAllowLoad(AdPlacement.SEARCH_RESULTS))
    }

    @Test
    fun `clock moving backwards fails open rather than sticking closed`() {
        nowMs = 50_000L
        BannerLoadPacing.recordDispatched(AdPlacement.HISTORY_LIST)

        nowMs = 10_000L
        assertTrue(BannerLoadPacing.shouldAllowLoad(AdPlacement.HISTORY_LIST))
    }

    @Test
    fun `reset clears recorded timestamps`() {
        BannerLoadPacing.recordDispatched(AdPlacement.SAVED_LIST)
        assertFalse(BannerLoadPacing.shouldAllowLoad(AdPlacement.SAVED_LIST))

        BannerLoadPacing.resetForTests()
        assertTrue(BannerLoadPacing.shouldAllowLoad(AdPlacement.SAVED_LIST))
    }
}
