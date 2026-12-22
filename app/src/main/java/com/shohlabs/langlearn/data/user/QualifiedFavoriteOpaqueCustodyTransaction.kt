package com.shohlabs.langlearn.data.user

import android.database.Cursor
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Inactive, opaque file custody only. The future mounted adapter must supply
 * the existing accepted registration from a trusted capture receipt, never
 * infer it from a file or a freshly selected owner. The caller must hold the
 * existing exact UserData writeMutex and current Settings owner fence through
 * the transaction and committed readback, but must not already hold a Room
 * transaction (including the existing owned word-game transaction helper).
 * No production caller is added here.
 */
internal object QualifiedFavoriteOpaqueCustodyTransaction {
    // Finite local custody, not an import quota. Original files remain external
    // and untouched on all outcomes. No eviction, pruning, or replacement.
    const val MAX_FILES = 16
    const val MAX_TOTAL_BYTES = 20_000_000L
    private const val CHUNK_BYTES = 65_536
    private const val MAX_SAFE_INTEGER = 9_007_199_254_740_991L
    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val digestPattern = Regex("[0-9a-f]{64}")
    private const val LEGACY_ARRAY = "legacy_list"
    private const val LEGACY_ABSENT = "legacy_single_unversioned"
    private const val LEGACY_V1 = "legacy_v1"
    private const val LEGACY_V2 = "legacy_v2"
    private const val QUALIFIED = "qualified_v3_unresolved"
    private val sourceKinds = setOf(LEGACY_ARRAY, LEGACY_ABSENT, LEGACY_V1, LEGACY_V2, QUALIFIED)

    internal sealed interface Outcome {
        data object Denied : Outcome
        data object Unknown : Outcome
        // A local custody acknowledgement, never a completed import or restore.
        data class Custodied(val digest: String, val sourceKind: String, val byteLength: Int) : Outcome
    }

    internal class Capture private constructor(
        internal val database: UserDatabase,
        internal val registration: QualifiedLearnerIncarnationEntity,
        internal val digest: String,
        internal val sourceKind: String,
        private val original: ByteArray,
        internal val receivedAtMs: Long,
    ) {
        private enum class State { OPEN, QUEUED, ADMITTED, RETIRED }
        private var state = State.OPEN

        @Synchronized internal fun consume(): Boolean {
            if (state != State.OPEN) return false
            state = State.QUEUED
            return true
        }

        @Synchronized internal fun admit(): Boolean {
            if (state != State.QUEUED) return false
            state = State.ADMITTED
            return true
        }

        @Synchronized fun revoke() { state = State.RETIRED }

        // No acknowledgement of an admitted transaction after the captured
        // visit was retired. A commit can still have happened on the old store.
        @Synchronized internal fun finish(): Boolean {
            val current = state == State.ADMITTED
            state = State.RETIRED
            return current
        }

        internal fun bytes(): ByteArray = original.copyOf()

        companion object {
            internal fun create(
                database: UserDatabase,
                registered: Boolean,
                registration: QualifiedLearnerIncarnationEntity,
                raw: ByteArray,
                expectedDigest: String,
                receivedAtMs: Long,
            ): Capture? {
                if (!registered || !validRegistration(registration) ||
                    raw.isEmpty() || raw.size > QualifiedFavoriteBackup.MAX_BYTES ||
                    !digestPattern.matches(expectedDigest) || receivedAtMs !in 1L..MAX_SAFE_INTEGER
                ) return null
                val original = raw.copyOf()
                if (sha256(original) != expectedDigest) return null
                val preflight = try { FavoritesBackup.preflightMigration(original) }
                    catch (_: IllegalArgumentException) { return null }
                val kind = when (preflight) {
                    is FavoritesBackup.MigrationPreflight.LegacyOpaque -> when (preflight.kind) {
                        FavoritesBackup.MigrationPreflight.LegacyKind.FAVORITES_ARRAY -> LEGACY_ARRAY
                        FavoritesBackup.MigrationPreflight.LegacyKind.SINGLE_V1_V2 -> when (preflight.version) {
                            FavoritesBackup.MigrationPreflight.LegacyVersion.ABSENT -> LEGACY_ABSENT
                            FavoritesBackup.MigrationPreflight.LegacyVersion.V1 -> LEGACY_V1
                            FavoritesBackup.MigrationPreflight.LegacyVersion.V2 -> LEGACY_V2
                            FavoritesBackup.MigrationPreflight.LegacyVersion.BARE_ARRAY -> return null
                        }
                        // Multiprofile input cannot establish one learner's custody.
                        FavoritesBackup.MigrationPreflight.LegacyKind.PROFILES_V1 -> return null
                    }
                    is FavoritesBackup.MigrationPreflight.QualifiedV3 -> {
                        if (preflight.envelope.learnerIncarnation != registration.incarnationUuid) return null
                        QUALIFIED
                    }
                }
                return Capture(database, registration, expectedDigest, kind, original, receivedAtMs)
            }
        }
    }

    private fun validRegistration(row: QualifiedLearnerIncarnationEntity): Boolean =
        row.slot == 1 && row.profileId.isNotBlank() && row.profileCreatedAtMs in 1L..MAX_SAFE_INTEGER &&
            uuid.matches(row.incarnationUuid)

    private fun sha256(raw: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(raw)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private data class Slot(val owner: String, val digest: String, val kind: String,
                            val length: Int, val receivedAtMs: Long)

    // Read bounded metadata only, not every opaque payload. The exact captured
    // Room database supplies the transaction connection; no independent reopen.
    private fun slots(database: UserDatabase, owner: String): List<Slot>? {
        val rows = mutableListOf<Slot>()
        var total = 0L
        val digests = mutableSetOf<String>()
        database.query(SimpleSQLiteQuery(
            """SELECT learnerIncarnationUuid, payloadSha256, sourceKind, byteLength,
                      length(rawPayload), receivedAtMs, typeof(rawPayload)
               FROM qualified_backup_inbox LIMIT ?""",
            arrayOf(MAX_FILES + 1),
        )).use { cursor ->
            while (cursor.moveToNext()) {
                if (rows.size == MAX_FILES ||
                    (0..2).any { cursor.getType(it) != Cursor.FIELD_TYPE_STRING } ||
                    (3..5).any { cursor.getType(it) != Cursor.FIELD_TYPE_INTEGER } ||
                    cursor.getType(6) != Cursor.FIELD_TYPE_STRING || cursor.getString(6) != "blob"
                ) return null
                val storedOwner = cursor.getString(0)
                val digest = cursor.getString(1)
                val kind = cursor.getString(2)
                val length = cursor.getLong(3)
                val actualLength = cursor.getLong(4)
                val stamp = cursor.getLong(5)
                if (storedOwner != owner || !digestPattern.matches(digest) || !digests.add(digest) ||
                    kind !in sourceKinds || length !in 1L..QualifiedFavoriteBackup.MAX_BYTES.toLong() ||
                    actualLength != length || stamp !in 1L..MAX_SAFE_INTEGER
                ) return null
                total += length
                if (total > MAX_TOTAL_BYTES) return null
                rows += Slot(storedOwner, digest, kind, length.toInt(), stamp)
            }
        }
        return rows
    }

    // A full 5MB BLOB need not fit Android CursorWindow. Exact bounded chunks
    // avoid unrelated file reads and verify every byte of this selected slot.
    private suspend fun exactPayload(database: UserDatabase, slot: Slot, expected: ByteArray): Boolean {
        if (slot.length != expected.size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        var offset = 0
        while (offset < expected.size) {
            currentCoroutineContext().ensureActive()
            val count = minOf(CHUNK_BYTES, expected.size - offset)
            val bytes = database.query(SimpleSQLiteQuery(
                """SELECT substr(rawPayload, ?, ?) FROM qualified_backup_inbox
                   WHERE learnerIncarnationUuid = ? AND payloadSha256 = ? AND sourceKind = ?""",
                arrayOf<Any>(offset + 1, count, slot.owner, slot.digest, slot.kind),
            )).use { cursor ->
                if (!cursor.moveToFirst() || cursor.getType(0) != Cursor.FIELD_TYPE_BLOB) return false
                val chunk = cursor.getBlob(0)
                if (chunk.size != count || cursor.moveToNext()) return false
                chunk
            }
            for (i in bytes.indices) if (bytes[i] != expected[offset + i]) return false
            digest.update(bytes)
            offset += count
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } == slot.digest
    }

    /**
     * Consume only this capture, never a newer owner/file. The future mounted
     * adapter must independently re-admit its exact owner receipt before entry
     * and before publishing the returned local custody acknowledgement.
     */
    suspend fun apply(
        database: UserDatabase,
        currentRegistration: QualifiedLearnerIncarnationEntity,
        capture: Capture,
    ): Outcome {
        if (!capture.consume()) return Outcome.Denied
        try {
            // A Room transaction is thread-affine. Check the actual caller
            // thread before moving execution, and never lazily open a store.
            val admissible = try {
                database === capture.database && currentRegistration == capture.registration &&
                    validRegistration(currentRegistration) && database.isOpen && !database.inTransaction()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (!admissible) return Outcome.Denied
            return withContext(Dispatchers.IO) {
                applyOnIo(database, currentRegistration, capture)
            }
        } finally {
            capture.revoke()
        }
    }

    private suspend fun applyOnIo(
        database: UserDatabase,
        currentRegistration: QualifiedLearnerIncarnationEntity,
        capture: Capture,
    ): Outcome {
        try {
            if (database !== capture.database || currentRegistration != capture.registration ||
                !validRegistration(currentRegistration)
            ) return Outcome.Denied
            if (!database.isOpen || database.inTransaction()) return Outcome.Denied
            // Public Room query admission also checks its inherited suspending
            // transaction context. Do not rely on thread-local SQLite alone.
            // The future adapter still must prove top-level entry; this guard's
            // inherited-context behavior requires the actual native fixture.
            try {
                database.query(SimpleSQLiteQuery("SELECT 1")).use { cursor ->
                    if (!cursor.moveToFirst() || cursor.getInt(0) != 1 || cursor.moveToNext())
                        return Outcome.Denied
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return Outcome.Denied
            }
            val raw = capture.bytes()
            val dao = database.qualifiedFavorites()
            val owner = currentRegistration.incarnationUuid
            val committed = database.withTransaction {
                if (dao.registrations() != listOf(currentRegistration)) return@withTransaction null
                val existing = slots(database, owner) ?: return@withTransaction null
                val prior = existing.singleOrNull { it.digest == capture.digest }
                if (prior != null) {
                    if (prior.kind != capture.sourceKind || !exactPayload(database, prior, raw) || !capture.admit())
                        return@withTransaction null
                    return@withTransaction prior
                }
                if (existing.size >= MAX_FILES ||
                    existing.sumOf { it.length.toLong() } + raw.size > MAX_TOTAL_BYTES
                ) return@withTransaction null
                currentCoroutineContext().ensureActive()
                if (!capture.admit()) return@withTransaction null
                val slot = Slot(owner, capture.digest, capture.sourceKind, raw.size, capture.receivedAtMs)
                dao.appendInbox(QualifiedBackupInboxEntity(
                    owner, slot.digest, slot.kind, slot.length, raw, slot.receivedAtMs,
                ))
                // After mutation: throw, never return a normal denial on failure.
                check(dao.registrations() == listOf(currentRegistration))
                check(slots(database, owner)?.toSet() == (existing + slot).toSet())
                check(exactPayload(database, slot, raw))
                slot
            } ?: return Outcome.Denied
            // withTransaction returned only after Room commit. Read the exact
            // committed slot again while the adapter still holds owner/DB gates.
            if (dao.registrations() != listOf(currentRegistration) ||
                slots(database, owner)?.singleOrNull { it.digest == committed.digest } != committed ||
                !exactPayload(database, committed, raw)
            ) return Outcome.Unknown
            currentCoroutineContext().ensureActive()
            if (!capture.finish()) return Outcome.Unknown
            return Outcome.Custodied(committed.digest, committed.kind, committed.length)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Unknown commit state; do not retry this one-use capture.
            return Outcome.Unknown
        }
    }
}
