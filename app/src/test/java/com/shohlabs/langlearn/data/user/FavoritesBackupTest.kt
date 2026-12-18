package com.shohlabs.langlearn.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesBackupTest {
    @Test
    fun roundTripPreservesTajikRussianAndEscapedCharacters() {
        val sample = listOf(
            FavoriteEntity(
                entryId = 42L,
                lang = "tg",
                headword = "китоб",
                preview = "книга; book \"reading\"\nline2",
                addedAt = 1_731_000_000_000L,
            ),
            FavoriteEntity(
                entryId = 108L,
                lang = "ru",
                headword = "здравствуйте",
                preview = "салом; hello",
                addedAt = 1_731_000_001_000L,
            ),
        )
        val json = FavoritesBackup.encode(sample, exportedAtMs = 1_731_000_002_000L)
        val decoded = FavoritesBackup.decode(json)
        assertEquals(sample, decoded)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedJson() {
        FavoritesBackup.decode("{broken json")
    }

    @Test
    fun fullBackupV2RoundTripAndV1BackwardCompat() {
        val favs = listOf(
            FavoriteEntity(42L, "tg", "китоб", "book", 1_731_000_000_000L),
        )
        val cards = listOf(
            FlashcardEntity(
                entryId = 42L,
                lang = "tg",
                headword = "китоб",
                preview = "book",
                repetitions = 3,
                intervalDays = 6,
                easeFactor = 2.6,
                nextReviewAt = 1_731_500_000_000L,
                masteryStage = 3,
                stabilityDays = 6.5,
                lapses = 1,
                lastReviewedAt = 1_731_000_000_000L,
                isKnownSkipped = false,
            ),
        )
        val logs = listOf(
            DailyStatsEntity("2026-11-15", 12, 3, 140, 1, 240, 10),
        )
        val placement = FavoritesBackup.PlacementBackup("B1", 60, 1800)

        val v2Json = FavoritesBackup.encodeFull(favs, cards, logs, placement, exportedAtMs = 1_731_000_005_000L)
        val decodedV2 = FavoritesBackup.decodeFull(v2Json)
        assertEquals(favs, decodedV2.favorites)
        assertEquals(cards, decodedV2.flashcards)
        assertEquals(logs, decodedV2.dailyLogs)
        assertEquals(placement, decodedV2.placement)

        val v1Json = FavoritesBackup.encode(favs, exportedAtMs = 1_731_000_005_000L)
        val decodedV1 = FavoritesBackup.decodeFull(v1Json)
        assertEquals(favs, decodedV1.favorites)
        assertEquals(emptyList<FlashcardEntity>(), decodedV1.flashcards)
        assertEquals(emptyList<DailyStatsEntity>(), decodedV1.dailyLogs)
        assertEquals(null, decodedV1.placement)
    }

    @Test
    fun multiProfileBackupV1RoundTripAndLegacyFallback() {
        val p1 = com.shohlabs.langlearn.domain.model.LearnerProfile.defaultProfile(name = "Parent", createdAtMs = 1_731_000_000_000L)
        val p2 = com.shohlabs.langlearn.domain.model.LearnerProfile(
            id = "p_child1",
            name = "Zarina",
            avatar = "🦊",
            colorHex = "#E65100",
            kind = com.shohlabs.langlearn.domain.model.ProfileKind.CHILD,
            createdAtMs = 1_731_000_100_000L,
        )
        val entries = listOf(
            FavoritesBackup.ProfileEntryBackup(
                profile = p1,
                settings = FavoritesBackup.ProfileSettingsBackup(
                    studyMode = "TJ_RU",
                    dailyGoal = 15,
                    placementLevel = "A2",
                    placementCeilingFreq = 82,
                    placementBaselineWords = 500,
                ),
                favorites = listOf(FavoriteEntity(42L, "tg", "китоб", "книга", 1_731_000_000_000L)),
                flashcards = listOf(
                    FlashcardEntity(
                        entryId = 42L,
                        lang = "tg",
                        headword = "китоб",
                        preview = "книга",
                        repetitions = 4,
                        intervalDays = 10,
                        easeFactor = 2.5,
                        nextReviewAt = 1_731_900_000_000L,
                        masteryStage = 3,
                        stabilityDays = 10.0,
                        lapses = 0,
                        lastReviewedAt = 1_731_000_000_000L,
                        isKnownSkipped = false,
                    ),
                ),
                dailyLogs = listOf(DailyStatsEntity("2026-11-22", 15, 5, 180, 2, 300, 14)),
            ),
            FavoritesBackup.ProfileEntryBackup(
                profile = p2,
                settings = FavoritesBackup.ProfileSettingsBackup(
                    studyMode = "TJ_EN",
                    dailyGoal = 5,
                    placementLevel = null,
                    placementCeilingFreq = 100,
                    placementBaselineWords = 0,
                ),
                favorites = emptyList(),
                flashcards = emptyList(),
                dailyLogs = listOf(DailyStatsEntity("2026-11-22", 6, 3, 80, 1, 120, 6)),
            ),
        )

        val json = FavoritesBackup.encodeProfiles(
            profiles = entries,
            activeProfileId = "p_child1",
            exportedAtMs = 1_731_000_200_000L,
        )
        val decoded = FavoritesBackup.decodeProfiles(json)
        assertEquals(FavoritesBackup.PROFILE_BACKUP_FORMAT, decoded.format)
        assertEquals(1, decoded.version)
        assertEquals("p_child1", decoded.activeProfileId)
        assertEquals(2, decoded.profiles.size)
        assertEquals("Parent", decoded.profiles[0].profile.name)
        assertEquals("A2", decoded.profiles[0].settings.placementLevel)
        assertEquals(1, decoded.profiles[0].favorites.size)
        assertEquals(1, decoded.profiles[0].flashcards.size)
        assertEquals("Zarina", decoded.profiles[1].profile.name)
        assertEquals(com.shohlabs.langlearn.domain.model.ProfileKind.CHILD, decoded.profiles[1].profile.kind)
        assertEquals(5, decoded.profiles[1].settings.dailyGoal)
    }

    @Test
    fun weeklyChallengesRoundTripWithSpecKeys() {
        val adultWeek = WeeklyChallengeEntity(
            weekKey = "2026-W50",
            bestScore = 860,
            bestAccuracy = 92,
            attempts = 2,
            bestStreakDays = 12,
            bestWeeklyXp = 340,
            lastPlayedAtMs = 1_765_000_000_000L,
            sprintXpClaimed = true,
            explorerXpClaimed = true,
            habitXpClaimed = false,
            shieldGranted = true,
        )
        val oldWeek = WeeklyChallengeEntity(
            weekKey = "2026-W49",
            bestScore = 610,
            bestAccuracy = 80,
            attempts = 3,
            bestStreakDays = 5,
            bestWeeklyXp = 120,
            lastPlayedAtMs = 1_764_000_000_000L,
        )
        val p1 = com.shohlabs.langlearn.domain.model.LearnerProfile.defaultProfile(name = "Parent")
        val p2 = com.shohlabs.langlearn.domain.model.LearnerProfile(
            id = "p_child1",
            name = "Zarina",
            avatar = "🦊",
            colorHex = "#E65100",
            kind = com.shohlabs.langlearn.domain.model.ProfileKind.CHILD,
        )
        val json = FavoritesBackup.encodeProfiles(
            profiles = listOf(
                FavoritesBackup.ProfileEntryBackup(
                    profile = p1,
                    settings = FavoritesBackup.ProfileSettingsBackup(),
                    favorites = emptyList(),
                    flashcards = emptyList(),
                    dailyLogs = emptyList(),
                    weeklyChallenges = listOf(adultWeek, oldWeek),
                ),
                FavoritesBackup.ProfileEntryBackup(
                    profile = p2,
                    settings = FavoritesBackup.ProfileSettingsBackup(dailyGoal = 5),
                    favorites = emptyList(),
                    flashcards = emptyList(),
                    dailyLogs = emptyList(),
                ),
            ),
            activeProfileId = "default",
            exportedAtMs = 1_765_000_100_000L,
        )

        // Spec §7 key names are part of the cross-platform contract.
        for (key in listOf(
            "\"weekKey\"", "\"bestScore\"", "\"bestAccuracy\"", "\"attempts\"", "\"bestStreakDays\"",
            "\"bestWeeklyXp\"", "\"lastPlayedAt\"", "\"sprintXpClaimed\"", "\"explorerXpClaimed\"",
            "\"habitXpClaimed\"", "\"shieldGranted\"",
        )) {
            assertTrue("missing $key", json.contains(key))
        }

        val decoded = FavoritesBackup.decodeProfiles(json)
        assertEquals(2, decoded.profiles.size)
        assertEquals(
            listOf(adultWeek, oldWeek),
            decoded.profiles[0].weeklyChallenges,
        )
        assertTrue("empty weekly lists must still decode", decoded.profiles[1].weeklyChallenges.isEmpty())
    }

    @Test
    fun oldProfileBackupWithoutWeeklyChallengesStillDecodes() {
        // Shape written by the previous app version: no "weeklyChallenges" key anywhere.
        val legacyJson = """
            {
              "format": "tajikdictionary.profile-backup",
              "version": 1,
              "exportedAt": 1731000000000,
              "activeProfileId": "default",
              "profiles": [
                {
                  "profile": {
                    "id": "default",
                    "name": "Me",
                    "avatar": "🦊",
                    "color": "#087653",
                    "kind": "adult",
                    "createdAt": 1731000000000
                  },
                  "settings": {
                    "studyMode": "TJ_EN",
                    "dailyGoal": 10,
                    "placementLevel": null,
                    "placementCeilingFreq": 100,
                    "placementBaselineWords": 0
                  },
                  "favorites": [
                    {"entryId": 42, "lang": "tg", "headword": "китоб", "preview": "книга", "addedAt": 1731000000000}
                  ],
                  "progress": [],
                  "dailyLogs": []
                }
              ]
            }
        """.trimIndent()

        val decoded = FavoritesBackup.decodeProfiles(legacyJson)
        assertEquals(1, decoded.profiles.size)
        assertTrue(decoded.profiles.first().weeklyChallenges.isEmpty())
        assertEquals(1, decoded.profiles.first().favorites.size)
    }

    @Test
    fun weeklyChallengesTolerantParsingFillsDefaults() {
        // Partial rows: only weekKey + a couple of fields; unknown keys and stringified numbers/flags.
        val json = """
            {
              "profiles": [
                {
                  "profile": {"id": "default", "name": "Me"},
                  "weeklyChallenges": [
                    {"weekKey": "2026-W48", "bestScore": 500},
                    {"weekKey": "2026-W47", "bestScore": "700", "bestAccuracy": 88,
                     "sprintXpClaimed": "true", "shieldGranted": 1, "futureField": 5},
                    {"bestScore": 999},
                    "not-an-object"
                  ]
                }
              ]
            }
        """.trimIndent()

        val decoded = FavoritesBackup.decodeProfiles(json)
        val weekly = decoded.profiles.first().weeklyChallenges
        assertEquals(2, weekly.size)
        assertEquals(WeeklyChallengeEntity("2026-W48", 500, 0, 0, 0, 0, 0L), weekly[0])
        assertEquals("2026-W47", weekly[1].weekKey)
        assertEquals(700, weekly[1].bestScore)
        assertEquals(88, weekly[1].bestAccuracy)
        assertTrue(weekly[1].sprintXpClaimed)
        assertTrue(weekly[1].shieldGranted)
        assertFalse(weekly[1].explorerXpClaimed)
        assertEquals(0L, weekly[1].lastPlayedAtMs)
    }

    @Test
    fun profileStatsSnapshotPersistsWeeklyFieldsAndStaysBackwardCompatible() {
        val stats = mapOf(
            "default" to com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot(
                profileId = "default",
                currentStreakDays = 3,
                totalXp = 500,
                weeklyWeekKey = "2026-W50",
                weeklyScore = 880,
                weeklyAccuracy = 94,
                weeklyXp = 260,
            ),
        )
        val decoded = FavoritesBackup.decodeProfileStats(FavoritesBackup.encodeProfileStats(stats))
        assertEquals(stats["default"], decoded["default"])

        // Stats JSON written before Weekly Challenges v1 has none of the new keys.
        val legacy = """[{"profileId":"p1","currentStreakDays":2,"totalXp":10}]"""
        val legacyDecoded = FavoritesBackup.decodeProfileStats(legacy)["p1"]!!
        assertEquals("", legacyDecoded.weeklyWeekKey)
        assertEquals(0, legacyDecoded.weeklyScore)
        assertEquals(0, legacyDecoded.weeklyAccuracy)
        assertEquals(0, legacyDecoded.weeklyXp)
    }

    @Test
    fun importRevokesOnlyProofFromTouchedFavoriteAndCanonicalProgress() {
        val sha = "a".repeat(64)
        val localFavorite = FavoriteEntity(41, "en", "bank", "river shore", 100,
            savedSourceReceipt = "dictionary-entry:v1:$sha:41")
        val incomingFavorite = localFavorite.copy(
            preview = "financial institution", addedAt = 80, savedSourceReceipt = "untrusted incoming proof",
        )
        val plainFavorite = UserDataRepository.mergeFavorites(incomingFavorite, localFavorite)
        assertEquals(localFavorite.savedSourceReceipt, plainFavorite.savedSourceReceipt)
        assertEquals("river shore", plainFavorite.preview)
        assertEquals(80L, plainFavorite.addedAt)
        assertEquals(plainFavorite.copy(savedSourceReceipt = null),
            UserDataRepository.mergeImportedFavorite(incomingFavorite, localFavorite))
        assertEquals(incomingFavorite.copy(savedSourceReceipt = null),
            UserDataRepository.mergeImportedFavorite(incomingFavorite, existing = null))

        val localCard = FlashcardEntity(161, "tg", "об", "water", 4, 7, 2.5, 123,
            lastReviewedAt = 200, productionReps = 2, canonicalReviewReceipt = "dictionary-review:v1:$sha:161")
        val incomingCard = localCard.copy(
            preview = "imported gloss", lastReviewedAt = 50, repetitions = 8,
            productionReps = 7, canonicalReviewReceipt = "untrusted incoming proof",
        )
        val plainCard = UserDataRepository.mergeFlashcards(incomingCard, localCard)
        assertEquals(localCard.canonicalReviewReceipt, plainCard.canonicalReviewReceipt)
        assertEquals("water", plainCard.preview)
        assertEquals(8, plainCard.repetitions)
        assertEquals(7, plainCard.productionReps)
        assertEquals(plainCard.copy(canonicalReviewReceipt = null),
            UserDataRepository.mergeImportedFlashcard(incomingCard, localCard))
        assertEquals(incomingCard.copy(canonicalReviewReceipt = null),
            UserDataRepository.mergeImportedFlashcard(incomingCard, existing = null))
    }

    @Test
    fun localReceiptsDoNotChangeBackupBytesAndUnknownReceiptFieldsAreIgnored() {
        val sha = "b".repeat(64)
        val sourceReceipt = "dictionary-entry:v1:$sha:41"
        val targetReceipt = "dictionary-review:v1:$sha:161"
        val favorite = FavoriteEntity(41, "en", "water", "об", 90, savedSourceReceipt = sourceReceipt)
        val card = FlashcardEntity(161, "tg", "об", "water", 4, 7, 2.5, 123,
            canonicalReviewReceipt = targetReceipt)
        val plainFavorite = favorite.copy(savedSourceReceipt = null)
        val plainCard = card.copy(canonicalReviewReceipt = null)
        val profile = com.shohlabs.langlearn.domain.model.LearnerProfile.defaultProfile(createdAtMs = 10)
        fun profileJson(f: FavoriteEntity, c: FlashcardEntity) = FavoritesBackup.encodeProfiles(
            listOf(FavoritesBackup.ProfileEntryBackup(
                profile, FavoritesBackup.ProfileSettingsBackup(), listOf(f), listOf(c), emptyList(),
            )), activeProfileId = profile.id, exportedAtMs = 200,
        )
        fun addUnknown(json: String, id: Long, name: String, value: String): String {
            val anchor = "\"entryId\": $id,"
            assertTrue(anchor in json)
            return json.replace(anchor, "$anchor \"$name\": \"$value\",")
        }
        fun withUnknownReceipts(json: String) = addUnknown(
            addUnknown(json, 41, "savedSourceReceipt", sourceReceipt),
            161, "canonicalReviewReceipt", targetReceipt,
        )
        val v1 = FavoritesBackup.encode(listOf(favorite), exportedAtMs = 200)
        assertEquals(FavoritesBackup.encode(listOf(plainFavorite), exportedAtMs = 200), v1)
        assertEquals(listOf(plainFavorite),
            FavoritesBackup.decode(addUnknown(v1, 41, "savedSourceReceipt", sourceReceipt)))
        val v2 = FavoritesBackup.encodeFull(listOf(favorite), listOf(card), emptyList(), null, exportedAtMs = 200)
        assertEquals(FavoritesBackup.encodeFull(listOf(plainFavorite), listOf(plainCard),
            emptyList(), null, exportedAtMs = 200), v2)
        val full = FavoritesBackup.decodeFull(withUnknownReceipts(v2))
        assertEquals(listOf(plainFavorite), full.favorites)
        assertEquals(listOf(plainCard), full.flashcards)
        val multi = profileJson(favorite, card)
        assertEquals(profileJson(plainFavorite, plainCard), multi)
        val imported = FavoritesBackup.decodeProfiles(withUnknownReceipts(multi)).profiles.single()
        assertEquals(listOf(plainFavorite), imported.favorites)
        assertEquals(listOf(plainCard), imported.flashcards)
    }
}
