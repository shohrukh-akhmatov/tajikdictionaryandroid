package com.shohlabs.langlearn.data.cloud

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseSyncClientConfigTest {
    @Test
    fun parsesFirebaseHostingFlatRemoteConfigObject() {
        val raw = """
            {
              "brand": "Jahon",
              "duelsBackend": "firebase",
              "duelLeaguesEnabled": false,
              "maxInterstitialsPerDay": 4
            }
        """.trimIndent()
        val parsed = SupabaseSyncClient.parseRemoteConfig(raw, RemoteEconomyConfig(duelsBackend = "supabase", duelLeaguesEnabled = true))
        assertNotNull(parsed)
        assertEquals("firebase", parsed!!.duelsBackend)
        assertFalse(parsed.duelLeaguesEnabled)
        assertEquals(4, parsed.interstitialMaxPerDay)
    }

    @Test
    fun rejectsBlankOrMalformedConfigAndPreservesDefaultsOnPartialObject() {
        assertNull(SupabaseSyncClient.parseRemoteConfig("", RemoteEconomyConfig()))
        assertNull(SupabaseSyncClient.parseRemoteConfig("   ", RemoteEconomyConfig()))
        assertNull(SupabaseSyncClient.parseRemoteConfig("{not closed", RemoteEconomyConfig()))

        val defaults = RemoteEconomyConfig(duelsBackend = "supabase", duelLeaguesEnabled = true, interstitialMaxPerDay = 3)
        val parsed = SupabaseSyncClient.parseRemoteConfig("""{"brand": "Jahon"}""", defaults)
        assertNotNull(parsed)
        assertEquals(defaults, parsed)
    }

    @Test
    fun legacySupabaseCallsShortCircuitWhenRetired() = runBlocking {
        assertFalse(SupabaseSyncClient.duelRegisterToken("test-install", "test-secret"))
        val mm = SupabaseSyncClient.duelMatchmake("test-install", "test-secret", "enqueue")
        assertEquals("error", mm.status)
        assertEquals("OFFLINE", mm.error)
        assertFalse(SupabaseSyncClient.duelSetLeagueOptOut("test-install", "test-secret", "en", true))
        assertTrue(SupabaseSyncClient.duelGetActiveMatches("test-install", "test-secret").isEmpty())
    }
}
