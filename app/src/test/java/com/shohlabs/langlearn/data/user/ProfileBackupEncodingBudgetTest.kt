package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.domain.model.LearnerProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class ProfileBackupEncodingBudgetTest {
    private fun rejected(action: () -> Unit) {
        try {
            action()
            fail("Expected whole export rejection")
        } catch (_: IllegalArgumentException) {
            // The caller must never obtain a partial payload.
        }
    }

    @Test fun escapedWireBytesMatchOriginalProfileEncoder() {
        val profile = LearnerProfile.defaultProfile(name = "A\"\\\n\u001f😀", createdAtMs = 1L)
        val entry = FavoritesBackup.ProfileEntryBackup(
            profile = profile,
            settings = FavoritesBackup.ProfileSettingsBackup(
                placementLevel = "A2",
                diagnosticVocabLevel = "A1",
                diagnosticTestedOutGrammarUnitIds = listOf("u\"1", "x\ny"),
            ),
            favorites = listOf(FavoriteEntity(7L, "tg", "китоб", "book\t\"foo\"", 3L)),
            flashcards = emptyList(),
            dailyLogs = emptyList(),
        )
        val json = FavoritesBackup.encodeProfiles(listOf(entry), profile.id, exportedAtMs = 2L)
        // Exact v1 bytes, including the original formatter's whitespace and
        // separators; literal non-ASCII scalars remain literal, control and
        // string escapes retain the same lower-case representation.
        val expected = """
            {
              "format": "tajikdictionary.profile-backup",
              "version": 1,
              "exportedAt": 2,
              "activeProfileId": "default",
              "app": { "platform": "android", "version": "1.0" },
              "profiles": [
                {
                  "profile": {
                    "id": "default",
                    "name": "A\"\\\n\u001f😀",
                    "avatar": "🦊",
                    "color": "#087653",
                    "kind": "adult",
                    "createdAt": 1
                  },
                  "settings": {
                    "studyMode": "TJ_EN",
                    "dailyGoal": 10,
                    "placementLevel": "A2",
                    "placementCeilingFreq": 100,
                    "placementBaselineWords": 0,
                    "diagnosticGrammarLevel": null,
                    "diagnosticVocabLevel": "A1",
                    "diagnosticListeningLevel": null,
                    "diagnosticIeltsHigh": false,
                    "diagnosticTestedOutGrammarUnitIds": ["u\"1","x\ny"],
                    "diagnosticWeakGrammarUnitIds": [],
                    "diagnosticVocabFloorRank": 0
                  },
                  "favorites": [
                    {
                      "entryId": 7,
                      "lang": "tg",
                      "headword": "китоб",
                      "preview": "book\t\"foo\"",
                      "addedAt": 3
                    }
                  ],
                  "progress": [],
                  "dailyLogs": [],
                  "weeklyChallenges": [],
                  "deletedFavoriteIds": [],
                  "grammarTopicProgress": [],
                  "grammarTestAttempts": [],
                  "history": [],
                  "chunkCards": [],
                  "readerDocuments": [],
                  "gradedStoryProgress": [],
                  "mediaLessonProgress": [],
                  "errorEvents": [],
                  "coinLedger": [],
                  "weeklyHabit": [],
                  "deletedFavoriteTombstones": {}
                }
              ]
            }
        """.trimIndent() + "\n"
        assertEquals(expected, json)
        assertArrayEquals(expected.toByteArray(Charsets.UTF_8),
            requireNotNull(FavoritesBackup.validatedProfileExportBytes(json)))
    }

    @Test fun exactByteBoundaryAndMalformedUnicodeFailClosed() {
        val sink = FavoritesBackup.ProfileBackupJson(byteLimit = 8)
        sink.appendEscaped("é😀\n") // 2 + 4 + 2 escaped UTF-8 bytes.
        assertEquals("é😀\\n", sink.toString())
        assertEquals(8, sink.toString().toByteArray(Charsets.UTF_8).size)
        rejected { sink.append("x") }
        rejected { sink.toString() } // No partial payload after rejection.
        val multi = FavoritesBackup.ProfileBackupJson(byteLimit = 3)
        rejected { multi.append("😀") } // 2 UTF-16 units, but 4 bytes.
        rejected { multi.toString() }
        for (malformed in listOf("\ud800", "\udc00", "prefix\ud800x")) {
            val raw = FavoritesBackup.ProfileBackupJson(byteLimit = 64)
            rejected { raw.append(malformed) }
            rejected { raw.toString() }
            val escaped = FavoritesBackup.ProfileBackupJson(byteLimit = 64)
            rejected { escaped.appendEscaped(malformed) }
            rejected { escaped.toString() }
        }
    }

    @Test fun escapesAndArrayJoiningStopAtRemainingBudget() {
        assertEquals("\\\\\\\"\\n\\r\\t\\b\\f\\u001f",
            FavoritesBackup.ProfileBackupJson(byteLimit = 64)
                .appendEscaped("\\\"\n\r\t\b\u000c\u001f").toString())
        val exact = FavoritesBackup.ProfileBackupJson(byteLimit = 8)
        exact.appendQuotedStrings(listOf("a", "\n"))
        assertEquals("\"a\",\"\\n\"", exact.toString())
        var visited = 0
        val values = Iterable {
            iterator {
                visited++
                yield("a")
                visited++
                yield("oversized")
                visited++
                yield("must not inspect")
            }
        }
        val oversized = FavoritesBackup.ProfileBackupJson(byteLimit = 8)
        rejected { oversized.appendQuotedStrings(values) }
        assertEquals(2, visited)
        rejected { oversized.toString() }
        val expansion = FavoritesBackup.ProfileBackupJson(byteLimit = 5)
        rejected { expansion.appendEscaped("\u0001") } // Six escaped bytes.
        rejected { expansion.toString() }
    }

    @Test fun realProfileEncoderRejectsOversizedEscapedFieldBeforeFinalChecker() {
        val profile = LearnerProfile.defaultProfile(
            name = "\u0001".repeat(QualifiedFavoriteBackup.MAX_BYTES / 6 + 1),
            createdAtMs = 1L,
        )
        val entry = FavoritesBackup.ProfileEntryBackup(
            profile = profile,
            settings = FavoritesBackup.ProfileSettingsBackup(),
            favorites = emptyList(),
            flashcards = emptyList(),
            dailyLogs = emptyList(),
        )
        // Raw input fits in a small fraction of the configured byte limit,
        // but the escaping would otherwise create a much larger JSON String.
        rejected { FavoritesBackup.encodeProfiles(listOf(entry), profile.id, exportedAtMs = 2L) }
    }
}
