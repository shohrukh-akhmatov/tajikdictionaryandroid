package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.domain.model.DictionaryMode
import android.content.Context
import android.content.SharedPreferences
import androidx.room.withTransaction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.ChallengeCodeData
import com.shohlabs.langlearn.domain.model.ChallengeCodePlatform
import com.shohlabs.langlearn.domain.model.DailyStudySnapshot
import com.shohlabs.langlearn.domain.model.FlashcardState
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LexiconStats
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
import com.shohlabs.langlearn.domain.model.ReviewRating
import com.shohlabs.langlearn.domain.model.FsrsRating
import com.shohlabs.langlearn.domain.model.FsrsScheduler
import com.shohlabs.langlearn.domain.model.FsrsState
import com.shohlabs.langlearn.domain.model.LearningSkill
import com.shohlabs.langlearn.domain.model.VocabState
import com.shohlabs.langlearn.domain.model.ConfidenceLevel
import com.shohlabs.langlearn.domain.model.WeeklyChallengeEngine
import com.shohlabs.langlearn.domain.model.WeeklyQuest
import com.shohlabs.langlearn.domain.model.WordCardCandidate
import com.shohlabs.langlearn.domain.model.WordGameEngine
import com.shohlabs.langlearn.domain.model.WordProgressSnapshot
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import java.io.IOException
import java.util.Calendar
import java.util.Date
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Favorites + history + flashcard & game progress on top of [UserDatabase].
 * Supports switching the active learner's [UserDatabase] at runtime so all observed flows
 * emit the active profile's isolated learning store immediately.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserDataRepository(
    initialDb: UserDatabase,
    private val dbFactory: (String) -> UserDatabase = { initialDb },
) {

    private val writeMutex = Mutex()
    private val dbsByProfile = linkedMapOf(LearnerProfile.DEFAULT_PROFILE_ID to initialDb)
    private val activeDbFlow = MutableStateFlow(initialDb)
    private val db: UserDatabase get() = activeDbFlow.value
    @Volatile
    private var activeProfileId: String = LearnerProfile.DEFAULT_PROFILE_ID
    @Volatile
    private var settingsRef: SettingsRepository? = null
    @Volatile
    private var dictionaryRef: DictionaryRepository? = null

    fun attachSettings(settings: SettingsRepository) {
        settingsRef = settings
    }

    fun attachDictionary(dictionary: DictionaryRepository) {
        dictionaryRef = dictionary
    }

    val favorites: Flow<List<FavoriteEntity>> = activeDbFlow.flatMapLatest { it.favorites().observeAll() }
    val history: Flow<List<HistoryEntity>> = activeDbFlow.flatMapLatest { it.history().observeRecent(HistoryDao.MAX_HISTORY) }
    val flashcards: Flow<List<FlashcardEntity>> = activeDbFlow.flatMapLatest { it.flashcards().observeAll() }

    internal fun observeSavedRows(): Flow<SavedRowsBatch?> {
        val settings = settingsRef ?: return flowOf(null)
        return settings.savedRowsOrigin.flatMapLatest { origin ->
            // Bind the origin before subscribing to DAO flows, never from a separate UI observer.
            val originDb = databaseForProfile(origin.profileId)
            activeDbFlow.flatMapLatest { activeDb ->
                if (activeDb !== originDb) {
                    flowOf<SavedRowsBatch?>(null)
                } else {
                    combine(
                        originDb.favorites().observeAll(),
                        originDb.flashcards().observeAll(),
                    ) { favorites, flashcards ->
                        val batch: SavedRowsBatch? = SavedRowsBatch(origin, favorites, flashcards)
                        batch
                    }.onStart { emit(null) }
                }
            }
        }.catch { failure ->
            if (failure is IOException) emit(null) else throw failure
        }
    }

    internal fun observeSavedRowsOrigin(): Flow<SavedRowsOrigin?> {
        val origins: Flow<SavedRowsOrigin?> = settingsRef?.savedRowsOrigin ?: flowOf(null)
        return origins.catch { failure ->
            if (failure is IOException) emit(null) else throw failure
        }
    }

    internal suspend fun withAuthorizedSavedRows(origin: SavedRowsOrigin, action: () -> Unit) {
        writeMutex.withLock {
            if (activeProfileId != origin.profileId) return@withLock
            settingsRef?.withCurrentSavedRows(origin) { action() }
        }
    }

    internal suspend fun removeFavoriteFromSavedRows(origin: SavedRowsOrigin, row: FavoriteEntity) {
        writeMutex.withLock {
            val settings = settingsRef ?: return@withLock
            if (activeProfileId != origin.profileId) return@withLock
            settings.withCurrentSavedRows(origin) {
                val favoritesDao = databaseForProfile(origin.profileId).favorites()
                if (favoritesDao.get(row.entryId) != row) return@withCurrentSavedRows
                favoritesDao.delete(row.entryId)
                settings.recordDeletedFavoriteId(origin.profileId, row.entryId)
            }
        }
    }

    internal suspend fun setSuspendedFromSavedRows(origin: SavedRowsOrigin, row: FlashcardEntity) {
        writeMutex.withLock {
            val settings = settingsRef ?: return@withLock
            if (activeProfileId != origin.profileId) return@withLock
            settings.withCurrentSavedRows(origin) {
                val cards = databaseForProfile(origin.profileId).flashcards()
                if (cards.get(row.entryId) != row) return@withCurrentSavedRows
                cards.writeSuspendedState(row, row.isSuspended == 0, preserveReceiptForMatchedRow = true)
            }
        }
    }

    val readerDocuments: Flow<List<ReaderDocumentEntity>> = activeDbFlow.flatMapLatest { it.readerDocuments().observeAll() }

    suspend fun insertReaderDocument(doc: ReaderDocumentEntity) {
        val db = activeDbFlow.first()
        db.readerDocuments().insert(doc)
    }

    suspend fun deleteReaderDocument(id: String) {
        val db = activeDbFlow.first()
        db.readerDocuments().deleteById(id)
    }
    val errorEvents: Flow<List<ErrorEventEntity>> = activeDbFlow.flatMapLatest { it.errorEvents().observeAll() }
    val mediaProgress: Flow<List<MediaLessonProgressEntity>> = activeDbFlow.flatMapLatest { it.mediaLessonProgress().observeAll() }
    val chunkCards: Flow<List<ChunkCardEntity>> = activeDbFlow.flatMapLatest { it.chunkCards().observeAll() }
    val gradedStoryProgress: Flow<List<GradedStoryProgressEntity>> = activeDbFlow.flatMapLatest { it.gradedStoryProgress().observeAll() }

    suspend fun saveMediaLessonProgress(progress: MediaLessonProgressEntity) = writeMutex.withLock {
        db.mediaLessonProgress().upsert(progress)
    }

    suspend fun saveChunkCard(
        phrase: String,
        baseEntryId: Long? = null,
        contextSentence: String = "",
        translationL1: String = "",
        sourceType: String = "graded_reader",
        sourceId: String = "",
    ): ChunkCardEntity = writeMutex.withLock {
        val clean = phrase.trim()
        val key = com.shohlabs.langlearn.core.text.TextNormalizer.searchKey(clean).ifBlank { clean.lowercase() }
        val existing = db.chunkCards().getByKey(key)
        val now = System.currentTimeMillis()
        val card = existing?.copy(
            contextSentence = contextSentence.ifBlank { existing.contextSentence },
            translationL1 = translationL1.ifBlank { existing.translationL1 },
            baseEntryId = baseEntryId ?: existing.baseEntryId,
            sourceType = sourceType.ifBlank { existing.sourceType },
            sourceId = sourceId.ifBlank { existing.sourceId },
        ) ?: ChunkCardEntity(
            id = java.util.UUID.randomUUID().toString(),
            phrase = clean,
            normalizedKey = key,
            baseEntryId = baseEntryId,
            contextSentence = contextSentence,
            translationL1 = translationL1,
            sourceType = sourceType,
            sourceId = sourceId,
            vocabState = VocabState.LEARNING.code,
            stabilityDays = 0.25,
            difficulty = 5.0,
            dueEpochMs = now,
            reps = 0,
            lapses = 0,
            lastReviewEpochMs = null,
            createdAtMs = now,
        )
        db.chunkCards().upsert(card)
        card
    }

    suspend fun saveGradedStoryProgress(
        storyId: String,
        completed: Boolean,
        comprehensionScore: Int,
    ) = writeMutex.withLock {
        val existing = db.gradedStoryProgress().get(storyId)
        val updated = GradedStoryProgressEntity(
            storyId = storyId,
            completed = (existing?.completed ?: false) || completed,
            comprehensionScore = maxOf(existing?.comprehensionScore ?: 0, comprehensionScore),
            lastReadEpochMs = System.currentTimeMillis(),
            audioDownloaded = existing?.audioDownloaded ?: false,
        )
        db.gradedStoryProgress().upsert(updated)
    }

    val strugglingWords: Flow<List<FlashcardEntity>> = flashcards.map { list ->
        list.filter { it.lapses > 4 || it.overconfidentErrors >= 2 }
    }
    val dailyStats: Flow<List<DailyStatsEntity>> = activeDbFlow.flatMapLatest { it.dailyStats().observeAll() }

    val coinBalance: Flow<Int> = activeDbFlow.flatMapLatest { it.coinLedger().observeBalance() }
    val coinTransactions: Flow<List<CoinLedgerEntity>> = activeDbFlow.flatMapLatest { it.coinLedger().observeAll() }

    /** All weekly challenge records of the active profile, newest ISO week first. */
    val weeklyRecords: Flow<List<WeeklyChallengeEntity>> =
        activeDbFlow.flatMapLatest { it.weeklyChallenges().observeAll() }

    /** Imported challenge friends of the active profile, ranked by score (§6.3/§7). */
    val leaderboardPeers: Flow<List<LeaderboardPeerEntity>> =
        activeDbFlow.flatMapLatest { it.leaderboardPeers().observeAll() }

    /** All A0-C2 grammar topic progress rows for the active profile. */
    val grammarProgress: Flow<List<GrammarTopicProgressEntity>> =
        activeDbFlow.flatMapLatest { profileDb ->
            kotlinx.coroutines.flow.combine(
                profileDb.grammarTopicProgress().observeAll(),
                profileDb.grammarTestAttempts().observeAll(),
            ) { progress, attempts ->
                val earned = attempts.asSequence().filter { it.scope == "topic" && it.totalCount > 0 }
                    .groupBy { it.targetId }
                progress.map { row ->
                    if (!row.testedOut) row else {
                        val tests = earned[row.topicId].orEmpty()
                        val passed = tests.any { it.passed }
                        row.copy(
                            testedOut = false,
                            passed = passed,
                            bestScorePct = tests.maxOfOrNull { it.scorePct } ?: 0,
                            nextReviewAtMs = if (!passed && row.repetitions == 0) 0 else row.nextReviewAtMs,
                        )
                    }
                }
            }
        }

    /** All grammar test attempts for the active profile, newest first. */
    val grammarTestAttempts: Flow<List<GrammarTestAttemptEntity>> =
        activeDbFlow.flatMapLatest { it.grammarTestAttempts().observeAll() }

    fun observeWeeklyRecord(weekKey: String): Flow<WeeklyChallengeEntity?> =
        activeDbFlow
            .flatMapLatest { it.weeklyChallenges().observeAll() }
            .map { records -> records.firstOrNull { it.weekKey == weekKey } }
            .distinctUntilChanged()

    suspend fun weeklyRecord(weekKey: String): WeeklyChallengeEntity? = db.weeklyChallenges().get(weekKey)

    fun isFavorite(entryId: Long): Flow<Boolean> = activeDbFlow.flatMapLatest { it.favorites().observeIsFavorite(entryId) }

    fun flashcard(entryId: Long): Flow<FlashcardEntity?> = activeDbFlow.flatMapLatest { it.flashcards().observeOne(entryId) }

    fun databaseForProfile(profileId: String): UserDatabase = synchronized(dbsByProfile) {
        dbsByProfile.getOrPut(profileId) { dbFactory(profileId) }
    }

    suspend fun switchProfile(profileId: String) = writeMutex.withLock {
        switchProfileLocked(profileId)
    }

    private suspend fun switchProfileLocked(profileId: String) {
        activeProfileId = profileId
        val target = databaseForProfile(profileId)
        if (activeDbFlow.value !== target) {
            activeDbFlow.value = target
        }
    }

    suspend fun deleteProfileData(context: Context?, profileId: String) = writeMutex.withLock {
        if (profileId == LearnerProfile.DEFAULT_PROFILE_ID) {
            val defaultDb = databaseForProfile(LearnerProfile.DEFAULT_PROFILE_ID)
            defaultDb.withTransaction {
                defaultDb.favorites().clearAll()
                defaultDb.history().clear()
                defaultDb.flashcards().clearAll()
                defaultDb.dailyStats().clearAll()
                defaultDb.weeklyChallenges().clearAll()
                defaultDb.leaderboardPeers().clearAll()
                defaultDb.coinLedger().clearAll()
                defaultDb.weeklyHabit().clearAll()
                defaultDb.grammarTopicProgress().clearAll()
                defaultDb.grammarTestAttempts().clearAll()
                defaultDb.errorEvents().clearAll()
                defaultDb.readerDocuments().clearAll()
                defaultDb.mediaLessonProgress().clearAll()
                defaultDb.chunkCards().clearAll()
                defaultDb.gradedStoryProgress().clearAll()
            }
        } else {
            if (activeProfileId == profileId) {
                // Must not close the active DB while it's active. Switch first (to default profile).
                switchProfileLocked(LearnerProfile.DEFAULT_PROFILE_ID)
            }
            val removed = synchronized(dbsByProfile) { dbsByProfile.remove(profileId) }
            removed?.close()
            if (context != null) {
                UserDatabase.deleteForProfile(context, profileId)
            }
        }
    }

    internal class WitnessedFavoriteOrigin internal constructor(
        internal val settings: SettingsRepository,
        internal val rows: SavedRowsOrigin,
        internal val database: UserDatabase,
    )

    internal suspend fun captureWitnessedFavoriteOrigin(expected: SettingsRepository): WitnessedFavoriteOrigin? =
        writeMutex.withLock {
            if (settingsRef !== expected) return@withLock null
            val rows = try { expected.savedRowsOrigin.first() } catch (_: IOException) { return@withLock null }
            var captured: WitnessedFavoriteOrigin? = null
            expected.withCurrentSavedRows(rows) {
                if (settingsRef === expected && activeProfileId == rows.profileId) {
                    val original = databaseForProfile(rows.profileId)
                    if (db === original) captured = WitnessedFavoriteOrigin(expected, rows, original)
                }
            }
            captured
        }

    internal suspend fun insertFreshWitnessedFavorite(
        origin: WitnessedFavoriteOrigin,
        loaded: DictionaryRepository.WitnessedFavoriteDetail,
        preview: String,
    ): Boolean = writeMutex.withLock {
        val entry = loaded.detail.entry
        if (entry.id <= 0 || settingsRef !== origin.settings) return@withLock false
        var inserted = false
        origin.settings.withCurrentSavedRows(origin.rows) {
            if (settingsRef !== origin.settings || activeProfileId != origin.rows.profileId ||
                db !== origin.database || databaseForProfile(origin.rows.profileId) !== origin.database) {
                return@withCurrentSavedRows
            }
            currentCoroutineContext().ensureActive()
            // Complete the short insert and tombstone acknowledgement under the original scope.
            withContext(NonCancellable) {
                val rowId = origin.database.favorites().insertFreshWitnessed(
                    entry.id, entry.language.code, entry.headword, preview,
                    System.currentTimeMillis(), loaded.sourceReceipt,
                )
                if (rowId == entry.id) {
                    origin.settings.clearDeletedFavoriteId(origin.rows.profileId, entry.id)
                    inserted = true
                }
            }
        }
        inserted
    }

    internal class WitnessedSavedPracticeDeck internal constructor(
        internal val origin: WitnessedFavoriteOrigin,
        internal val dictionary: DictionaryRepository,
        internal val mode: DictionaryMode,
        internal val candidates: List<WitnessedSavedPracticeCandidate>,
    )

    private suspend fun readWitnessedSavedPracticeRows(
        origin: WitnessedFavoriteOrigin,
        mode: DictionaryMode,
    ): SavedRowsBatch? = writeMutex.withLock {
        if (settingsRef !== origin.settings || activeProfileId != origin.rows.profileId ||
            db !== origin.database) return@withLock null
        var snapshot: SavedRowsBatch? = null
        origin.settings.withCurrentSavedRows(origin.rows) {
            if (settingsRef !== origin.settings || activeProfileId != origin.rows.profileId ||
                db !== origin.database || databaseForProfile(origin.rows.profileId) !== origin.database ||
                origin.settings.studyMode.first() != mode) return@withCurrentSavedRows
            snapshot = origin.database.withTransaction {
                SavedRowsBatch(origin.rows, origin.database.favorites().getAllForSavedPractice(), origin.database.flashcards().getAll())
            }
        }
        snapshot
    }

    /// Inspection only. A returned deck never confers write authority.
    internal suspend fun inspectWitnessedSavedPracticeDeck(
        dictionary: DictionaryRepository,
        settings: SettingsRepository,
        mode: DictionaryMode,
    ): WitnessedSavedPracticeDeck? {
        if (!dictionary.requiresWitnessedFavoriteSave) return null
        return try {
            val origin = captureWitnessedFavoriteOrigin(settings) ?: return null
            val resolution = resolveSavedPracticeWhileOriginal(
                origin = origin.rows,
                snapshot = { readWitnessedSavedPracticeRows(origin, mode) },
                resolve = { dictionary.resolveWitnessedSavedPractice(it, mode) },
            ) ?: return null
            WitnessedSavedPracticeDeck(origin, dictionary, mode, resolution.candidates)
        } catch (_: IOException) {
            null
        } catch (_: android.database.sqlite.SQLiteException) {
            null
        }
    }

    internal suspend fun commitWitnessedSavedPracticeGrade(
        deck: WitnessedSavedPracticeDeck,
        sourceEntryId: Long,
        targetEntryId: Long,
        rating: ReviewRating,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val offered = deck.candidates.singleOrNull {
            it.sourceEntryId == sourceEntryId && it.card.entryId == targetEntryId
        } ?: return false
        val origin = deck.origin
        return try {
            val reResolved = deck.dictionary.resolveWitnessedSavedPractice(
                SavedRowsBatch(origin.rows, listOf(offered.expectedSource), listOfNotNull(offered.expectedProgress)),
                deck.mode,
            )?.candidates?.singleOrNull() ?: return false
            if (reResolved != offered) return false

            writeMutex.withLock {
                if (settingsRef !== origin.settings || activeProfileId != origin.rows.profileId ||
                    db !== origin.database) return@withLock false
                var committed = false
                origin.settings.withCurrentSavedRows(origin.rows) {
                    if (settingsRef !== origin.settings || activeProfileId != origin.rows.profileId ||
                        db !== origin.database || databaseForProfile(origin.rows.profileId) !== origin.database) {
                        return@withCurrentSavedRows
                    }
                    committed = origin.database.withTransaction {
                        val source = origin.database.favorites().get(sourceEntryId)
                        val cards = origin.database.flashcards()
                        val progress = cards.get(targetEntryId)
                        val next = prepareWitnessedSavedPracticeGrade(
                            offered, reResolved, source, progress, rating, nowMs,
                        ) ?: return@withTransaction false
                        // Keep the captured canonical mode fixed. A future caller must
                        // additionally fence mode changes before arming interactive grades.
                        if (origin.settings.studyMode.first() != deck.mode) return@withTransaction false
                        currentCoroutineContext().ensureActive()
                        if (progress == null) {
                            val inserted = cards.insertFreshWitnessedProgress(next)
                            check(inserted == -1L || inserted == targetEntryId)
                            inserted == targetEntryId
                        } else {
                            val updated = cards.updateExactWitnessedProgress(next)
                            check(updated in 0..1)
                            updated == 1
                        }
                    }
                }
                committed
            }
        } catch (_: IOException) {
            false
        } catch (_: android.database.sqlite.SQLiteException) {
            false
        }
    }

    suspend fun setFavorite(entryId: Long, language: Language, headword: String, preview: String, favorite: Boolean) =
        writeMutex.withLock {
            if (favorite) {
                db.favorites().upsert(FavoriteEntity(entryId, language.code, headword, preview, System.currentTimeMillis()))
                settingsRef?.clearDeletedFavoriteId(activeProfileId, entryId)
            } else {
                db.favorites().delete(entryId)
                settingsRef?.recordDeletedFavoriteId(activeProfileId, entryId)
            }
        }

    suspend fun removeFavorite(entryId: Long) = writeMutex.withLock {
        db.favorites().delete(entryId)
        settingsRef?.recordDeletedFavoriteId(activeProfileId, entryId)
    }

    /** Upserts imported favorites; returns number of records written. */
    suspend fun importFavorites(items: List<FavoriteEntity>): Int = writeMutex.withLock {
        db.withTransaction {
            items.forEach { db.favorites().upsert(mergeImportedFavorite(it, existing = null)) }
        }
        items.size
    }

    /** Records a viewed entry; re-viewing moves it to the top and increments lookupCount for auto-capture. */
    suspend fun recordView(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        increment: Int = 1,
    ) = writeMutex.withLock {
        db.withTransaction {
            val existing = db.history().get(entryId)
            val count = (existing?.lookupCount ?: 0) + increment.coerceAtLeast(1)
            db.history().upsert(
                HistoryEntity(
                    entryId = entryId,
                    language.code,
                    headword,
                    preview,
                    System.currentTimeMillis(),
                    lookupCount = count,
                ),
            )
            db.history().trim()
        }
    }

    suspend fun removeFromHistory(entryId: Long) = writeMutex.withLock { db.history().delete(entryId) }

    suspend fun clearHistory() = writeMutex.withLock { db.history().clear() }

    suspend fun reviewFlashcard(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        rating: ReviewRating,
        responseMs: Long = 3_000L,
    ) = writeMutex.withLock {
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(entryId)
        val currentFsrs = existing?.toFsrsState() ?: FsrsState()
        val fsrsRating = when (rating) {
            ReviewRating.AGAIN -> FsrsRating.AGAIN
            ReviewRating.GOOD -> FsrsRating.GOOD
            ReviewRating.EASY -> FsrsRating.EASY
        }
        val elapsedDays = existing?.lastReviewedAt?.let {
            max(0.0, (now - it).toDouble() / FsrsScheduler.DAY_MS)
        } ?: 0.0
        val fsrsResult = FsrsScheduler.review(
            current = currentFsrs,
            rating = fsrsRating,
            elapsedDays = elapsedDays,
            nowMs = now,
            skill = LearningSkill.RECOGNITION,
            isCollocation = ' ' in headword.trim(),
            isFormPrompt = false,
        )
        val (eval, newlyLearned) = WordGameEngine.evaluateClassicFlashcard(
            existing = existing?.toSnapshot(),
            entryId = entryId,
            rating = rating,
            intervalDays = max(1, fsrsResult.intervalDays),
            nextDueMs = fsrsResult.nextReviewAtMs,
            nowMs = now,
        )
        db.flashcards().upsert(
            FlashcardEntity(
                entryId = entryId,
                lang = language.code,
                headword = headword,
                preview = preview,
                repetitions = fsrsResult.state.reps,
                intervalDays = max(1, fsrsResult.intervalDays),
                easeFactor = existing?.easeFactor ?: 2.5,
                nextReviewAt = fsrsResult.nextReviewAtMs,
                masteryStage = eval.updated.masteryStage,
                stabilityDays = fsrsResult.state.stabilityDays,
                lapses = fsrsResult.state.lapses,
                lastReviewedAt = now,
                isKnownSkipped = false,
                difficulty = fsrsResult.state.difficulty,
                vocabState = fsrsResult.state.vocabState.code,
                recognitionReps = fsrsResult.state.recognitionReps,
                productionReps = fsrsResult.state.productionReps,
                contextReps = fsrsResult.state.contextReps,
                listeningReps = fsrsResult.state.listeningReps,
                isSuspended = existing?.isSuspended ?: 0,
                formReps = fsrsResult.state.formReps,
                collocationReps = fsrsResult.state.collocationReps,
                calibratedGuesses = fsrsResult.state.calibratedGuesses,
                overconfidentErrors = fsrsResult.state.overconfidentErrors,
            ),
        )
        recordDailyActivityLocked(
            nowMs = now,
            wordsReviewedDelta = 1,
            wordsLearnedDelta = if (newlyLearned) 1 else 0,
            xpDelta = eval.xpAwarded,
            studySecondsDelta = min(60, max(1, ((responseMs + 500L) / 1000L).toInt())),
            correctDelta = if (rating != ReviewRating.AGAIN) 1 else 0,
        )
    }

    enum class Confidence { CERTAIN, UNSURE, GUESSED }

    suspend fun recordGameReview(
        card: WordCardCandidate,
        isCorrect: Boolean,
        usedHintOrNearMiss: Boolean,
        responseMs: Long,
        wasRetriedInRound: Boolean,
        skill: LearningSkill = LearningSkill.RECOGNITION,
        explicitRatingOverride: FsrsRating? = null,
        assessment: Confidence? = null,
        countDailyActivity: Boolean = true,
    ): Pair<Int, Boolean> = writeMutex.withLock {
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(card.entryId)
        val snapshot = existing?.toSnapshot()
        val eval = WordGameEngine.evaluateAnswer(
            existing = snapshot,
            entryId = card.entryId,
            isCorrect = isCorrect,
            usedHintOrNearMiss = usedHintOrNearMiss,
            responseMs = responseMs,
            wasRetriedInRound = wasRetriedInRound,
            nowMs = now,
        )

        val currentFsrs = existing?.toFsrsState() ?: FsrsState()
        val rating = FsrsScheduler.ratingForGameOutcome(
            isCorrect = isCorrect,
            usedHintOrNearMiss = usedHintOrNearMiss,
            wasRetriedInRound = wasRetriedInRound,
            explicitOverride = explicitRatingOverride,
        )
        val elapsedDays = existing?.lastReviewedAt?.let {
            max(0.0, (now - it).toDouble() / FsrsScheduler.DAY_MS)
        } ?: 0.0
        val confidenceLevel = when (assessment) {
            Confidence.CERTAIN -> ConfidenceLevel.CERTAIN
            Confidence.UNSURE -> ConfidenceLevel.UNSURE
            Confidence.GUESSED -> ConfidenceLevel.GUESSED
            null -> null
        }
        val fsrsResult = FsrsScheduler.review(
            current = currentFsrs,
            rating = rating,
            elapsedDays = elapsedDays,
            nowMs = now,
            skill = skill,
            isCollocation = ' ' in card.headword.trim() || !card.clozeEn.isNullOrBlank(),
            isFormPrompt = skill == LearningSkill.PRODUCTION,
            confidence = confidenceLevel,
        )

        // Keep a brand-new card "unlearned" until its first correct answer so the later
        // success still earns newly-learned credit (BUG-50 residual).
        val reviewedAt = if (existing?.lastReviewedAt == null && !isCorrect) null else now
        db.flashcards().upsert(
            FlashcardEntity(
                entryId = card.entryId,
                lang = card.language.code,
                headword = card.headword,
                preview = card.preview,
                repetitions = fsrsResult.state.reps,
                intervalDays = max(1, fsrsResult.intervalDays),
                easeFactor = existing?.easeFactor ?: 2.5,
                nextReviewAt = fsrsResult.nextReviewAtMs,
                masteryStage = eval.updated.masteryStage,
                stabilityDays = fsrsResult.state.stabilityDays,
                lapses = fsrsResult.state.lapses,
                lastReviewedAt = reviewedAt,
                isKnownSkipped = false,
                difficulty = fsrsResult.state.difficulty,
                vocabState = fsrsResult.state.vocabState.code,
                recognitionReps = fsrsResult.state.recognitionReps,
                productionReps = fsrsResult.state.productionReps,
                contextReps = fsrsResult.state.contextReps,
                listeningReps = fsrsResult.state.listeningReps,
                isSuspended = existing?.isSuspended ?: 0,
                formReps = fsrsResult.state.formReps,
                collocationReps = fsrsResult.state.collocationReps,
                calibratedGuesses = fsrsResult.state.calibratedGuesses,
                overconfidentErrors = fsrsResult.state.overconfidentErrors,
            ),
        )

        if (countDailyActivity) {
            val activeSecs = min(60, max(1, ((responseMs + 500L) / 1000L).toInt()))
            recordDailyActivityLocked(
                nowMs = now,
                wordsReviewedDelta = 1,
                wordsLearnedDelta = if (eval.newlyLearned) 1 else 0,
                xpDelta = eval.xpAwarded,
                studySecondsDelta = activeSecs,
                correctDelta = if (isCorrect) 1 else 0,
            )
        }
        eval.xpAwarded to eval.newlyLearned
    }

    /**
     * Reverses the failed review recorded when an answer was revealed, after the learner appeals it
     * as correct. Does not append a second review or double-count XP/FSRS/daily activity.
     */
    suspend fun recordAppealCorrection(
        card: WordCardCandidate,
        skill: LearningSkill = LearningSkill.RECOGNITION,
    ) = writeMutex.withLock {
        val existing = db.flashcards().get(card.entryId) ?: return@withLock
        val now = System.currentTimeMillis()
        val restoredLapses = max(0, existing.lapses - 1)
        val restoredStability = max(1.0, existing.stabilityDays)
        val restoredStage = min(4, existing.masteryStage + 1)
        val nextDue = now + (restoredStability * FsrsScheduler.DAY_MS).toLong()
        db.flashcards().upsertUnwitnessedChange(
            existing,
            existing.copy(
                masteryStage = restoredStage,
                stabilityDays = restoredStability,
                lapses = restoredLapses,
                lastReviewedAt = now,
                nextReviewAt = nextDue,
                isKnownSkipped = false,
            ),
        )
    }

    /** Records an instant 3-second ambient review (notification or interactive widget) without opening a full round. */
    suspend fun recordAmbientReview(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
        knewIt: Boolean,
        skill: LearningSkill = LearningSkill.RECOGNITION,
    ) = writeMutex.withLock {
        val canonical = canonicalizeLocked(entryId, language, headword, preview)
        val targetId = canonical.entryId
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(targetId)
        if (existing?.isSuspended == 1) return@withLock
        val currentFsrs = existing?.toFsrsState() ?: FsrsState()
        val elapsedDays = existing?.lastReviewedAt?.let {
            max(0.0, (now - it).toDouble() / FsrsScheduler.DAY_MS)
        } ?: 0.0
        val rating = if (knewIt) FsrsRating.GOOD else FsrsRating.AGAIN
        val res = FsrsScheduler.review(
            current = currentFsrs,
            rating = rating,
            elapsedDays = elapsedDays,
            nowMs = now,
            skill = skill,
            isCollocation = ' ' in canonical.headword.trim(),
            isFormPrompt = skill == LearningSkill.PRODUCTION,
        )
        val wasKnown = existing?.isKnownSkipped == true || existing?.vocabState == VocabState.KNOWN.code
        val nextVocabState = if (wasKnown && res.state.vocabState != VocabState.KNOWN) {
            VocabState.KNOWN.code
        } else {
            res.state.vocabState.code
        }
        val nextMastery = max(
            existing?.masteryStage ?: 0,
            if (wasKnown) 4 else if (res.state.vocabState == VocabState.KNOWN) 4 else min(3, res.state.reps),
        )
        db.flashcards().upsert(
            FlashcardEntity(
                entryId = targetId,
                lang = canonical.language.code,
                headword = canonical.headword,
                preview = canonical.preview,
                repetitions = res.state.reps,
                intervalDays = res.intervalDays,
                easeFactor = existing?.easeFactor ?: 2.5,
                nextReviewAt = res.nextReviewAtMs,
                masteryStage = nextMastery,
                stabilityDays = res.state.stabilityDays,
                lapses = res.state.lapses,
                lastReviewedAt = now,
                isKnownSkipped = existing?.isKnownSkipped ?: false,
                difficulty = res.state.difficulty,
                vocabState = nextVocabState,
                recognitionReps = res.state.recognitionReps,
                productionReps = res.state.productionReps,
                contextReps = res.state.contextReps,
                listeningReps = res.state.listeningReps,
                isSuspended = existing?.isSuspended ?: 0,
                formReps = res.state.formReps,
                collocationReps = res.state.collocationReps,
                calibratedGuesses = res.state.calibratedGuesses,
                overconfidentErrors = res.state.overconfidentErrors,
            ),
        )
        recordDailyActivityLocked(
            nowMs = now,
            wordsReviewedDelta = 1,
            xpDelta = if (knewIt) 8 else 3,
            studySecondsDelta = 3,
            correctDelta = if (knewIt) 1 else 0,
        )
    }

    suspend fun grantLearningCoins(amount: Int, kind: String, reason: String, idempotencyKey: String): Boolean =
        writeMutex.withLock {
            if (amount <= 0) return@withLock false
            if (db.coinLedger().get(idempotencyKey) != null) return@withLock false
            val dayStart = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val earnedToday = db.coinLedger().earnedSince(dayStart)
            val dailyCap = SupabaseSyncClient.cachedConfig.dailyCoinCap
                .takeIf { it > 0 } ?: ZeroWillpowerEngine.DEFAULT_DAILY_COIN_CAP
            if (kind.startsWith("earn_learning") && earnedToday >= dailyCap) {
                return@withLock false
            }
            db.coinLedger().upsert(
                CoinLedgerEntity(
                    id = idempotencyKey,
                    amount = amount,
                    kind = kind,
                    reason = reason,
                    status = "pending",
                    createdAtMs = System.currentTimeMillis(),
                    synced = 0,
                ),
            )
            true
        }

    suspend fun syncPendingCoinTransactions(installId: String): Int {
        val (targetDb, pending) = writeMutex.withLock {
            db to db.coinLedger().getUnsynced()
        }
        if (pending.isEmpty()) return 0
        val batch = pending.map { tx ->
            SupabaseSyncClient.BatchCoinItem(
                idempotencyKey = tx.id,
                amount = tx.amount,
                kind = tx.kind,
                reason = tx.reason,
            )
        }
        val batchResult = SupabaseSyncClient.recordCoinTransactionsBatch(installId, batch)
        if (batchResult != null) {
            return writeMutex.withLock {
                var settled = 0
                for (tx in pending) {
                    val ok = batchResult[tx.id] ?: continue
                    targetDb.coinLedger().markSyncResult(tx.id, if (ok) "credited" else "rejected")
                    settled += 1
                }
                settled
            }
        }
        // Fallback for older backend before batch RPC is pushed
        var settled = 0
        for (tx in pending) {
            val res = SupabaseSyncClient.recordCoinTransactionDetailed(
                installId = installId,
                amount = tx.amount,
                kind = tx.kind,
                reason = tx.reason,
                idempotencyKey = tx.id,
            )
            if (!res.reachable || res.retryable) break
            writeMutex.withLock {
                targetDb.coinLedger().markSyncResult(tx.id, if (res.ok) "credited" else "rejected")
            }
            settled += 1
        }
        return settled
    }

    suspend fun spendCoins(amount: Int, kind: String, reason: String): Boolean =
        writeMutex.withLock {
            if (amount <= 0) return@withLock false
            val balance = db.coinLedger().getBalance()
            if (balance < amount) return@withLock false
            db.coinLedger().upsert(
                CoinLedgerEntity(
                    id = "spend_${java.util.UUID.randomUUID()}_${kind}",
                    amount = -amount,
                    kind = kind,
                    reason = reason,
                    status = "pending",
                    createdAtMs = System.currentTimeMillis(),
                    synced = 0,
                ),
            )
            true
        }

    suspend fun setFlashcardSuspended(entryId: Long, suspended: Boolean) = writeMutex.withLock {
        val cards = db.flashcards()
        val existing = cards.get(entryId) ?: return@withLock
        cards.writeSuspendedState(existing, suspended, preserveReceiptForMatchedRow = false)
    }

    suspend fun markWordKnown(card: WordCardCandidate) = writeMutex.withLock {
        markEntryKnownLocked(card.entryId, card.language, card.headword, card.preview)
    }

    suspend fun markEntryKnown(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
    ) = writeMutex.withLock {
        markEntryKnownLocked(entryId, language, headword, preview)
    }

    suspend fun queueWordForPractice(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
    ) = writeMutex.withLock {
        val canonical = canonicalizeLocked(entryId, language, headword, preview)
        val targetId = canonical.entryId
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(targetId)
        val newCard = existing?.copy(
            lang = canonical.language.code,
            headword = canonical.headword,
            preview = canonical.preview,
            repetitions = 0,
            intervalDays = 0,
            nextReviewAt = now,
            masteryStage = 0,
            stabilityDays = 0.25,
            lapses = 0,
            isKnownSkipped = false,
            isSuspended = 0,
            vocabState = VocabState.LEARNING.code,
        ) ?: FlashcardEntity(
            entryId = targetId,
            lang = canonical.language.code,
            headword = canonical.headword,
            preview = canonical.preview,
            repetitions = 0,
            intervalDays = 0,
            easeFactor = 2.5,
            nextReviewAt = now,
            masteryStage = 0,
            stabilityDays = 0.25,
            lapses = 0,
            lastReviewedAt = now,
            isKnownSkipped = false,
            vocabState = VocabState.LEARNING.code,
        )
        db.flashcards().upsertUnwitnessedChange(existing, newCard)
    }

    suspend fun recordRoundCompleted(bonusXp: Int = 20) = writeMutex.withLock {
        recordDailyActivityLocked(
            nowMs = System.currentTimeMillis(),
            xpDelta = bonusXp,
            roundsCompletedDelta = 1,
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Weekly Challenges v1 (spec §3.3, §4, §7)
    // ---------------------------------------------------------------------------------------------

    /**
     * Records one finished ranked sprint for [weekKey]. `attempts` is incremented only while it is
     * below [MAX_RANKED_ATTEMPTS] (3); the best score/accuracy/streak/xp are always kept. The row is
     * created when absent and [WeeklyChallengeEntity.lastPlayedAtMs] is updated on every call.
     *
     * Unranked practice must not call this method (spec §3.3).
     */
    suspend fun recordWeeklyAttempt(
        weekKey: String,
        score: Int,
        accuracy: Int,
        streakDays: Int,
        weeklyXp: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): WeeklyChallengeEntity = writeMutex.withLock {
        val existing = db.weeklyChallenges().get(weekKey)
        val base = existing ?: WeeklyChallengeEntity(
            weekKey = weekKey,
            bestScore = 0,
            bestAccuracy = 0,
            attempts = 0,
            bestStreakDays = 0,
            bestWeeklyXp = 0,
            lastPlayedAtMs = nowMs,
        )
        val updated = base.copy(
            bestScore = max(base.bestScore, score),
            bestAccuracy = max(base.bestAccuracy, accuracy),
            attempts = if (base.attempts < MAX_RANKED_ATTEMPTS) base.attempts + 1 else base.attempts,
            bestStreakDays = max(base.bestStreakDays, streakDays),
            bestWeeklyXp = max(base.bestWeeklyXp, weeklyXp),
            lastPlayedAtMs = nowMs,
        )
        db.weeklyChallenges().upsert(updated)
        updated
    }

    /**
     * Claims the once-per-week XP reward of [quest] (§4). Returns `true` only on the first claim;
     * the caller is responsible for actually adding the XP via [addBonusXp]. [WeeklyQuest.HABIT]
     * also marks [WeeklyChallengeEntity.shieldGranted].
     */
    suspend fun claimWeeklyQuest(weekKey: String, quest: WeeklyQuest): Boolean = writeMutex.withLock {
        val existing = db.weeklyChallenges().get(weekKey) ?: WeeklyChallengeEntity(
            weekKey = weekKey,
            bestScore = 0,
            bestAccuracy = 0,
            attempts = 0,
            bestStreakDays = 0,
            bestWeeklyXp = 0,
            lastPlayedAtMs = 0L,
        )
        val alreadyClaimed = when (quest) {
            WeeklyQuest.SPRINT -> existing.sprintXpClaimed
            WeeklyQuest.EXPLORER -> existing.explorerXpClaimed
            WeeklyQuest.HABIT -> existing.habitXpClaimed
        }
        if (alreadyClaimed) return@withLock false
        val updated = when (quest) {
            WeeklyQuest.SPRINT -> existing.copy(sprintXpClaimed = true)
            WeeklyQuest.EXPLORER -> existing.copy(explorerXpClaimed = true)
            WeeklyQuest.HABIT -> existing.copy(habitXpClaimed = true, shieldGranted = true)
        }
        db.weeklyChallenges().upsert(updated)
        true
    }

    /** Adds quest/bonus XP to today's [DailyStatsEntity.xpEarned], preserving all other fields. */
    suspend fun addBonusXp(xp: Int, nowMs: Long = System.currentTimeMillis()) = writeMutex.withLock {
        if (xp <= 0) return@withLock
        recordDailyActivityLocked(nowMs = nowMs, xpDelta = xp)
    }

    /**
     * Imports a decoded Challenge Code v1 as a challenge friend (§6.3/§7). Ignores the anonymous
     * `senderTag == 0`; replaces the row when it is a new peer, a newer week, or an equal/higher
     * score in the same week. Returns `true` when the peer row was stored.
     */
    suspend fun importLeaderboardPeer(
        code: ChallengeCodeData,
        weekKey: String,
        weekIndex: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = writeMutex.withLock {
        if (code.senderTag == 0) return@withLock false
        val existing = db.leaderboardPeers().getAll().firstOrNull { it.senderTag == code.senderTag }
        val shouldStore = existing == null ||
            weekIndex > existing.weekIndex ||
            (weekIndex == existing.weekIndex && code.score >= existing.score)
        if (!shouldStore) return@withLock false
        db.leaderboardPeers().upsert(
            LeaderboardPeerEntity(
                senderTag = code.senderTag,
                name = code.name?.takeIf { it.isNotBlank() },
                avatarIndex = code.avatarIndex,
                weekKey = weekKey,
                weekIndex = weekIndex,
                score = code.score,
                accuracy = code.accuracy,
                streakDays = code.streakDays,
                weeklyXp = code.weeklyXp,
                platform = when (code.platform) {
                    ChallengeCodePlatform.IOS -> "ios"
                    ChallengeCodePlatform.ANDROID -> "android"
                },
                importedAtMs = nowMs,
            ),
        )
        true
    }

    suspend fun clearLeaderboardPeers() = writeMutex.withLock {
        db.leaderboardPeers().clearAll()
    }

    suspend fun applyPlacementAnswers(
        knownCards: List<WordCardCandidate>,
        focusCards: List<WordCardCandidate>,
    ) = writeMutex.withLock {
        val now = System.currentTimeMillis()
        for (card in knownCards) {
            markEntryKnownLocked(card.entryId, card.language, card.headword, card.preview)
        }
        for (card in focusCards) {
            val canonical = canonicalizeLocked(card.entryId, card.language, card.headword, card.preview)
            val targetId = canonical.entryId
            val existing = db.flashcards().get(targetId)
            val newCard = existing?.copy(
                lang = canonical.language.code,
                headword = canonical.headword,
                preview = canonical.preview,
                repetitions = 0,
                intervalDays = 0,
                nextReviewAt = now,
                masteryStage = 0,
                stabilityDays = 0.25,
                lapses = existing.lapses + 1,
                isKnownSkipped = false,
                isSuspended = 0,
                vocabState = VocabState.LEARNING.code,
            ) ?: FlashcardEntity(
                entryId = targetId,
                lang = canonical.language.code,
                headword = canonical.headword,
                preview = canonical.preview,
                repetitions = 0,
                intervalDays = 0,
                easeFactor = 2.3,
                nextReviewAt = now,
                masteryStage = 0,
                stabilityDays = 0.25,
                lapses = 1,
                lastReviewedAt = now,
                isKnownSkipped = false,
                vocabState = VocabState.LEARNING.code,
            )
            db.flashcards().upsertUnwitnessedChange(existing, newCard)
        }
    }

    suspend fun importFullBackup(
        backup: FavoritesBackup.FullBackupData,
        settings: SettingsRepository? = null,
    ): Int = writeMutex.withLock {
        val count = importIntoDbLocked(db, backup.favorites, backup.flashcards, backup.dailyLogs)
        if (settings != null) {
            backup.placement?.let { p ->
                settings.applyPlacementBackup(p.cefrLevel, p.ceilingFreq, p.baselineWords)
            }
            backup.diagnosticPlacement?.let { d ->
                settings.applyDiagnosticBackup(d)
            }
        }
        count
    }

    /**
     * Exports all local profiles (up to [LearnerProfile.MAX_PROFILES]) with their settings,
     * saved words, flashcard progress, and daily logs into a cross-platform `ProfileBackup v1` JSON string.
     */
    suspend fun exportAllProfiles(settings: SettingsRepository): String = writeMutex.withLock {
        val profileList = settings.profiles.first()
        val activeId = settings.activeProfileId.first()
        val entries = profileList.map { profile ->
            val targetDb = databaseForProfile(profile.id)
            val profileSettings = settings.getProfileSettingsBackup(profile.id)
            val tombstones = settings.getDeletedFavoriteTombstones(profile.id)
            FavoritesBackup.ProfileEntryBackup(
                profile = profile,
                settings = profileSettings,
                favorites = targetDb.favorites().getAll(),
                flashcards = targetDb.flashcards().getAll(),
                dailyLogs = targetDb.dailyStats().getAll(),
                weeklyChallenges = targetDb.weeklyChallenges().getAll(),
                deletedFavoriteIds = tombstones.keys.sorted(),
                grammarTopicProgress = targetDb.grammarTopicProgress().getAll(),
                grammarTestAttempts = targetDb.grammarTestAttempts().getAll(),
                history = targetDb.history().getAll(),
                chunkCards = targetDb.chunkCards().getAll(),
                readerDocuments = targetDb.readerDocuments().getAll(),
                gradedStoryProgress = targetDb.gradedStoryProgress().getAll(),
                mediaLessonProgress = targetDb.mediaLessonProgress().getAll(),
                errorEvents = targetDb.errorEvents().getAll(),
                coinLedger = targetDb.coinLedger().getAll(),
                weeklyHabit = targetDb.weeklyHabit().getAll(),
                deletedFavoriteTombstones = tombstones,
            )
        }
        FavoritesBackup.encodeProfiles(entries, activeProfileId = activeId)
    }

    /**
     * Imports either a multi-profile `ProfileBackup v1` JSON or a legacy single-profile backup (v1/v2).
     * Returns total number of favorite + flashcard records imported across all profiles.
     */
    suspend fun importProfilesBackup(
        json: String,
        settings: SettingsRepository,
    ): Int = writeMutex.withLock {
        settings.withSavedRowsRestore { importProfilesBackupLocked(json, settings) }
    }

    private suspend fun importProfilesBackupLocked(json: String, settings: SettingsRepository): Int {
        val trimmed = json.trim()
        val isMultiFormat = trimmed.contains("\"profiles\"")
        if (!isMultiFormat) {
            val decoded = FavoritesBackup.decodeFull(json)
            val activeId = settings.activeProfileId.first()
            val targetDb = databaseForProfile(activeId)
            val count = importIntoDbLocked(targetDb, decoded.favorites, decoded.flashcards, decoded.dailyLogs)
            decoded.placement?.let { p ->
                settings.applyPlacementBackup(p.cefrLevel, p.ceilingFreq, p.baselineWords)
            }
            decoded.diagnosticPlacement?.let { d ->
                settings.applyDiagnosticBackup(d)
            }
            refreshProfileStatsLocked(activeId, targetDb, settings)
            return count
        }

        val multi = FavoritesBackup.decodeProfiles(json)
        var totalImported = 0
        for (entry in multi.profiles) {
            val shouldMakeActive = entry.profile.id == multi.activeProfileId
            val targetProfile = settings.upsertImportedProfileDuringRestore(
                incoming = entry.profile,
                settingsBackup = entry.settings,
                makeActive = shouldMakeActive,
            ) ?: continue
            val targetDb = databaseForProfile(targetProfile.id)
            val incomingTombstones = buildMap<Long, Long> {
                entry.deletedFavoriteIds.forEach { id -> put(id, Long.MAX_VALUE) }
                putAll(entry.deletedFavoriteTombstones)
            }
            val tombstones = settings.mergeDeletedFavoriteTombstones(targetProfile.id, incomingTombstones)
            val localFavorites = targetDb.favorites().getAll()
            for (fav in localFavorites) {
                val deletedAt = tombstones[fav.entryId]
                if (deletedAt != null && deletedAt > fav.addedAt) {
                    targetDb.favorites().delete(fav.entryId)
                }
            }
            val liveFavorites = entry.favorites.filter { fav ->
                val deletedAt = tombstones[fav.entryId]
                if (deletedAt != null && deletedAt > fav.addedAt) {
                    false
                } else {
                    if (deletedAt != null) settings.clearDeletedFavoriteId(targetProfile.id, fav.entryId)
                    true
                }
            }
            totalImported += importIntoDbLocked(
                targetDb = targetDb,
                favorites = liveFavorites,
                flashcards = entry.flashcards,
                dailyLogs = entry.dailyLogs,
                weeklyRecords = entry.weeklyChallenges,
                grammarProgress = entry.grammarTopicProgress,
                grammarAttempts = entry.grammarTestAttempts,
                history = entry.history,
                chunkCards = entry.chunkCards,
                readerDocuments = entry.readerDocuments,
                gradedStoryProgress = entry.gradedStoryProgress,
                mediaLessonProgress = entry.mediaLessonProgress,
                errorEvents = entry.errorEvents,
                coinLedger = entry.coinLedger,
                weeklyHabit = entry.weeklyHabit,
            )
            refreshProfileStatsLocked(targetProfile.id, targetDb, settings)
        }
        val activeId = settings.activeProfileId.first()
        switchProfileLocked(activeId)
        return totalImported
    }

    suspend fun computeAndSaveActiveProfileStats(settings: SettingsRepository) = writeMutex.withLock {
        val activeId = settings.activeProfileId.first()
        refreshProfileStatsLocked(activeId, databaseForProfile(activeId), settings)
    }

    private suspend fun refreshProfileStatsLocked(
        profileId: String,
        targetDb: UserDatabase,
        settings: SettingsRepository,
    ) {
        val cards = targetDb.flashcards().getAll()
        val logs = targetDb.dailyStats().getAll()
        val cfg = settings.getProfileSettingsBackup(profileId)
        val placementLvl = cfg.placementLevel?.let { code ->
            CefrLevel.entries.firstOrNull { it.code.equals(code, ignoreCase = true) || it.name.equals(code, ignoreCase = true) }
        }
        val lexicon = runCatching { dictionaryRef?.lexiconStats() }.getOrNull() ?: LexiconStats.FALLBACK
        val summary = WordGameEngine.computeSummary(
            progress = cards.map { it.toSnapshot() },
            logs = logs.map { it.toSnapshot() },
            dailyGoal = cfg.dailyGoal,
            lexiconStats = lexicon,
            placementLevel = placementLvl,
            placementBaselineWords = cfg.placementBaselineWords,
        )
        val latestDateKey = logs.filter { it.wordsReviewed > 0 }.maxByOrNull { it.dateKey }?.dateKey
        val currentWeek = WeeklyChallengeEngine.weekForLocalDate(Date())
        val weekly = targetDb.weeklyChallenges().get(currentWeek.key)
        settings.updateProfileStats(
            ProfileStatsSnapshot(
                profileId = profileId,
                currentStreakDays = summary.currentStreakDays,
                longestStreakDays = summary.longestStreakDays,
                totalXp = summary.totalXp,
                masteredCount = summary.masteredCount,
                knownWordsCount = summary.estimatedKnownWords,
                todayReviewed = summary.todayReviewed,
                dailyGoal = summary.dailyGoal,
                cefrCode = summary.cefrLevel.code,
                lastActiveDateKey = latestDateKey,
                weeklyWeekKey = currentWeek.key,
                weeklyScore = weekly?.bestScore ?: 0,
                weeklyAccuracy = weekly?.bestAccuracy ?: 0,
                weeklyXp = weekly?.bestWeeklyXp ?: 0,
            ),
        )
    }

    private suspend fun importIntoDbLocked(
        targetDb: UserDatabase,
        favorites: List<FavoriteEntity>,
        flashcards: List<FlashcardEntity>,
        dailyLogs: List<DailyStatsEntity>,
        weeklyRecords: List<WeeklyChallengeEntity> = emptyList(),
        grammarProgress: List<GrammarTopicProgressEntity> = emptyList(),
        grammarAttempts: List<GrammarTestAttemptEntity> = emptyList(),
        history: List<HistoryEntity> = emptyList(),
        chunkCards: List<ChunkCardEntity> = emptyList(),
        readerDocuments: List<ReaderDocumentEntity> = emptyList(),
        gradedStoryProgress: List<GradedStoryProgressEntity> = emptyList(),
        mediaLessonProgress: List<MediaLessonProgressEntity> = emptyList(),
        errorEvents: List<ErrorEventEntity> = emptyList(),
        coinLedger: List<CoinLedgerEntity> = emptyList(),
        weeklyHabit: List<WeeklyHabitEntity> = emptyList(),
    ): Int = targetDb.withTransaction {
        for (fav in favorites) {
            val existing = targetDb.favorites().get(fav.entryId)
            targetDb.favorites().upsert(mergeImportedFavorite(fav, existing))
        }
        for (card in flashcards) {
            val existing = targetDb.flashcards().get(card.entryId)
            targetDb.flashcards().upsert(mergeImportedFlashcard(card, existing))
        }
        for (log in dailyLogs) {
            val existing = targetDb.dailyStats().get(log.dateKey)
            if (existing == null) {
                targetDb.dailyStats().upsert(log)
            } else {
                targetDb.dailyStats().upsert(
                    DailyStatsEntity(
                        dateKey = log.dateKey,
                        wordsReviewed = max(existing.wordsReviewed, log.wordsReviewed),
                        wordsLearned = max(existing.wordsLearned, log.wordsLearned),
                        xpEarned = max(existing.xpEarned, log.xpEarned),
                        roundsCompleted = max(existing.roundsCompleted, log.roundsCompleted),
                        studySeconds = max(existing.studySeconds, log.studySeconds),
                        correctReviews = max(existing.correctReviews, log.correctReviews),
                    ),
                )
            }
        }
        for (record in weeklyRecords) {
            val existing = targetDb.weeklyChallenges().get(record.weekKey)
            targetDb.weeklyChallenges().upsert(mergeWeeklyRecords(record, existing))
        }
        for (g in grammarProgress) {
            val existing = targetDb.grammarTopicProgress().get(g.topicId)
            val merged = if (existing == null) g else {
                val winner = if (g.updatedAtMs >= existing.updatedAtMs) g else existing
                winner.copy(
                    lessonStageMask = g.lessonStageMask or existing.lessonStageMask,
                    bestScorePct = max(g.bestScorePct, existing.bestScorePct),
                    passed = g.passed || existing.passed,
                    testedOut = g.testedOut || existing.testedOut,
                    receptiveMastery = max(g.receptiveMastery, existing.receptiveMastery),
                    productiveMastery = max(g.productiveMastery, existing.productiveMastery),
                    stabilityDays = max(g.stabilityDays, existing.stabilityDays),
                    repetitions = max(g.repetitions, existing.repetitions),
                    lapses = max(g.lapses, existing.lapses),
                    updatedAtMs = max(g.updatedAtMs, existing.updatedAtMs),
                )
            }
            targetDb.grammarTopicProgress().upsert(merged)
        }
        for (a in grammarAttempts) {
            targetDb.grammarTestAttempts().upsert(a)
        }
        for (h in history) {
            val existing = targetDb.history().get(h.entryId)
            targetDb.history().upsert(mergeHistory(h, existing))
        }
        for (c in chunkCards) {
            val existing = targetDb.chunkCards().get(c.id)
            targetDb.chunkCards().upsert(if (existing == null) c else {
                if ((c.lastReviewEpochMs ?: 0L) >= (existing.lastReviewEpochMs ?: 0L)) c else existing
            })
        }
        for (d in readerDocuments) {
            val existing = targetDb.readerDocuments().get(d.id)
            if (existing == null || d.updatedAtMs >= existing.updatedAtMs) {
                targetDb.readerDocuments().insert(d)
            }
        }
        for (s in gradedStoryProgress) {
            val existing = targetDb.gradedStoryProgress().get(s.storyId)
            targetDb.gradedStoryProgress().upsert(
                if (existing == null) s else s.copy(
                    completed = s.completed || existing.completed,
                    comprehensionScore = max(s.comprehensionScore, existing.comprehensionScore),
                    lastReadEpochMs = max(s.lastReadEpochMs, existing.lastReadEpochMs),
                    audioDownloaded = s.audioDownloaded || existing.audioDownloaded,
                ),
            )
        }
        for (m in mediaLessonProgress) {
            val existing = targetDb.mediaLessonProgress().get(m.lessonId)
            targetDb.mediaLessonProgress().upsert(
                if (existing == null) m else if (m.updatedAtMs >= existing.updatedAtMs) m else existing,
            )
        }
        for (e in errorEvents) {
            targetDb.errorEvents().upsert(e)
        }
        for (c in coinLedger) {
            targetDb.coinLedger().upsert(c)
        }
        for (w in weeklyHabit) {
            val existing = targetDb.weeklyHabit().get(w.weekKey)
            targetDb.weeklyHabit().upsert(
                if (existing == null) w else w.copy(
                    goalDays = max(w.goalDays, existing.goalDays),
                    completedDays = max(w.completedDays, existing.completedDays),
                    pausedRestUsed = max(w.pausedRestUsed, existing.pausedRestUsed),
                ),
            )
        }
        favorites.size + flashcards.size
    }

    /**
     * Re-links stored Favorites, History, and Flashcards by `(lang, headword)` whenever the bundled
     * `dictionary.sqlite` `data_version` changes so user records survive dictionary rebuilds.
     */
    suspend fun relinkIfNeeded(
        dictionary: DictionaryRepository,
        prefs: SharedPreferences? = null,
    ): Int = writeMutex.withLock {
        val dataVersion = dictionary.info().dataVersion
        if (prefs != null && dataVersion.isNotEmpty() && prefs.getString(PREF_RELINKED_DATA_VERSION, null) == dataVersion) {
            return@withLock 0
        }
        val relinked = relinkAllLocked(
            lookupEntry = { id -> dictionary.entry(id)?.let { it.language.code to it.headword } },
            resolveId = { lang, hw, preview -> dictionary.resolveEntryId(lang, hw, preview) },
        )
        if (prefs != null && dataVersion.isNotEmpty()) {
            prefs.edit().putString(PREF_RELINKED_DATA_VERSION, dataVersion).apply()
        }
        relinked
    }

    internal suspend fun relinkAllLocked(
        lookupEntry: suspend (Long) -> Pair<String, String>?,
        resolveId: suspend (String, String, String) -> Long?,
    ): Int = db.withTransaction {
        var relinkedCount = 0

        for (fav in db.favorites().getAll()) {
            val current = lookupEntry(fav.entryId)
            if (current != null && current.first == fav.lang && current.second.equals(fav.headword, ignoreCase = true)) {
                continue
            }
            val newId = resolveId(fav.lang, fav.headword, fav.preview) ?: continue
            val targetEntry = lookupEntry(newId)
            val newHeadword = targetEntry?.second ?: fav.headword
            if (newId != fav.entryId) {
                val existingTarget = db.favorites().get(newId)
                val merged = mergeFavorites(fav.copy(entryId = newId, headword = newHeadword), existingTarget)
                db.favorites().delete(fav.entryId)
                db.favorites().upsert(merged)
                relinkedCount++
            } else if (newHeadword != fav.headword) {
                db.favorites().upsert(fav.copy(headword = newHeadword))
                relinkedCount++
            }
        }

        for (hist in db.history().getAll()) {
            val current = lookupEntry(hist.entryId)
            if (current != null && current.first == hist.lang && current.second.equals(hist.headword, ignoreCase = true)) {
                continue
            }
            val newId = resolveId(hist.lang, hist.headword, hist.preview) ?: continue
            val targetEntry = lookupEntry(newId)
            val newHeadword = targetEntry?.second ?: hist.headword
            if (newId != hist.entryId) {
                val existingTarget = db.history().get(newId)
                val merged = mergeHistory(hist.copy(entryId = newId, headword = newHeadword), existingTarget)
                db.history().delete(hist.entryId)
                db.history().upsert(merged)
                relinkedCount++
            } else if (newHeadword != hist.headword) {
                db.history().upsert(hist.copy(headword = newHeadword))
                relinkedCount++
            }
        }

        for (card in db.flashcards().getAll()) {
            val current = lookupEntry(card.entryId)
            if (current != null && current.first == card.lang && current.second.equals(card.headword, ignoreCase = true)) {
                continue
            }
            val newId = resolveId(card.lang, card.headword, card.preview) ?: continue
            val targetEntry = lookupEntry(newId)
            val newHeadword = targetEntry?.second ?: card.headword
            if (newId != card.entryId) {
                val existingTarget = db.flashcards().get(newId)
                val merged = mergeFlashcards(card.copy(entryId = newId, headword = newHeadword), existingTarget)
                db.flashcards().delete(card.entryId)
                db.flashcards().upsert(merged)
                relinkedCount++
            } else if (newHeadword != card.headword) {
                db.flashcards().upsert(card.copy(headword = newHeadword))
                relinkedCount++
            }
        }

        for (chunk in db.chunkCards().getAll()) {
            val oldId = chunk.baseEntryId ?: continue
            if (lookupEntry(oldId) != null) continue
            val resolved = resolveId(Language.TAJIK.code, chunk.phrase, chunk.translationL1)
                ?: resolveId(Language.ENGLISH.code, chunk.phrase, chunk.translationL1)
                ?: resolveId(Language.RUSSIAN.code, chunk.phrase, chunk.translationL1)
                ?: resolveId(Language.UZBEK.code, chunk.phrase, chunk.translationL1)
                ?: continue
            if (resolved != oldId) {
                db.chunkCards().upsert(chunk.copy(baseEntryId = resolved))
                relinkedCount++
            }
        }

        relinkedCount
    }

    companion object {
        private const val PREF_RELINKED_DATA_VERSION = "relinked_data_version"

        /** Ranked weekly sprint attempts per ISO week (spec §3.3); further runs are practice only. */
        const val MAX_RANKED_ATTEMPTS = 3

        internal fun mergeFavorites(incoming: FavoriteEntity, existing: FavoriteEntity?): FavoriteEntity =
            if (existing == null) incoming else existing.copy(addedAt = min(existing.addedAt, incoming.addedAt))

        // Imported rows cannot attest to this installation's verified dictionary handle.
        internal fun mergeImportedFavorite(incoming: FavoriteEntity, existing: FavoriteEntity?): FavoriteEntity {
            val merged = mergeFavorites(incoming, existing)
            return if (merged.savedSourceReceipt == null) merged else merged.copy(savedSourceReceipt = null)
        }

        internal fun mergeImportedFlashcard(incoming: FlashcardEntity, existing: FlashcardEntity?): FlashcardEntity {
            val merged = mergeFlashcards(incoming, existing)
            return if (merged.canonicalReviewReceipt == null) merged else merged.copy(canonicalReviewReceipt = null)
        }

        internal fun mergeHistory(incoming: HistoryEntity, existing: HistoryEntity?): HistoryEntity =
            if (existing == null) incoming else existing.copy(viewedAt = max(existing.viewedAt, incoming.viewedAt))

        /** Backup import merge: keeps the higher best attempt, the max streak/xp visits and any claim. */
        internal fun mergeWeeklyRecords(
            incoming: WeeklyChallengeEntity,
            existing: WeeklyChallengeEntity?,
        ): WeeklyChallengeEntity {
            if (existing == null) return incoming
            val winner = when {
                incoming.bestScore > existing.bestScore -> incoming
                existing.bestScore > incoming.bestScore -> existing
                incoming.bestAccuracy >= existing.bestAccuracy -> incoming
                else -> existing
            }
            return winner.copy(
                bestAccuracy = max(incoming.bestAccuracy, existing.bestAccuracy),
                attempts = min(max(incoming.attempts, existing.attempts), MAX_RANKED_ATTEMPTS),
                bestStreakDays = max(incoming.bestStreakDays, existing.bestStreakDays),
                bestWeeklyXp = max(incoming.bestWeeklyXp, existing.bestWeeklyXp),
                lastPlayedAtMs = max(incoming.lastPlayedAtMs, existing.lastPlayedAtMs),
                sprintXpClaimed = incoming.sprintXpClaimed || existing.sprintXpClaimed,
                explorerXpClaimed = incoming.explorerXpClaimed || existing.explorerXpClaimed,
                habitXpClaimed = incoming.habitXpClaimed || existing.habitXpClaimed,
                shieldGranted = incoming.shieldGranted || existing.shieldGranted,
            )
        }

        internal fun mergeFlashcards(incoming: FlashcardEntity, existing: FlashcardEntity?): FlashcardEntity {
            if (existing == null) return incoming
            val incomingLast = incoming.lastReviewedAt ?: 0L
            val existingLast = existing.lastReviewedAt ?: 0L
            val winner = when {
                incomingLast > existingLast -> incoming
                existingLast > incomingLast -> existing
                incoming.masteryStage > existing.masteryStage -> incoming
                existing.masteryStage > incoming.masteryStage -> existing
                incoming.stabilityDays >= existing.stabilityDays -> incoming
                else -> existing
            }
            val maxRec = max(incoming.recognitionReps, existing.recognitionReps)
            val maxProd = max(incoming.productionReps, existing.productionReps)
            val maxCtx = max(incoming.contextReps, existing.contextReps)
            val maxLst = max(incoming.listeningReps, existing.listeningReps)
            val mergedVocabState = if (
                winner.vocabState != VocabState.SUSPENDED.code &&
                winner.stabilityDays >= 21.0 &&
                (maxProd >= 1 || maxCtx >= 1)
            ) {
                VocabState.KNOWN.code
            } else {
                winner.vocabState
            }
            return winner.copy(
                repetitions = max(incoming.repetitions, existing.repetitions),
                masteryStage = max(incoming.masteryStage, existing.masteryStage),
                lapses = max(incoming.lapses, existing.lapses),
                isKnownSkipped = incoming.isKnownSkipped || existing.isKnownSkipped,
                recognitionReps = maxRec,
                productionReps = maxProd,
                contextReps = maxCtx,
                listeningReps = maxLst,
                formReps = max(incoming.formReps, existing.formReps),
                collocationReps = max(incoming.collocationReps, existing.collocationReps),
                calibratedGuesses = max(incoming.calibratedGuesses, existing.calibratedGuesses),
                overconfidentErrors = max(incoming.overconfidentErrors, existing.overconfidentErrors),
                isSuspended = max(incoming.isSuspended, existing.isSuspended),
                vocabState = mergedVocabState,
            )
        }
    }

    private suspend fun markEntryKnownLocked(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
    ) {
        val canonical = canonicalizeLocked(entryId, language, headword, preview)
        val targetId = canonical.entryId
        val now = System.currentTimeMillis()
        val future = now + 180L * WordGameEngine.DAY_MS
        val existing = db.flashcards().get(targetId)
        val newCard = existing?.copy(
            lang = canonical.language.code,
            headword = canonical.headword,
            preview = canonical.preview,
            repetitions = maxOf(1, existing.repetitions),
            intervalDays = 180,
            nextReviewAt = future,
            masteryStage = 4,
            stabilityDays = 180.0,
            lastReviewedAt = now,
            isKnownSkipped = true,
            isSuspended = 0,
            vocabState = VocabState.KNOWN.code,
        ) ?: FlashcardEntity(
            entryId = targetId,
            lang = canonical.language.code,
            headword = canonical.headword,
            preview = canonical.preview,
            repetitions = 1,
            intervalDays = 180,
            easeFactor = 2.5,
            nextReviewAt = future,
            masteryStage = 4,
            stabilityDays = 180.0,
            lapses = 0,
            lastReviewedAt = now,
            isKnownSkipped = true,
            vocabState = VocabState.KNOWN.code,
        )
        db.flashcards().upsertUnwitnessedChange(existing, newCard)
    }

    private data class CanonicalCard(
        val entryId: Long,
        val language: Language,
        val headword: String,
        val preview: String,
    )

    private suspend fun canonicalizeLocked(
        entryId: Long,
        language: Language,
        headword: String,
        preview: String,
    ): CanonicalCard {
        val dict = dictionaryRef ?: return CanonicalCard(entryId, language, headword, preview)
        val mode = runCatching { settingsRef?.studyMode?.first() }.getOrNull()
            ?: return CanonicalCard(entryId, language, headword, preview)
        val baseId = runCatching { dict.canonicalBaseEntryId(entryId, mode) }.getOrNull()
            ?: return CanonicalCard(entryId, language, headword, preview)
        if (baseId == entryId) return CanonicalCard(entryId, language, headword, preview)
        val entry = runCatching { dict.entry(baseId) }.getOrNull()
            ?: return CanonicalCard(entryId, language, headword, preview)
        val newPreview = runCatching { dict.preview(baseId, mode) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: preview
        return CanonicalCard(baseId, entry.language, entry.headword, newPreview)
    }

    suspend fun recordGrammarLessonStage(
        topicId: String,
        unitId: String,
        levelId: String,
        stageBit: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        val existing = db.grammarTopicProgress().get(topicId)
        val updated = (existing ?: GrammarTopicProgressEntity(
            topicId = topicId,
            unitId = unitId,
            levelId = levelId,
        )).let { cur ->
            cur.copy(
                lessonStageMask = cur.lessonStageMask or stageBit,
                updatedAtMs = nowMs,
            )
        }
        db.grammarTopicProgress().upsert(updated)
    }

    suspend fun recordGrammarTestAttempt(
        scope: String,
        targetId: String,
        unitId: String,
        levelId: String,
        correctCount: Int,
        totalCount: Int,
        passMark: Double,
        missedTargets: List<String>,
        receptiveRatio: Double = 0.5,
        productiveRatio: Double = 0.5,
        nowMs: Long = System.currentTimeMillis(),
    ): GrammarTestAttemptEntity = writeMutex.withLock {
        val scorePct = if (totalCount > 0) ((correctCount.toDouble() / totalCount) * 100.0).roundToInt() else 0
        val passed = totalCount > 0 && (correctCount.toDouble() / totalCount) >= passMark
        val missedJson = "[" + missedTargets.distinct().joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" } + "]"
        val attempt = GrammarTestAttemptEntity(
            id = java.util.UUID.randomUUID().toString(),
            scope = scope,
            targetId = targetId,
            scorePct = scorePct,
            correctCount = correctCount,
            totalCount = totalCount,
            passed = passed,
            missedTargetsJson = missedJson,
            createdAtMs = nowMs,
        )
        db.withTransaction {
            db.grammarTestAttempts().upsert(attempt)
            if (scope == "topic") {
                val cur = db.grammarTopicProgress().get(targetId) ?: GrammarTopicProgressEntity(
                    topicId = targetId,
                    unitId = unitId,
                    levelId = levelId,
                )
                val fsrsBefore = if (cur.stabilityDays > 0.0 || cur.repetitions > 0) {
                    FsrsState(
                        stabilityDays = cur.stabilityDays,
                        difficulty = cur.difficulty,
                        reps = cur.repetitions,
                        lapses = cur.lapses,
                        vocabState = if (cur.passed) VocabState.REVIEW else VocabState.LEARNING,
                    )
                } else {
                    FsrsState()
                }
                val rating = when {
                    !passed -> FsrsRating.AGAIN
                    scorePct >= 95 -> FsrsRating.EASY
                    else -> FsrsRating.GOOD
                }
                val elapsedDays = cur.lastReviewedAtMs?.let { max(0.0, (nowMs - it) / 86_400_000.0) } ?: 0.0
                val scheduled = FsrsScheduler.review(
                    current = fsrsBefore,
                    rating = rating,
                    elapsedDays = elapsedDays,
                    nowMs = nowMs,
                    skill = LearningSkill.PRODUCTION,
                )
                val nextReviewMs = if (passed || cur.passed) {
                    max(nowMs + 86_400_000L, scheduled.nextReviewAtMs)
                } else {
                    cur.nextReviewAtMs
                }
                db.grammarTopicProgress().upsert(
                    cur.copy(
                        bestScorePct = maxOf(cur.bestScorePct, scorePct),
                        passed = cur.passed || passed,
                        receptiveMastery = maxOf(cur.receptiveMastery, receptiveRatio),
                        productiveMastery = maxOf(cur.productiveMastery, productiveRatio),
                        stabilityDays = scheduled.state.stabilityDays,
                        difficulty = scheduled.state.difficulty,
                        repetitions = scheduled.state.reps,
                        lapses = scheduled.state.lapses,
                        lastReviewedAtMs = nowMs,
                        nextReviewAtMs = nextReviewMs,
                        weakTargetsJson = missedJson,
                        updatedAtMs = nowMs,
                    ),
                )
            }
            recordDailyActivityLocked(
                nowMs = nowMs,
                xpDelta = if (passed) {
                    if (scope == "level") 60 else if (scope == "unit") 35 else 20
                } else {
                    8
                },
                roundsCompletedDelta = 1,
            )
        }
        attempt
    }

    suspend fun recordGrammarPracticeCompletion(
        topicId: String,
        unitId: String,
        levelId: String,
        stageIndex: Int,
        correctCount: Int,
        totalCount: Int,
        receptiveRatio: Double,
        productiveRatio: Double,
        isFreeWrite: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        db.withTransaction {
            val cur = db.grammarTopicProgress().get(topicId) ?: GrammarTopicProgressEntity(
                topicId = topicId,
                unitId = unitId,
                levelId = levelId,
            )
            val practiceBit = 1 shl (4 + stageIndex.coerceIn(0, 3))
            val capReceptive = if (!isFreeWrite && totalCount > 0) {
                maxOf(cur.receptiveMastery, (receptiveRatio * 0.75).coerceIn(0.0, 0.75))
            } else {
                cur.receptiveMastery
            }
            val capProductive = if (!isFreeWrite && totalCount > 0) {
                maxOf(cur.productiveMastery, (productiveRatio * 0.75).coerceIn(0.0, 0.75))
            } else {
                cur.productiveMastery
            }
            // Practice builds stage completion and bounded receptive/productive evidence; only topic tests pass a topic.
            db.grammarTopicProgress().upsert(
                cur.copy(
                    lessonStageMask = cur.lessonStageMask or practiceBit,
                    receptiveMastery = capReceptive,
                    productiveMastery = capProductive,
                    updatedAtMs = nowMs,
                ),
            )
            recordDailyActivityLocked(
                nowMs = nowMs,
                xpDelta = if (isFreeWrite) 10 else 12,
                roundsCompletedDelta = 1,
            )
        }
    }

    suspend fun recordGrammarUnitReviewCompletion(
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        recordDailyActivityLocked(
            nowMs = nowMs,
            xpDelta = 15,
            roundsCompletedDelta = 1,
        )
    }

    suspend fun scheduleGrammarTopicForFsrsSupport(
        topicId: String,
        unitId: String,
        levelId: String,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        val cur = db.grammarTopicProgress().get(topicId) ?: GrammarTopicProgressEntity(
            topicId = topicId,
            unitId = unitId,
            levelId = levelId,
        )
        val nextDue = if (cur.nextReviewAtMs in 1..nowMs) cur.nextReviewAtMs else nowMs + 86_400_000L
        db.grammarTopicProgress().upsert(
            cur.copy(
                nextReviewAtMs = nextDue,
                updatedAtMs = nowMs,
            ),
        )
    }

    suspend fun recordGrammarErrorEvent(
        category: String,
        source: String,
        itemId: String,
        sessionId: String,
        expectedText: String,
        actualText: String,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        db.withTransaction {
            db.errorEvents().upsert(
                ErrorEventEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    category = category,
                    source = source,
                    itemId = itemId,
                    sessionId = sessionId,
                    expectedText = expectedText,
                    actualText = actualText,
                    createdAtMs = nowMs,
                ),
            )
            db.errorEvents().trimToRollingCap()
        }
    }

    suspend fun recordGrammarFsrsReview(
        topicId: String,
        unitId: String,
        levelId: String,
        rating: FsrsRating,
        receptiveCorrectRatio: Double,
        productiveCorrectRatio: Double,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        val cur = db.grammarTopicProgress().get(topicId) ?: GrammarTopicProgressEntity(
            topicId = topicId,
            unitId = unitId,
            levelId = levelId,
            passed = false,
        )
        val state = FsrsState(
            stabilityDays = cur.stabilityDays,
            difficulty = cur.difficulty,
            reps = cur.repetitions,
            lapses = cur.lapses,
            vocabState = VocabState.REVIEW,
        )
        val elapsedDays = cur.lastReviewedAtMs?.let { max(0.0, (nowMs - it) / 86_400_000.0) } ?: 0.0
        val scheduled = FsrsScheduler.review(
            current = state,
            rating = rating,
            elapsedDays = elapsedDays,
            nowMs = nowMs,
            skill = LearningSkill.PRODUCTION,
        )
        db.withTransaction {
            db.grammarTopicProgress().upsert(
                cur.copy(
                    receptiveMastery = (cur.receptiveMastery * 0.5 + receptiveCorrectRatio * 0.5).coerceIn(0.0, 1.0),
                    productiveMastery = (cur.productiveMastery * 0.5 + productiveCorrectRatio * 0.5).coerceIn(0.0, 1.0),
                    stabilityDays = scheduled.state.stabilityDays,
                    difficulty = scheduled.state.difficulty,
                    repetitions = scheduled.state.reps,
                    lapses = scheduled.state.lapses,
                    lastReviewedAtMs = nowMs,
                    nextReviewAtMs = scheduled.nextReviewAtMs,
                    updatedAtMs = nowMs,
                ),
            )
            recordDailyActivityLocked(
                nowMs = nowMs,
                xpDelta = 15,
                roundsCompletedDelta = 1,
            )
        }
    }

    suspend fun recordErrorEvent(
        category: String,
        source: String,
        itemId: String,
        sessionId: String,
        expectedText: String = "",
        actualText: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        db.withTransaction {
            db.errorEvents().upsert(
                ErrorEventEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    category = category,
                    source = source,
                    itemId = itemId,
                    sessionId = sessionId,
                    expectedText = expectedText,
                    actualText = actualText,
                    createdAtMs = nowMs,
                ),
            )
            db.errorEvents().trimToRollingCap()
        }
    }

    suspend fun recordConfidenceCalibration(
        entryId: Long,
        wasCorrect: Boolean,
        confidence: Confidence,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        val existing = db.flashcards().get(entryId) ?: return@withLock
        val updated = when {
            wasCorrect && confidence == Confidence.GUESSED -> {
                val halvedInterval = max(1, (existing.intervalDays + 1) / 2)
                existing.copy(
                    calibratedGuesses = existing.calibratedGuesses + 1,
                    intervalDays = halvedInterval,
                    stabilityDays = min(existing.stabilityDays, halvedInterval.toDouble()),
                    nextReviewAt = nowMs + halvedInterval * FsrsScheduler.DAY_MS,
                )
            }
            !wasCorrect && confidence == Confidence.CERTAIN -> existing.copy(
                overconfidentErrors = existing.overconfidentErrors + 1,
            )
            !wasCorrect && confidence == Confidence.GUESSED -> existing.copy(
                calibratedGuesses = existing.calibratedGuesses + 1,
            )
            else -> existing
        }
        if (updated != existing) {
            db.flashcards().upsertUnwitnessedChange(existing, updated)
        }
    }

    suspend fun enqueueDiagnosticFocusWords(
        cards: List<WordCardCandidate>,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        if (cards.isEmpty()) return@withLock
        db.withTransaction {
            for (card in cards) {
                if (db.flashcards().get(card.entryId) != null) continue
                db.flashcards().upsert(
                    FlashcardEntity(
                        entryId = card.entryId,
                        lang = card.language.code,
                        headword = card.headword,
                        preview = card.preview,
                        repetitions = 0,
                        intervalDays = 1,
                        easeFactor = 2.5,
                        nextReviewAt = nowMs,
                        masteryStage = 0,
                        stabilityDays = 0.0,
                        lapses = 0,
                        lastReviewedAt = null,
                        isKnownSkipped = false,
                        difficulty = 5.0,
                        vocabState = VocabState.LEARNING.code,
                    ),
                )
            }
        }
    }

    suspend fun markGrammarTopicsTestedOut(
        topics: List<Triple<String, String, String>>,
        nowMs: Long = System.currentTimeMillis(),
    ) = writeMutex.withLock {
        db.withTransaction {
            for ((topicId, unitId, levelId) in topics) {
                val cur = db.grammarTopicProgress().get(topicId)
                if (cur?.passed == true) continue
                db.grammarTopicProgress().upsert(
                    (cur ?: GrammarTopicProgressEntity(topicId = topicId, unitId = unitId, levelId = levelId)).copy(
                        testedOut = true,
                        passed = true,
                        bestScorePct = maxOf(cur?.bestScorePct ?: 0, 85),
                        stabilityDays = maxOf(cur?.stabilityDays ?: 0.0, 14.0),
                        nextReviewAtMs = nowMs + 14L * 86_400_000L,
                        updatedAtMs = nowMs,
                    ),
                )
            }
        }
    }

    private suspend fun recordDailyActivityLocked(
        nowMs: Long,
        wordsReviewedDelta: Int = 0,
        wordsLearnedDelta: Int = 0,
        xpDelta: Int = 0,
        roundsCompletedDelta: Int = 0,
        studySecondsDelta: Int = 0,
        correctDelta: Int = 0,
    ) {
        val dateKey = WordGameEngine.dateKey(nowMs)
        val today = db.dailyStats().get(dateKey)
        db.dailyStats().upsert(
            DailyStatsEntity(
                dateKey = dateKey,
                wordsReviewed = (today?.wordsReviewed ?: 0) + wordsReviewedDelta,
                wordsLearned = (today?.wordsLearned ?: 0) + wordsLearnedDelta,
                xpEarned = (today?.xpEarned ?: 0) + xpDelta,
                roundsCompleted = (today?.roundsCompleted ?: 0) + roundsCompletedDelta,
                studySeconds = (today?.studySeconds ?: 0) + studySecondsDelta,
                correctReviews = (today?.correctReviews ?: 0) + correctDelta,
            ),
        )
    }
}

internal suspend fun FlashcardsDao.upsertUnwitnessedChange(
    previous: FlashcardEntity?,
    proposed: FlashcardEntity,
) {
    val row = if (proposed.canonicalReviewReceipt != null && proposed != previous) {
        proposed.copy(canonicalReviewReceipt = null)
    } else {
        proposed
    }
    upsert(row)
}

internal suspend fun FlashcardsDao.writeSuspendedState(
    existing: FlashcardEntity,
    suspended: Boolean,
    preserveReceiptForMatchedRow: Boolean,
) {
    val restoredState = when {
        existing.isKnownSkipped -> VocabState.KNOWN.code
        existing.stabilityDays >= 21.0 && (existing.productionReps >= 1 || existing.contextReps >= 1) ->
            VocabState.KNOWN.code
        existing.repetitions > 0 -> VocabState.REVIEW.code
        else -> VocabState.LEARNING.code
    }
    val proposed = existing.copy(
        isSuspended = if (suspended) 1 else 0,
        vocabState = if (suspended) VocabState.SUSPENDED.code else restoredState,
    )
    if (preserveReceiptForMatchedRow) upsert(proposed)
    else upsertUnwitnessedChange(existing, proposed)
}

fun FlashcardEntity.toFsrsState(): FsrsState {
    if (stabilityDays > 0.0 || recognitionReps > 0 || productionReps > 0 || contextReps > 0) {
        return FsrsState(
            stabilityDays = stabilityDays,
            difficulty = difficulty,
            reps = repetitions,
            lapses = lapses,
            vocabState = VocabState.fromCode(vocabState),
            recognitionReps = recognitionReps,
            productionReps = productionReps,
            contextReps = contextReps,
            listeningReps = listeningReps,
            formReps = formReps,
            collocationReps = collocationReps,
            calibratedGuesses = calibratedGuesses,
            overconfidentErrors = overconfidentErrors,
        )
    }
    return FsrsScheduler.fromLegacySm2(repetitions, intervalDays, easeFactor, lapses, stabilityDays)
}

fun FlashcardEntity.toSnapshot() = WordProgressSnapshot(
    entryId = entryId,
    masteryStage = masteryStage,
    stabilityDays = stabilityDays,
    repetitions = repetitions,
    lapses = lapses,
    lastReviewedAtMs = lastReviewedAt,
    nextReviewAtMs = nextReviewAt,
    isKnownSkipped = isKnownSkipped,
    isSuspended = isSuspended != 0,
    vocabState = vocabState,
)

fun DailyStatsEntity.toSnapshot() = DailyStudySnapshot(
    dateKey = dateKey,
    wordsReviewed = wordsReviewed,
    wordsLearned = wordsLearned,
    xpEarned = xpEarned,
    roundsCompleted = roundsCompleted,
    studySeconds = studySeconds,
    correctReviews = correctReviews,
)
