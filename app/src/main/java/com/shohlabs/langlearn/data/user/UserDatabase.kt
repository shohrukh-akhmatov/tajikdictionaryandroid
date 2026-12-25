package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * User data (favorites, history, flashcards). Kept separate from the read-only dictionary so it
 * survives dictionary updates. `lang + headword` are stored alongside `entryId` so items can be
 * re-linked if entry IDs change between data versions.
 */
@Entity(tableName = "favorites", indices = [Index(value = ["lang", "headword"])])
data class FavoriteEntity(
    @PrimaryKey val entryId: Long,
    val lang: String,
    val headword: String,
    val preview: String,
    val addedAt: Long,
)

@Entity(tableName = "history", indices = [Index(value = ["viewedAt"])])
data class HistoryEntity(
    @PrimaryKey val entryId: Long,
    val lang: String,
    val headword: String,
    val preview: String,
    val viewedAt: Long,
    val lookupCount: Int = 1,
)

@Entity(tableName = "flashcards", indices = [Index(value = ["nextReviewAt"])])
data class FlashcardEntity(
    @PrimaryKey val entryId: Long,
    val lang: String,
    val headword: String,
    val preview: String,
    val repetitions: Int,
    val intervalDays: Int,
    val easeFactor: Double,
    val nextReviewAt: Long,
    val masteryStage: Int = 0,
    val stabilityDays: Double = 0.0,
    val lapses: Int = 0,
    val lastReviewedAt: Long? = null,
    val isKnownSkipped: Boolean = false,
    val difficulty: Double = 5.0,
    val vocabState: String = "LEARNING",
    val recognitionReps: Int = 0,
    val productionReps: Int = 0,
    val contextReps: Int = 0,
    val listeningReps: Int = 0,
    val isSuspended: Int = 0,
    val formReps: Int = 0,
    val collocationReps: Int = 0,
    val calibratedGuesses: Int = 0,
    val overconfidentErrors: Int = 0,
)

@Entity(tableName = "coin_ledger", indices = [Index(value = ["createdAtMs"])])
data class CoinLedgerEntity(
    @PrimaryKey val id: String,
    val amount: Int,
    val kind: String,
    val reason: String,
    val status: String,
    val createdAtMs: Long,
    val synced: Int = 0,
)

@Entity(tableName = "weekly_habit_state")
data class WeeklyHabitEntity(
    @PrimaryKey val weekKey: String,
    val goalDays: Int,
    val completedDays: Int,
    val pausedRestUsed: Int = 0,
)

@Entity(
    tableName = "grammar_topic_progress",
    indices = [
        Index(value = ["unitId"]),
        Index(value = ["levelId"]),
        Index(value = ["nextReviewAtMs"]),
    ],
)
data class GrammarTopicProgressEntity(
    @PrimaryKey val topicId: String,
    val unitId: String,
    val levelId: String,
    val lessonStageMask: Int = 0,
    val bestScorePct: Int = 0,
    val passed: Boolean = false,
    val testedOut: Boolean = false,
    val receptiveMastery: Double = 0.0,
    val productiveMastery: Double = 0.0,
    val stabilityDays: Double = 0.0,
    val difficulty: Double = 5.0,
    val repetitions: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAtMs: Long? = null,
    val nextReviewAtMs: Long = 0L,
    val weakTargetsJson: String = "[]",
    val updatedAtMs: Long = 0L,
)

/** Compact read-only curriculum projection, not a persisted Room entity. */
data class GrammarRoadmapTopicProgress(
    val topicId: String,
    val unitId: String,
    val levelId: String,
    val lessonStageMask: Int,
    val bestScorePct: Int,
    val passed: Boolean,
    val nextReviewAtMs: Long,
)

@Entity(
    tableName = "grammar_test_attempts",
    indices = [
        Index(value = ["targetId"]),
        Index(value = ["createdAtMs"]),
    ],
)
data class GrammarTestAttemptEntity(
    @PrimaryKey val id: String,
    val scope: String,
    val targetId: String,
    val scorePct: Int,
    val correctCount: Int,
    val totalCount: Int,
    val passed: Boolean,
    val missedTargetsJson: String = "[]",
    val createdAtMs: Long,
)

@Entity(
    tableName = "error_events",
    indices = [
        Index(value = ["category"]),
        Index(value = ["createdAtMs"]),
    ],
)
data class ErrorEventEntity(
    @PrimaryKey val id: String,
    val category: String,
    val source: String,
    val itemId: String,
    val sessionId: String,
    val expectedText: String,
    val actualText: String,
    val createdAtMs: Long,
)

@Entity(
    tableName = "reader_documents",
    indices = [Index(value = ["updatedAtMs"])],
)
data class ReaderDocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val format: String,
    val bodyText: String,
    val scrollOffset: Int = 0,
    val totalTokens: Int = 0,
    val knownTokens: Int = 0,
    val updatedAtMs: Long,
)

@Entity(
    tableName = "media_lesson_progress",
    indices = [Index(value = ["updatedAtMs"])],
)
data class MediaLessonProgressEntity(
    @PrimaryKey val lessonId: String,
    val seriesId: String,
    val lastPositionMs: Long = 0L,
    val blindListenDone: Boolean = false,
    val comprehensionScorePct: Int = 0,
    val completed: Boolean = false,
    val downloadedBytes: Long = 0L,
    val updatedAtMs: Long = 0L,
)

@Entity(
    tableName = "chunk_cards",
    indices = [
        Index(value = ["normalizedKey"]),
        Index(value = ["dueEpochMs"]),
    ],
)
data class ChunkCardEntity(
    @PrimaryKey val id: String,
    val phrase: String,
    val normalizedKey: String,
    val baseEntryId: Long? = null,
    val contextSentence: String = "",
    val translationL1: String = "",
    val sourceType: String = "graded_reader",
    val sourceId: String = "",
    val vocabState: String = "LEARNING",
    val stabilityDays: Double = 0.0,
    val difficulty: Double = 5.0,
    val dueEpochMs: Long = 0L,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReviewEpochMs: Long? = null,
    val createdAtMs: Long = 0L,
)

@Entity(
    tableName = "graded_story_progress",
    indices = [Index(value = ["lastReadEpochMs"])],
)
data class GradedStoryProgressEntity(
    @PrimaryKey val storyId: String,
    val completed: Boolean = false,
    val comprehensionScore: Int = 0,
    val lastReadEpochMs: Long = 0L,
    val audioDownloaded: Boolean = false,
)

@Entity(tableName = "daily_stats")
data class DailyStatsEntity(
    @PrimaryKey val dateKey: String,
    val wordsReviewed: Int,
    val wordsLearned: Int,
    val xpEarned: Int,
    val roundsCompleted: Int,
    val studySeconds: Int = 0,
    val correctReviews: Int = 0,
)

/** Per-profile weekly challenge state (spec §7): best sprint result + once-per-week quest flags. */
@Entity(tableName = "weekly_challenges")
data class WeeklyChallengeEntity(
    @PrimaryKey val weekKey: String,
    val bestScore: Int,
    val bestAccuracy: Int,
    val attempts: Int,
    val bestStreakDays: Int,
    val bestWeeklyXp: Int,
    val lastPlayedAtMs: Long,
    val sprintXpClaimed: Boolean = false,
    val explorerXpClaimed: Boolean = false,
    val habitXpClaimed: Boolean = false,
    val shieldGranted: Boolean = false,
)

/**
 * One imported challenge friend for the weekly leaderboard (spec §7). Never exported: it is other
 * people's data. `senderTag` is the 24-bit stable id from the Challenge Code v1, so a re-import of
 * the same sender replaces the row.
 */
@Entity(tableName = "leaderboard_peers")
data class LeaderboardPeerEntity(
    @PrimaryKey val senderTag: Int,
    val name: String?,
    val avatarIndex: Int,
    val weekKey: String,
    val weekIndex: Int,
    val score: Int,
    val accuracy: Int,
    val streakDays: Int,
    val weeklyXp: Int,
    val platform: String,
    val importedAtMs: Long,
)

// Only rows corresponding to the bounded visible lookup history; deterministic
// ordering keeps unrelated saved-word updates from changing the projection.
private const val HISTORY_FAVORITES_SQL = "SELECT favorites.* FROM favorites WHERE entryId IN (SELECT entryId FROM history ORDER BY viewedAt DESC, entryId ASC LIMIT ${HistoryDao.MAX_HISTORY}) ORDER BY entryId ASC"

@Dao
interface FavoritesDao {
    @Query("SELECT COUNT(*) FROM favorites")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites")
    suspend fun getAll(): List<FavoriteEntity>

    @Query(HISTORY_FAVORITES_SQL)
    fun observeForRecentHistory(): Flow<List<FavoriteEntity>>

    @Query(HISTORY_FAVORITES_SQL)
    suspend fun getForRecentHistory(): List<FavoriteEntity>

    @Query("SELECT * FROM favorites WHERE entryId = :entryId")
    suspend fun get(entryId: Long): FavoriteEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE entryId = :entryId)")
    fun observeIsFavorite(entryId: Long): Flow<Boolean>

    @Upsert
    suspend fun upsert(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE entryId = :entryId")
    suspend fun delete(entryId: Long)

    @Query("DELETE FROM favorites")
    suspend fun clearAll()
}

private const val HISTORY_ADMISSION_SQL = "SELECT * FROM history ORDER BY viewedAt DESC, entryId ASC LIMIT ${HistoryDao.MAX_HISTORY_ADMISSION_ROWS}"

@Dao
interface HistoryDao {
    @Query("SELECT COUNT(*) FROM history")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM history ORDER BY viewedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history")
    suspend fun getAll(): List<HistoryEntity>

    // The extra row is an overflow witness, never silently dropped by an owned read.
    @Query(HISTORY_ADMISSION_SQL)
    suspend fun getForAdmission(): List<HistoryEntity>

    @Query(HISTORY_ADMISSION_SQL)
    fun observeForAdmission(): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE entryId = :entryId")
    suspend fun get(entryId: Long): HistoryEntity?

    @Upsert
    suspend fun upsert(item: HistoryEntity)

    @Query("DELETE FROM history WHERE entryId = :entryId")
    suspend fun delete(entryId: Long)

    @Query("DELETE FROM history")
    suspend fun clear()

    /** Keeps only the newest [MAX_HISTORY] rows. */
    @Query("DELETE FROM history WHERE entryId NOT IN (SELECT entryId FROM history ORDER BY viewedAt DESC LIMIT $MAX_HISTORY)")
    suspend fun trim()

    companion object {
        const val MAX_HISTORY = 200
        const val MAX_HISTORY_ADMISSION_ROWS = MAX_HISTORY + 1
    }
}

@Dao
interface FlashcardsDao {
    @Query("SELECT COUNT(*) FROM flashcards")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM flashcards ORDER BY nextReviewAt ASC")
    fun observeAll(): Flow<List<FlashcardEntity>>

    @Query("SELECT * FROM flashcards")
    suspend fun getAll(): List<FlashcardEntity>

    @Query("SELECT * FROM flashcards WHERE entryId = :entryId")
    suspend fun get(entryId: Long): FlashcardEntity?

    @Query("SELECT * FROM flashcards WHERE entryId = :entryId")
    fun observeOne(entryId: Long): Flow<FlashcardEntity?>

    @Upsert
    suspend fun upsert(item: FlashcardEntity)

    @Query("DELETE FROM flashcards WHERE entryId = :entryId")
    suspend fun delete(entryId: Long)

    @Query("DELETE FROM flashcards")
    suspend fun clearAll()
}

@Dao
interface DailyStatsDao {
    @Query("SELECT COUNT(*) FROM daily_stats")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM daily_stats ORDER BY dateKey DESC")
    fun observeAll(): Flow<List<DailyStatsEntity>>

    @Query("SELECT * FROM daily_stats ORDER BY dateKey DESC")
    suspend fun getAll(): List<DailyStatsEntity>

    @Query("SELECT * FROM daily_stats WHERE dateKey = :dateKey")
    suspend fun get(dateKey: String): DailyStatsEntity?

    @Upsert
    suspend fun upsert(item: DailyStatsEntity)

    @Query("DELETE FROM daily_stats")
    suspend fun clearAll()
}

@Dao
interface WeeklyChallengeDao {
    @Query("SELECT COUNT(*) FROM weekly_challenges")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM weekly_challenges ORDER BY weekKey DESC")
    fun observeAll(): Flow<List<WeeklyChallengeEntity>>

    @Query("SELECT * FROM weekly_challenges WHERE weekKey = :weekKey")
    suspend fun get(weekKey: String): WeeklyChallengeEntity?

    @Query("SELECT * FROM weekly_challenges ORDER BY weekKey DESC")
    suspend fun getAll(): List<WeeklyChallengeEntity>

    @Upsert
    suspend fun upsert(item: WeeklyChallengeEntity)

    @Query("DELETE FROM weekly_challenges")
    suspend fun clearAll()
}

@Dao
interface LeaderboardPeerDao {
    @Query("SELECT * FROM leaderboard_peers ORDER BY score DESC, weeklyXp DESC, importedAtMs ASC")
    fun observeAll(): Flow<List<LeaderboardPeerEntity>>

    @Query("SELECT * FROM leaderboard_peers ORDER BY senderTag ASC")
    suspend fun getAll(): List<LeaderboardPeerEntity>

    @Upsert
    suspend fun upsert(item: LeaderboardPeerEntity)

    @Query("DELETE FROM leaderboard_peers WHERE senderTag = :senderTag")
    suspend fun delete(senderTag: Int)

    @Query("DELETE FROM leaderboard_peers")
    suspend fun clearAll()
}

/**
 * The exact `CREATE TABLE` statements of the `4 -> 5` weekly-challenges migration. Kept as
 * dependency-free constants so a plain JVM test can execute them with sqlite-jdbc and compare the
 * resulting columns against the Room-generated schema JSON.
 */
internal object WeeklyChallengeSchema {
    const val CREATE_WEEKLY_CHALLENGES =
        "CREATE TABLE IF NOT EXISTS `weekly_challenges` (" +
            "`weekKey` TEXT NOT NULL, " +
            "`bestScore` INTEGER NOT NULL, " +
            "`bestAccuracy` INTEGER NOT NULL, " +
            "`attempts` INTEGER NOT NULL, " +
            "`bestStreakDays` INTEGER NOT NULL, " +
            "`bestWeeklyXp` INTEGER NOT NULL, " +
            "`lastPlayedAtMs` INTEGER NOT NULL, " +
            "`sprintXpClaimed` INTEGER NOT NULL, " +
            "`explorerXpClaimed` INTEGER NOT NULL, " +
            "`habitXpClaimed` INTEGER NOT NULL, " +
            "`shieldGranted` INTEGER NOT NULL, " +
            "PRIMARY KEY(`weekKey`))"

    const val CREATE_LEADERBOARD_PEERS =
        "CREATE TABLE IF NOT EXISTS `leaderboard_peers` (" +
            "`senderTag` INTEGER NOT NULL, " +
            "`name` TEXT, " +
            "`avatarIndex` INTEGER NOT NULL, " +
            "`weekKey` TEXT NOT NULL, " +
            "`weekIndex` INTEGER NOT NULL, " +
            "`score` INTEGER NOT NULL, " +
            "`accuracy` INTEGER NOT NULL, " +
            "`streakDays` INTEGER NOT NULL, " +
            "`weeklyXp` INTEGER NOT NULL, " +
            "`platform` TEXT NOT NULL, " +
            "`importedAtMs` INTEGER NOT NULL, " +
            "PRIMARY KEY(`senderTag`))"
}

@Dao
interface CoinLedgerDao {
    @Query("SELECT COUNT(*) FROM coin_ledger")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM coin_ledger ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<CoinLedgerEntity>>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM coin_ledger WHERE status != 'reversed' AND status != 'rejected'")
    fun observeBalance(): Flow<Int>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM coin_ledger WHERE status != 'reversed' AND status != 'rejected'")
    suspend fun getBalance(): Int

    @Query("SELECT COALESCE(SUM(amount), 0) FROM coin_ledger WHERE amount > 0 AND createdAtMs >= :sinceMs AND kind LIKE 'earn_learning%' AND status IN ('pending','credited')")
    suspend fun earnedSince(sinceMs: Long): Int

    @Query("SELECT * FROM coin_ledger WHERE id = :id")
    suspend fun get(id: String): CoinLedgerEntity?

    @Query("SELECT * FROM coin_ledger WHERE synced = 0 ORDER BY createdAtMs ASC")
    suspend fun getUnsynced(): List<CoinLedgerEntity>

    @Query("SELECT * FROM coin_ledger ORDER BY createdAtMs DESC")
    suspend fun getAll(): List<CoinLedgerEntity>

    @Query("UPDATE coin_ledger SET status = :status, synced = 1 WHERE id = :id")
    suspend fun markSyncResult(id: String, status: String)

    @Upsert
    suspend fun upsert(item: CoinLedgerEntity)

    @Query("DELETE FROM coin_ledger")
    suspend fun clearAll()
}

@Dao
interface WeeklyHabitDao {
    @Query("SELECT COUNT(*) FROM weekly_habit_state")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM weekly_habit_state ORDER BY weekKey DESC")
    fun observeAll(): Flow<List<WeeklyHabitEntity>>

    @Query("SELECT * FROM weekly_habit_state WHERE weekKey = :weekKey")
    suspend fun get(weekKey: String): WeeklyHabitEntity?

    @Query("SELECT * FROM weekly_habit_state ORDER BY weekKey DESC")
    suspend fun getAll(): List<WeeklyHabitEntity>

    @Upsert
    suspend fun upsert(item: WeeklyHabitEntity)

    @Query("DELETE FROM weekly_habit_state")
    suspend fun clearAll()
}

@Dao
interface GrammarTopicProgressDao {
    @Query("SELECT COUNT(*) FROM grammar_topic_progress")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM grammar_topic_progress ORDER BY topicId ASC")
    fun observeAll(): Flow<List<GrammarTopicProgressEntity>>

    @Query("SELECT * FROM grammar_topic_progress WHERE topicId = :topicId")
    suspend fun get(topicId: String): GrammarTopicProgressEntity?

    @Query("SELECT * FROM grammar_topic_progress")
    suspend fun getAll(): List<GrammarTopicProgressEntity>

    // Historical testedOut rows never certify a pass without a real topic attempt.
    @Query("""
        SELECT p.topicId, p.unitId, p.levelId, p.lessonStageMask,
          CASE WHEN p.testedOut = 1 THEN COALESCE(t.bestScorePct, 0) ELSE p.bestScorePct END AS bestScorePct,
          CASE WHEN p.testedOut = 1 THEN COALESCE(t.passed, 0) ELSE p.passed END AS passed,
          CASE WHEN p.testedOut = 1 AND COALESCE(t.passed, 0) = 0 AND p.repetitions = 0
            THEN 0 ELSE p.nextReviewAtMs END AS nextReviewAtMs
        FROM grammar_topic_progress p
        LEFT JOIN (
          SELECT targetId, MAX(scorePct) AS bestScorePct, MAX(passed) AS passed
          FROM grammar_test_attempts
          WHERE scope = 'topic' AND totalCount > 0 AND correctCount BETWEEN 0 AND totalCount
            AND scorePct BETWEEN 0 AND 100
          GROUP BY targetId
        ) t ON t.targetId = p.topicId
        ORDER BY p.topicId
    """)
    suspend fun getRoadmapProgress(): List<GrammarRoadmapTopicProgress>

    // Same conservative earned-mastery projection as the roadmap, but only
    // for the displayed topic. Never hydrate historical attempt payloads.
    @Query("""
        SELECT p.topicId, p.unitId, p.levelId, p.lessonStageMask,
          CASE WHEN p.testedOut = 1 THEN COALESCE(t.bestScorePct, 0) ELSE p.bestScorePct END AS bestScorePct,
          CASE WHEN p.testedOut = 1 THEN COALESCE(t.passed, 0) ELSE p.passed END AS passed,
          CASE WHEN p.testedOut = 1 AND COALESCE(t.passed, 0) = 0 AND p.repetitions = 0
            THEN 0 ELSE p.nextReviewAtMs END AS nextReviewAtMs
        FROM grammar_topic_progress p
        LEFT JOIN (
          SELECT targetId, MAX(scorePct) AS bestScorePct, MAX(passed) AS passed
          FROM grammar_test_attempts
          WHERE targetId = :topicId AND scope = 'topic' AND totalCount > 0
            AND correctCount BETWEEN 0 AND totalCount AND scorePct BETWEEN 0 AND 100
          GROUP BY targetId
        ) t ON t.targetId = p.topicId
        WHERE p.topicId = :topicId
    """)
    suspend fun getRoadmapProgressForTopic(topicId: String): GrammarRoadmapTopicProgress?

    @Query("SELECT * FROM grammar_topic_progress WHERE passed = 1 AND nextReviewAtMs > 0 AND nextReviewAtMs <= :nowMs ORDER BY nextReviewAtMs ASC")
    suspend fun getDue(nowMs: Long): List<GrammarTopicProgressEntity>

    @Upsert
    suspend fun upsert(item: GrammarTopicProgressEntity)

    @Query("DELETE FROM grammar_topic_progress")
    suspend fun clearAll()
}

@Dao
interface GrammarTestAttemptDao {
    @Query("SELECT COUNT(*) FROM grammar_test_attempts")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM grammar_test_attempts ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<GrammarTestAttemptEntity>>

    @Query("SELECT * FROM grammar_test_attempts WHERE targetId = :targetId ORDER BY createdAtMs DESC")
    suspend fun getForTarget(targetId: String): List<GrammarTestAttemptEntity>

    @Query("SELECT * FROM grammar_test_attempts WHERE id = :id")
    suspend fun getById(id: String): GrammarTestAttemptEntity?

    @Query("SELECT * FROM grammar_test_attempts ORDER BY createdAtMs DESC")
    suspend fun getAll(): List<GrammarTestAttemptEntity>

    @Query("""
        SELECT DISTINCT targetId FROM grammar_test_attempts
        WHERE scope = 'level' AND passed = 1 AND totalCount > 0
          AND correctCount BETWEEN 0 AND totalCount AND scorePct BETWEEN 0 AND 100
          AND targetId IN ('A0', 'A1', 'A2', 'B1', 'B2', 'C1', 'C2')
        ORDER BY targetId
    """)
    suspend fun getPassedRoadmapLevels(): List<String>

    @Upsert
    suspend fun upsert(item: GrammarTestAttemptEntity)

    @Query("DELETE FROM grammar_test_attempts")
    suspend fun clearAll()
}

@Dao
interface ErrorEventDao {
    @Query("SELECT COUNT(*) FROM error_events")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM error_events ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<ErrorEventEntity>>

    @Query("SELECT * FROM error_events ORDER BY createdAtMs DESC")
    suspend fun getAll(): List<ErrorEventEntity>

    @Query("SELECT * FROM error_events WHERE id = :id")
    suspend fun getById(id: String): ErrorEventEntity?

    @Upsert
    suspend fun upsert(item: ErrorEventEntity)

    @Query("DELETE FROM error_events WHERE id NOT IN (SELECT id FROM error_events ORDER BY createdAtMs DESC LIMIT 500)")
    suspend fun trimToRollingCap()

    // Keep the current admitted error even after wall-clock rollback or a tied
    // timestamp; retain at most 499 other newest events. Separate from legacy trim.
    @Query("""
        DELETE FROM error_events WHERE id != :keepId AND id NOT IN (
            SELECT id FROM error_events WHERE id != :keepId
            ORDER BY createdAtMs DESC, id ASC LIMIT 499
        )
    """)
    suspend fun trimToRollingCapKeeping(keepId: String)

    @Query("DELETE FROM error_events")
    suspend fun clearAll()
}

@Dao
interface ReaderDocumentDao {
    @Query("SELECT COUNT(*) FROM reader_documents")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM reader_documents ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<ReaderDocumentEntity>>

    @Query("SELECT * FROM reader_documents WHERE id = :id")
    suspend fun get(id: String): ReaderDocumentEntity?

    @Query("SELECT * FROM reader_documents ORDER BY updatedAtMs DESC")
    suspend fun getAll(): List<ReaderDocumentEntity>

    @Query("SELECT * FROM reader_documents ORDER BY updatedAtMs DESC, id ASC LIMIT :limit OFFSET :offset")
    suspend fun getPage(limit: Int, offset: Long): List<ReaderDocumentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(doc: ReaderDocumentEntity)
    
    @Query("DELETE FROM reader_documents WHERE id = :id")
    suspend fun deleteById(id: String)
    
    @Query("DELETE FROM reader_documents")
    suspend fun clearAll()
}

@Dao
interface MediaLessonProgressDao {
    @Query("SELECT COUNT(*) FROM media_lesson_progress")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM media_lesson_progress ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<MediaLessonProgressEntity>>

    @Query("SELECT * FROM media_lesson_progress WHERE lessonId = :lessonId")
    suspend fun get(lessonId: String): MediaLessonProgressEntity?

    @Query("SELECT * FROM media_lesson_progress ORDER BY updatedAtMs DESC")
    suspend fun getAll(): List<MediaLessonProgressEntity>

    @Upsert
    suspend fun upsert(item: MediaLessonProgressEntity)

    @Query("DELETE FROM media_lesson_progress")
    suspend fun clearAll()
}

@Dao
interface ChunkCardDao {
    @Query("SELECT COUNT(*) FROM chunk_cards")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM chunk_cards ORDER BY dueEpochMs ASC")
    fun observeAll(): Flow<List<ChunkCardEntity>>

    @Query("SELECT * FROM chunk_cards WHERE normalizedKey = :key LIMIT 1")
    suspend fun getByKey(key: String): ChunkCardEntity?

    @Query("SELECT * FROM chunk_cards WHERE id = :id")
    suspend fun get(id: String): ChunkCardEntity?

    @Query("SELECT * FROM chunk_cards ORDER BY dueEpochMs ASC")
    suspend fun getAll(): List<ChunkCardEntity>

    @Upsert
    suspend fun upsert(item: ChunkCardEntity)

    @Query("DELETE FROM chunk_cards WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM chunk_cards")
    suspend fun clearAll()
}

@Dao
interface GradedStoryProgressDao {
    @Query("SELECT COUNT(*) FROM graded_story_progress")
    suspend fun countForProfileExport(): Long

    @Query("SELECT * FROM graded_story_progress ORDER BY lastReadEpochMs DESC")
    fun observeAll(): Flow<List<GradedStoryProgressEntity>>

    @Query("SELECT * FROM graded_story_progress WHERE storyId = :storyId")
    suspend fun get(storyId: String): GradedStoryProgressEntity?

    @Query("SELECT * FROM graded_story_progress")
    suspend fun getAll(): List<GradedStoryProgressEntity>

    @Upsert
    suspend fun upsert(item: GradedStoryProgressEntity)

    @Query("DELETE FROM graded_story_progress")
    suspend fun clearAll()
}

internal object UserDatabaseV7Schema {
    val ALTER_FLASHCARDS = listOf(
        "ALTER TABLE `flashcards` ADD COLUMN `formReps` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `flashcards` ADD COLUMN `collocationReps` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `flashcards` ADD COLUMN `calibratedGuesses` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `flashcards` ADD COLUMN `overconfidentErrors` INTEGER NOT NULL DEFAULT 0",
    )

    val CREATE_TABLES_AND_INDICES = listOf(
        "CREATE TABLE IF NOT EXISTS `grammar_topic_progress` (" +
            "`topicId` TEXT NOT NULL, `unitId` TEXT NOT NULL, `levelId` TEXT NOT NULL, " +
            "`lessonStageMask` INTEGER NOT NULL DEFAULT 0, `bestScorePct` INTEGER NOT NULL DEFAULT 0, " +
            "`passed` INTEGER NOT NULL DEFAULT 0, `testedOut` INTEGER NOT NULL DEFAULT 0, " +
            "`receptiveMastery` REAL NOT NULL DEFAULT 0.0, `productiveMastery` REAL NOT NULL DEFAULT 0.0, " +
            "`stabilityDays` REAL NOT NULL DEFAULT 0.0, `difficulty` REAL NOT NULL DEFAULT 5.0, " +
            "`repetitions` INTEGER NOT NULL DEFAULT 0, `lapses` INTEGER NOT NULL DEFAULT 0, " +
            "`lastReviewedAtMs` INTEGER, `nextReviewAtMs` INTEGER NOT NULL DEFAULT 0, " +
            "`weakTargetsJson` TEXT NOT NULL DEFAULT '[]', `updatedAtMs` INTEGER NOT NULL DEFAULT 0, " +
            "PRIMARY KEY(`topicId`))",
        "CREATE INDEX IF NOT EXISTS `index_grammar_topic_progress_unitId` ON `grammar_topic_progress` (`unitId`)",
        "CREATE INDEX IF NOT EXISTS `index_grammar_topic_progress_levelId` ON `grammar_topic_progress` (`levelId`)",
        "CREATE INDEX IF NOT EXISTS `index_grammar_topic_progress_nextReviewAtMs` ON `grammar_topic_progress` (`nextReviewAtMs`)",
        "CREATE TABLE IF NOT EXISTS `grammar_test_attempts` (" +
            "`id` TEXT NOT NULL, `scope` TEXT NOT NULL, `targetId` TEXT NOT NULL, " +
            "`scorePct` INTEGER NOT NULL, `correctCount` INTEGER NOT NULL, `totalCount` INTEGER NOT NULL, " +
            "`passed` INTEGER NOT NULL, `missedTargetsJson` TEXT NOT NULL DEFAULT '[]', " +
            "`createdAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_grammar_test_attempts_targetId` ON `grammar_test_attempts` (`targetId`)",
        "CREATE INDEX IF NOT EXISTS `index_grammar_test_attempts_createdAtMs` ON `grammar_test_attempts` (`createdAtMs`)",
        "CREATE TABLE IF NOT EXISTS `error_events` (" +
            "`id` TEXT NOT NULL, `category` TEXT NOT NULL, `source` TEXT NOT NULL, " +
            "`itemId` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `expectedText` TEXT NOT NULL, " +
            "`actualText` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_error_events_category` ON `error_events` (`category`)",
        "CREATE INDEX IF NOT EXISTS `index_error_events_createdAtMs` ON `error_events` (`createdAtMs`)",
        "CREATE TABLE IF NOT EXISTS `reader_documents` (" +
            "`id` TEXT NOT NULL, `title` TEXT NOT NULL, `format` TEXT NOT NULL, " +
            "`bodyText` TEXT NOT NULL, `scrollOffset` INTEGER NOT NULL DEFAULT 0, " +
            "`totalTokens` INTEGER NOT NULL DEFAULT 0, `knownTokens` INTEGER NOT NULL DEFAULT 0, " +
            "`updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_reader_documents_updatedAtMs` ON `reader_documents` (`updatedAtMs`)",
        "CREATE TABLE IF NOT EXISTS `media_lesson_progress` (" +
            "`lessonId` TEXT NOT NULL, `seriesId` TEXT NOT NULL, `lastPositionMs` INTEGER NOT NULL DEFAULT 0, " +
            "`blindListenDone` INTEGER NOT NULL DEFAULT 0, `comprehensionScorePct` INTEGER NOT NULL DEFAULT 0, " +
            "`completed` INTEGER NOT NULL DEFAULT 0, `downloadedBytes` INTEGER NOT NULL DEFAULT 0, " +
            "`updatedAtMs` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`lessonId`))",
        "CREATE INDEX IF NOT EXISTS `index_media_lesson_progress_updatedAtMs` ON `media_lesson_progress` (`updatedAtMs`)",
    )
}

internal object UserDatabaseV8Schema {
    val CREATE_TABLES_AND_INDICES = listOf(
        "CREATE TABLE IF NOT EXISTS `chunk_cards` (" +
            "`id` TEXT NOT NULL, `phrase` TEXT NOT NULL, `normalizedKey` TEXT NOT NULL, " +
            "`baseEntryId` INTEGER, `contextSentence` TEXT NOT NULL DEFAULT '', " +
            "`translationL1` TEXT NOT NULL DEFAULT '', `sourceType` TEXT NOT NULL DEFAULT 'graded_reader', " +
            "`sourceId` TEXT NOT NULL DEFAULT '', `vocabState` TEXT NOT NULL DEFAULT 'LEARNING', " +
            "`stabilityDays` REAL NOT NULL DEFAULT 0.0, `difficulty` REAL NOT NULL DEFAULT 5.0, " +
            "`dueEpochMs` INTEGER NOT NULL DEFAULT 0, `reps` INTEGER NOT NULL DEFAULT 0, " +
            "`lapses` INTEGER NOT NULL DEFAULT 0, `lastReviewEpochMs` INTEGER, " +
            "`createdAtMs` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_chunk_cards_normalizedKey` ON `chunk_cards` (`normalizedKey`)",
        "CREATE INDEX IF NOT EXISTS `index_chunk_cards_dueEpochMs` ON `chunk_cards` (`dueEpochMs`)",
        "CREATE TABLE IF NOT EXISTS `graded_story_progress` (" +
            "`storyId` TEXT NOT NULL, `completed` INTEGER NOT NULL DEFAULT 0, " +
            "`comprehensionScore` INTEGER NOT NULL DEFAULT 0, `lastReadEpochMs` INTEGER NOT NULL DEFAULT 0, " +
            "`audioDownloaded` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`storyId`))",
        "CREATE INDEX IF NOT EXISTS `index_graded_story_progress_lastReadEpochMs` ON `graded_story_progress` (`lastReadEpochMs`)",
    )
}

@Database(
    entities = [
        FavoriteEntity::class,
        HistoryEntity::class,
        FlashcardEntity::class,
        DailyStatsEntity::class,
        WeeklyChallengeEntity::class,
        LeaderboardPeerEntity::class,
        CoinLedgerEntity::class,
        WeeklyHabitEntity::class,
        GrammarTopicProgressEntity::class,
        GrammarTestAttemptEntity::class,
        ErrorEventEntity::class,
        ReaderDocumentEntity::class,
        MediaLessonProgressEntity::class,
        ChunkCardEntity::class,
        GradedStoryProgressEntity::class,
        QualifiedLearnerIncarnationEntity::class,
        QualifiedFavoriteOperationEntity::class,
        QualifiedFavoriteStateEntity::class,
        QualifiedBackupInboxEntity::class,
    ],
    version = 9,
    exportSchema = true,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun favorites(): FavoritesDao
    abstract fun history(): HistoryDao
    abstract fun flashcards(): FlashcardsDao
    abstract fun dailyStats(): DailyStatsDao
    abstract fun weeklyChallenges(): WeeklyChallengeDao
    abstract fun leaderboardPeers(): LeaderboardPeerDao
    abstract fun coinLedger(): CoinLedgerDao
    abstract fun weeklyHabit(): WeeklyHabitDao
    abstract fun grammarTopicProgress(): GrammarTopicProgressDao
    abstract fun grammarTestAttempts(): GrammarTestAttemptDao
    abstract fun errorEvents(): ErrorEventDao
    abstract fun readerDocuments(): ReaderDocumentDao
    abstract fun mediaLessonProgress(): MediaLessonProgressDao
    abstract fun chunkCards(): ChunkCardDao
    abstract fun gradedStoryProgress(): GradedStoryProgressDao
    abstract fun qualifiedFavorites(): QualifiedFavoriteDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `flashcards` (
                        `entryId` INTEGER NOT NULL,
                        `lang` TEXT NOT NULL,
                        `headword` TEXT NOT NULL,
                        `preview` TEXT NOT NULL,
                        `repetitions` INTEGER NOT NULL,
                        `intervalDays` INTEGER NOT NULL,
                        `easeFactor` REAL NOT NULL,
                        `nextReviewAt` INTEGER NOT NULL,
                        PRIMARY KEY(`entryId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_flashcards_nextReviewAt` ON `flashcards` (`nextReviewAt`)")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `masteryStage` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `stabilityDays` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `lapses` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `lastReviewedAt` INTEGER")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `isKnownSkipped` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_stats` (
                        `dateKey` TEXT NOT NULL,
                        `wordsReviewed` INTEGER NOT NULL,
                        `wordsLearned` INTEGER NOT NULL,
                        `xpEarned` INTEGER NOT NULL,
                        `roundsCompleted` INTEGER NOT NULL,
                        PRIMARY KEY(`dateKey`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `daily_stats` ADD COLUMN `studySeconds` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `daily_stats` ADD COLUMN `correctReviews` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Weekly Challenges v1 (spec §7): adds the two new tables only, no existing table is altered.
         * Statement text is shared with the plain JVM migration test through [WeeklyChallengeSchema].
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(WeeklyChallengeSchema.CREATE_WEEKLY_CHALLENGES)
                db.execSQL(WeeklyChallengeSchema.CREATE_LEADERBOARD_PEERS)
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `history` ADD COLUMN `lookupCount` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `difficulty` REAL NOT NULL DEFAULT 5.0")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `vocabState` TEXT NOT NULL DEFAULT 'LEARNING'")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `recognitionReps` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `productionReps` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `contextReps` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `listeningReps` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `flashcards` ADD COLUMN `isSuspended` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `coin_ledger` (" +
                        "`id` TEXT NOT NULL, `amount` INTEGER NOT NULL, `kind` TEXT NOT NULL, " +
                        "`reason` TEXT NOT NULL, `status` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
                        "`synced` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_coin_ledger_createdAtMs` ON `coin_ledger` (`createdAtMs`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `weekly_habit_state` (" +
                        "`weekKey` TEXT NOT NULL, `goalDays` INTEGER NOT NULL, " +
                        "`completedDays` INTEGER NOT NULL, `pausedRestUsed` INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(`weekKey`))",
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                UserDatabaseV7Schema.ALTER_FLASHCARDS.forEach(db::execSQL)
                UserDatabaseV7Schema.CREATE_TABLES_AND_INDICES.forEach(db::execSQL)
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                UserDatabaseV8Schema.CREATE_TABLES_AND_INDICES.forEach(db::execSQL)
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                UserDatabaseV9QualifiedSchema.CREATE_TABLES_AND_INDICES.forEach(db::execSQL)
            }
        }

        fun dbFileName(profileId: String): String {
            if (profileId == "default" || profileId.isBlank()) return "user.db"
            val safe = profileId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            return "learning_$safe.db"
        }

        fun create(context: Context, profileId: String = "default"): UserDatabase =
            Room.databaseBuilder(context, UserDatabase::class.java, dbFileName(profileId))
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                )
                .build()

        fun deleteForProfile(context: Context, profileId: String) {
            if (profileId != "default" && profileId.isNotBlank()) {
                context.deleteDatabase(dbFileName(profileId))
            }
        }
    }
}
