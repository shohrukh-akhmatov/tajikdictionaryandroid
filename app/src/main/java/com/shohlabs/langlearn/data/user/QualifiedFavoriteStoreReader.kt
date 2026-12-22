package com.shohlabs.langlearn.data.user

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.shohlabs.langlearn.data.user.QualifiedFavoriteBackup as Q
import kotlinx.coroutines.CancellationException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Exact persisted local scope; this reader never creates or adopts an incarnation. */
internal data class QualifiedFavoriteReadScope(
    val profileId: String,
    val profileCreatedAtMs: Long,
    val incarnationUuid: String,
)

/** Separate namespaces, not an inferred combined favorite/count/mastery or backup. */
internal data class QualifiedFavoriteReadSnapshot(
    val scope: QualifiedFavoriteReadScope,
    val legacyFavorites: List<FavoriteEntity>,
    val legacyCards: List<FlashcardEntity>,
    val qualifiedSavedTips: List<Q.Operation>,
    val hasUnresolvedInbox: Boolean,
)

/**
 * Read-only captured-store projector. The actual mounted-owner adapter must
 * pre/post admit this same DB. No UI, dictionary, Settings, migration or writer
 * access; no default registration, legacy ID resolution, or inbox payload.
 */
internal object QualifiedFavoriteStoreReader {
    const val MAX_LEGACY_ROWS = 65_536
    private const val MAX_LEGACY_TEXT_BYTES = 64L * 1024 * 1024

    private data class Budget(val rows: Long, val bytes: Long)

    // Fixed, read-only bound checks before materializing any legacy or qualified
    // rows. SQLite UTF-8 BLOB length counts bytes, not Unicode characters.
    private fun budget(database: UserDatabase, sql: String): Budget? =
        database.query(SimpleSQLiteQuery(sql)).use { cursor ->
            if (!cursor.moveToFirst() || cursor.isNull(0) || cursor.isNull(1)) return@use null
            val rows = cursor.getLong(0)
            val bytes = cursor.getLong(1)
            if (rows < 0L || bytes < 0L || cursor.moveToNext()) null else Budget(rows, bytes)
        }

    /**
     * SQLite CAST(TEXT AS BLOB) exposes stored bytes, unlike Cursor.getString
     * or Room projection which may replace malformed UTF-8. Stream each fixed
     * table projection after its row/byte budget, requiring exact storage class,
     * strict UTF-8, exact numeric type/value and multiset equality with actual
     * DAO rows (including their identity). No input may supply SQL identifiers.
     */
    private data class RawStoredRow(
        val key: Long, val fields: List<String?>, val integers: List<Long?>,
        val reals: List<Double> = emptyList(),
    )

    private fun usesUtf8(database: UserDatabase): Boolean =
        database.query(SimpleSQLiteQuery("PRAGMA encoding")).use { cursor ->
            cursor.moveToFirst() && cursor.getString(0) == "UTF-8" && !cursor.moveToNext()
        }

    private fun matchesStoredFields(
        database: UserDatabase, table: String, key: String, columns: List<String>,
        integerColumns: List<String>, realColumns: List<String>, expected: List<RawStoredRow>,
    ): Boolean {
        val remaining = expected.groupingBy { it }.eachCount().toMutableMap()
        val projection = columns.joinToString(", ") { "typeof($it), CAST($it AS BLOB)" }
        val numericProjection = (integerColumns + realColumns).joinToString(", ") { "typeof($it), $it" }
        val sql = "SELECT typeof($key), $key, $projection, $numericProjection FROM $table"
        return database.query(SimpleSQLiteQuery(sql)).use { cursor ->
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            while (cursor.moveToNext()) {
                if (cursor.getString(0) != "integer" || cursor.isNull(1)) return@use false
                val fields = ArrayList<String?>(columns.size)
                for (index in columns.indices) {
                    val type = cursor.getString(2 + index * 2)
                    val blobIndex = 3 + index * 2
                    when (type) {
                        "null" -> {
                            if (!cursor.isNull(blobIndex)) return@use false
                            fields += null
                        }
                        "text" -> {
                            if (cursor.isNull(blobIndex)) return@use false
                            // Strict decoding plus exact String equality proves
                            // the same canonical UTF-8 bytes, including NFD/NUL.
                            fields += decoder.decode(ByteBuffer.wrap(cursor.getBlob(blobIndex))).toString()
                        }
                        else -> return@use false
                    }
                }
                var offset = 2 + columns.size * 2
                val integers = ArrayList<Long?>(integerColumns.size)
                for (index in integerColumns.indices) {
                    val type = cursor.getString(offset)
                    val valueIndex = offset + 1
                    when (type) {
                        "null" -> {
                            if (!cursor.isNull(valueIndex)) return@use false
                            integers += null
                        }
                        "integer" -> {
                            if (cursor.isNull(valueIndex)) return@use false
                            // Compare raw signed 64-bit value against typed Room
                            // value widened to Long; Int overflow and Boolean 2
                            // therefore never match. Only expected nullable fields
                            // may match NULL.
                            integers += cursor.getLong(valueIndex)
                        }
                        else -> return@use false
                    }
                    offset += 2
                }
                val reals = ArrayList<Double>(realColumns.size)
                for (index in realColumns.indices) {
                    // The declared REAL affinity projects REAL values. Do not
                    // coerce malformed INTEGER/TEXT/NULL into a Double.
                    if (cursor.getString(offset) != "real" || cursor.isNull(offset + 1)) return@use false
                    val value = cursor.getDouble(offset + 1)
                    if (!value.isFinite()) return@use false
                    reals += value
                    offset += 2
                }
                val row = RawStoredRow(cursor.getLong(1), fields, integers, reals)
                val count = remaining[row] ?: return@use false
                if (count == 1) remaining.remove(row) else remaining[row] = count - 1
            }
            remaining.isEmpty()
        }
    }

    private fun inboxPresence(database: UserDatabase, incarnation: String): Boolean? =
        database.query(SimpleSQLiteQuery(
            "SELECT COUNT(*), COALESCE(SUM(CASE WHEN typeof(learnerIncarnationUuid) != 'text' OR " +
                "CAST(learnerIncarnationUuid AS BLOB) != ? THEN 1 ELSE 0 END), 0) FROM qualified_backup_inbox",
            arrayOf(incarnation.toByteArray(Charsets.UTF_8)),
        )).use { cursor ->
            if (!cursor.moveToFirst() || cursor.isNull(0) || cursor.isNull(1)) return@use null
            val total = cursor.getLong(0)
            val foreign = cursor.getLong(1)
            if (total < 0L || foreign != 0L || cursor.moveToNext()) null else total > 0L
        }

    private fun validScope(scope: QualifiedFavoriteReadScope): Boolean {
        if (scope.profileId.isBlank() || scope.profileId.indexOf('\u0000') >= 0 ||
            scope.profileCreatedAtMs <= 0L || scope.profileCreatedAtMs > 9_007_199_254_740_991L
        ) return false
        val encoded = try {
            Charsets.UTF_8.newEncoder().encode(java.nio.CharBuffer.wrap(scope.profileId))
        } catch (_: Exception) { return false }
        if (encoded.remaining() > 256) return false
        return try {
            Q.encode(Q.Envelope(scope.incarnationUuid, emptyList(), emptyList()))
            true
        } catch (_: IllegalArgumentException) { false }
    }

    /** All reads share one actual Room transaction; no Settings lock spans I/O. */
    suspend fun read(database: UserDatabase, scope: QualifiedFavoriteReadScope): QualifiedFavoriteReadSnapshot? =
        try {
            if (!validScope(scope)) null else database.withTransaction { readCaptured(database, scope) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }

    private suspend fun readCaptured(
        database: UserDatabase, scope: QualifiedFavoriteReadScope,
    ): QualifiedFavoriteReadSnapshot? {
        if (!usesUtf8(database)) return null
        val ownerBudget = budget(database, """
            SELECT COUNT(*), COALESCE(SUM(length(CAST(profileId AS BLOB)) +
                length(CAST(incarnationUuid AS BLOB))), 0)
            FROM qualified_learner_incarnation
        """.trimIndent()) ?: return null
        if (ownerBudget.rows != 1L || ownerBudget.bytes > 292L) return null
        val dao = database.qualifiedFavorites()
        val owner = dao.registrations().singleOrNull() ?: return null
        if (owner.slot != 1 || owner.profileId != scope.profileId ||
            owner.profileCreatedAtMs != scope.profileCreatedAtMs ||
            owner.incarnationUuid != scope.incarnationUuid
        ) return null
        if (!matchesStoredFields(database, "qualified_learner_incarnation", "slot",
                listOf("profileId", "incarnationUuid"), listOf("profileCreatedAtMs"), emptyList(),
                listOf(RawStoredRow(owner.slot.toLong(), listOf(owner.profileId, owner.incarnationUuid),
                    listOf(owner.profileCreatedAtMs))))) return null
        val hasInbox = inboxPresence(database, scope.incarnationUuid) ?: return null

        val operationsBudget = budget(database, """
            SELECT COUNT(*), COALESCE(SUM(length(CAST(operationId AS BLOB)) +
                length(CAST(learnerIncarnationUuid AS BLOB)) +
                COALESCE(length(CAST(parentOperationId AS BLOB)), 0) + length(CAST(kind AS BLOB)) +
                length(CAST(packageSha256 AS BLOB)) + length(CAST(rowFingerprint AS BLOB)) +
                length(CAST(lang AS BLOB)) + length(CAST(headword AS BLOB)) +
                length(CAST(preview AS BLOB)) + length(CAST(previewTarget AS BLOB))), 0)
            FROM qualified_favorite_ops
        """.trimIndent()) ?: return null
        val statesBudget = budget(database, """
            SELECT COUNT(*), COALESCE(SUM(length(CAST(tipOperationId AS BLOB)) +
                length(CAST(learnerIncarnationUuid AS BLOB)) + length(CAST(kind AS BLOB)) +
                length(CAST(packageSha256 AS BLOB)) + length(CAST(rowFingerprint AS BLOB)) +
                length(CAST(lang AS BLOB)) + length(CAST(headword AS BLOB)) +
                length(CAST(preview AS BLOB)) + length(CAST(previewTarget AS BLOB))), 0)
            FROM qualified_favorite_state
        """.trimIndent()) ?: return null
        // Per-row owner UUID is repeated in the SQL representation, unlike the
        // aggregate envelope. Allow only that framing overhead plus codec cap.
        val qualifiedByteBudget = Q.MAX_BYTES.toLong() + Q.MAX_OPERATIONS * 36L
        if (operationsBudget.rows > Q.MAX_OPERATIONS.toLong() || statesBudget.rows > Q.MAX_OPERATIONS.toLong() ||
            operationsBudget.bytes > qualifiedByteBudget || statesBudget.bytes > qualifiedByteBudget
        ) return null
        val journal = dao.allOperations()
        val states = dao.allStates()
        if (journal.size.toLong() != operationsBudget.rows || states.size.toLong() != statesBudget.rows) return null
        if (!matchesStoredFields(database, "qualified_favorite_ops", "entryId",
                listOf("operationId", "learnerIncarnationUuid", "parentOperationId", "kind", "packageSha256",
                    "rowFingerprint", "lang", "headword", "preview", "previewTarget"),
                listOf("addedAtMs", "occurredAtMs"), emptyList(),
                journal.map { RawStoredRow(it.entryId, listOf(it.operationId, it.learnerIncarnationUuid,
                    it.parentOperationId, it.kind, it.packageSha256, it.rowFingerprint, it.lang,
                    it.headword, it.preview, it.previewTarget), listOf(it.addedAtMs, it.occurredAtMs)) }) ||
            !matchesStoredFields(database, "qualified_favorite_state", "entryId",
                listOf("tipOperationId", "learnerIncarnationUuid", "kind", "packageSha256", "rowFingerprint",
                    "lang", "headword", "preview", "previewTarget"), listOf("addedAtMs"), emptyList(),
                states.map { RawStoredRow(it.entryId, listOf(it.tipOperationId, it.learnerIncarnationUuid,
                    it.kind, it.packageSha256, it.rowFingerprint, it.lang, it.headword, it.preview, it.previewTarget),
                    listOf(it.addedAtMs)) })) return null
        val saved = verifiedSavedTips(scope, journal, states) ?: return null

        val favoritesBudget = budget(database, """
            SELECT COUNT(*), COALESCE(SUM(length(CAST(lang AS BLOB)) +
                length(CAST(headword AS BLOB)) + length(CAST(preview AS BLOB))), 0)
            FROM favorites
        """.trimIndent()) ?: return null
        val cardsBudget = budget(database, """
            SELECT COUNT(*), COALESCE(SUM(length(CAST(lang AS BLOB)) +
                length(CAST(headword AS BLOB)) + length(CAST(preview AS BLOB)) +
                length(CAST(vocabState AS BLOB))), 0)
            FROM flashcards
        """.trimIndent()) ?: return null
        if (favoritesBudget.rows > MAX_LEGACY_ROWS.toLong() || cardsBudget.rows > MAX_LEGACY_ROWS.toLong() ||
            favoritesBudget.bytes > MAX_LEGACY_TEXT_BYTES ||
            cardsBudget.bytes > MAX_LEGACY_TEXT_BYTES - favoritesBudget.bytes
        ) return null
        val favorites = database.favorites().getAll()
        val cards = database.flashcards().getAll()
        if (favorites.size.toLong() != favoritesBudget.rows || cards.size.toLong() != cardsBudget.rows) return null
        if (!matchesStoredFields(database, "favorites", "entryId", listOf("lang", "headword", "preview"),
                listOf("addedAt"), emptyList(),
                favorites.map { RawStoredRow(it.entryId, listOf(it.lang, it.headword, it.preview), listOf(it.addedAt)) }) ||
            !matchesStoredFields(database, "flashcards", "entryId", listOf("lang", "headword", "preview", "vocabState"),
                listOf("repetitions", "intervalDays", "nextReviewAt", "masteryStage", "lapses", "lastReviewedAt",
                    "isKnownSkipped", "recognitionReps", "productionReps", "contextReps", "listeningReps",
                    "isSuspended", "formReps", "collocationReps", "calibratedGuesses", "overconfidentErrors"),
                listOf("easeFactor", "stabilityDays", "difficulty"),
                cards.map { RawStoredRow(it.entryId, listOf(it.lang, it.headword, it.preview, it.vocabState),
                    listOf(it.repetitions.toLong(), it.intervalDays.toLong(), it.nextReviewAt, it.masteryStage.toLong(),
                        it.lapses.toLong(), it.lastReviewedAt, if (it.isKnownSkipped) 1L else 0L,
                        it.recognitionReps.toLong(), it.productionReps.toLong(), it.contextReps.toLong(),
                        it.listeningReps.toLong(), it.isSuspended.toLong(), it.formReps.toLong(), it.collocationReps.toLong(),
                        it.calibratedGuesses.toLong(), it.overconfidentErrors.toLong()),
                    listOf(it.easeFactor, it.stabilityDays, it.difficulty)) })) return null
        // Data classes contain immutable scalar values. Copy all original fields
        // without dictionary joins, sanitization, grouping or qualification.
        return QualifiedFavoriteReadSnapshot(
            scope, favorites.map { it.copy() }.sortedBy { it.entryId },
            cards.map { it.copy() }.sortedBy { it.entryId }, saved, hasInbox,
        )
    }

    private fun verifiedSavedTips(
        scope: QualifiedFavoriteReadScope,
        rows: List<QualifiedFavoriteOperationEntity>,
        states: List<QualifiedFavoriteStateEntity>,
    ): List<Q.Operation>? {
        if (rows.any { it.learnerIncarnationUuid != scope.incarnationUuid } ||
            states.any { it.learnerIncarnationUuid != scope.incarnationUuid }
        ) return null
        fun QualifiedFavoriteOperationEntity.identity() = Q.Identity(packageSha256, entryId, rowFingerprint)
        fun QualifiedFavoriteStateEntity.identity() = Q.Identity(packageSha256, entryId, rowFingerprint)
        val byId = rows.associateBy { it.operationId }
        val groups = rows.groupBy { it.identity() }
        val byState = states.associateBy { it.identity() }
        if (byId.size != rows.size || byState.size != states.size || byState.keys != groups.keys) return null
        val operations = rows.map { row ->
            val kind = Q.Kind.entries.firstOrNull { it.wire == row.kind } ?: return null
            Q.Operation(row.operationId, row.parentOperationId, kind, row.identity(),
                Q.Snapshot(row.lang, row.headword, row.preview, row.previewTarget, row.addedAtMs),
                row.occurredAtMs)
        }
        // Common real codec checks UUIDs, UTF-8, size, cycle, exact parent
        // identity/alternation and unchanged delete snapshot. No second wire policy.
        try { Q.encode(Q.Envelope(scope.incarnationUuid, operations, emptyList())) }
        catch (_: IllegalArgumentException) { return null }
        val parents = mutableSetOf<String>()
        for (row in rows) {
            val parent = row.parentOperationId ?: continue
            if (parent !in byId || !parents.add(parent)) return null
        }
        val visibleIds = mutableSetOf<String>()
        for ((identity, chain) in groups) {
            val tip = chain.singleOrNull { it.operationId !in parents } ?: return null
            if (chain.count { it.parentOperationId == null } != 1) return null
            val expected = QualifiedFavoriteStateEntity(
                scope.incarnationUuid, identity.packageSha256, identity.entryId, identity.rowFingerprint,
                tip.operationId, tip.kind, tip.lang, tip.headword, tip.preview, tip.previewTarget, tip.addedAtMs,
            )
            if (byState[identity] != expected) return null
            if (tip.kind == Q.Kind.SAVE.wire) visibleIds += tip.operationId
        }
        return operations.filter { it.operationId in visibleIds }.sortedBy { it.operationId }
    }
}
