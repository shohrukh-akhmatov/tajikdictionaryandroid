package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("UNCHECKED_CAST")
class FsrsSchedulerTest {
    private val vectors: Map<String, Any?> by lazy {
        WeeklyJson.parse(specFile("fsrs_vectors.json").readText()) as Map<String, Any?>
    }

    private fun arr(v: Any?): List<Any?> = v as List<Any?>
    private fun obj(v: Any?): Map<String, Any?> = v as Map<String, Any?>
    private fun num(v: Any?): Double = (v as Number).toDouble()
    private fun intVal(v: Any?): Int = (v as Number).toInt()

    @Test
    fun matchesSharedInitialCases() {
        val now = 1_700_000_000_000L
        for (raw in arr(vectors["initialCases"])) {
            val row = obj(raw)
            val ratingGrade = intVal(row["rating"])
            val rating = FsrsRating.entries.first { it.grade == ratingGrade }
            val exp = obj(row["expected"])

            val res = FsrsScheduler.review(FsrsState(), rating, elapsedDays = 0.0, nowMs = now)
            assertEquals(num(exp["stability"]), res.state.stabilityDays, 1e-4)
            assertEquals(num(exp["difficulty"]), res.state.difficulty, 1e-4)
            assertEquals(intVal(exp["reps"]), res.state.reps)
            assertEquals(intVal(exp["lapses"]), res.state.lapses)
            assertEquals(intVal(exp["intervalDays"]), res.intervalDays)
        }
    }

    @Test
    fun matchesSharedSequenceAndRetrievabilityCases() {
        val now = 1_700_000_000_000L
        for (raw in arr(vectors["sequenceCases"])) {
            val row = obj(raw)
            val inp = obj(row["input"])
            val exp = obj(row["expected"])
            val state = FsrsState(
                stabilityDays = num(inp["stability"]),
                difficulty = num(inp["difficulty"]),
                reps = intVal(inp["reps"]),
                lapses = intVal(inp["lapses"]),
            )
            val ratingGrade = intVal(row["rating"])
            val rating = FsrsRating.entries.first { it.grade == ratingGrade }
            val res = FsrsScheduler.review(state, rating, num(row["elapsedDays"]), now)
            assertEquals(num(exp["stability"]), res.state.stabilityDays, 1e-4)
            assertEquals(num(exp["difficulty"]), res.state.difficulty, 1e-4)
            assertEquals(intVal(exp["reps"]), res.state.reps)
            assertEquals(intVal(exp["lapses"]), res.state.lapses)
            assertEquals(intVal(exp["intervalDays"]), res.intervalDays)
        }

        for (raw in arr(vectors["retrievabilityCases"])) {
            val row = obj(raw)
            val actual = FsrsScheduler.retrievability(num(row["stability"]), num(row["elapsedDays"]))
            assertEquals(num(row["expected"]), actual, 1e-4)
        }
    }

    @Test
    fun legacySm2AndSkillBasedKnownGating() {
        val migrated = FsrsScheduler.fromLegacySm2(repetitions = 4, intervalDays = 18, easeFactor = 2.4, lapses = 0)
        assertEquals(18.0, migrated.stabilityDays, 1e-6)
        assertEquals(VocabState.REVIEW, migrated.vocabState)

        // Recognition alone does NOT promote to KNOWN even at high stability.
        val recogOnly = FsrsScheduler.review(
            current = FsrsState(stabilityDays = 25.0, difficulty = 2.0, reps = 2, lapses = 0, vocabState = VocabState.REVIEW),
            rating = FsrsRating.GOOD,
            elapsedDays = 20.0,
            nowMs = 1_700_000_000_000L,
            skill = LearningSkill.RECOGNITION,
        )
        assertTrue(recogOnly.state.stabilityDays >= 21.0)
        assertNotEquals(VocabState.KNOWN, recogOnly.state.vocabState)

        // Production or Context review with >= 21d stability promotes to KNOWN.
        val produced = FsrsScheduler.review(
            current = recogOnly.state,
            rating = FsrsRating.GOOD,
            elapsedDays = 20.0,
            nowMs = 1_700_000_000_000L,
            skill = LearningSkill.PRODUCTION,
        )
        assertEquals(VocabState.KNOWN, produced.state.vocabState)
    }

    @Test
    fun gameOutcomeRatingNeverAutoInflatesFastAnswersToEasy() {
        assertEquals(
            FsrsRating.GOOD,
            FsrsScheduler.ratingForGameOutcome(isCorrect = true, usedHintOrNearMiss = false, wasRetriedInRound = false),
        )
        assertEquals(
            FsrsRating.HARD,
            FsrsScheduler.ratingForGameOutcome(isCorrect = true, usedHintOrNearMiss = true, wasRetriedInRound = false),
        )
        assertEquals(
            FsrsRating.AGAIN,
            FsrsScheduler.ratingForGameOutcome(isCorrect = false, usedHintOrNearMiss = false, wasRetriedInRound = false),
        )
        assertEquals(
            FsrsRating.HARD,
            FsrsScheduler.ratingForGameOutcome(
                isCorrect = true,
                usedHintOrNearMiss = false,
                wasRetriedInRound = false,
                explicitOverride = FsrsRating.HARD,
            ),
        )
    }

    @Test
    fun mistakeDiagnosisCoversNearMissFormAndSenseContrast() {
        val spelling = WordGameEngine.diagnoseMistake(
            attempt = "hause",
            target = "house",
            headword = "хона",
            preview = "house, home",
        )
        assertTrue(spelling.contains("Close spelling"))

        val form = WordGameEngine.diagnoseMistake(
            attempt = "go",
            target = "to go",
            headword = "рафтан",
            preview = "to go",
        )
        assertTrue(form.contains("Form check"))

        val contrast = WordGameEngine.diagnoseMistake(
            attempt = "book",
            target = "water",
            headword = "об",
            preview = "water",
        )
        assertTrue(contrast.contains("You answered \"book\""))
    }

    @Test
    fun backupRoundTripAndTwoDeviceMergePreservesFsrsSkills() {
        val deviceA = FlashcardEntity(
            entryId = 10L,
            lang = "tg",
            headword = "китоб",
            preview = "book",
            repetitions = 3,
            intervalDays = 10,
            easeFactor = 2.5,
            nextReviewAt = 1_700_864_000_000L,
            masteryStage = 2,
            stabilityDays = 10.0,
            lapses = 0,
            lastReviewedAt = 1_700_000_000_000L,
            difficulty = 4.2,
            vocabState = "REVIEW",
            recognitionReps = 2,
            productionReps = 2,
            contextReps = 0,
            listeningReps = 1,
        )
        val deviceB = FlashcardEntity(
            entryId = 10L,
            lang = "tg",
            headword = "китоб",
            preview = "book",
            repetitions = 4,
            intervalDays = 24,
            easeFactor = 2.5,
            nextReviewAt = 1_702_000_000_000L,
            masteryStage = 3,
            stabilityDays = 24.0,
            lapses = 1,
            lastReviewedAt = 1_700_500_000_000L,
            difficulty = 3.9,
            vocabState = "REVIEW",
            recognitionReps = 1,
            productionReps = 0,
            contextReps = 1,
            listeningReps = 0,
        )

        val merged = UserDataRepository.mergeFlashcards(deviceB, deviceA)
        assertEquals(24.0, merged.stabilityDays, 1e-6)
        assertEquals(2, merged.productionReps)
        assertEquals(1, merged.contextReps)
        assertEquals(1, merged.listeningReps)
        assertEquals(VocabState.KNOWN.code, merged.vocabState)

        val json = FavoritesBackup.encodeProfiles(
            profiles = listOf(
                FavoritesBackup.ProfileEntryBackup(
                    profile = LearnerProfile.defaultProfile(),
                    settings = FavoritesBackup.ProfileSettingsBackup(studyMode = DictionaryMode.TJ_EN.name),
                    favorites = emptyList(),
                    flashcards = listOf(merged),
                    dailyLogs = emptyList(),
                ),
            ),
            activeProfileId = LearnerProfile.DEFAULT_PROFILE_ID,
        )
        val decoded = FavoritesBackup.decodeProfiles(json).profiles.first().flashcards.first()
        assertEquals(2, decoded.productionReps)
        assertEquals(1, decoded.contextReps)
        assertEquals(3.9, decoded.difficulty, 1e-6)
        assertEquals(VocabState.KNOWN.code, decoded.vocabState)
    }

    @Test
    fun backupRoundTripPreservesDeletionTombstonesAndFocusWords() {
        val json = FavoritesBackup.encodeProfiles(
            profiles = listOf(
                FavoritesBackup.ProfileEntryBackup(
                    profile = LearnerProfile.defaultProfile(),
                    settings = FavoritesBackup.ProfileSettingsBackup(studyMode = DictionaryMode.TJ_EN.name),
                    favorites = listOf(FavoriteEntity(11L, "tg", "китоб", "book", 1_700_000_000_000L)),
                    flashcards = emptyList(),
                    dailyLogs = emptyList(),
                    deletedFavoriteIds = listOf(42L, 99L),
                ),
            ),
            activeProfileId = LearnerProfile.DEFAULT_PROFILE_ID,
        )
        val decodedEntry = FavoritesBackup.decodeProfiles(json).profiles.first()
        assertEquals(listOf(42L, 99L), decodedEntry.deletedFavoriteIds)
        val tombstones = decodedEntry.deletedFavoriteIds.toSet()
        val surviving = listOf(11L, 42L).filterNot { it in tombstones }
        assertEquals(listOf(11L), surviving)

        val focus = SettingsRepository.recurringFocusWords(
            mapOf("китоб" to 3, "об" to 1, "мактаб" to 4),
        )
        assertEquals(listOf("мактаб", "китоб"), focus)
    }

    @Test
    fun tracksSixDimensionsAndConfidenceCalibration() {
        val now = 1_700_000_000_000L
        val guessedCorrect = FsrsScheduler.review(
            current = FsrsState(stabilityDays = 5.0, difficulty = 5.0, reps = 2, lapses = 0, vocabState = VocabState.REVIEW),
            rating = FsrsRating.GOOD,
            elapsedDays = 5.0,
            nowMs = now,
            skill = LearningSkill.PRODUCTION,
            isCollocation = true,
            isFormPrompt = true,
            confidence = ConfidenceLevel.GUESSED,
        )
        val uncalibratedGood = FsrsScheduler.review(
            current = FsrsState(stabilityDays = 5.0, difficulty = 5.0, reps = 2, lapses = 0, vocabState = VocabState.REVIEW),
            rating = FsrsRating.GOOD,
            elapsedDays = 5.0,
            nowMs = now,
            skill = LearningSkill.PRODUCTION,
            isCollocation = true,
            isFormPrompt = true,
            confidence = ConfidenceLevel.CERTAIN,
        )
        assertEquals(1, guessedCorrect.state.formReps)
        assertEquals(1, guessedCorrect.state.collocationReps)
        assertEquals(1, guessedCorrect.state.calibratedGuesses)
        assertEquals(0, guessedCorrect.state.overconfidentErrors)
        assertTrue(guessedCorrect.state.stabilityDays < uncalibratedGood.state.stabilityDays)

        val overconfidentWrong = FsrsScheduler.review(
            current = guessedCorrect.state,
            rating = FsrsRating.AGAIN,
            elapsedDays = 2.0,
            nowMs = now,
            skill = LearningSkill.CONTEXT,
            confidence = ConfidenceLevel.CERTAIN,
        )
        assertEquals(1, overconfidentWrong.state.overconfidentErrors)
        assertEquals(VocabState.RELEARNING, overconfidentWrong.state.vocabState)
    }
}
