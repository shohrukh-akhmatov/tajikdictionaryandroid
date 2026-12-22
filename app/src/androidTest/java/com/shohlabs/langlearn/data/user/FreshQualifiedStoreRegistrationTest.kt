package com.shohlabs.langlearn.data.user

import android.content.Context
import android.system.Os
import android.system.OsConstants
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shohlabs.langlearn.domain.model.ProfileKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID
import java.util.Locale
import java.security.MessageDigest

/** Synthetic, exclusive fresh test directories only; no real installed migration. */
@RunWith(AndroidJUnit4::class)
class FreshQualifiedStoreRegistrationTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class Fixture(val root: File, val appPrivateRoot: File) : Closeable {
        val registrationRoot = File(root, "registration").also { check(it.mkdir()) }
        val legacy = File(root, "old-databases")
        val old = File(legacy, UserDatabase.dbFileName("default"))
        val raw = File(root, "raw-settings")
        val backup = File(root, "backup")
        val pending = File(registrationRoot, "qualified-registration.pending")
        val committed = File(registrationRoot, "qualified-registration.binding")
        val config = FreshQualifiedPrivateConfiguration(appPrivateRoot, registrationRoot, legacy, old, listOf(raw, backup))

        fun intent(creation: Long = 42L, kind: ProfileKind = ProfileKind.ADULT) =
            FreshLocalQualifiedIntent(UUID.randomUUID().toString(), UUID.randomUUID().toString(), creation, kind)
        fun frame(intent: FreshLocalQualifiedIntent) =
            FreshQualifiedPristineFrame(Any(), intent, config, emptyPreferences(), mapOf("synthetic" to emptyMap()))
        fun allocated(intent: FreshLocalQualifiedIntent) = File(registrationRoot, "qualified-new-" + intent.incarnationUuid)
        fun database(intent: FreshLocalQualifiedIntent) = File(allocated(intent), UserDatabase.dbFileName(intent.profileId))

        override fun close() {
            // Do not recursively follow even a synthetic symlink.
            fun remove(path: File) {
                val isDirectory = runCatching { OsConstants.S_ISDIR(Os.lstat(path.path).st_mode) }.getOrDefault(false)
                if (isDirectory) path.listFiles()?.forEach(::remove)
                path.delete()
            }
            remove(root)
        }
    }

    private fun fixture(): Fixture {
        val root = File(context.cacheDir, "fresh-qualified-fixture-" + UUID.randomUUID()).canonicalFile
        check(root.mkdir())
        return Fixture(root, File(context.applicationInfo.dataDir).canonicalFile)
    }

    private suspend fun create(
        f: Fixture,
        intent: FreshLocalQualifiedIntent,
        producer: FreshQualifiedStoreRegistration = FreshQualifiedStoreRegistration(),
    ): FreshQualifiedRegistrationResult {
        val frame = f.frame(intent)
        return producer.create(context, frame, FreshQualifiedPristineSource { frame })
    }

    @Test fun missingOrNonemptyOrOutOfDomainPristineProofNeverAllocates() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val intent = f.intent()
                val valid = f.frame(intent)
                val producer = FreshQualifiedStoreRegistration()
                assertEquals(FreshQualifiedRegistrationResult.Denied,
                    producer.create(context, null, FreshQualifiedPristineSource { valid }))
                val raw = FreshQualifiedPristineFrame(Any(), intent, f.config,
                    preferencesOf(stringPreferencesKey("profiles_json") to "[]"),
                    mapOf("synthetic" to emptyMap()))
                assertEquals(FreshQualifiedRegistrationResult.Denied,
                    producer.create(context, raw, FreshQualifiedPristineSource { raw }))
                val other = FreshQualifiedPristineFrame(Any(), f.intent(), f.config, emptyPreferences(),
                    mapOf("synthetic" to mapOf("restore" to true)))
                assertEquals(FreshQualifiedRegistrationResult.Denied,
                    producer.create(context, other, FreshQualifiedPristineSource { other }))
                assertEquals(FreshQualifiedRegistrationResult.Denied, create(f, f.intent(Long.MAX_VALUE)))
                assertEquals(FreshQualifiedRegistrationResult.Denied, create(f, f.intent(0L)))
                for (count in listOf(0, 65)) {
                    val oversized = FreshQualifiedPristineFrame(Any(), f.intent(),
                        f.config.copy(knownRawAndBackupDirectories = (1..count).map { File(f.root, "legacy-$it") }),
                        emptyPreferences(), mapOf("synthetic" to emptyMap()))
                    assertEquals(FreshQualifiedRegistrationResult.Denied,
                        producer.create(context, oversized, FreshQualifiedPristineSource { oversized }))
                }
                val wrongRoot = FreshQualifiedPristineFrame(Any(), f.intent(),
                    f.config.copy(appPrivateRoot = f.root), emptyPreferences(), mapOf("synthetic" to emptyMap()))
                assertEquals(FreshQualifiedRegistrationResult.Denied,
                    producer.create(context, wrongRoot, FreshQualifiedPristineSource { wrongRoot }))
                assertTrue(f.registrationRoot.list()!!.isEmpty())
                assertFalse(f.legacy.exists())
                assertFalse(f.raw.exists())
                assertFalse(f.backup.exists())
            }
        }
    }

    @Test fun existingOrOrphanLegacyRowsSidecarsAndUnknownRootsNeverTouched() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                assertTrue(f.legacy.mkdir())
                val original = byteArrayOf(1, 2, 3, 4)
                f.old.writeBytes(original)
                assertEquals(FreshQualifiedRegistrationResult.Denied, create(f, f.intent()))
                assertArrayEquals(original, f.old.readBytes())
                assertTrue(f.old.delete())
                val orphan = File(f.old.path + "-wal")
                orphan.writeBytes(original)
                assertEquals(FreshQualifiedRegistrationResult.Denied, create(f, f.intent()))
                assertArrayEquals(original, orphan.readBytes())
                assertTrue(orphan.delete())
                assertTrue(f.backup.mkdir())
                val unresolved = File(f.backup, "old-raw-backup")
                unresolved.writeBytes(original)
                assertEquals(FreshQualifiedRegistrationResult.Denied, create(f, f.intent()))
                assertArrayEquals(original, unresolved.readBytes())
                assertTrue(unresolved.delete())
                assertTrue(f.backup.delete())
                Os.symlink(File(f.root, "missing-raw").path, f.raw.path)
                assertEquals(FreshQualifiedRegistrationResult.Denied, create(f, f.intent()))
                assertTrue(OsConstants.S_ISLNK(Os.lstat(f.raw.path).st_mode))
                assertTrue(f.registrationRoot.list()!!.isEmpty())
            }
        }
    }

    @Test fun existingPartialPendingOrReservedOrphanNeverRemintedOrCleaned() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val intent = f.intent()
                val original = byteArrayOf(6, 5, 4)
                f.pending.writeBytes(original) // synthetic interrupted initial record
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, create(f, intent))
                assertArrayEquals(original, f.pending.readBytes())
                assertFalse(f.allocated(intent).exists())
                assertFalse(f.committed.exists())
            }
            fixture().use { f ->
                val intent = f.intent()
                val orphan = f.allocated(intent)
                assertTrue(orphan.mkdir())
                val original = File(orphan, "orphan-data").also { it.writeText("preserve this") }
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, create(f, intent))
                assertEquals("preserve this", original.readText())
                assertFalse(f.pending.exists())
                assertFalse(f.committed.exists())
            }
        }
    }

    @Test fun arbitraryPreexistingRegistrationRootFilesAndDirectoriesHoldWithoutReadingOrReminting() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val intent = f.intent()
                // Non-qualified names are NOT assumed unrelated or safe.
                val unknownBackup = File(f.registrationRoot, "old-backup.json")
                val original = byteArrayOf(0, 7, 6, 5)
                unknownBackup.writeBytes(original)
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, create(f, intent))
                assertArrayEquals(original, unknownBackup.readBytes())
                assertEquals(setOf(unknownBackup.name), f.registrationRoot.list()!!.toSet())
                assertFalse(f.pending.exists())
                assertFalse(f.allocated(intent).exists())
                assertFalse(f.committed.exists())
            }
            fixture().use { f ->
                val intent = f.intent()
                val unknownDirectory = File(f.registrationRoot, "old-profile")
                assertTrue(unknownDirectory.mkdir())
                val raw = File(unknownDirectory, "unknown-history")
                raw.writeText("preserve raw history")
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, create(f, intent))
                assertEquals("preserve raw history", raw.readText())
                assertEquals(setOf(unknownDirectory.name), f.registrationRoot.list()!!.toSet())
                assertFalse(f.pending.exists())
                assertFalse(f.allocated(intent).exists())
                assertFalse(f.committed.exists())
            }
        }
    }

    @Test fun changedOrCancelledStartupAfterPendingLeavesExactUnknownRecordNoAllocation() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val intent = f.intent()
                val frame = f.frame(intent)
                var reads = 0
                val result = FreshQualifiedStoreRegistration().create(context, frame, FreshQualifiedPristineSource {
                    reads++
                    if (reads == 1) frame else null
                })
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, result)
                val original = f.pending.readBytes()
                assertTrue(original.isNotEmpty())
                assertFalse(f.allocated(intent).exists())
                assertFalse(f.committed.exists())
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, create(f, f.intent()))
                assertArrayEquals(original, f.pending.readBytes())
            }
            fixture().use { f ->
                val intent = f.intent()
                val frame = f.frame(intent)
                var reads = 0
                var cancelled = false
                try {
                    FreshQualifiedStoreRegistration().create(context, frame, FreshQualifiedPristineSource {
                        reads++
                        if (reads == 1) frame else throw CancellationException("synthetic pre-allocation interruption")
                    })
                } catch (_: CancellationException) { cancelled = true }
                assertTrue(cancelled)
                assertTrue(f.pending.readBytes().isNotEmpty())
                assertFalse(f.allocated(intent).exists())
                assertFalse(f.committed.exists())
            }
        }
    }

    @Test fun actualFreshRoomRegistrationCommitReadbackThenDurableBindingOnly() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val intent = f.intent(kind = ProfileKind.CHILD)
                var afterCommit = 0
                val producer = FreshQualifiedStoreRegistration {
                    afterCommit++
                    assertTrue(f.pending.readBytes().isNotEmpty())
                    assertTrue(f.database(intent).isFile)
                    assertFalse(f.committed.exists())
                }
                val result = create(f, intent, producer)
                assertTrue(result is FreshQualifiedRegistrationResult.Committed)
                val binding = (result as FreshQualifiedRegistrationResult.Committed).binding
                assertEquals(1, afterCommit)
                val owner = QualifiedLearnerIncarnationEntity(1, "default", 42L, intent.incarnationUuid)
                assertEquals(owner, binding.registration)
                assertEquals(f.database(intent).canonicalPath, binding.databasePath)
                val stat = Os.lstat(binding.databasePath)
                assertEquals(stat.st_dev, binding.databaseDevice)
                assertEquals(stat.st_ino, binding.databaseInode)
                val pending = f.pending.readBytes()
                val committed = f.committed.readBytes()
                assertEquals(sha256(pending), binding.pendingSha256)
                assertEquals(sha256(committed), binding.committedSha256)
                DataInputStream(ByteArrayInputStream(pending)).use {
                    assertEquals("jahon-android-fresh-registration-pending-v1", it.field())
                    assertEquals(intent.requestUuid, it.field())
                    assertEquals(intent.incarnationUuid, it.field())
                    assertEquals("default", it.field())
                    assertEquals(42L, it.readLong())
                    assertEquals(ProfileKind.CHILD.code, it.field())
                    assertEquals(f.appPrivateRoot.path, it.field())
                    assertEquals(f.registrationRoot.path, it.field())
                    assertEquals(f.old.path, it.field())
                    assertEquals(2, it.readInt())
                    assertEquals(f.raw.path, it.field())
                    assertEquals(f.backup.path, it.field())
                    assertEquals(f.allocated(intent).path, it.field())
                    assertEquals(f.database(intent).path, it.field())
                    assertEquals(-1, it.read())
                }
                DataInputStream(ByteArrayInputStream(committed)).use {
                    assertEquals("jahon-android-fresh-registration-binding-v1", it.field())
                    val embedded = ByteArray(it.readInt())
                    it.readFully(embedded)
                    assertArrayEquals(pending, embedded)
                    assertEquals(binding.databaseDevice, it.readLong())
                    assertEquals(binding.databaseInode, it.readLong())
                    assertEquals(9, it.readInt())
                    assertEquals(-1, it.read())
                }
                verifyOnlyOwner(f.database(intent), owner)
                assertFalse(f.legacy.exists())
                assertFalse(f.raw.exists())
                assertFalse(f.backup.exists())
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, create(f, f.intent()))
                assertArrayEquals(pending, f.pending.readBytes())
                assertArrayEquals(committed, f.committed.readBytes())
            }
        }
    }

    @Test fun actualOwnerCommittedButBeforeBindingFaultPreservesOrphanAndDeniesRetry() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val intent = f.intent()
                val producer = FreshQualifiedStoreRegistration { throw IOException("synthetic post-transaction fault") }
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, create(f, intent, producer))
                val pending = f.pending.readBytes()
                assertTrue(pending.isNotEmpty())
                assertFalse(f.committed.exists())
                assertTrue(f.database(intent).isFile)
                verifyOnlyOwner(f.database(intent), QualifiedLearnerIncarnationEntity(1, "default", 42L, intent.incarnationUuid))
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, create(f, f.intent()))
                assertFalse(f.committed.exists())
                assertArrayEquals(pending, f.pending.readBytes())
            }
        }
    }

    @Test fun lateLegacySidecarAfterPendingCallbackPreventsAllocation() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val intent = f.intent()
                val frame = f.frame(intent)
                val original = byteArrayOf(8, 7, 6)
                var faulted = false
                val result = FreshQualifiedStoreRegistration().create(context, frame, FreshQualifiedPristineSource {
                    if (!faulted && f.pending.isFile && !f.allocated(intent).exists()) {
                        faulted = true
                        assertTrue(f.legacy.mkdir())
                        File(f.old.path + "-wal").writeBytes(original)
                    }
                    frame
                })
                assertTrue(faulted)
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, result)
                assertArrayEquals(original, File(f.old.path + "-wal").readBytes())
                assertTrue(f.pending.readBytes().isNotEmpty())
                assertFalse(f.allocated(intent).exists())
                assertFalse(f.committed.exists())
            }
        }
    }

    @Test fun reservedSameDirectoryReplacementDuringPristineCallbackNeverOpensReplacement() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val intent = f.intent()
                val frame = f.frame(intent)
                val allocated = f.database(intent)
                val original = File(f.root, "original-exclusive-reservation")
                val replacement = byteArrayOf(2, 4, 6)
                var changed = false
                var commits = 0
                val producer = FreshQualifiedStoreRegistration { commits++ }
                val result = producer.create(context, frame, FreshQualifiedPristineSource {
                    if (!changed && allocated.isFile && allocated.length() == 0L) {
                        changed = true
                        assertTrue(allocated.renameTo(original))
                        allocated.writeBytes(replacement)
                    }
                    frame
                })
                assertTrue(changed)
                assertEquals(0, commits)
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, result)
                assertEquals(0L, original.length())
                assertArrayEquals(replacement, allocated.readBytes())
                assertTrue(f.pending.isFile)
                assertFalse(f.committed.exists())
            }
        }
    }

    @Test fun finalCallbackLateLegacyOrReplacementOrInPlaceChangeNeverAcknowledgesBinding() = runBlocking {
        withContext(Dispatchers.IO) {
            for (fault in 0..2) {
                fixture().use { f ->
                    val intent = f.intent()
                    val frame = f.frame(intent)
                    val allocated = f.database(intent)
                    val original = File(f.root, "original-committed-db")
                    val replacement = byteArrayOf(9, 8, 7)
                    var finalCallbacks = 0
                    var originalInode = 0L
                    var originalSize = 0L
                    val result = FreshQualifiedStoreRegistration().create(context, frame, FreshQualifiedPristineSource {
                        if (f.committed.isFile) {
                            finalCallbacks++
                            if (finalCallbacks == 1) {
                                originalInode = Os.lstat(allocated.path).st_ino
                                originalSize = allocated.length()
                                when (fault) {
                                    0 -> {
                                        assertTrue(f.legacy.mkdir())
                                        f.old.writeBytes(replacement)
                                    }
                                    1 -> {
                                        assertTrue(allocated.renameTo(original))
                                        allocated.writeBytes(replacement)
                                    }
                                    else -> RandomAccessFile(allocated, "rw").use {
                                        // Same inode, same length, changed bytes. No later
                                        // real SQLite use of this deliberately damaged fixture.
                                        val old = it.readUnsignedByte()
                                        it.seek(0L)
                                        it.write(old xor 1)
                                    }
                                }
                            }
                        }
                        frame
                    })
                    assertEquals(1, finalCallbacks)
                    assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, result)
                    val pending = f.pending.readBytes()
                    val committed = f.committed.readBytes()
                    assertTrue(pending.isNotEmpty())
                    assertTrue(committed.isNotEmpty())
                    when (fault) {
                        0 -> assertArrayEquals(replacement, f.old.readBytes())
                        1 -> {
                            assertEquals(originalInode, Os.lstat(original.path).st_ino)
                            assertEquals(originalSize, original.length())
                            assertArrayEquals(replacement, allocated.readBytes())
                        }
                        else -> {
                            assertEquals(originalInode, Os.lstat(allocated.path).st_ino)
                            assertEquals(originalSize, allocated.length())
                        }
                    }
                    assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, create(f, f.intent()))
                    assertArrayEquals(pending, f.pending.readBytes())
                    assertArrayEquals(committed, f.committed.readBytes())
                }
            }
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 255) }

    private fun DataInputStream.field(): String =
        ByteArray(readInt()).also { readFully(it) }.toString(Charsets.UTF_8)

    private suspend fun verifyOnlyOwner(file: File, expected: QualifiedLearnerIncarnationEntity) {
        // Explicitly open only the synthetic newly allocated fixture, never legacy.
        val db = Room.databaseBuilder(context, UserDatabase::class.java, file.path)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build()
        try {
            assertEquals(listOf(expected), db.qualifiedFavorites().registrations())
            val sql = db.openHelper.writableDatabase
            val tables = listOf("favorites", "history", "flashcards", "daily_stats", "weekly_challenges",
                "leaderboard_peers", "coin_ledger", "weekly_habit_state", "grammar_topic_progress",
                "grammar_test_attempts", "error_events", "reader_documents", "media_lesson_progress",
                "chunk_cards", "graded_story_progress", "qualified_favorite_ops", "qualified_favorite_state",
                "qualified_backup_inbox")
            assertEquals(18, tables.size)
            for (table in tables) sql.query("SELECT COUNT(*) FROM " + table).use {
                assertTrue(it.moveToFirst())
                assertEquals(0L, it.getLong(0))
            }
            assertEquals(listOf(expected), db.qualifiedFavorites().registrations())
            assertNotNull(sql.path)
        } finally { db.close() }
    }
}
