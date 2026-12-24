package com.shohlabs.langlearn.data.user

import android.content.Context
import android.system.Os
import android.system.OsConstants
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.FreshQualifiedStartupCandidateDisposition
import com.shohlabs.langlearn.domain.model.ProfileKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID

/** Actual synthetic producer plus actual Settings method; no live profile/DB. */
@RunWith(AndroidJUnit4::class)
class FreshQualifiedPublicationTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val candidateKey = stringPreferencesKey("fresh_qualified_publication_candidate_v1")
    private val legacyKey = stringPreferencesKey("legacy_fixture")

    private class MemoryStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        private val mutex = Mutex()
        var failRead: Throwable? = null
        override val data: Flow<Preferences> = flow {
            failRead?.let { throw it }
            emitAll(state)
        }
        var beforeTransform: ((Preferences) -> Preferences)? = null
        var afterCommit: (() -> Unit)? = null
        var replaceAfterCommit: ((Preferences) -> Preferences)? = null
        var failAfterCommit: Throwable? = null
        var editCalls = 0
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock {
                editCalls++
                beforeTransform?.let { state.value = it(state.value) }
                val committed = transform(state.value)
                state.value = committed
                afterCommit?.invoke()
                replaceAfterCommit?.let { state.value = it(committed) }
                failAfterCommit?.let { throw it }
                committed
            }
    }

    private class Fixture(
        val root: File,
        val config: FreshQualifiedPrivateConfiguration,
        val store: MemoryStore,
        val settings: SettingsRepository,
        val visit: FreshQualifiedPublicationVisit,
        val frame: FreshQualifiedPristineFrame,
        val producer: FreshQualifiedStoreRegistration,
        val binding: FreshCommittedQualifiedStoreBinding,
    ) : Closeable {
        val pending: File get() = File(binding.pendingRecordPath)
        val committed: File get() = File(binding.committedRecordPath)

        override fun close() {
            fun remove(file: File) {
                if (runCatching { OsConstants.S_ISDIR(Os.lstat(file.path).st_mode) }.getOrDefault(false)) {
                    file.listFiles()?.forEach(::remove)
                }
                file.delete()
            }
            remove(root)
        }
    }

    private suspend fun prepare(withOrigin: Boolean = true): Fixture {
        val root = File(context.cacheDir, "fresh-publication-fixture-" + UUID.randomUUID()).canonicalFile
        check(root.mkdir())
        val registration = File(root, "registration").also { check(it.mkdir()) }
        val legacy = File(root, "legacy-database")
        val config = FreshQualifiedPrivateConfiguration(File(context.applicationInfo.dataDir).canonicalFile,
            registration, legacy, File(legacy, UserDatabase.dbFileName("default")),
            listOf(File(root, "raw-settings"), File(root, "backup")))
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        val visit = FreshQualifiedPublicationVisit()
        val intent = FreshLocalQualifiedIntent(UUID.randomUUID().toString(), UUID.randomUUID().toString(), 42L, ProfileKind.ADULT)
        val origin = if (withOrigin) requireNotNull(settings.captureFreshQualifiedPublicationOrigin(visit, intent)) else null
        val frame = FreshQualifiedPristineFrame(visit, intent, config, emptyPreferences(),
            mapOf("synthetic-domain" to emptyMap()), origin)
        val producer = FreshQualifiedStoreRegistration()
        val result = producer.create(context, frame, FreshQualifiedPristineSource { frame })
        val binding = (result as FreshQualifiedRegistrationResult.Committed).binding
        return Fixture(root, config, store, settings, visit, frame, producer, binding)
    }

    private suspend fun publish(
        f: Fixture,
        source: FreshQualifiedPristineSource = FreshQualifiedPristineSource { f.frame },
    ): FreshQualifiedPublicationOutcome =
        f.settings.publishFreshQualifiedCandidate(context, f.producer, f.binding, f.frame, source)

    @Test fun actualSuccessfulResultStoresExactlyOneCandidateAndCannotReplay() = runBlocking {
        withContext(Dispatchers.IO) {
            prepare().use { f ->
                val pending = f.pending.readBytes()
                val committed = f.committed.readBytes()
                assertTrue(f.store.data.first().asMap().isEmpty())
                val result = publish(f) as FreshQualifiedPublicationOutcome.CandidateStored
                val raw = requireNotNull(f.store.data.first()[candidateKey])
                assertEquals(mapOf(kotlin.Pair(candidateKey, raw)), f.store.data.first().asMap())
                assertEquals(result.record, FreshQualifiedPublicationCodec.decode(raw))
                assertEquals(f.binding.registration.incarnationUuid, result.record.incarnationUuid)
                assertEquals(f.frame.intent.requestUuid, result.record.requestUuid)
                assertEquals(f.binding.pendingSha256, result.record.pendingSha256)
                assertEquals(f.binding.committedSha256, result.record.committedSha256)
                assertEquals(f.binding.databasePath, result.record.databasePath)
                assertEquals(1, f.store.editCalls)
                assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                assertEquals(1, f.store.editCalls)
                assertEquals(raw, f.store.data.first()[candidateKey])
                assertArrayEquals(pending, f.pending.readBytes())
                assertArrayEquals(committed, f.committed.readBytes())
                // No profile, active ID, mode, epoch, or legacy metadata was
                // written; even a candidate record does not activate startup.
                assertNull(f.store.data.first()[stringPreferencesKey("profiles_json")])
                assertNull(f.store.data.first()[stringPreferencesKey("active_profile_id")])
            }
        }
    }

    @Test fun forgedTwinOriginalFrameOrWrongSettingsConsumeSuccessAndNeverWrite() = runBlocking {
        withContext(Dispatchers.IO) {
            for (fault in 0..2) {
                prepare().use { f ->
                    val binding = f.binding
                    val twin = FreshCommittedQualifiedStoreBinding(binding.registration, binding.databasePath,
                        binding.databaseDevice, binding.databaseInode, binding.pendingRecordPath,
                        binding.committedRecordPath, binding.pendingSha256, binding.committedSha256)
                    val twinFrame = FreshQualifiedPristineFrame(f.visit, f.frame.intent, f.config, emptyPreferences(),
                        mapOf("synthetic-domain" to emptyMap()), f.frame.publicationOrigin)
                    val otherStore = MemoryStore()
                    val other = SettingsRepository(otherStore)
                    val result = when (fault) {
                        0 -> f.settings.publishFreshQualifiedCandidate(context, f.producer, twin, f.frame,
                            FreshQualifiedPristineSource { f.frame })
                        1 -> f.settings.publishFreshQualifiedCandidate(context, f.producer, binding, twinFrame,
                            FreshQualifiedPristineSource { twinFrame })
                        else -> other.publishFreshQualifiedCandidate(context, f.producer, binding, f.frame,
                            FreshQualifiedPristineSource { f.frame })
                    }
                    assertEquals(FreshQualifiedPublicationOutcome.Denied, result)
                    assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                    assertTrue(f.store.data.first().asMap().isEmpty())
                    assertTrue(otherStore.data.first().asMap().isEmpty())
                    assertEquals(0, f.store.editCalls)
                    assertEquals(0, otherStore.editCalls)
                }
            }
        }
    }

    @Test fun originalWitnessRequiredBeforeProducerAndRevokedVisitCannotRemint() = runBlocking {
        withContext(Dispatchers.IO) {
            prepare(withOrigin = false).use { f ->
                assertNull(f.settings.captureFreshQualifiedPublicationOrigin(f.visit, f.frame.intent))
                assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                assertTrue(f.store.data.first().asMap().isEmpty())
                assertEquals(0, f.store.editCalls)
            }
            prepare().use { f ->
                f.visit.revoke()
                assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                assertTrue(f.store.data.first().asMap().isEmpty())
                assertEquals(0, f.store.editCalls)
            }
            val existing = MemoryStore(preferencesOf(legacyKey to "untouched"))
            val settings = SettingsRepository(existing)
            val intent = FreshLocalQualifiedIntent(UUID.randomUUID().toString(), UUID.randomUUID().toString(), 42L, ProfileKind.ADULT)
            assertNull(settings.captureFreshQualifiedPublicationOrigin(FreshQualifiedPublicationVisit(), intent))
            assertEquals("untouched", existing.data.first()[legacyKey])
            assertEquals(0, existing.editCalls)
        }
    }

    @Test fun lateMarkerMutationAfterRawCallbackDeniesWithoutRepairOrPreferenceEdit() = runBlocking {
        withContext(Dispatchers.IO) {
            prepare().use { f ->
                val original = f.committed.readBytes()
                val changed = original + byteArrayOf(1)
                var callbacks = 0
                val result = publish(f, FreshQualifiedPristineSource {
                    callbacks++
                    if (callbacks == 2) f.committed.writeBytes(changed)
                    f.frame
                })
                assertEquals(2, callbacks)
                assertEquals(FreshQualifiedPublicationOutcome.Denied, result)
                assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                assertEquals(0, f.store.editCalls)
                assertTrue(f.store.data.first().asMap().isEmpty())
                assertArrayEquals(changed, f.committed.readBytes())
            }
            prepare().use { f ->
                val backup = f.config.knownRawAndBackupDirectories.last()
                val raw = File(backup, "unknown-backup")
                val preserved = byteArrayOf(2, 4, 6)
                var callbacks = 0
                val result = publish(f, FreshQualifiedPristineSource {
                    callbacks++
                    if (callbacks == 2) {
                        assertTrue(backup.mkdir())
                        raw.writeBytes(preserved)
                    }
                    f.frame
                })
                assertEquals(2, callbacks)
                assertEquals(FreshQualifiedPublicationOutcome.Denied, result)
                assertEquals(0, f.store.editCalls)
                assertTrue(f.store.data.first().asMap().isEmpty())
                assertArrayEquals(preserved, raw.readBytes())
            }
        }
    }

    @Test fun sameInodeClosedImageChangedBeforeOrDuringPublicationDeniesZeroEdits() = runBlocking {
        withContext(Dispatchers.IO) {
            for (late in listOf(false, true)) {
                prepare().use { f ->
                    val database = File(f.binding.databasePath)
                    val before = database.readBytes()
                    val inode = Os.lstat(database.path).st_ino
                    val changed = before.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
                    fun mutateSameInode() {
                        RandomAccessFile(database, "rw").use {
                            it.seek(0L)
                            it.writeByte(changed[0].toInt())
                        }
                    }
                    if (!late) mutateSameInode()
                    val beforePending = f.pending.readBytes()
                    val beforeBinding = f.committed.readBytes()
                    var callbacks = 0
                    val result = publish(f, FreshQualifiedPristineSource {
                        callbacks++
                        if (late && callbacks == 2) mutateSameInode()
                        f.frame
                    })
                    assertEquals(FreshQualifiedPublicationOutcome.Denied, result)
                    assertEquals(if (late) 2 else 0, callbacks)
                    assertEquals(inode, Os.lstat(database.path).st_ino)
                    assertEquals(before.size.toLong(), database.length())
                    assertArrayEquals(changed, database.readBytes())
                    assertArrayEquals(beforePending, f.pending.readBytes())
                    assertArrayEquals(beforeBinding, f.committed.readBytes())
                    assertEquals(0, f.store.editCalls)
                    assertTrue(f.store.data.first().asMap().isEmpty())
                    assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                    assertEquals(0, f.store.editCalls)
                }
            }
        }
    }

    @Test fun newWalOrNewOrReplacedZeroJournalDuringCallbackDeniesWithoutCleanup() = runBlocking {
        withContext(Dispatchers.IO) {
            for (wal in listOf(true, false)) {
                prepare().use { f ->
                    val database = File(f.binding.databasePath)
                    val sidecar = File(database.path + if (wal) "-wal" else "-journal")
                    val displaced = File(f.root, "original-journal")
                    val originalNode = if (sidecar.exists()) Os.lstat(sidecar.path).st_ino else null
                    val injected = if (wal) byteArrayOf(3, 2, 1) else byteArrayOf()
                    var callbacks = 0
                    val result = publish(f, FreshQualifiedPristineSource {
                        callbacks++
                        if (callbacks == 2) {
                            if (sidecar.exists()) {
                                assertFalse(wal) // producer cannot leave WAL
                                assertEquals(0L, sidecar.length())
                                assertTrue(sidecar.renameTo(displaced))
                            }
                            sidecar.writeBytes(injected)
                        }
                        f.frame
                    })
                    assertEquals(2, callbacks)
                    assertEquals(FreshQualifiedPublicationOutcome.Denied, result)
                    assertEquals(0, f.store.editCalls)
                    assertTrue(f.store.data.first().asMap().isEmpty())
                    assertTrue(sidecar.isFile)
                    assertArrayEquals(injected, sidecar.readBytes())
                    if (originalNode != null) {
                        assertEquals(originalNode, Os.lstat(displaced.path).st_ino)
                        assertEquals(0L, displaced.length())
                        assertTrue(Os.lstat(sidecar.path).st_ino != originalNode)
                    }
                    assertTrue(f.pending.isFile)
                    assertTrue(f.committed.isFile)
                    assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                    assertEquals(0, f.store.editCalls)
                }
            }
        }
    }

    @Test fun rawNonemptyDomainOrCandidateAppearingInsideActualEditPreservedNoOverwrite() = runBlocking {
        withContext(Dispatchers.IO) {
            for (key in listOf(legacyKey, candidateKey)) {
                prepare().use { f ->
                    f.store.beforeTransform = { preferencesOf(key to "existing-raw-value") }
                    val result = publish(f)
                    assertEquals(FreshQualifiedPublicationOutcome.Denied, result)
                    assertEquals(mapOf(kotlin.Pair(key, "existing-raw-value")), f.store.data.first().asMap())
                    assertEquals(1, f.store.editCalls)
                    assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                    assertEquals(1, f.store.editCalls)
                }
            }
        }
    }

    @Test fun lostCommitAcknowledgementOrCancellationPreservesCandidateWithoutRetry() = runBlocking {
        withContext(Dispatchers.IO) {
            for (cancel in listOf(false, true)) {
                prepare().use { f ->
                    f.store.failAfterCommit = if (cancel) CancellationException("synthetic lost ACK")
                    else IOException("synthetic lost ACK")
                    var cancelled = false
                    if (cancel) {
                        try { publish(f) } catch (_: CancellationException) { cancelled = true }
                        assertTrue(cancelled)
                    } else {
                        assertEquals(FreshQualifiedPublicationOutcome.Unconfirmed, publish(f))
                    }
                    val raw = requireNotNull(f.store.data.first()[candidateKey])
                    assertEquals(mapOf(kotlin.Pair(candidateKey, raw)), f.store.data.first().asMap())
                    assertTrue(FreshQualifiedPublicationCodec.decode(raw) != null)
                    f.store.failAfterCommit = null
                    assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                    assertEquals(1, f.store.editCalls)
                    assertEquals(raw, f.store.data.first()[candidateKey])
                }
            }
        }
    }

    @Test fun freshReadbackDiffersFromCommitResultNoFalseAcknowledgementOrOverwrite() = runBlocking {
        withContext(Dispatchers.IO) {
            prepare().use { f ->
                f.store.replaceAfterCommit = { preferencesOf(candidateKey to "unexpected-existing-bytes") }
                assertEquals(FreshQualifiedPublicationOutcome.Unconfirmed, publish(f))
                assertEquals(mapOf(kotlin.Pair(candidateKey, "unexpected-existing-bytes")), f.store.data.first().asMap())
                f.store.replaceAfterCommit = null
                assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                assertEquals(1, f.store.editCalls)
                assertEquals("unexpected-existing-bytes", f.store.data.first()[candidateKey])
            }
        }
    }

    @Test fun preOpenAbsentMalformedForeignOrRestorePendingAreReadOnlyDispositions() = runBlocking {
        withContext(Dispatchers.IO) {
            val absent = MemoryStore()
            val settings = SettingsRepository(absent)
            assertEquals(FreshQualifiedStartupCandidateDisposition.Absent, settings.inspectFreshQualifiedStartupCandidate())
            assertEquals(0, absent.editCalls)
            assertTrue(absent.data.first().asMap().isEmpty())

            // Legacy keys without candidate only mean candidate absent, not
            // permission for legacy routing or a fresh allocation.
            val legacy = MemoryStore(preferencesOf(legacyKey to "old-byte-preserve"))
            assertEquals(FreshQualifiedStartupCandidateDisposition.Absent,
                SettingsRepository(legacy).inspectFreshQualifiedStartupCandidate())
            assertEquals("old-byte-preserve", legacy.data.first()[legacyKey])
            assertEquals(0, legacy.editCalls)

            for (raw in listOf(
                preferencesOf(candidateKey to "malformed"),
                preferencesOf(intPreferencesKey(candidateKey.name) to 7),
                preferencesOf(booleanPreferencesKey("english_practice_owned_v2_restore_pending") to true),
            )) {
                val store = MemoryStore(raw)
                val repository = SettingsRepository(store)
                assertEquals(FreshQualifiedStartupCandidateDisposition.Hold, repository.inspectFreshQualifiedStartupCandidate())
                assertEquals(raw.asMap(), store.data.first().asMap())
                assertEquals(0, store.editCalls)
            }
            absent.failRead = IOException("synthetic raw read failure")
            assertEquals(FreshQualifiedStartupCandidateDisposition.Hold, settings.inspectFreshQualifiedStartupCandidate())
            absent.failRead = null
            assertTrue(absent.data.first().asMap().isEmpty())
            assertEquals(0, absent.editCalls)
        }
    }

    @Test fun actualRetainedCandidateClassifiedOnlyOnceAndRawBytesNeverWritten() = runBlocking {
        withContext(Dispatchers.IO) {
            prepare().use { f ->
                val actual = publish(f) as FreshQualifiedPublicationOutcome.CandidateStored
                val raw = f.store.data.first().asMap()
                assertEquals(FreshQualifiedStartupCandidateDisposition.RetainedExact(actual.record),
                    f.settings.inspectFreshQualifiedStartupCandidate(actual))
                assertEquals(FreshQualifiedStartupCandidateDisposition.Hold,
                    f.settings.inspectFreshQualifiedStartupCandidate(actual))
                assertEquals(raw, f.store.data.first().asMap())
                assertEquals(1, f.store.editCalls)
            }
        }
    }

    @Test fun forgedForeignOrMissingReceiptConsumesLocalAttemptWithoutOverwrite() = runBlocking {
        withContext(Dispatchers.IO) {
            for (foreign in listOf(false, true)) {
                prepare().use { f ->
                    val actual = publish(f) as FreshQualifiedPublicationOutcome.CandidateStored
                    val raw = f.store.data.first().asMap()
                    val twin = FreshQualifiedPublicationOutcome.CandidateStored(actual.record)
                    val supplied = if (foreign) twin else null
                    assertEquals(FreshQualifiedStartupCandidateDisposition.Hold,
                        f.settings.inspectFreshQualifiedStartupCandidate(supplied))
                    assertEquals(FreshQualifiedStartupCandidateDisposition.Hold,
                        f.settings.inspectFreshQualifiedStartupCandidate(actual))
                    // A fresh Settings instance with exactly the same persisted
                    // candidate bytes cannot recreate the lost local receipt.
                    val restarted = SettingsRepository(f.store)
                    assertEquals(FreshQualifiedStartupCandidateDisposition.Hold,
                        restarted.inspectFreshQualifiedStartupCandidate(actual))
                    assertEquals(raw, f.store.data.first().asMap())
                    assertEquals(1, f.store.editCalls)
                }
            }
        }
    }

    @Test fun lateExtraRawKeyExpiredVisitOrReadFailureHoldAndRetireActualReceipt() = runBlocking {
        withContext(Dispatchers.IO) {
            for (fault in 0..2) {
                prepare().use { f ->
                    val actual = publish(f) as FreshQualifiedPublicationOutcome.CandidateStored
                    if (fault == 0) f.store.edit { it[legacyKey] = "late-old-byte" }
                    if (fault == 1) f.visit.revoke()
                    val raw = f.store.data.first().asMap()
                    val edits = f.store.editCalls
                    if (fault == 2) f.store.failRead = IOException("synthetic candidate read failure")
                    assertEquals(FreshQualifiedStartupCandidateDisposition.Hold,
                        f.settings.inspectFreshQualifiedStartupCandidate(actual))
                    f.store.failRead = null
                    assertEquals(FreshQualifiedStartupCandidateDisposition.Hold,
                        f.settings.inspectFreshQualifiedStartupCandidate(actual))
                    assertEquals(raw, f.store.data.first().asMap())
                    assertEquals(edits, f.store.editCalls)
                }
            }
        }
    }

    @Test fun unconfirmedPersistedCandidateCannotBecomeExactFromCanonicalBytes() = runBlocking {
        withContext(Dispatchers.IO) {
            prepare().use { f ->
                f.store.failAfterCommit = IOException("synthetic candidate commit ACK lost")
                assertEquals(FreshQualifiedPublicationOutcome.Unconfirmed, publish(f))
                f.store.failAfterCommit = null
                val raw = f.store.data.first().asMap()
                val encoded = requireNotNull(f.store.data.first()[candidateKey])
                val decoded = requireNotNull(FreshQualifiedPublicationCodec.decode(encoded))
                val manufactured = FreshQualifiedPublicationOutcome.CandidateStored(decoded)
                assertEquals(FreshQualifiedStartupCandidateDisposition.Hold,
                    f.settings.inspectFreshQualifiedStartupCandidate(manufactured))
                assertEquals(raw, f.store.data.first().asMap())
                assertEquals(1, f.store.editCalls)
            }
        }
    }

    @Test fun visitRevokedAfterActualEditNoFalseSuccessOrDeletion() = runBlocking {
        withContext(Dispatchers.IO) {
            prepare().use { f ->
                f.store.afterCommit = { f.visit.revoke() }
                assertEquals(FreshQualifiedPublicationOutcome.Unconfirmed, publish(f))
                val raw = requireNotNull(f.store.data.first()[candidateKey])
                assertEquals(mapOf(kotlin.Pair(candidateKey, raw)), f.store.data.first().asMap())
                assertFalse(f.visit.isActive())
                assertEquals(FreshQualifiedPublicationOutcome.Denied, publish(f))
                assertEquals(1, f.store.editCalls)
                assertEquals(raw, f.store.data.first()[candidateKey])
            }
        }
    }
}
