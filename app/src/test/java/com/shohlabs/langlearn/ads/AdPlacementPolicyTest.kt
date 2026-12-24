package com.shohlabs.langlearn.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdPlacementPolicyTest {
    @Test
    fun exactTwelveInlinePlacementKeysAndRoutes() {
        val expected = mapOf(
            "dictionary_home_word" to setOf("search"),
            "dictionary_home_weekly_goal" to setOf("search"),
            "word_detail_card" to setOf("entry/{entryId}"),
            "word_detail_examples" to setOf("entry/{entryId}"),
            "grammar_library" to setOf("grammar_tab", "grammar?unitId={unitId}"),
            "grammar_lesson_end" to setOf("grammar_topic/{topicId}?step={step}"),
            "read_library" to setOf("watch", "reader", "reader_dictionary"),
            "learn_progress" to setOf("learn"),
            "search_results" to setOf("search"),
            "duels_lobby" to setOf("duels"),
            "history_list" to setOf("search"),
            "saved_list" to setOf("search"),
        )
        assertEquals(expected.keys, AdPlacement.entries.map { it.key }.toSet())
        val routes = expected.values.flatten().toSet() + setOf(
            null, "", "settings", "you", "progress", "learn_options", "game/{launchKey}",
            "study?topic={topic}", "placement", "grammar_test/{scopeType}/{targetId}",
            "grammar_placement", "listening", "fluency_sprint", "pronunciation_lab",
            "writing_studio", "duel_match", "matchmaking", "media_lesson", "vocabulary",
            "topic/{topic}", "entry/42", "grammar_guide", "wallet", "referral",
        )
        for (placement in AdPlacement.entries) {
            for (route in routes) {
                assertEquals("${placement.key}: $route", route in expected.getValue(placement.key), placement.matchesRoute(route))
            }
        }
    }

    @Test
    fun retiredMountCannotBeReusedByLateProviderCallback() {
        var permitted = true
        val visit = InlineBannerMount { permitted }
        assertTrue(visit.current())
        permitted = false
        assertFalse(visit.current())
        permitted = true
        assertFalse(visit.current()) // observed denial cannot be reversed by ABA
        val next = InlineBannerMount { permitted }
        assertTrue(next.current())
        next.retire()
        assertFalse(next.current())
        assertFalse(InlineBannerMount { error("stale route") }.current())
    }
    @Test fun eachDebugSlotUsesOfficialDemoUnitsAndReleaseIsDisabled() {
        val debug = com.shohlabs.langlearn.BuildConfig.DEBUG
        assertEquals(debug, com.shohlabs.langlearn.BuildConfig.ADS_ENABLED)
        for (placement in AdPlacement.entries) {
            val ids = placement.ids()
            if (debug) {
                assertTrue(ids?.google == "ca-app-pub-3940256099942544/9214589741")
                assertTrue(ids?.yandex == "demo-banner-yandex")
            } else {
                assertTrue(ids == null)
            }
        }
    }

    @Test fun changedWidthRetiresPreviouslyAdmittedSlotWithoutAnotherRequest() {
        val mount = InlineBannerMount { true }
        assertFalse(mount.admitWidth(299))
        assertTrue(mount.admitWidth(320))
        assertTrue(mount.admitWidth(320))
        assertFalse(mount.admitWidth(299))
        assertFalse(mount.admitWidth(320))
    }

}
