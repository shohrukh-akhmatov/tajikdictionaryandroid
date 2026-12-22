package com.shohlabs.langlearn.data.user

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.system.Os
import android.system.OsConstants
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.QualifiedStoreRegistryObservation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Closeable
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FreshQualifiedBindingReaderTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    private class Fixture(val root: File, app: File) : Closeable {
        val registrationRoot = File(root, "registration").also { check(it.mkdir()) }
        val legacy = File(root, "old-database")
        val old = File(legacy, UserDatabase.dbFileName("default"))
        val pending = File(registrationRoot, "qualified-registration.pending")
        val committed = File(registrationRoot, "qualified-registration.binding")
        val config = FreshQualifiedPrivateConfiguration(app, registrationRoot, legacy, old,
            listOf(File(root, "raw-settings"), File(root, "backup")))
        val intent = FreshLocalQualifiedIntent(UUID.randomUUID().toString(), UUID.randomUUID().toString(), 42L, ProfileKind.ADULT)
        val frame = FreshQualifiedPristineFrame(Any(), intent, config, emptyPreferences(), mapOf("fixture" to emptyMap()))
        val reserved: File get() = File(registrationRoot, "qualified-new-" + intent.incarnationUuid)
        val database: File get() = File(reserved, UserDatabase.dbFileName(intent.profileId))

        override fun close() {
            fun remove(f: File) {
                if (runCatching { OsConstants.S_ISDIR(Os.lstat(f.path).st_mode) }.getOrDefault(false)) {
                    f.listFiles()?.forEach(::remove)
                }
                f.delete()
            }
            remove(root)
        }
    }

    private fun fixture(): Fixture {
        val root = File(context.cacheDir, "fresh-binding-reader-fixture-" + UUID.randomUUID()).canonicalFile
        check(root.mkdir())
        return Fixture(root, File(context.applicationInfo.dataDir).canonicalFile)
    }

    // Test-only simulated publication from an actual successful fresh result.
    // No production adapter infers publication from the marker files.
    private suspend fun produce(f: Fixture): PublishedFreshBindingExpectation {
        val result = FreshQualifiedStoreRegistration().create(context, f.frame, FreshQualifiedPristineSource { f.frame })
        val binding = (result as FreshQualifiedRegistrationResult.Committed).binding
        return PublishedFreshBindingExpectation(
            QualifiedFavoriteReadScope(binding.registration.profileId, binding.registration.profileCreatedAtMs,
                binding.registration.incarnationUuid),
            binding.databasePath, binding.databaseDevice, binding.databaseInode, binding.pendingRecordPath,
            binding.committedRecordPath, binding.pendingSha256, binding.committedSha256,
        )
    }

    @Test fun actualProducerMarkersReadOnlyWithIndependentExpectedReceipt() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val expectation = produce(f)
                val beforePending = f.pending.readBytes()
                val beforeCommit = f.committed.readBytes()
                val decoded = requireNotNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, expectation))
                assertEquals(expectation.scope.incarnationUuid, decoded.pending.incarnationUuid)
                assertEquals(expectation.databaseInode, decoded.databaseInode)
                assertNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, null))
                assertNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config,
                    expectation.copy(committedSha256 = "0".repeat(64))))
                assertArrayEquals(beforePending, f.pending.readBytes())
                assertArrayEquals(beforeCommit, f.committed.readBytes())
                // A valid-looking old marker with altered exact bytes is not
                // blessed by rereading and recomputing the expected receipt.
                f.committed.writeBytes(beforeCommit + byteArrayOf(0))
                assertNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, expectation))
                assertArrayEquals(beforeCommit + byteArrayOf(0), f.committed.readBytes())
            }
        }
    }

    @Test fun noFollowMarkerAndFreshPathAliasesOrCompetingLegacyStoreDenied() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val expectation = produce(f)
                val original = f.committed.readBytes()
                val displaced = File(f.root, "displaced-marker")
                assertTrue(f.committed.renameTo(displaced))
                Os.symlink(displaced.path, f.committed.path)
                assertNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, expectation))
                assertTrue(OsConstants.S_ISLNK(Os.lstat(f.committed.path).st_mode))
                assertArrayEquals(original, displaced.readBytes())
                assertTrue(f.committed.delete())
                assertTrue(displaced.renameTo(f.committed))
                assertNotNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, expectation))
                assertTrue(f.legacy.mkdir())
                val oldBytes = byteArrayOf(6, 7, 8)
                f.old.writeBytes(oldBytes)
                assertNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, expectation))
                assertArrayEquals(oldBytes, f.old.readBytes())
                assertTrue(f.old.delete())
                assertNotNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, expectation))
                val sidecar = File(f.database.path + "-wal")
                Os.symlink(File(f.root, "absent-sidecar").path, sidecar.path)
                assertNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, expectation))
                assertTrue(OsConstants.S_ISLNK(Os.lstat(sidecar.path).st_mode))
                assertTrue(sidecar.delete())
                val moved = File(f.root, "original-fresh-db")
                assertTrue(f.database.renameTo(moved))
                f.database.writeBytes(oldBytes)
                assertNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, expectation))
                assertArrayEquals(oldBytes, f.database.readBytes())
            }
        }
    }

    @Test fun actualUnknownProducerMayLeaveMarkersButNoPublishedAuthority() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val result = FreshQualifiedStoreRegistration().create(context, f.frame, FreshQualifiedPristineSource {
                    if (f.committed.isFile && !f.legacy.exists()) {
                        check(f.legacy.mkdir())
                        f.old.writeText("late conflicting legacy")
                    }
                    f.frame
                })
                assertEquals(FreshQualifiedRegistrationResult.PendingOrUnknownHold, result)
                assertTrue(f.pending.isFile)
                assertTrue(f.committed.isFile)
                val before = f.committed.readBytes()
                assertNull(FreshQualifiedBindingReader.inspectPublishedFiles(context, f.config, null))
                assertArrayEquals(before, f.committed.readBytes())
                assertEquals("late conflicting legacy", f.old.readText())
            }
        }
    }

    private class Mounted(
        val settings: SettingsRepository,
        val user: UserDataRepository,
        val database: UserDatabase,
        val origin: DictionaryStudyOrigin,
        val registry: QualifiedStoreRegistryObservation,
        val receipt: LearnOwnerReceipt,
        val mount: ExistingConfiguredQualifiedMount,
    ) : Closeable {
        override fun close() = database.close()

        /** Genuine existing mounted reader verifies the persisted scope. Fresh
         * synthetic DB only; never infer owner proof from the marker itself. */
        suspend fun readOwner(expected: PublishedFreshBindingExpectation): FreshMountedQualifiedOwnerProof? {
            var proof: FreshMountedQualifiedOwnerProof? = null
            val success = user.readQualifiedLearningSnapshots(
                receipt, origin, registry.presentation, expected.scope, isCurrentRenderedRoute = { true },
            ) { snapshot ->
                proof = FreshMountedQualifiedOwnerProof(receipt, registry, snapshot.scope)
            }
            return proof.takeIf { success }
        }
    }

    private suspend fun mounted(f: Fixture, expected: PublishedFreshBindingExpectation): Mounted {
        val store = MemoryStore()
        val profile = LearnerProfile.defaultProfile().copy(createdAtMs = expected.scope.profileCreatedAtMs)
        // Synthetic independent publication. Production real Settings publication
        // and pre-open registered routing deliberately remain unimplemented.
        store.edit {
            it[stringPreferencesKey("profiles_json")] = FavoritesBackup.encodeProfileList(listOf(profile))
            it[stringPreferencesKey("active_profile_id")] = profile.id
        }
        val settings = SettingsRepository(store)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        settings.setMode(DictionaryMode.TJ_EN)
        settings.refreshPracticePresentation()
        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        val registry = requireNotNull(settings.readQualifiedStoreRegistry(origin.owner))
        val database = Room.databaseBuilder(context, UserDatabase::class.java, f.database.path)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build()
        try {
            // Explicit already-open SYNTHETIC new fixture. Consumer never opens it.
            assertEquals(expected.scope.incarnationUuid,
                database.qualifiedFavorites().registrations().single().incarnationUuid)
            val user = UserDataRepository(database, initialSettings = settings) {
                error("must not lazily create a peer store")
            }
            user.switchProfile(profile.id) // activate the already registered default DB, no new factory
            val receipt = requireNotNull(user.captureLearnOwnerReceipt(origin.owner))
            val mount = ExistingConfiguredQualifiedMount(database, database.openHelper.databaseName!!, f.reserved)
            return Mounted(settings, user, database, origin, registry, receipt, mount)
        } catch (failure: Throwable) {
            database.close()
            throw failure
        }
    }

    @Test fun actualMountedOwnerProofRequiredAndMarkerRereadAfterCallback() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val expected = produce(f)
                mounted(f, expected).use { m ->
                    suspend fun inspect(source: FreshMountedQualifiedOwnerProofSource) =
                        FreshQualifiedBindingReader.inspectForCurrentOwner(context, m.user, m.settings, m.registry,
                            m.receipt, f.config, m.mount, expected, source)
                    assertNull(inspect(FreshMountedQualifiedOwnerProofSource { null }))
                    val result = requireNotNull(inspect(FreshMountedQualifiedOwnerProofSource { m.readOwner(expected) }))
                    assertEquals(expected.scope.incarnationUuid, result.historical.incarnationUuid)
                    assertEquals(expected.databasePath, result.historical.canonicalDatabasePath)
                    val old = f.committed.readBytes()
                    var calls = 0
                    assertNull(inspect(FreshMountedQualifiedOwnerProofSource {
                        calls++
                        val verified = m.readOwner(expected)
                        f.committed.writeBytes(old + byteArrayOf(0))
                        verified
                    }))
                    assertEquals(1, calls)
                    assertArrayEquals(old + byteArrayOf(0), f.committed.readBytes())
                    assertTrue(m.database.isOpen)
                }
            }
        }
    }

    @Test fun finalMetadataLateRawRegistryEditOrAttachmentAbaNeverReturnsBinding() = runBlocking {
        withContext(Dispatchers.IO) {
            for (attachmentAba in listOf(false, true)) {
                fixture().use { f ->
                    val expected = produce(f)
                    mounted(f, expected).use { m ->
                        val beforePending = f.pending.readBytes()
                        val beforeCommit = f.committed.readBytes()
                        var infoReads = 0
                        var ownerReads = 0
                        var changed = false
                        // inspectFiles uses actual applicationInfo twice per
                        // marker/path observation. Inject only at the second
                        // observation, AFTER an actual successful owner read.
                        val late = object : ContextWrapper(context) {
                            override fun getApplicationInfo(): ApplicationInfo {
                                infoReads++
                                if (infoReads == 3) {
                                    changed = true
                                    runBlocking {
                                        if (attachmentAba) {
                                            // Same open DB and same final Settings
                                            // instance, but old attachment retired.
                                            m.user.attachSettings(SettingsRepository(MemoryStore()))
                                            m.user.attachSettings(m.settings)
                                        } else {
                                            // Non-role edit preserves owner epoch
                                            // and presentation but changes raw registry.
                                            m.settings.updateProfile(m.receipt.profileId, "Late display edit", "", "",
                                                m.registry.owner.kind)
                                        }
                                    }
                                }
                                return super.getApplicationInfo()
                            }
                        }
                        val result = FreshQualifiedBindingReader.inspectForCurrentOwner(
                            late, m.user, m.settings, m.registry, m.receipt, f.config, m.mount, expected,
                            FreshMountedQualifiedOwnerProofSource {
                                ownerReads++
                                requireNotNull(m.readOwner(expected))
                            },
                        )
                        assertTrue(changed)
                        assertEquals(1, ownerReads)
                        assertTrue(infoReads >= 3)
                        assertTrue(m.database.isOpen)
                        assertTrue(m.settings.practicePresentation.value === m.registry.presentation)
                        if (attachmentAba) {
                            assertEquals(m.registry, m.settings.readQualifiedStoreRegistry(m.registry.owner))
                        } else {
                            val latest = requireNotNull(m.settings.readQualifiedStoreRegistry(m.registry.owner))
                            assertTrue(latest != m.registry)
                        }
                        assertNull(result)
                        assertArrayEquals(beforePending, f.pending.readBytes())
                        assertArrayEquals(beforeCommit, f.committed.readBytes())
                    }
                }
            }
        }
    }

    @Test fun actualMountedStaleModeAfterPersistedOwnerReadCannotReturnBinding() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val expected = produce(f)
                mounted(f, expected).use { m ->
                    val beforePending = f.pending.readBytes()
                    val beforeCommit = f.committed.readBytes()
                    val result = FreshQualifiedBindingReader.inspectForCurrentOwner(context, m.user, m.settings, m.registry,
                        m.receipt, f.config, m.mount, expected, FreshMountedQualifiedOwnerProofSource {
                            val verified = m.readOwner(expected)
                            m.settings.setStudyMode(DictionaryMode.TJ_RU)
                            verified
                        })
                    assertNull(result)
                    assertArrayEquals(beforePending, f.pending.readBytes())
                    assertArrayEquals(beforeCommit, f.committed.readBytes())
                }
            }
        }
    }
}
