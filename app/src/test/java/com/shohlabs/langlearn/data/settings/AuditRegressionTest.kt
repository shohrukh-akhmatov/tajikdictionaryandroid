package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.data.user.ChunkCardEntity
import com.shohlabs.langlearn.data.user.CoinLedgerEntity
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.data.user.ReaderDocumentEntity
import com.shohlabs.langlearn.data.user.WeeklyHabitEntity
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.DiagnosticReport
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.FsrsRating
import com.shohlabs.langlearn.domain.model.FsrsScheduler
import com.shohlabs.langlearn.domain.model.FsrsState
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.PartOfSpeech
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.domain.model.WordProgressSnapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditRegressionTest {

    @Test
    fun repeatedAgainOnNewCardAccumulatesLapses() {
        val now = 1_700_000_000_000L
        val first = FsrsScheduler.review(FsrsState(), FsrsRating.AGAIN, 0.0, now)
        assertEquals(1, first.state.lapses)
        val second = FsrsScheduler.review(first.state, FsrsRating.AGAIN, 0.0, now)
        assertEquals(2, second.state.lapses)
    }

    @Test
    fun suspendedAndKnownSkippedCardsAreExcludedFromQueuesAndSummary() {
        val now = 1_700_000_000_000L
        val pool = listOf(
            WordCardCandidate(1, Language.TAJIK, "як", "one", PartOfSpeech.NUMERAL, 100, null, null, null),
            WordCardCandidate(2, Language.TAJIK, "ду", "two", PartOfSpeech.NUMERAL, 95, null, null, null),
            WordCardCandidate(3, Language.TAJIK, "се", "three", PartOfSpeech.NUMERAL, 90, null, null, null),
        )
        val progress = mapOf(
            1L to WordProgressSnapshot(1L, lastReviewedAtMs = now - WordGameEngine.DAY_MS, nextReviewAtMs = now - 1000L, isSuspended = true),
            2L to WordProgressSnapshot(2L, lastReviewedAtMs = now - WordGameEngine.DAY_MS, nextReviewAtMs = now - 1000L, isKnownSkipped = true),
            3L to WordProgressSnapshot(3L, lastReviewedAtMs = now - WordGameEngine.DAY_MS, nextReviewAtMs = now - 1000L),
        )
        val queue = WordGameEngine.buildRoundQueue(pool, progress, nowMs = now, roundSize = 5)
        assertEquals(listOf(3L), queue.map { it.entryId })
        val due = WordGameEngine.buildDueRoundQueue(pool, progress, nowMs = now, roundSize = 5)
        assertEquals(listOf(3L), due.map { it.entryId })
        val summary = requireNotNull(WordGameEngine.computeSummary(progress.values.toList(), emptyList(), dailyGoal = 10, nowMs = now))
        // Suspended card 1 is excluded; known-skipped card 2 still counts as known/encountered.
        assertEquals(2, summary.encounteredCount)
        assertEquals(1, summary.dueNowCount)
    }

    @Test
    fun backupRoundTripsNewTablesAndTimestampedTombstones() {
        val profile = LearnerProfile.defaultProfile()
        val entry = FavoritesBackup.ProfileEntryBackup(
            profile = profile,
            settings = FavoritesBackup.ProfileSettingsBackup(),
            favorites = emptyList(),
            flashcards = emptyList(),
            dailyLogs = emptyList(),
            chunkCards = listOf(
                ChunkCardEntity(
                    id = "c1",
                    phrase = "дар китобхона",
                    normalizedKey = "дар китобхона",
                    baseEntryId = 42L,
                    dueEpochMs = 123L,
                ),
            ),
            readerDocuments = listOf(
                ReaderDocumentEntity(
                    id = "d1",
                    title = "Story",
                    format = "txt",
                    bodyText = "Салом",
                    updatedAtMs = 55L,
                ),
            ),
            coinLedger = listOf(
                CoinLedgerEntity("tx1", 5, "earn_learning_round", "Round", "credited", 99L, 1),
            ),
            weeklyHabit = listOf(WeeklyHabitEntity("2026-W50", 3, 2, 1)),
            deletedFavoriteIds = listOf(42L),
            deletedFavoriteTombstones = mapOf(42L to 1_700_000_000_000L),
        )
        val json = FavoritesBackup.encodeProfiles(listOf(entry), activeProfileId = profile.id)
        val decoded = FavoritesBackup.decodeProfiles(json).profiles.first()
        assertEquals(entry.chunkCards, decoded.chunkCards)
        assertEquals(entry.readerDocuments, decoded.readerDocuments)
        assertEquals(entry.coinLedger, decoded.coinLedger)
        assertEquals(entry.weeklyHabit, decoded.weeklyHabit)
        assertEquals(entry.deletedFavoriteTombstones, decoded.deletedFavoriteTombstones)
        assertEquals(listOf(42L), decoded.deletedFavoriteIds)
    }

    @Test
    fun diagnosticPlacementUsesRecommendedCeilingAndBaseline() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.applyDiagnosticPlacement(
            DiagnosticReport(
                grammarLevel = CefrLevel.A2,
                vocabLevel = CefrLevel.B1,
                listeningLevel = null,
                listeningSkipped = true,
                ieltsHigh = false,
                highCeilingReached = false,
                fieldAssessments = emptyList(),
                weakFields = emptyList(),
                weakGrammarUnitIds = emptyList(),
                testedOutGrammarUnitIds = emptyList(),
                vocabFloorRank = 900,
            ),
        )
        assertEquals(CefrLevel.A2.recommendedCeilingFrequency, settings.getProfileSettingsBackup(LearnerProfile.DEFAULT_PROFILE_ID).placementCeilingFreq)
        assertEquals(CefrLevel.B1.baselineKnownWords, settings.getProfileSettingsBackup(LearnerProfile.DEFAULT_PROFILE_ID).placementBaselineWords)
    }

    @Test
    fun malformedDiagnosticBackupDoesNotCrashOrStoreInvalidLevel() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.applyDiagnosticBackup(
            FavoritesBackup.DiagnosticBackup(
                grammarLevel = "X1",
                vocabLevel = "B1",
                listeningLevel = "nope",
                ieltsHigh = false,
                testedOutGrammarUnitIds = emptyList(),
                weakGrammarUnitIds = emptyList(),
                vocabFloorRank = 0,
            ),
        )
        assertNull(settings.diagnosticReport.first())
    }

    @Test
    fun importedPlacementIsStoredUnderImportedStudyMode() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.updatePurchases(com.shohlabs.langlearn.domain.model.StudyPlan.PRO, false)
        val incoming = LearnerProfile(
            id = "p_imported",
            name = "Imported",
            avatar = "🦊",
            colorHex = "#087653",
        )
        val target = settings.upsertImportedProfile(
            incoming = incoming,
            settingsBackup = FavoritesBackup.ProfileSettingsBackup(
                studyMode = DictionaryMode.UZ_EN.name,
                dailyGoal = 10,
                placementLevel = "B1",
                placementCeilingFreq = 72,
                placementBaselineWords = 1500,
            ),
            makeActive = true,
        )
        assertEquals("p_imported", target?.id)
        assertEquals(DictionaryMode.UZ_EN, settings.studyMode.first())
        assertEquals(CefrLevel.B1, settings.placementLevel.first())
        assertTrue(settings.hasCompletedPlacement.first())
    }

    @Test
    fun singleProfileImportRetainsOneUsableSlot() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val active = settings.activeProfile.first()
        val restored = settings.upsertImportedProfile(
            active.copy(id = "p_external", name = "Imported"),
            FavoritesBackup.ProfileSettingsBackup(studyMode = DictionaryMode.UZ_EN.name, dailyGoal = 10),
            makeActive = true,
        )
        assertEquals(active.id, restored?.id)
        assertEquals("Imported", settings.activeProfile.first().name)
        assertEquals(1, settings.profiles.first().size)
        assertEquals(DictionaryMode.UZ_EN, settings.studyMode.first())
    }

    @Test
    fun backupRejectsUnsupportedFormatAndVersion() {
        val badFormat = """{"format":"other","version":1,"profiles":[]}"""
        val badVersion = """{"format":"tajikdictionary.profile-backup","version":99,"profiles":[]}"""
        assertTrue(runCatching { FavoritesBackup.decodeProfiles(badFormat) }.isFailure)
        assertTrue(runCatching { FavoritesBackup.decodeProfiles(badVersion) }.isFailure)
        assertFalse(runCatching { FavoritesBackup.decodeProfiles("""{"profiles":[]}""") }.isFailure)
    }
}
