package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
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

@Dao
interface FavoritesDao {
    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites")
    suspend fun getAll(): List<FavoriteEntity>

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

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY viewedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history")
    suspend fun getAll(): List<HistoryEntity>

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
    }
}

@Dao
interface FlashcardsDao {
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
    @Query("SELECT * FROM coin_ledger ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<CoinLedgerEntity>>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM coin_ledger WHERE status != 'reversed' AND status != 'rejected'")
    fun observeBalance(): Flow<Int>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM coin_ledger WHERE status != 'reversed' AND status != 'rejected'")
    suspend fun getBalance(): Int

    @Query("SELECT COALESCE(SUM(amount), 0) FROM coin_ledger WHERE amount > 0 AND createdAtMs >= :sinceMs AND kind LIKE 'earn_%'")
    suspend fun earnedSince(sinceMs: Long): Int

    @Query("SELECT * FROM coin_ledger WHERE id = :id")
    suspend fun get(id: String): CoinLedgerEntity?

    @Query("SELECT * FROM coin_ledger WHERE synced = 0 ORDER BY createdAtMs ASC")
    suspend fun getUnsynced(): List<CoinLedgerEntity>

    @Query("UPDATE coin_ledger SET status = :status, synced = 1 WHERE id = :id")
    suspend fun markSyncResult(id: String, status: String)

    @Upsert
    suspend fun upsert(item: CoinLedgerEntity)

    @Query("DELETE FROM coin_ledger")
    suspend fun clearAll()
}

@Dao
interface WeeklyHabitDao {
    @Query("SELECT * FROM weekly_habit_state ORDER BY weekKey DESC")
    fun observeAll(): Flow<List<WeeklyHabitEntity>>

    @Query("SELECT * FROM weekly_habit_state WHERE weekKey = :weekKey")
    suspend fun get(weekKey: String): WeeklyHabitEntity?

    @Upsert
    suspend fun upsert(item: WeeklyHabitEntity)

    @Query("DELETE FROM weekly_habit_state")
    suspend fun clearAll()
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
    ],
    version = 6,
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

        fun dbFileName(profileId: String): String {
            if (profileId == "default" || profileId.isBlank()) return "user.db"
            val safe = profileId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            return "learning_$safe.db"
        }

        fun create(context: Context, profileId: String = "default"): UserDatabase =
            Room.databaseBuilder(context, UserDatabase::class.java, dbFileName(profileId))
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()

        fun deleteForProfile(context: Context, profileId: String) {
            if (profileId != "default" && profileId.isNotBlank()) {
                context.deleteDatabase(dbFileName(profileId))
            }
        }
    }
}
