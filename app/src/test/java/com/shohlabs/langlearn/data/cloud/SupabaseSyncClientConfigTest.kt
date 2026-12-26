package com.shohlabs.langlearn.data.cloud

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseSyncClientConfigTest {
    @Test
    fun configGateSharesFreshSuccessAndBoundsFailedAttemptCooldown() = runBlocking {
        var now = 1L
        val gate = RemoteConfigRequestGate { now }
        val config = RemoteEconomyConfig(dailyDueCap = 17)
        var current: RemoteEconomyConfig? = null
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        suspend fun attempt(): RemoteEconomyConfig {
            calls++
            started.complete(Unit)
            release.await()
            current = config
            return config
        }
        val first = async(start = CoroutineStart.UNDISPATCHED) { gate.refresh({ current }, ::attempt) }
        started.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { gate.refresh({ current }, ::attempt) }
        release.complete(Unit)
        assertEquals(config, first.await())
        assertEquals(config, second.await())
        assertEquals(1, calls)

        current = null
        suspend fun failure(): RemoteEconomyConfig? { calls++; return null }
        assertNull(gate.refresh({ current }, ::failure))
        repeat(4) { assertNull(gate.refresh({ current }, ::failure)) }
        assertEquals(2, calls)
        now += 29_999_999_999L
        assertNull(gate.refresh({ current }, ::failure))
        assertEquals(2, calls)
        now++
        assertNull(gate.refresh({ current }, ::failure))
        assertEquals(3, calls)
        // A separately available fresh cache must win even during cooldown.
        current = config
        assertEquals(config, gate.refresh({ current }, ::failure))
        assertEquals(3, calls)
    }

    @Test
    fun configGateTreatsRejectedPostPersistenceFreshnessAsFailure() = runBlocking {
        var monotonic = 100L
        var wallClock = 1_000L
        val gate = RemoteConfigRequestGate { monotonic }
        var calls = 0
        val config = RemoteEconomyConfig(duelLeaguesEnabled = true)
        val fetchedAt = wallClock
        val result = gate.refresh({ null }) {
            calls++
            // Simulate a wall-clock rollback while a persistence operation suspends.
            wallClock--
            config.takeIf { SupabaseSyncClient.isRemoteConfigFresh(wallClock, fetchedAt) }
        }
        assertNull(result)
        assertNull(gate.refresh({ null }) { calls++; config })
        assertEquals(1, calls)
        monotonic += 30_000_000_000L
        assertEquals(config, gate.refresh({ null }) { calls++; config })
        assertEquals(2, calls)
    }

    @Test
    fun configGateCancelledAttemptReleasesLockAndCoolsDown() = runBlocking {
        var now = 100L
        val gate = RemoteConfigRequestGate { now }
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            gate.refresh({ null }) {
                calls++
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        pending.cancelAndJoin()
        assertNull(gate.refresh({ null }) { calls++; null })
        assertEquals(1, calls)
        now += 30_000_000_000L
        assertNotNull(gate.refresh({ null }) { calls++; RemoteEconomyConfig() })
        assertEquals(2, calls)
    }

    @Test
    fun configCacheFreshnessRequiresARealNonfutureTimestampAndStrictTtl() {
        val day = 24L * 60L * 60L * 1000L
        assertTrue(SupabaseSyncClient.isRemoteConfigFresh(100, 100))
        assertTrue(SupabaseSyncClient.isRemoteConfigFresh(day + 99, 100))
        assertFalse(SupabaseSyncClient.isRemoteConfigFresh(day + 100, 100))
        assertFalse(SupabaseSyncClient.isRemoteConfigFresh(99, 100))
        assertFalse(SupabaseSyncClient.isRemoteConfigFresh(1, 0))
        assertFalse(SupabaseSyncClient.isRemoteConfigFresh(Long.MAX_VALUE, Long.MIN_VALUE))
        assertNull(SupabaseSyncClient.parseRemoteConfig("""{"brand": }"""))
        assertNull(SupabaseSyncClient.parseRemoteConfig("""{"brand":"Jahon"}garbage"""))
        assertNull(SupabaseSyncClient.parseRemoteConfig("""{"brand":"Jahon"}""" + '\u0000' + "garbage"))
        assertNull(SupabaseSyncClient.parseRemoteConfig("""{"brand":"Jahon","brand":"other"}"""))
        assertNull(SupabaseSyncClient.parseRemoteConfig("""{"brand":"Jahon","br\u0061nd":"other"}"""))
        assertNull(SupabaseSyncClient.parseRemoteConfig("{brand:'Jahon'}"))
        assertNull(SupabaseSyncClient.parseRemoteConfig("""{"brand":"Jahon"/*bad*/}"""))
        assertNull(SupabaseSyncClient.parseRemoteConfig("[".repeat(33) + "0" + "]".repeat(33)))
        val custom = RemoteEconomyConfig(duelLeaguesEnabled = true, functionsBaseUrl = "https://example.invalid")
        assertEquals(custom, SupabaseSyncClient.visibleRemoteConfig(custom, 100, 101))
        assertEquals(RemoteEconomyConfig(), SupabaseSyncClient.visibleRemoteConfig(custom, 100, 99))
        assertEquals(RemoteEconomyConfig(), SupabaseSyncClient.visibleRemoteConfig(custom, 100, day + 100))
        assertEquals(17, SupabaseSyncClient.parseRemoteConfig(
            """[{"key":"learning","value_json":{"daily_due_cap":17}}]""", RemoteEconomyConfig()
        )!!.dailyDueCap)
        assertNull(SupabaseSyncClient.parseRemoteConfig(" ".repeat(16385)))
    }

    @Test
    fun configResponseRequiresExactEndpointStatusAndBoundedUtf8Body() {
        val url = SupabaseSyncClient.FIREBASE_REMOTE_CONFIG_URL
        assertTrue(SupabaseSyncClient.acceptsRemoteConfigResponse(200, url, -1))
        assertTrue(SupabaseSyncClient.acceptsRemoteConfigResponse(200, url, 16384))
        assertFalse(SupabaseSyncClient.acceptsRemoteConfigResponse(302, url, 0))
        assertFalse(SupabaseSyncClient.acceptsRemoteConfigResponse(200, "$url?x=1", 0))
        assertFalse(SupabaseSyncClient.acceptsRemoteConfigResponse(200, url, 16385))
        assertFalse(SupabaseSyncClient.acceptsRemoteConfigResponse(200, url, -2))
        fun input(bytes: ByteArray) = java.io.ByteArrayInputStream(bytes)
        assertEquals("a".repeat(16384),
            SupabaseSyncClient.readBoundedRemoteConfig(input(ByteArray(16384) { 97 })))
        assertNull(SupabaseSyncClient.readBoundedRemoteConfig(input(ByteArray(16385) { 97 })))
        assertNull(SupabaseSyncClient.readBoundedRemoteConfig(input(byteArrayOf(0xc3.toByte(), 0x28))))
    }

    @Test
    fun callableUrlRequiresExactApprovedOriginAndExport() {
        val base = "https://europe-west1-zabonomuz.cloudfunctions.net"
        assertEquals("$base/duelMatchmake", SupabaseSyncClient.approvedCallableUrl(base, "duelMatchmake"))
        for (bad in listOf("", "http://europe-west1-zabonomuz.cloudfunctions.net", "$base/",
            "$base:443", "$base?x=1", "$base#x", "$base/path", "$base.evil.example",
            "https://evil.example", "https://europe-west1-zabonomuz.cloudfunctions.net@evil.example")) {
            assertNull(bad, SupabaseSyncClient.approvedCallableUrl(bad, "duelMatchmake"))
        }
        for (bad in listOf("duelReportContent", "unknown", "../duelMatchmake",
            "duelMatchmake?x=1", "duelMatchmake#x", "%64uelMatchmake", "duelMatchmake/")) {
            assertNull(bad, SupabaseSyncClient.approvedCallableUrl(base, bad))
        }
    }

    @Test
    fun noMountedAuthorityMeansNoCredentialRefreshOrCallableAdmission() {
        FirebaseAuthSession.unmountSession()
        assertNull(FirebaseAuthSession.trustedMountedUid())
        assertNull(FirebaseAuthSession.validIdToken())
        FirebaseAuthSession.mountExistingSession("fixture-uid", "fixture-refresh", "fixture-epoch")
        FirebaseAuthSession.updateMountedOwnerEpoch("fixture-epoch")
        assertEquals("fixture-uid", FirebaseAuthSession.trustedMountedUid())
        assertEquals("fixture-epoch", FirebaseAuthSession.trustedOwnerEpoch())
        FirebaseAuthSession.unmountSession()
        assertNull(FirebaseAuthSession.trustedMountedUid())
        assertNull(FirebaseAuthSession.trustedOwnerEpoch())
        assertNull(FirebaseAuthSession.validIdToken())
    }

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
        assertFalse(SupabaseSyncClient.duelChampionshipEnroll("test-install", "test-secret", "2026-W52", "Arman"))
        assertFalse(SupabaseSyncClient.duelChampionshipWithdraw("test-install", "test-secret", "2026-W52"))
        assertNull(SupabaseSyncClient.duelChampionshipStatus("test-install", "2026-W52"))
        assertFalse(SupabaseSyncClient.duelCallForChallenge("test-install", "test-secret", "target-uid"))
    }

    @Test
    fun parsesExtendedFirebaseFeatureFlagsAndUrls() {
        val raw = """
            {
              "brand": "Jahon",
              "duelsBackend": "firebase",
              "duelLeaguesEnabled": false,
              "championshipEnabled": true,
              "referralsEnabled": true,
              "cloudSyncEnabled": true,
              "studyBuddyEnabled": false,
              "interstitialsEnabled": true,
              "maxInterstitialsPerDay": 2,
              "functionsBaseUrl": "https://europe-west1-zabonomuz.cloudfunctions.net",
              "rtdbUrl": "https://zabonomuz-default-rtdb.europe-west1.firebasedatabase.app"
            }
        """.trimIndent()
        val parsed = SupabaseSyncClient.parseRemoteConfig(raw, RemoteEconomyConfig())
        assertNotNull(parsed)
        assertTrue(parsed!!.championshipEnabled)
        assertFalse(parsed.referralsEnabled)
        assertFalse(parsed.referralEnabled)
        assertEquals(0, parsed.inviterRewardCoins)
        assertEquals(0, parsed.inviteeRewardCoins)
        assertTrue(parsed.cloudSyncEnabled)
        assertFalse(parsed.studyBuddyEnabled)
        assertTrue(parsed.interstitialsEnabled)
        assertEquals(2, parsed.interstitialMaxPerDay)
        assertEquals("https://europe-west1-zabonomuz.cloudfunctions.net", parsed.functionsBaseUrl)
        assertEquals("https://zabonomuz-default-rtdb.europe-west1.firebasedatabase.app", parsed.rtdbUrl)
    }

    @Test
    fun parsesCompactFirebaseHeaderAndIdOnlyLastMoveWithoutRawWordText() {
        val header = org.json.JSONObject(
            """
            {
              "l": "en",
              "f": "classic",
              "tp": "per_turn_45s",
              "p1": "uid-1",
              "p2": "uid-2",
              "st": "active",
              "turn": "uid-2",
              "seq": 3,
              "req": "t",
              "minL": 2,
              "dl": 1766172050000,
              "l1": 3,
              "l2": 3,
              "rx1": "nice_word"
            }
            """.trimIndent(),
        )
        val match = SupabaseSyncClient.parseMatchJson(header, fallbackId = "match-abc")
        assertNotNull(match)
        assertEquals("match-abc", match!!.id)
        assertEquals("per_turn_45s", match.timerPolicy)
        assertEquals("uid-1", match.player1Id)
        assertEquals("uid-2", match.currentTurnPlayer)
        assertEquals("t", match.requiredLetter)
        assertEquals(3, match.turnSeq)
        assertEquals(1766172050000L, match.turnDeadlineEpochMs)

        val last = org.json.JSONObject("""{"f":"en:w:51397","i":51397,"n":"t","p":1,"s":3,"op":"op-3","ts":1766172005000}""")
        val move = SupabaseSyncClient.parseCompactLastMove(match, last)
        assertNotNull(move)
        assertEquals(3, move!!.turnSeq)
        assertEquals("uid-1", move.playerId)
        assertEquals(51397L, move.lemmaEntryId)
        assertEquals("t", move.nextLetter)
    }

    @Test
    fun bundledGoogleServicesJsonMatchesZabonomuzProjectAndEuropeWest1Rtdb() {
        val candidate = listOf(
            java.io.File("google-services.json"),
            java.io.File("app/google-services.json"),
        ).firstOrNull { it.exists() }
        assertNotNull("google-services.json must exist in app module", candidate)
        val parsed = FirebaseProjectConfig.parseGoogleServicesJson(candidate!!.readText())
        assertNotNull(parsed)
        assertEquals("zabonomuz", parsed!!.projectId)
        assertEquals("com.shohlabs.langlearn", parsed.packageName)
        assertEquals("422201806143", parsed.gcmSenderId)
        assertEquals("https://zabonomuz-default-rtdb.europe-west1.firebasedatabase.app", parsed.databaseUrl)
        assertTrue(parsed.apiKey.startsWith("AIza"))
        assertEquals("1:422201806143:android:637e40dcda4bec30c3978a", parsed.appId)
    }
    @Test
    fun retiredReferralRequestsNeverCreateCodesOrCreditRewards() = kotlinx.coroutines.runBlocking {
        assertNull(SupabaseSyncClient.getOrCreateReferralCode("legacy-install"))
        assertFalse(SupabaseSyncClient.trackReferralEvent("ZB-ABC123", "legacy-install", "qualified"))
        assertFalse(SupabaseSyncClient.activateQualifiedReferral("legacy-install", "ZB-ABC123", 5))
    }

    @Test
    fun approvedRtdbUrlPinsEuropeWest1AndLiveChildPathsOnly() {
        val good = "https://zabonomuz-default-rtdb.europe-west1.firebasedatabase.app"
        assertEquals(good, FirebaseProjectConfig.approvedRtdbUrl(good))
        assertEquals(good, FirebaseProjectConfig.approvedRtdbUrl("$good/"))
        for (bad in listOf(
            "",
            "http://zabonomuz-default-rtdb.europe-west1.firebasedatabase.app",
            "https://zabonomuz-default-rtdb.firebaseio.com",
            "https://other-project-default-rtdb.europe-west1.firebasedatabase.app",
            "https://zabonomuz-default-rtdb.asia-southeast1.firebasedatabase.app",
            "$good:443",
            "$good/live",
            "$good?x=1",
            "$good#x",
        )) {
            assertNull(bad, FirebaseProjectConfig.approvedRtdbUrl(bad))
        }
        assertNotNull(SupabaseSyncClient.approvedRtdbMatchChildUrl(good, "match-1", "h", "tok"))
        assertNotNull(SupabaseSyncClient.approvedRtdbMatchChildUrl(good, "match-1", "last", "tok"))
        assertNull(SupabaseSyncClient.approvedRtdbMatchChildUrl(good, "match-1", "used", "tok"))
        assertNull(SupabaseSyncClient.approvedRtdbMatchChildUrl("https://zabonomuz-default-rtdb.firebaseio.com", "match-1", "h", "tok"))
    }

    @Test
    fun clientSyncBudgetEnforces256KbCapAnd5MinCooldown() {
        val now = 1_000_000L
        assertNull(SupabaseSyncClient.validateClientSyncPushBudget(100, 0L, now))
        assertNull(SupabaseSyncClient.validateClientSyncPushBudget(256_000, now - 300_000L, now))
        assertEquals("PAYLOAD_TOO_LARGE", SupabaseSyncClient.validateClientSyncPushBudget(0, 0L, now))
        assertEquals("PAYLOAD_TOO_LARGE", SupabaseSyncClient.validateClientSyncPushBudget(256_001, 0L, now))
        assertEquals("SYNC_COOLDOWN_ACTIVE", SupabaseSyncClient.validateClientSyncPushBudget(100, now - 299_999L, now))
    }

    @Test
    fun approvedFunctionsIncludeAccountDeletionAndPrivateChallengeAndParseV1HeaderFields() {
        val base = "https://europe-west1-zabonomuz.cloudfunctions.net"
        assertEquals("$base/registerUserAccount", SupabaseSyncClient.approvedCallableUrl(base, "registerUserAccount"))
        assertEquals("$base/requestAccountDeletion", SupabaseSyncClient.approvedCallableUrl(base, "requestAccountDeletion"))
        assertEquals("$base/duelPrivateChallenge", SupabaseSyncClient.approvedCallableUrl(base, "duelPrivateChallenge"))

        val header = org.json.JSONObject(
            """{"g":"gen-1","r":7,"lv":"lex-v2","champWeek":"2026-W52","l":"en","f":"classic","tp":"per_turn_45s","p1":"u1","p2":"u2","st":"active","turn":"u1","seq":2,"req":"e","minL":2,"dl":1766172050000,"l1":3,"l2":3}""",
        )
        val match = SupabaseSyncClient.parseMatchJson(header, "match-v1")!!
        assertEquals("gen-1", match.generation)
        assertEquals(7L, match.revision)
        assertEquals("lex-v2", match.lexiconVersion)
        assertEquals("2026-W52", match.champWeek)
    }

    @Test
    fun compactChessHeaderRequiresExactBanksAndLegacyStillParses() {
        val good = org.json.JSONObject("""{"tp":"chess_45s","p1":"u1","p2":"u2","st":"active","turn":"u1","seq":0,"dl":45000,"b1":45000,"b2":45000}""")
        val match = SupabaseSyncClient.parseMatchJson(good, "match")!!
        assertEquals(45000, match.p1BankMs)
        assertEquals(45000, match.p2BankMs)
        for (value in listOf<Any>("45000", 45001, -1, 1.5, org.json.JSONObject.NULL)) {
            assertNull(SupabaseSyncClient.parseMatchJson(org.json.JSONObject(good.toString()).put("b1", value), "match"))
        }
        assertNull(SupabaseSyncClient.parseMatchJson(org.json.JSONObject(good.toString()).also { it.remove("b2") }, "match"))
        assertNull(SupabaseSyncClient.parseMatchJson(org.json.JSONObject(good.toString()).put("dl", "45000"), "match"))
        assertNotNull(SupabaseSyncClient.parseMatchJson(org.json.JSONObject(good.toString()).also {
            it.put("tp", "per_turn_45s"); it.remove("b1"); it.remove("b2")
        }, "match"))
    }

    @Test
    fun chessStatusAndBankShapeMustAgreeBeforeAnyPriorHeaderExists() {
        fun parse(header: String) = SupabaseSyncClient.parseMatchJson(org.json.JSONObject(header), "match")
        val waiting = """{"tp":"chess_45s","p1":"u1","p2":"u2","st":"waiting","seq":0,"b1":45000,"b2":45000}"""
        val active = """{"tp":"chess_45s","p1":"u1","p2":"u2","st":"active","turn":"u1","seq":0,"dl":45000,"b1":45000,"b2":45000}"""
        val timeout = """{"tp":"chess_45s","p1":"u1","p2":"u2","st":"finished","turn":"u1","seq":0,"dl":45000,"b1":0,"b2":45000,"winner":"u2","endReason":"timeout"}"""
        val resign = """{"tp":"chess_45s","p1":"u1","p2":"u2","st":"finished","turn":"u1","seq":0,"dl":45000,"b1":1000,"b2":45000,"winner":"u2","endReason":"resign"}"""
        val voided = """{"tp":"chess_45s","p1":"u1","p2":"u2","st":"voided","seq":0,"b1":45000,"b2":45000,"endReason":"cancelled"}"""
        for (valid in listOf(waiting, active, timeout, resign, voided)) assertNotNull(parse(valid))
        fun invalid(source: String, name: String, value: Any) =
            assertNull(parse(org.json.JSONObject(source).put(name, value).toString()))
        invalid(waiting, "dl", 45_000)
        invalid(waiting, "winner", "u2")
        invalid(waiting, "endReason", "timeout")
        invalid(waiting, "seq", 1)
        invalid(active, "winner", "u2")
        invalid(active, "endReason", "resign")
        invalid(active, "b1", 0)
        invalid(active, "b1", 44_999)
        invalid(timeout, "b2", 0)
        invalid(timeout, "winner", "u1")
        invalid(timeout, "b1", 1)
        invalid(resign, "b1", 0)
        invalid(resign, "winner", "stranger")
        invalid(voided, "b2", 0)
        invalid(voided, "winner", "u1")
    }

    @Test
    fun defaultChessThirtyUsesOwnCapAndLegacyFortyFiveStillDecodes() {
        val header = org.json.JSONObject("""{"tp":"chess_30s","p1":"u1","p2":"u2","st":"active","turn":"u1","seq":0,"dl":30000,"b1":30000,"b2":30000}""")
        assertEquals(30_000, SupabaseSyncClient.parseMatchJson(header, "match")!!.p1BankMs)
        for (bank in listOf(30_001, 45_000, 0)) {
            assertNull(SupabaseSyncClient.parseMatchJson(org.json.JSONObject(header.toString()).put("b1", bank), "match"))
        }
        val old = org.json.JSONObject(header.toString()).put("tp", "chess_45s").put("dl", 45_000)
            .put("b1", 45_000).put("b2", 45_000)
        assertEquals(45_000, SupabaseSyncClient.parseMatchJson(old, "match")!!.p1BankMs)
        assertNull(SupabaseSyncClient.parseMatchJson(org.json.JSONObject(old.toString()).put("tp", "chess_30s"), "match"))
    }
}
