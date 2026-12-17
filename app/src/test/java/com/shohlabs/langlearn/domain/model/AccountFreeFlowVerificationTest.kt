package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.data.dictionary.CurriculumMeta
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.InMemoryPreferences
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.DailyStatsEntity
import com.shohlabs.langlearn.data.user.FavoriteEntity
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.data.user.HistoryEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.toFsrsState
import com.shohlabs.langlearn.data.user.toSnapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * CORE-11 end-to-end host verification of the account-free (`signedIn = false`, no auth
 * token/session) flow:
 * settings initialization -> dictionary lookup -> entry & sense inspection -> local save ->
 * practice exercise generation, answer checking, and local FSRS/mastery update.
 */
class AccountFreeFlowVerificationTest {

    companion object {
        private lateinit var conn: Connection

        @BeforeClass
        @JvmStatic
        fun openBundledDictionary() {
            val db = listOf(
                "../shared/dist/dictionary.sqlite",
                "shared/dist/dictionary.sqlite",
                "src/main/assets/dictionary.sqlite",
                "app/src/main/assets/dictionary.sqlite",
            ).map(::File).first { it.exists() }
            conn = DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}?open_mode=1")
        }

        @AfterClass
        @JvmStatic
        fun closeBundledDictionary() {
            conn.close()
        }
    }

    private fun jdbcRunner(connection: Connection): DictionaryRepository.RawSqlRunner =
        object : DictionaryRepository.RawSqlRunner {
            override fun <T> query(
                sql: String,
                args: Array<String>,
                map: (Sequence<DictionaryRepository.RawRow>) -> T,
            ): T = connection.prepareStatement(sql).use { st ->
                args.forEachIndexed { idx, value -> st.setString(idx + 1, value) }
                st.executeQuery().use { rs ->
                    val row = object : DictionaryRepository.RawRow {
                        override fun long(index: Int): Long = rs.getLong(index + 1)
                        override fun int(index: Int): Int = rs.getInt(index + 1)
                        override fun stringOrNull(index: Int): String? = rs.getString(index + 1)
                    }
                    val rows = sequence {
                        while (rs.next()) yield(row)
                    }
                    map(rows)
                }
            }
        }

    private fun exactSearch(
        query: String,
        languages: Set<Language>,
        mode: DictionaryMode,
        limit: Int = 5,
    ): List<SearchResult> {
        val sql = DictionaryRepository.exactMatchesSql(1, languages.size, limit)
        val args = DictionaryRepository.exactMatchesArgs(listOf(TextNormalizer.searchKey(query)), languages, mode)
        return conn.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            SearchResult(
                                id = rs.getLong(1),
                                language = Language.fromCode(rs.getString(2)),
                                headword = rs.getString(3),
                                pos = PartOfSpeech.fromCode(rs.getString(4)),
                                preview = rs.getString(5).orEmpty(),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun fetchCandidateForEntryId(entryId: Long, mode: DictionaryMode): WordCardCandidate {
        val sql = DictionaryRepository.learningCandidatesForEntryIdsSql(1, mode)
        val args = DictionaryRepository.learningCandidatesForEntryIdsArgs(listOf(entryId), mode)
        return conn.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.executeQuery().use { rs ->
                assertTrue("Expected learning candidate for entryId=$entryId", rs.next())
                WordCardCandidate(
                    entryId = rs.getLong(11),
                    language = Language.fromCode(rs.getString(2)),
                    headword = rs.getString(3),
                    preview = rs.getString(7).orEmpty(),
                    pos = PartOfSpeech.fromCode(rs.getString(4)),
                    frequency = rs.getInt(5),
                    topic = rs.getString(6),
                    exampleTg = rs.getString(8),
                    examplePartner = rs.getString(9),
                    partnerRank = rs.getObject(10)?.let { (it as Number).toInt() },
                    previewRu = rs.getString(12),
                    clozeEn = rs.getString(13),
                    clozeRu = rs.getString(14),
                    clozeTgSentence = rs.getString(15),
                    clozeHintEn = rs.getString(16),
                    clozeHintRu = rs.getString(17),
                    clozeAcceptedEn = rs.getString(18)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                    clozeAcceptedRu = rs.getString(19)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                    clozeDifficulty = rs.getObject(20)?.let { (it as Number).toInt() },
                    clozeUz = rs.getString(21),
                    clozeHintUz = rs.getString(22),
                    clozeAcceptedUz = rs.getString(23)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                )
            }
        }
    }

    private fun fetchDistractorPool(mode: DictionaryMode, count: Int = 8): List<WordCardCandidate> {
        val metaSql = DictionaryRepository.curriculumCandidatesSql(topic = null, maxFrequency = 100, mode = mode)
        val metaArgs = DictionaryRepository.curriculumCandidatesArgs(topic = null, maxFrequency = 100)
        val ordered = conn.prepareStatement(metaSql).use { st ->
            metaArgs.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        val rank = rs.getInt(2)
                        add(
                            CurriculumMeta(
                                id = rs.getLong(1),
                                partnerRank = rank,
                                isPrimaryConcept = true,
                                curriculumRank = rank,
                                hasCloze = rs.getInt(3) != 0,
                            ),
                        )
                    }
                }
            }
        }
        val selected = DictionaryRepository.selectCurriculum(ordered, emptySet(), 0, count)
        val detailsSql = DictionaryRepository.learningCandidatesDetailsSql(selected.size, mode)
        val detailsArgs = DictionaryRepository.learningCandidatesDetailsArgs(selected.map { it.id }, mode)
        return conn.prepareStatement(detailsSql).use { st ->
            detailsArgs.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        val preview = rs.getString(7).orEmpty()
                        if (preview.isBlank()) continue
                        add(
                            WordCardCandidate(
                                entryId = rs.getLong(1),
                                language = Language.fromCode(rs.getString(2)),
                                headword = rs.getString(3),
                                preview = preview,
                                pos = PartOfSpeech.fromCode(rs.getString(4)),
                                frequency = rs.getInt(5),
                                topic = rs.getString(6),
                                exampleTg = rs.getString(8),
                                examplePartner = rs.getString(9),
                            ),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun accountFreeLookupInspectLocalSaveAndPracticeFlowSucceedsEndToEnd() = runBlocking {
        // 1. Account-free state: signedIn = false, no auth token/session or sync code.
        val signedIn = false
        val settings = SettingsRepository(InMemoryPreferences())
        assertFalse(signedIn)
        assertTrue(settings.syncCode.first().isEmpty())
        assertTrue(settings.linkedBuddyCode.first().isEmpty())
        assertFalse(settings.plusActive.first())
        assertEquals(LearnerProfile.DEFAULT_PROFILE_ID, settings.activeProfileId.first())
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())

        settings.setHasCompletedOnboarding(true)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        settings.setDailyGoal(10)
        assertTrue(settings.hasCompletedOnboarding.first())
        assertEquals(10, settings.dailyGoal.first())
        assertTrue("Accountless flow must keep syncCode empty", settings.syncCode.first().isEmpty())

        // 2. Dictionary lookup without authentication.
        val bookHits = exactSearch("book", setOf(Language.ENGLISH), DictionaryMode.TJ_EN)
        val bookHit = bookHits.firstOrNull { it.headword.equals("book", ignoreCase = true) }
        assertNotNull("Expected bundled entry for 'book'", bookHit)
        assertTrue(bookHit!!.preview.contains("китоб"))

        val kitobHits = exactSearch("китоб", setOf(Language.TAJIK), DictionaryMode.TJ_EN)
        val kitobHit = kitobHits.firstOrNull { it.headword == "китоб" }
        assertNotNull("Expected bundled entry for 'китоб'", kitobHit)
        assertTrue(kitobHit!!.preview.contains("book"))

        // 3. Entry inspection: verify senses are ordered strictly by order_seq and translations/examples load.
        val bookSenses = DictionaryRepository.fetchSenses(bookHit.id, jdbcRunner(conn))
        assertTrue("Expected v5 senses for 'book'", bookSenses.size >= 2)
        assertEquals(bookSenses.map { it.order }.sorted(), bookSenses.map { it.order })

        val kitobExampleCount = conn.prepareStatement("SELECT COUNT(*) FROM examples WHERE entry_id = ?").use { st ->
            st.setLong(1, kitobHit.id)
            st.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
        assertTrue("Expected example sentence for 'китоб'", kitobExampleCount >= 1)

        // 4. Local save without account/cloud sync.
        val now = 1_731_500_000_000L
        val savedFav = FavoriteEntity(
            entryId = kitobHit.id,
            lang = kitobHit.language.code,
            headword = kitobHit.headword,
            preview = kitobHit.preview,
            addedAt = now,
        )
        val duplicateFavNewer = savedFav.copy(addedAt = now + 5_000L)
        assertEquals(now, UserDataRepository.mergeFavorites(duplicateFavNewer, savedFav).addedAt)

        val viewedHistory = HistoryEntity(
            entryId = kitobHit.id,
            lang = kitobHit.language.code,
            headword = kitobHit.headword,
            preview = kitobHit.preview,
            viewedAt = now,
            lookupCount = 1,
        )
        assertEquals(now, UserDataRepository.mergeHistory(viewedHistory, viewedHistory.copy(viewedAt = now - 1_000L)).viewedAt)

        val initialFlashcard = FlashcardEntity(
            entryId = kitobHit.id,
            lang = kitobHit.language.code,
            headword = kitobHit.headword,
            preview = kitobHit.preview,
            repetitions = 0,
            intervalDays = 1,
            easeFactor = 2.5,
            nextReviewAt = now,
            masteryStage = 0,
            stabilityDays = 0.0,
            lapses = 0,
            lastReviewedAt = null,
        )

        // 5. Practice exercise generation & answer checking from the saved entry.
        val targetCandidate = fetchCandidateForEntryId(kitobHit.id, DictionaryMode.TJ_EN)
        val distractors = fetchDistractorPool(DictionaryMode.TJ_EN, count = 8)
            .filter { it.entryId != targetCandidate.entryId }
        val fullPool = listOf(targetCandidate) + distractors
        val progressMap = mapOf(targetCandidate.entryId to initialFlashcard.toSnapshot())

        val roundQueue = WordGameEngine.buildRoundQueue(
            candidates = fullPool,
            progressById = progressMap,
            nowMs = now,
            roundSize = 4,
        )
        assertTrue(roundQueue.any { it.entryId == targetCandidate.entryId })

        val roundItems = WordGameEngine.makeRoundItems(
            selected = listOf(targetCandidate),
            allPool = fullPool,
            fallbackDistractors = listOf("water", "house", "school", "tree"),
            progressById = progressMap,
            studyMode = DictionaryMode.TJ_EN,
        )
        val item = roundItems.single()
        assertEquals(targetCandidate.entryId, item.card.entryId)
        assertTrue(item.choices.isNotEmpty())
        assertTrue(item.targetAnswer.isNotBlank())
        assertTrue(item.acceptedAnswers.isNotEmpty())

        // Check typed answer (unaided recall) and negative answer.
        val correctCheck = WordGameEngine.checkTypedAnswer(
            input = item.targetAnswer,
            target = item.targetAnswer,
            acceptedAnswers = item.acceptedAnswers,
        )
        assertEquals(AnswerCheckResult.Exact, correctCheck)

        val wrongCheck = WordGameEngine.checkTypedAnswer(
            input = "unrelatedword",
            target = item.targetAnswer,
            acceptedAnswers = item.acceptedAnswers,
        )
        assertEquals(AnswerCheckResult.Wrong, wrongCheck)

        val recallEvidence = RecallEvidenceClassifier.classify(
            mode = RecallAttemptMode.TYPED_FIRST_ATTEMPT_UNAIDED,
            usedHint = false,
            isRetry = false,
            blankInput = false,
        )
        assertNotNull(recallEvidence)
        assertEquals(RecallEvidenceKind.UNAIDED_PRODUCTION, recallEvidence!!.kind)
        assertTrue(canSatisfyUnaidedMastery(listOf(recallEvidence)))

        // Evaluate practice result and persist updated local progress without any account/session.
        val eval = WordGameEngine.evaluateAnswer(
            existing = initialFlashcard.toSnapshot(),
            entryId = targetCandidate.entryId,
            isCorrect = true,
            usedHintOrNearMiss = false,
            responseMs = 2_200L,
            wasRetriedInRound = false,
            nowMs = now,
        )
        val fsrs = FsrsScheduler.review(
            current = initialFlashcard.toFsrsState(),
            rating = FsrsRating.GOOD,
            elapsedDays = 0.0,
            nowMs = now,
            skill = LearningSkill.PRODUCTION,
        )
        val updatedFlashcard = initialFlashcard.copy(
            repetitions = fsrs.state.reps,
            intervalDays = maxOf(1, fsrs.intervalDays),
            nextReviewAt = fsrs.nextReviewAtMs,
            masteryStage = eval.updated.masteryStage,
            stabilityDays = fsrs.state.stabilityDays,
            lastReviewedAt = now,
            vocabState = fsrs.state.vocabState.code,
            productionReps = fsrs.state.productionReps,
        )

        assertTrue(eval.newlyLearned)
        assertTrue(eval.xpAwarded > 0)
        assertEquals(1, updatedFlashcard.masteryStage)
        assertTrue(updatedFlashcard.stabilityDays > 0.0)
        assertTrue(updatedFlashcard.nextReviewAt > now)
        assertEquals(1, updatedFlashcard.productionReps)

        // Verify local backup serialization preserves favorite + practice card with zero account/session.
        val localProfile = LearnerProfile.defaultProfile(createdAtMs = now)
        val backupJson = FavoritesBackup.encodeProfiles(
            profiles = listOf(
                FavoritesBackup.ProfileEntryBackup(
                    profile = localProfile,
                    settings = FavoritesBackup.ProfileSettingsBackup(studyMode = DictionaryMode.TJ_EN.name, dailyGoal = 10),
                    favorites = listOf(savedFav),
                    flashcards = listOf(updatedFlashcard),
                    dailyLogs = listOf(
                        DailyStatsEntity(
                            dateKey = WordGameEngine.dateKey(now),
                            wordsReviewed = 1,
                            wordsLearned = 1,
                            xpEarned = eval.xpAwarded,
                            roundsCompleted = 1,
                            studySeconds = 2,
                            correctReviews = 1,
                        ),
                    ),
                ),
            ),
            activeProfileId = localProfile.id,
        )
        val restored = FavoritesBackup.decodeProfiles(backupJson).profiles.single()
        assertEquals(listOf(savedFav), restored.favorites)
        assertEquals(listOf(updatedFlashcard), restored.flashcards)
        assertEquals(1, restored.dailyLogs.size)
        assertTrue(settings.syncCode.first().isEmpty())
    }
}
