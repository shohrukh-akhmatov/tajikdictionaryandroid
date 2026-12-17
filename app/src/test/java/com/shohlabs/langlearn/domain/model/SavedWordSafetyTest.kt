package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.data.settings.InMemoryPreferences
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.DailyStatsEntity
import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.toSavedReviewProgress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedWordSafetyTest {

    @Test
    fun reusedNumericIdForDifferentSenseReturnsUnresolvedSnapshotAndDoesNotOpenReusedEntry() {
        val favorite = FavoriteEntity(
            entryId = 41L,
            lang = Language.TAJIK.code,
            headword = "боз",
            preview = "again",
            addedAt = 1_731_000_000_000L,
        )
        val flashcard = FlashcardEntity(
            entryId = 41L,
            lang = Language.TAJIK.code,
            headword = "боз",
            preview = "again",
            repetitions = 5,
            intervalDays = 14,
            easeFactor = 2.6,
            nextReviewAt = 1_732_200_000_000L,
            masteryStage = 3,
            stabilityDays = 14.5,
            lapses = 1,
            lastReviewedAt = 1_731_000_000_000L,
        )
        val originalFavorite = favorite.copy()
        val originalFlashcard = flashcard.copy()

        // Numeric ID 41 was reused after a dictionary rebuild for a completely different word/sense.
        val liveCandidates = listOf(
            DictionarySenseCandidate(
                entryId = 41L,
                language = Language.TAJIK,
                headword = "дарахт",
                meaning = "tree",
            ),
        )

        val resolution = SavedWordIdentityGuard.resolve(
            record = SavedWordRecord(
                savedEntryId = favorite.entryId,
                language = Language.fromCode(favorite.lang),
                headword = favorite.headword,
                savedMeaning = favorite.preview,
                mode = DictionaryMode.TJ_EN,
                reviewProgress = flashcard.toSavedReviewProgress(),
            ),
            candidates = liveCandidates,
        )

        assertTrue(resolution is SavedWordResolution.UnresolvedSnapshot)
        val snapshot = resolution as SavedWordResolution.UnresolvedSnapshot
        assertEquals(UnresolvedSavedWordReason.ENTRY_ID_REUSED, snapshot.reason)
        assertEquals(41L, snapshot.savedEntryId)
        assertEquals("боз", snapshot.headword)
        assertEquals("again", snapshot.savedMeaning)
        assertEquals(5, snapshot.reviewProgress?.repetitions)
        assertEquals(14, snapshot.reviewProgress?.intervalDays)

        val token = ProfileActivationToken("store-1", LearnerProfile.DEFAULT_PROFILE_ID, 1L)
        val action = SavedWordIdentityGuard.guardAction(token, token, resolution)
        assertTrue(action is GuardedSavedWordAction.ShowUnresolvedSnapshot)
        assertFalse(action is GuardedSavedWordAction.OpenVerified)

        // Original saved records remain completely untouched.
        assertEquals(originalFavorite, favorite)
        assertEquals(originalFlashcard, flashcard)
    }

    @Test
    fun reusedNumericIdSameHeadwordDifferentSenseReturnsUnresolvedSnapshot() {
        val resolution = SavedWordIdentityGuard.resolve(
            record = SavedWordRecord(
                savedEntryId = 41L,
                language = Language.ENGLISH,
                headword = "talven",
                savedMeaning = "a lens",
                mode = DictionaryMode.TJ_EN,
                stableId = null,
            ),
            candidates = listOf(
                DictionarySenseCandidate(
                    entryId = 41L,
                    language = Language.ENGLISH,
                    headword = "talven",
                    meaning = "a fastener",
                ),
            ),
        )

        assertTrue(resolution is SavedWordResolution.UnresolvedSnapshot)
        assertEquals(
            UnresolvedSavedWordReason.ENTRY_ID_REUSED,
            (resolution as SavedWordResolution.UnresolvedSnapshot).reason,
        )
    }

    @Test
    fun ambiguousHomographWithoutUniqueProvenanceReturnsUnresolvedSnapshot() {
        val tiedCandidates = listOf(
            DictionarySenseCandidate(
                entryId = 51L,
                language = Language.ENGLISH,
                headword = "mirest",
                meaning = "a mount",
                stableId = "155bfbfa-1f2c-407b-954a-7127f73c0494",
            ),
            DictionarySenseCandidate(
                entryId = 52L,
                language = Language.ENGLISH,
                headword = "mirest",
                meaning = "a mount",
                stableId = "d04ec724-a1f4-4d94-a25d-c467dd157553",
            ),
        )

        val tiedResolution = SavedWordIdentityGuard.resolve(
            record = SavedWordRecord(
                savedEntryId = 51L,
                language = Language.ENGLISH,
                headword = "mirest",
                savedMeaning = "a mount",
                stableId = null,
            ),
            candidates = tiedCandidates,
        )
        assertTrue(tiedResolution is SavedWordResolution.UnresolvedSnapshot)
        assertEquals(
            UnresolvedSavedWordReason.AMBIGUOUS_HOMOGRAPH,
            (tiedResolution as SavedWordResolution.UnresolvedSnapshot).reason,
        )

        // Missing numeric ID with multiple same-spelling candidates also refuses silent merge.
        val missingIdHomograph = SavedWordIdentityGuard.resolve(
            record = SavedWordRecord(
                savedEntryId = 999L,
                language = Language.TAJIK,
                headword = "боз",
                savedMeaning = "again",
                stableId = null,
            ),
            candidates = listOf(
                DictionarySenseCandidate(10L, Language.TAJIK, "боз", "again"),
                DictionarySenseCandidate(11L, Language.TAJIK, "боз", "falcon"),
            ),
        )
        assertTrue(missingIdHomograph is SavedWordResolution.UnresolvedSnapshot)
        assertEquals(
            UnresolvedSavedWordReason.AMBIGUOUS_HOMOGRAPH,
            (missingIdHomograph as SavedWordResolution.UnresolvedSnapshot).reason,
        )
    }

    @Test
    fun restartPersistencePreservesUnresolvedSnapshotAndFlashcardProgress() = runBlocking {
        val sharedPrefs = InMemoryPreferences()
        val settingsBeforeRestart = SettingsRepository(sharedPrefs)
        val preRestartToken = settingsBeforeRestart.currentActivationToken()

        val profile = LearnerProfile.defaultProfile(createdAtMs = 1_731_000_000_000L)
        val savedFav = FavoriteEntity(
            entryId = 77L,
            lang = Language.TAJIK.code,
            headword = "ситора",
            preview = "star",
            addedAt = 1_731_000_000_000L,
        )
        val savedCard = FlashcardEntity(
            entryId = 77L,
            lang = Language.TAJIK.code,
            headword = "ситора",
            preview = "star",
            repetitions = 7,
            intervalDays = 21,
            easeFactor = 2.65,
            nextReviewAt = 1_733_000_000_000L,
            masteryStage = 4,
            stabilityDays = 24.0,
            lapses = 0,
            lastReviewedAt = 1_731_185_600_000L,
            isKnownSkipped = false,
            difficulty = 4.2,
            vocabState = VocabState.REVIEW.code,
            recognitionReps = 5,
            productionReps = 2,
        )

        val serializedBackup = FavoritesBackup.encodeProfiles(
            profiles = listOf(
                FavoritesBackup.ProfileEntryBackup(
                    profile = profile,
                    settings = FavoritesBackup.ProfileSettingsBackup(studyMode = DictionaryMode.TJ_EN.name),
                    favorites = listOf(savedFav),
                    flashcards = listOf(savedCard),
                    dailyLogs = listOf(DailyStatsEntity("2026-12-16", 10, 2, 100, 1, 120, 9)),
                ),
            ),
            activeProfileId = profile.id,
        )

        // Simulate app restart with a fresh DataStore instance over the persisted preferences snapshot.
        val persistedPrefs = sharedPrefs.data.first()
        val restartedPrefs = InMemoryPreferences().apply { updateData { persistedPrefs } }
        val settingsAfterRestart = SettingsRepository(restartedPrefs)
        assertNotEquals(settingsBeforeRestart.storeInstanceId, settingsAfterRestart.storeInstanceId)
        assertFalse(settingsAfterRestart.isTokenLive(preRestartToken))

        val decoded = FavoritesBackup.decodeProfiles(serializedBackup).profiles.single()
        val reloadedFav = decoded.favorites.single()
        val reloadedCard = decoded.flashcards.single()
        assertEquals(savedFav, reloadedFav)
        assertEquals(savedCard, reloadedCard)

        // Even across restart with missing/reused dictionary entry, snapshot & progress stay intact.
        val resolution = SavedWordIdentityGuard.resolve(
            record = SavedWordRecord(
                savedEntryId = reloadedFav.entryId,
                language = Language.fromCode(reloadedFav.lang),
                headword = reloadedFav.headword,
                savedMeaning = reloadedFav.preview,
                mode = DictionaryMode.TJ_EN,
                reviewProgress = reloadedCard.toSavedReviewProgress(),
            ),
            candidates = emptyList(),
        )
        assertTrue(resolution is SavedWordResolution.UnresolvedSnapshot)
        val snapshot = resolution as SavedWordResolution.UnresolvedSnapshot
        assertEquals(UnresolvedSavedWordReason.ENTRY_MISSING, snapshot.reason)
        assertEquals("ситора", snapshot.headword)
        assertEquals("star", snapshot.savedMeaning)
        assertEquals(7, snapshot.reviewProgress?.repetitions)
        assertEquals(21, snapshot.reviewProgress?.intervalDays)
        assertEquals(24.0, snapshot.reviewProgress?.stabilityDays ?: 0.0, 0.0001)
        assertEquals(1_733_000_000_000L, snapshot.reviewProgress?.nextReviewAtMs)
    }

    @Test
    fun staleTapAfterProfileSwitchABARejectedByActivationGeneration() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val gen0 = settings.profileActivationGeneration.value

        val profileB = settings.addProfile(
            name = "Zarina",
            avatar = "🦊",
            colorHex = "#E65100",
            kind = ProfileKind.ADULT,
            switchToNew = false,
        )
        assertNotNull(profileB)
        val genAfterCreate = settings.profileActivationGeneration.value
        assertTrue(genAfterCreate > gen0)

        val capturedOnA = settings.currentActivationToken()
        assertEquals(LearnerProfile.DEFAULT_PROFILE_ID, capturedOnA.profileId)
        assertTrue(settings.isTokenLive(capturedOnA))

        // Switch A -> B -> A.
        settings.switchProfile(profileB!!.id)
        val genOnB = settings.profileActivationGeneration.value
        assertTrue(genOnB > genAfterCreate)
        assertEquals(profileB.id, settings.activeProfileId.first())

        settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
        val currentOnA = settings.currentActivationToken()
        assertEquals(LearnerProfile.DEFAULT_PROFILE_ID, currentOnA.profileId)
        assertTrue(currentOnA.generation > capturedOnA.generation)
        assertFalse(settings.isTokenLive(capturedOnA))

        val verifiedResolution = SavedWordResolution.Verified(
            entryId = 10L,
            candidate = DictionarySenseCandidate(10L, Language.TAJIK, "китоб", "book"),
        )
        val guarded = SavedWordIdentityGuard.guardAction(
            capturedToken = capturedOnA,
            currentToken = currentOnA,
            resolution = verifiedResolution,
        )
        assertEquals(GuardedSavedWordAction.RejectedStaleProfile, guarded)

        // In-place child-mode eligibility change also increments generation.
        val beforeKindChange = settings.profileActivationGeneration.value
        settings.updateProfile(
            id = profileB.id,
            name = profileB.name,
            avatar = profileB.avatar,
            colorHex = profileB.colorHex,
            kind = ProfileKind.CHILD,
        )
        val afterKindChange = settings.profileActivationGeneration.value
        assertTrue(afterKindChange > beforeKindChange)

        // Restore/import profile mutation increments generation.
        settings.upsertImportedProfile(
            incoming = profileB.copy(kind = ProfileKind.ADULT),
            settingsBackup = FavoritesBackup.ProfileSettingsBackup(),
            makeActive = false,
        )
        val afterImport = settings.profileActivationGeneration.value
        assertTrue(afterImport > afterKindChange)

        // Deleting a profile increments generation.
        assertTrue(settings.deleteProfile(profileB.id))
        val afterDelete = settings.profileActivationGeneration.value
        assertTrue(afterDelete > afterImport)
    }

    @Test
    fun verifiedCasesRequireExactSenseOrUniqueStableProvenance() {
        // Explicit opaque provenance survives numeric ID reuse & spelling correction.
        val verifiedWithStableId = SavedWordIdentityGuard.resolve(
            record = SavedWordRecord(
                savedEntryId = 71L,
                language = Language.ENGLISH,
                headword = "sorvyn",
                savedMeaning = "a hinge",
                stableId = "f9aecc09-a7cb-4500-b4ae-5b667c62946b",
            ),
            candidates = listOf(
                DictionarySenseCandidate(
                    entryId = 93L,
                    language = Language.ENGLISH,
                    headword = "sorvin",
                    meaning = "a pivoting joint",
                    stableId = "f9aecc09-a7cb-4500-b4ae-5b667c62946b",
                ),
            ),
        )
        assertTrue(verifiedWithStableId is SavedWordResolution.Verified)
        assertEquals(93L, (verifiedWithStableId as SavedWordResolution.Verified).entryId)

        // Missing stableId fails closed even when ID, spelling, and preview match.
        val mismatchedStableId = SavedWordIdentityGuard.resolve(
            record = SavedWordRecord(
                savedEntryId = 61L,
                language = Language.ENGLISH,
                headword = "neldra",
                savedMeaning = "a spring",
                stableId = "4ac88ed3-2bcc-4281-b069-d28562dd9297",
            ),
            candidates = listOf(
                DictionarySenseCandidate(
                    entryId = 61L,
                    language = Language.ENGLISH,
                    headword = "neldra",
                    meaning = "a spring",
                    stableId = "bd0569ec-aeae-4dcd-832b-e593babfd563",
                ),
            ),
        )
        assertTrue(mismatchedStableId is SavedWordResolution.UnresolvedSnapshot)
        assertEquals(
            UnresolvedSavedWordReason.PROVENANCE_MISMATCH,
            (mismatchedStableId as SavedWordResolution.UnresolvedSnapshot).reason,
        )

        // Unverified dictionary revision rejects legacy row even when numeric ID & text match.
        val unverifiedRevision = SavedWordIdentityGuard.resolve(
            record = SavedWordRecord(
                savedEntryId = 12L,
                language = Language.TAJIK,
                headword = "салом",
                savedMeaning = "hello",
                savedDictionaryRevision = "v1",
            ),
            candidates = listOf(
                DictionarySenseCandidate(12L, Language.TAJIK, "салом", "hello"),
            ),
            currentDictionaryRevision = "v2",
        )
        assertTrue(unverifiedRevision is SavedWordResolution.UnresolvedSnapshot)
        assertEquals(
            UnresolvedSavedWordReason.UNVERIFIED_DICTIONARY_REVISION,
            (unverifiedRevision as SavedWordResolution.UnresolvedSnapshot).reason,
        )

        // Clean verified match opens the entry.
        val verifiedLegacy = SavedWordIdentityGuard.resolve(
            record = SavedWordRecord(
                savedEntryId = 12L,
                language = Language.TAJIK,
                headword = "Салом",
                savedMeaning = "hello, hi",
                mode = DictionaryMode.TJ_EN,
            ),
            candidates = listOf(
                DictionarySenseCandidate(
                    entryId = 12L,
                    language = Language.TAJIK,
                    headword = "салом",
                    meaning = "привет",
                    allMeanings = listOf("привет", "hello, hi, greetings"),
                ),
            ),
        )
        assertTrue(verifiedLegacy is SavedWordResolution.Verified)
        assertEquals(12L, (verifiedLegacy as SavedWordResolution.Verified).entryId)
    }
}
