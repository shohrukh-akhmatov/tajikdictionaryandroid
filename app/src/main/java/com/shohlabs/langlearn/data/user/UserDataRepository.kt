package com.shohlabs.langlearn.data.user

import android.content.Context
import android.content.SharedPreferences
import androidx.room.withTransaction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
import com.shohlabs.langlearn.domain.model.FlashcardScheduler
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

    fun attachSettings(settings: SettingsRepository) {
        settingsRef = settings
    }

    val favorites: Flow<List<FavoriteEntity>> = activeDbFlow.flatMapLatest { it.favorites().observeAll() }
    val history: Flow<List<HistoryEntity>> = activeDbFlow.flatMapLatest { it.history().observeRecent(HistoryDao.MAX_HISTORY) }
    val flashcards: Flow<List<FlashcardEntity>> = activeDbFlow.flatMapLatest { it.flashcards().observeAll() }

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
            dueEpochMs = minOf(existing.dueEpochMs, now),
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
        activeDbFlow.flatMapLatest { it.grammarTopicProgress().observeAll() }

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
        activeProfileId = profileId
        val target = databaseForProfile(profileId)
        if (activeDbFlow.value !== target) {
            activeDbFlow.value = target
        }
    }

    suspend fun deleteProfileData(context: Context?, profileId: String) = writeMutex.withLock {
        if (profileId == LearnerProfile.DEFAULT_PROFILE_ID) {
            val defaultDb = databaseForProfile(LearnerProfile.DEFAULT_PROFILE_ID)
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
        } else {
            if (activeProfileId == profileId) {
                // Must not close the active DB while it's active. Switch first (to default profile).
                switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
            }
            val removed = synchronized(dbsByProfile) { dbsByProfile.remove(profileId) }
            removed?.close()
            if (context != null) {
                UserDatabase.deleteForProfile(context, profileId)
            }
        }
    }

    suspend fun setFavorite(entryId: Long, language: Language, headword: String, preview: String, favorite: Boolean) {
        if (favorite) {
            db.favorites().upsert(FavoriteEntity(entryId, language.code, headword, preview, System.currentTimeMillis()))
            settingsRef?.clearDeletedFavoriteId(activeProfileId, entryId)
        } else {
            db.favorites().delete(entryId)
            settingsRef?.recordDeletedFavoriteId(activeProfileId, entryId)
        }
    }

    suspend fun removeFavorite(entryId: Long) {
        db.favorites().delete(entryId)
        settingsRef?.recordDeletedFavoriteId(activeProfileId, entryId)
    }

    /** Upserts imported favorites; returns number of records written. */
    suspend fun importFavorites(items: List<FavoriteEntity>): Int {
        items.forEach { db.favorites().upsert(it) }
        return items.size
    }

    /** Records a viewed entry; re-viewing moves it to the top and increments lookupCount for auto-capture. */
    suspend fun recordView(entryId: Long, language: Language, headword: String, preview: String) {
        val existing = db.history().get(entryId)
        val count = (existing?.lookupCount ?: 0) + 1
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

    suspend fun removeFromHistory(entryId: Long) = db.history().delete(entryId)

    suspend fun clearHistory() = db.history().clear()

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

        val activeSecs = min(60, max(1, ((responseMs + 500L) / 1000L).toInt()))
        recordDailyActivityLocked(
            nowMs = now,
            wordsReviewedDelta = 1,
            wordsLearnedDelta = if (eval.newlyLearned) 1 else 0,
            xpDelta = eval.xpAwarded,
            studySecondsDelta = activeSecs,
            correctDelta = if (isCorrect) 1 else 0,
        )
        eval.xpAwarded to eval.newlyLearned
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
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(entryId)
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
            isCollocation = ' ' in headword.trim(),
            isFormPrompt = skill == LearningSkill.PRODUCTION,
        )
        db.flashcards().upsert(
            FlashcardEntity(
                entryId = entryId,
                lang = language.code,
                headword = headword,
                preview = preview,
                repetitions = res.state.reps,
                intervalDays = res.intervalDays,
                easeFactor = existing?.easeFactor ?: 2.5,
                nextReviewAt = res.nextReviewAtMs,
                masteryStage = if (res.state.vocabState == VocabState.KNOWN) 4 else min(3, res.state.reps),
                stabilityDays = res.state.stabilityDays,
                lapses = res.state.lapses,
                lastReviewedAt = now,
                isKnownSkipped = false,
                difficulty = res.state.difficulty,
                vocabState = res.state.vocabState.code,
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
            if (kind.startsWith("earn_learning") && earnedToday >= ZeroWillpowerEngine.DEFAULT_DAILY_COIN_CAP) {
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

    suspend fun syncPendingCoinTransactions(installId: String): Int = writeMutex.withLock {
        val pending = db.coinLedger().getUnsynced()
        if (pending.isEmpty()) return@withLock 0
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
            var settled = 0
            for (tx in pending) {
                val ok = batchResult[tx.id] ?: continue
                db.coinLedger().markSyncResult(tx.id, if (ok) "credited" else "rejected")
                settled += 1
            }
            return@withLock settled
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
            if (!res.reachable) break
            db.coinLedger().markSyncResult(tx.id, if (res.ok) "credited" else "rejected")
            settled += 1
        }
        settled
    }

    suspend fun spendCoins(amount: Int, kind: String, reason: String): Boolean =
        writeMutex.withLock {
            if (amount <= 0) return@withLock false
            val balance = db.coinLedger().getBalance()
            if (balance < amount) return@withLock false
            db.coinLedger().upsert(
                CoinLedgerEntity(
                    id = "spend_${System.currentTimeMillis()}_${kind}",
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
        val existing = db.flashcards().get(entryId) ?: return@withLock
        db.flashcards().upsert(
            existing.copy(
                isSuspended = if (suspended) 1 else 0,
                vocabState = if (suspended) VocabState.SUSPENDED.code else VocabState.REVIEW.code,
            ),
        )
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
        val now = System.currentTimeMillis()
        val existing = db.flashcards().get(entryId)
        val newCard = existing?.copy(
            lang = language.code,
            headword = headword,
            preview = preview,
            intervalDays = 0,
            nextReviewAt = now,
            masteryStage = 0,
            stabilityDays = 0.25,
            isKnownSkipped = false,
        ) ?: FlashcardEntity(
            entryId = entryId,
            lang = language.code,
            headword = headword,
            preview = preview,
            repetitions = 0,
            intervalDays = 0,
            easeFactor = 2.5,
            nextReviewAt = now,
            masteryStage = 0,
            stabilityDays = 0.25,
            lapses = 0,
            lastReviewedAt = now,
            isKnownSkipped = false,
        )
        db.flashcards().upsert(newCard)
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
        val better = score > base.bestScore || (score == base.bestScore && accuracy > base.bestAccuracy)
        val updated = base.copy(
            bestScore = max(base.bestScore, score),
            bestAccuracy = if (better) accuracy else base.bestAccuracy,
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
            val existing = db.flashcards().get(card.entryId)
            val newCard = existing?.copy(
                lang = card.language.code,
                headword = card.headword,
                preview = card.preview,
                intervalDays = 0,
                nextReviewAt = now,
                masteryStage = 0,
                stabilityDays = 0.25,
                lapses = existing.lapses + 1,
                isKnownSkipped = false,
            ) ?: FlashcardEntity(
                entryId = card.entryId,
                lang = card.language.code,
                headword = card.headword,
                preview = card.preview,
                repetitions = 0,
                intervalDays = 0,
                easeFactor = 2.3,
                nextReviewAt = now,
                masteryStage = 0,
                stabilityDays = 0.25,
                lapses = 1,
                lastReviewedAt = now,
                isKnownSkipped = false,
            )
            db.flashcards().upsert(newCard)
        }
    }

    suspend fun importFullBackup(backup: FavoritesBackup.FullBackupData): Int = writeMutex.withLock {
        importIntoDbLocked(db, backup.favorites, backup.flashcards, backup.dailyLogs)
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
            FavoritesBackup.ProfileEntryBackup(
                profile = profile,
                settings = profileSettings,
                favorites = targetDb.favorites().getAll(),
                flashcards = targetDb.flashcards().getAll(),
                dailyLogs = targetDb.dailyStats().getAll(),
                weeklyChallenges = targetDb.weeklyChallenges().getAll(),
                deletedFavoriteIds = settings.getDeletedFavoriteIds(profile.id).sorted(),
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
        val trimmed = json.trim()
        val isMultiFormat = trimmed.contains("\"profiles\"")
        if (!isMultiFormat) {
            val decoded = FavoritesBackup.decodeFull(json)
            val count = importIntoDbLocked(db, decoded.favorites, decoded.flashcards, decoded.dailyLogs)
            decoded.placement?.let { p ->
                settings.applyPlacementBackup(p.cefrLevel, p.ceilingFreq, p.baselineWords)
            }
            refreshProfileStatsLocked(settings.activeProfileId.first(), db, settings)
            return@withLock count
        }

        val multi = FavoritesBackup.decodeProfiles(json)
        var totalImported = 0
        for (entry in multi.profiles) {
            val shouldMakeActive = entry.profile.id == multi.activeProfileId
            val targetProfile = settings.upsertImportedProfile(
                incoming = entry.profile,
                settingsBackup = entry.settings,
                makeActive = shouldMakeActive,
            ) ?: continue
            val targetDb = databaseForProfile(targetProfile.id)
            val tombstones = settings.mergeDeletedFavoriteIds(targetProfile.id, entry.deletedFavoriteIds)
            val liveFavorites = entry.favorites.filterNot { it.entryId in tombstones }
            for (deletedId in tombstones) targetDb.favorites().delete(deletedId)
            totalImported += importIntoDbLocked(
                targetDb,
                liveFavorites,
                entry.flashcards,
                entry.dailyLogs,
                entry.weeklyChallenges,
            )
            refreshProfileStatsLocked(targetProfile.id, targetDb, settings)
        }
        val activeId = settings.activeProfileId.first()
        switchProfile(activeId)
        totalImported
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
        val summary = WordGameEngine.computeSummary(
            progress = cards.map { it.toSnapshot() },
            logs = logs.map { it.toSnapshot() },
            dailyGoal = cfg.dailyGoal,
            lexiconStats = LexiconStats.FALLBACK,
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
    ): Int {
        for (fav in favorites) {
            val existing = targetDb.favorites().get(fav.entryId)
            targetDb.favorites().upsert(mergeFavorites(fav, existing))
        }
        for (card in flashcards) {
            val existing = targetDb.flashcards().get(card.entryId)
            targetDb.flashcards().upsert(UserDataRepository.mergeFlashcards(card, existing))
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
        return favorites.size + flashcards.size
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

        relinkedCount
    }

    companion object {
        private const val PREF_RELINKED_DATA_VERSION = "relinked_data_version"

        /** Ranked weekly sprint attempts per ISO week (spec §3.3); further runs are practice only. */
        const val MAX_RANKED_ATTEMPTS = 3

        internal fun mergeFavorites(incoming: FavoriteEntity, existing: FavoriteEntity?): FavoriteEntity =
            if (existing == null) incoming else existing.copy(addedAt = min(existing.addedAt, incoming.addedAt))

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
        val now = System.currentTimeMillis()
        val future = now + 180L * WordGameEngine.DAY_MS
        val existing = db.flashcards().get(entryId)
        val newCard = existing?.copy(
            lang = language.code,
            headword = headword,
            preview = preview,
            repetitions = maxOf(1, existing.repetitions),
            intervalDays = 180,
            nextReviewAt = future,
            masteryStage = 4,
            stabilityDays = 180.0,
            lastReviewedAt = now,
            isKnownSkipped = true,
        ) ?: FlashcardEntity(
            entryId = entryId,
            lang = language.code,
            headword = headword,
            preview = preview,
            repetitions = 1,
            intervalDays = 180,
            easeFactor = 2.5,
            nextReviewAt = future,
            masteryStage = 4,
            stabilityDays = 180.0,
            lapses = 0,
            lastReviewedAt = now,
            isKnownSkipped = true,
        )
        db.flashcards().upsert(newCard)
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
            passed = true,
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
            db.flashcards().upsert(updated)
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
