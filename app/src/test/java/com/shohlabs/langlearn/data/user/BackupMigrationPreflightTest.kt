package com.shohlabs.langlearn.data.user

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupMigrationPreflightTest {
    @Test fun boundedPickerRejectsInvalidUtf8AndStopsAtFirstExcessByte() {
        assertTrue(FavoritesBackup.inspectStream("[]".byteInputStream()))
        assertTrue(!FavoritesBackup.inspectStream(byteArrayOf(91, -1, 93).inputStream()))
        val oversized = ByteArray(QualifiedFavoriteBackup.MAX_BYTES + 2) { 32 }.inputStream()
        assertTrue(!FavoritesBackup.inspectStream(oversized))
        assertEquals(1, oversized.available())
    }

    private val qualified = """{"format":"jahon-qualified-favorite-operations","version":3,"qualifiedFavoriteVersion":2,"learnerIncarnation":"11111111-1111-1111-1111-111111111111","operations":[],"legacyUnresolved":["old:42"]}"""
    private val legacyProfiles = """{"format":"tajikdictionary.profile-backup","version":1,"exportedAt":1700000000000,"activeProfileId":"learner-A","profiles":[{"profile":{"id":"learner-A","kind":"adult","createdAt":1},"favorites":[{"entryId":42,"lang":"tg","headword":"old-word","preview":"old meaning","addedAt":100}],"progress":[{"entryId":42,"lang":"tg","headword":"old-word","preview":"old meaning","repetitions":7,"masteryStage":2,"stabilityDays":4.5,"nextReviewAt":1700000001000,"productionReps":3,"isSuspended":0}],"dailyLogs":[{"dateKey":"2026-12-01","wordsReviewed":4}],"deletedFavoriteIds":[42,43],"deletedFavoriteTombstones":{"42":99},"futureField":{"unknown":"retain exactly","n":1.25e2}},{"profile":{"id":"learner-B","kind":"child","createdAt":2},"favorites":[{"entryId":42,"lang":"tg","headword":"other-word","preview":"other meaning","addedAt":200}]}],"futureRoot":{"x":"keep"}}"""

    private fun preflight(raw: String) = FavoritesBackup.preflightMigration(raw.toByteArray(Charsets.UTF_8))

    private fun invalid(raw: String) = invalid(raw.toByteArray(Charsets.UTF_8))
    private fun invalid(bytes: ByteArray) {
        try {
            FavoritesBackup.preflightMigration(bytes)
            fail("Expected migration preflight rejection")
        } catch (_: IllegalArgumentException) {
            // The source file remains outside migration; no old import path was called.
        }
    }

    @Test
    fun exactQualifiedEnvelopeIsRoutedOnlyToQualifiedCodecAndRetainsOriginalBytes() {
        val bytes = qualified.toByteArray(Charsets.UTF_8)
        val expected = bytes.copyOf()
        val result = FavoritesBackup.preflightMigration(bytes)
        assertTrue(result is FavoritesBackup.MigrationPreflight.QualifiedV3)
        val typed = result as FavoritesBackup.MigrationPreflight.QualifiedV3
        assertEquals(listOf("old:42"), typed.envelope.legacyUnresolved)
        bytes.fill(0)
        typed.originalBytes().fill(0)
        assertArrayEquals(expected, typed.originalBytes())
    }

    @Test
    fun twoLegacyProfilesPreserveExactNumericConflictsTombstonesProgressAndUnknownFields() {
        val bytes = legacyProfiles.toByteArray(Charsets.UTF_8)
        val expected = bytes.copyOf()
        val result = FavoritesBackup.preflightMigration(bytes)
        assertTrue(result is FavoritesBackup.MigrationPreflight.LegacyOpaque)
        assertEquals(FavoritesBackup.MigrationPreflight.LegacyKind.PROFILES_V1,
            (result as FavoritesBackup.MigrationPreflight.LegacyOpaque).kind)
        bytes.fill(0)
        result.originalBytes().fill(0)
        // Reused numeric IDs, old tombstone timestamps, partial learning fields
        // and unknown nested/root fields are retained opaque, never active rows.
        assertArrayEquals(expected, result.originalBytes())
    }

    @Test
    fun knownLegacyShapesIncludingOptionalHistoricalAbsenceAndNullRemainOpaque() {
        val cases = listOf(
            "[]" to FavoritesBackup.MigrationPreflight.LegacyKind.FAVORITES_ARRAY,
            """[{"entryId":42,"lang":"tg","headword":"old"}]""" to
                FavoritesBackup.MigrationPreflight.LegacyKind.FAVORITES_ARRAY,
            """{"favorites":[],"unknown":1.25e2}""" to FavoritesBackup.MigrationPreflight.LegacyKind.SINGLE_V1_V2,
            """{"version":1,"favorites":[]}""" to FavoritesBackup.MigrationPreflight.LegacyKind.SINGLE_V1_V2,
            """{"version":2,"favorites":[],"flashcards":null,"dailyLogs":null,"placement":null,"diagnosticPlacement":null}""" to
                FavoritesBackup.MigrationPreflight.LegacyKind.SINGLE_V1_V2,
            """{"profiles":[]}""" to FavoritesBackup.MigrationPreflight.LegacyKind.PROFILES_V1,
            """{"format":"tajikdictionary.profile-backup","profiles":[{"profile":{},"future":true}]}""" to
                FavoritesBackup.MigrationPreflight.LegacyKind.PROFILES_V1,
            """{"version":1,"profiles":[],"app":null,"activeProfileId":null}""" to
                FavoritesBackup.MigrationPreflight.LegacyKind.PROFILES_V1,
            """{"profiles":[{"progress":[],"flashcards":[],"weeklyHabit":{"unrecognized":true}}]}""" to
                FavoritesBackup.MigrationPreflight.LegacyKind.PROFILES_V1,
        )
        for ((raw, kind) in cases) {
            val result = preflight(raw)
            assertTrue(result is FavoritesBackup.MigrationPreflight.LegacyOpaque)
            assertEquals(kind, (result as FavoritesBackup.MigrationPreflight.LegacyOpaque).kind)
            assertArrayEquals(raw.toByteArray(Charsets.UTF_8), result.originalBytes())
        }
    }

    @Test
    fun reservedQualifiedAndHybridFormatsNeverDowngradeToLegacy() {
        for (raw in listOf(
            qualified.dropLast(1) + ",\"favorites\":[]}",
            qualified.dropLast(1) + ",\"profiles\":[]}",
            qualified.replace("\"version\":3", "\"version\":1"),
            qualified.replace("\"version\":3", "\"version\":3.0"),
            qualified.replace("\"format\":\"jahon-qualified-favorite-operations\",", ""),
            """{"version":3,"favorites":[]}""",
            """{"format":"jahon-qualified-favorite-operations","favorites":[]}""",
            """{"favorites":[],"qualifiedFavoriteVersion":2}""",
            """{"favorites":[],"learnerIncarnation":"unknown"}""",
            """{"favorites":[],"operations":[]}""",
            """{"favorites":[],"legacyUnresolved":[]}""",
            """{"version":1,"profiles":[],"favorites":[]}""",
            """{"profiles":[],"deletedFavoriteTombstones":{}}""",
            """{"favorites":[],"activeProfileId":null}""",
            """{"favorites":[],"app":null}""",
            """{"format":"unknown","favorites":[]}""",
            """{"format":"tajikdictionary.profile-backup","favorites":[]}""",
            """{"format":"unknown","profiles":[]}""",
            """{"version":4,"favorites":[]}""",
            """{"version":2,"profiles":[]}""",
            """{"version":1.0,"favorites":[]}""",
            """{"version":1e0,"favorites":[]}""",
            """{"version":"1","favorites":[]}""",
            """{"version":null,"favorites":[]}""",
            """{"format":null,"favorites":[]}""",
        )) invalid(raw)
    }

    @Test
    fun duplicateKeysTrailingBytesInvalidUtf8AndMalformedKnownContainersReject() {
        for (raw in listOf(
            """{"version":3,"version":1,"favorites":[]}""",
            """{"favorites":[],"future":{"same":1,"\u0073ame":2}}""",
            """{"favorites":[]}{"favorites":[]}""",
            """{"favorites":[]} trailing""",
            """{"favorites":null}""",
            """{"favorites":[1]}""",
            """{"profiles":null}""",
            """{"profiles":[true]}""",
            """{"profiles":[{"favorites":[false]}]}""",
            """{"profiles":[{"progress":null}]}""",
            """{"profiles":[{"deletedFavoriteTombstones":[]}]}""",
            """{"favorites":[],"flashcards":{}}""",
            """{"favorites":[],"placement":[]}""",
            """{"profiles":[],"activeProfileId":7}""",
            """{"favorites":[],"future":01}""",
            """{"favorites":[],"future":1.}""",
            """{"favorites":[],"future":1e}""",
            """{"favorites":[],"future":"\uD800"}""",
            "{\"favorites\":[],\"future\":\"bad\u0001text\"}",
        )) invalid(raw)
        invalid(byteArrayOf(0xC3.toByte(), 0x28))
        // Visually similar but nonidentical Unicode keys remain exact opaque bytes.
        val distinct = """{"favorites":[],"future":{"é":1,"e\u0301":2}}"""
        assertArrayEquals(distinct.toByteArray(Charsets.UTF_8), preflight(distinct).originalBytes())
    }

    @Test
    fun strictUnicodeEscapesRequireExactlyFourAsciiHexDigits() {
        for (raw in listOf(
            """{"favorites":[],"future":"\u+041"}""",
            """{"favorites":[],"future":"\u-001"}""",
            """{"favorites":[],"future":"\u００４１"}""",
            """{"favorites":[],"future":"\u٠٠٤١"}""",
            """{"favorites":[],"operations":[],"\u006fperations":[]}""",
        )) invalid(raw)
        val valid = """{"favorites":[],"future":"\u00e9\u00C9\uD83D\uDE00"}"""
        assertArrayEquals(valid.toByteArray(Charsets.UTF_8), preflight(valid).originalBytes())
        // The decoded reserved marker still selects qualified routing, never legacy.
        invalid("""{"favorites":[],"\u006Fperations":[]}""")
    }

    @Test
    fun legacyVersionTagPreservesExactAbsentAndExplicitVersions() {
        val cases = listOf(
            "[]" to FavoritesBackup.MigrationPreflight.LegacyVersion.BARE_ARRAY,
            """{"favorites":[]}""" to FavoritesBackup.MigrationPreflight.LegacyVersion.ABSENT,
            """{"\u0076ersion":1,"favorites":[]}""" to FavoritesBackup.MigrationPreflight.LegacyVersion.V1,
            """{"version":2,"favorites":[]}""" to FavoritesBackup.MigrationPreflight.LegacyVersion.V2,
            """{"profiles":[]}""" to FavoritesBackup.MigrationPreflight.LegacyVersion.ABSENT,
            """{"version":1,"profiles":[]}""" to FavoritesBackup.MigrationPreflight.LegacyVersion.V1,
        )
        for ((raw, version) in cases) {
            val result = preflight(raw) as FavoritesBackup.MigrationPreflight.LegacyOpaque
            assertEquals(version, result.version)
            assertArrayEquals(raw.toByteArray(Charsets.UTF_8), result.originalBytes())
        }
    }

    @Test
    fun strictBoundsRejectWholeDocumentRatherThanTruncatingUnknownData() {
        invalid(ByteArray(QualifiedFavoriteBackup.MAX_BYTES + 1))
        fun depth(n: Int) = "{\"favorites\":[],\"future\":" + "[".repeat(n) + "0" + "]".repeat(n) + "}"
        val allowed = depth(63)
        assertArrayEquals(allowed.toByteArray(Charsets.UTF_8), preflight(allowed).originalBytes())
        invalid(depth(64))
        invalid("{\"favorites\":[],\"future\":[" + "0,".repeat(500_000) + "0]}")
    }
}
