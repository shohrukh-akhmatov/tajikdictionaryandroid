package com.shohlabs.langlearn.data.user

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/**
 * New qualified-only storage. The old favorites/history/flashcards numeric keys
 * remain untouched and unresolved; this schema never retroactively binds them.
 * No production reader/writer or backup import is activated by these tables.
 */
@Entity(tableName = "qualified_learner_incarnation")
data class QualifiedLearnerIncarnationEntity(
    @PrimaryKey val slot: Int,
    val profileId: String,
    val profileCreatedAtMs: Long,
    val incarnationUuid: String,
)

@Entity(tableName = "qualified_favorite_ops", indices = [Index(value = ["learnerIncarnationUuid", "entryId"])])
data class QualifiedFavoriteOperationEntity(
    @PrimaryKey val operationId: String,
    val learnerIncarnationUuid: String,
    val parentOperationId: String?,
    val kind: String,
    val packageSha256: String,
    val entryId: Long,
    val rowFingerprint: String,
    val lang: String,
    val headword: String,
    val preview: String,
    val previewTarget: String,
    val addedAtMs: Long,
    val occurredAtMs: Long,
)

@Entity(
    tableName = "qualified_favorite_state",
    primaryKeys = ["learnerIncarnationUuid", "packageSha256", "entryId", "rowFingerprint"],
    indices = [Index(value = ["learnerIncarnationUuid", "entryId"])],
)
data class QualifiedFavoriteStateEntity(
    val learnerIncarnationUuid: String,
    val packageSha256: String,
    val entryId: Long,
    val rowFingerprint: String,
    val tipOperationId: String,
    val kind: String,
    val lang: String,
    val headword: String,
    val preview: String,
    val previewTarget: String,
    val addedAtMs: Long,
)

@Entity(
    tableName = "qualified_backup_inbox",
    primaryKeys = ["learnerIncarnationUuid", "payloadSha256", "sourceKind"],
)
data class QualifiedBackupInboxEntity(
    val learnerIncarnationUuid: String,
    val payloadSha256: String,
    val sourceKind: String,
    val byteLength: Int,
    val rawPayload: ByteArray,
    val receivedAtMs: Long,
)

/** No raw journal update/replace/deletion API except the explicit profile-clear path. */
@Dao
interface QualifiedFavoriteDao {
    @Query("SELECT * FROM qualified_learner_incarnation LIMIT 2")
    suspend fun registrations(): List<QualifiedLearnerIncarnationEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRegistration(row: QualifiedLearnerIncarnationEntity)

    @Query("SELECT * FROM qualified_favorite_ops ORDER BY operationId ASC LIMIT 4097")
    suspend fun allOperations(): List<QualifiedFavoriteOperationEntity>

    @Query("SELECT * FROM qualified_favorite_ops WHERE operationId = :operationId")
    suspend fun operation(operationId: String): QualifiedFavoriteOperationEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun appendOperation(row: QualifiedFavoriteOperationEntity)

    @Query("SELECT * FROM qualified_favorite_state ORDER BY learnerIncarnationUuid, packageSha256, entryId, rowFingerprint LIMIT 4097")
    suspend fun allStates(): List<QualifiedFavoriteStateEntity>

    @Query("""SELECT * FROM qualified_favorite_state
        WHERE learnerIncarnationUuid = :owner AND packageSha256 = :packageSha256
        AND entryId = :entryId AND rowFingerprint = :rowFingerprint""")
    suspend fun state(owner: String, packageSha256: String, entryId: Long, rowFingerprint: String): QualifiedFavoriteStateEntity?

    @Upsert
    suspend fun putState(row: QualifiedFavoriteStateEntity)

    @Query("SELECT COUNT(*) FROM qualified_backup_inbox")
    suspend fun inboxCount(): Int

    @Query("""SELECT * FROM qualified_backup_inbox WHERE learnerIncarnationUuid = :owner
        AND payloadSha256 = :digest AND sourceKind = :kind""")
    suspend fun inbox(owner: String, digest: String, kind: String): QualifiedBackupInboxEntity?

    // Reserved for a separately reviewed actual opaque-import receipt/transaction,
    // not an authorization for a present file picker or legacy restore.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun appendInbox(row: QualifiedBackupInboxEntity)

    @Query("DELETE FROM qualified_backup_inbox")
    suspend fun clearInboxForExplicitProfileDeletion()

    @Query("DELETE FROM qualified_favorite_state")
    suspend fun clearStatesForExplicitProfileDeletion()

    @Query("DELETE FROM qualified_favorite_ops")
    suspend fun clearOperationsForExplicitProfileDeletion()

    @Query("DELETE FROM qualified_learner_incarnation")
    suspend fun clearRegistrationForExplicitProfileDeletion()
}

/**
 * Sole additive v8→9 migration for qualified favorites and opaque inbox.
 * No ALTER/backfill/delete/replace of any legacy row, no UUID during migration.
 * An unexpected preexisting table is an error, not hidden by IF NOT EXISTS.
 */
internal object UserDatabaseV9QualifiedSchema {
    val CREATE_TABLES_AND_INDICES = listOf(
        """
        CREATE TABLE qualified_learner_incarnation (
            slot INTEGER NOT NULL, profileId TEXT NOT NULL,
            profileCreatedAtMs INTEGER NOT NULL, incarnationUuid TEXT NOT NULL,
            PRIMARY KEY(slot)
        )
        """.trimIndent(),
        """
        CREATE TABLE qualified_favorite_ops (
            operationId TEXT NOT NULL, learnerIncarnationUuid TEXT NOT NULL, parentOperationId TEXT,
            kind TEXT NOT NULL, packageSha256 TEXT NOT NULL, entryId INTEGER NOT NULL,
            rowFingerprint TEXT NOT NULL, lang TEXT NOT NULL, headword TEXT NOT NULL,
            preview TEXT NOT NULL, previewTarget TEXT NOT NULL, addedAtMs INTEGER NOT NULL,
            occurredAtMs INTEGER NOT NULL, PRIMARY KEY(operationId)
        )
        """.trimIndent(),
        "CREATE INDEX index_qualified_favorite_ops_learnerIncarnationUuid_entryId ON qualified_favorite_ops (learnerIncarnationUuid, entryId)",
        """
        CREATE TABLE qualified_favorite_state (
            learnerIncarnationUuid TEXT NOT NULL, packageSha256 TEXT NOT NULL, entryId INTEGER NOT NULL,
            rowFingerprint TEXT NOT NULL, tipOperationId TEXT NOT NULL, kind TEXT NOT NULL,
            lang TEXT NOT NULL, headword TEXT NOT NULL, preview TEXT NOT NULL,
            previewTarget TEXT NOT NULL, addedAtMs INTEGER NOT NULL,
            PRIMARY KEY(learnerIncarnationUuid, packageSha256, entryId, rowFingerprint)
        )
        """.trimIndent(),
        "CREATE INDEX index_qualified_favorite_state_learnerIncarnationUuid_entryId ON qualified_favorite_state (learnerIncarnationUuid, entryId)",
        """
        CREATE TABLE qualified_backup_inbox (
            learnerIncarnationUuid TEXT NOT NULL, payloadSha256 TEXT NOT NULL, sourceKind TEXT NOT NULL,
            byteLength INTEGER NOT NULL, rawPayload BLOB NOT NULL, receivedAtMs INTEGER NOT NULL,
            PRIMARY KEY(learnerIncarnationUuid, payloadSha256, sourceKind)
        )
        """.trimIndent(),
    )
}
