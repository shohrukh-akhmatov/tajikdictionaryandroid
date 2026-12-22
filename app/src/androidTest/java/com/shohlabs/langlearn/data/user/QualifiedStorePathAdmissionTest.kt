package com.shohlabs.langlearn.data.user

import android.content.Context
import android.system.Os
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.settings.QualifiedStoreRegistryObservation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Closeable
import java.io.File
import java.util.Locale
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class QualifiedStorePathAdmissionTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val incarnation = "00000000-0000-4000-8000-000000000001"

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    private class Fixture(
        val store: MemoryStore,
        val settings: SettingsRepository,
        val registry: QualifiedStoreRegistryObservation,
        val dir: File,
    ) : Closeable {
        val name = UserDatabase.dbFileName(registry.owner.learner.profileId)
        val active = File(dir, name)
        val default = File(dir, UserDatabase.dbFileName("default"))
        fun path(name: String): File = File(dir, name)
        override fun close() {
            // Test fixture only. Do not recurse through symlinks.
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
        }
    }

    private suspend fun fixture(): Fixture {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, null)
        requireNotNull(settings.addProfile("Filesystem fixture", "", "", nowMs = 42L))
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        val registry = requireNotNull(settings.readQualifiedStoreRegistry(owner))
        val dir = File(context.cacheDir, "qualified-path-fixture-" + UUID.randomUUID()).canonicalFile
        check(dir.mkdir())
        return Fixture(store, settings, registry, dir).also { it.active.writeText("synthetic only") }
    }

    private fun binding(f: Fixture): TrustedQualifiedStoreBinding {
        val stat = Os.lstat(f.active.path)
        return TrustedQualifiedStoreBinding(f.registry.owner.learner.profileId, f.registry.owner.createdAtMs,
            incarnation, f.active.canonicalPath, stat.st_dev, stat.st_ino)
    }

    private fun inspect(f: Fixture, binding: TrustedQualifiedStoreBinding, name: String = f.name) =
        QualifiedStorePathAdmission.inspectExistingPaths(f.registry, name, binding, f::path)

    @Test fun exactExistingPathAndRegisteredPeersOnlyNoFilesystemMutation() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val binding = binding(f)
                val expected = QualifiedStorePathObservation(f.active.canonicalPath, binding.device, binding.inode)
                assertEquals(expected, inspect(f, binding))
                assertFalse(f.default.exists()) // ENOENT peer not created
                f.default.writeText("different historical bytes")
                val wal = File(f.default.path + "-wal")
                wal.writeText("synthetic sidecar")
                assertEquals(expected, inspect(f, binding))
                assertEquals("synthetic only", f.active.readText())
                assertEquals("different historical bytes", f.default.readText())
                assertNull(inspect(f, binding.copy(profileCreatedAtMs = 99L)))
                assertNull(inspect(f, binding.copy(profileId = "default")))
                assertNull(inspect(f, binding.copy(incarnationUuid = "bad")))
                assertNull(inspect(f, binding.copy(inode = 0L)))
                assertNull(inspect(f, binding.copy(canonicalDatabasePath = f.default.path)))
                assertNull(inspect(f, binding, f.default.name))
                // A missing primary with a surviving sidecar is unknown, not
                // evidence of an empty or uninitialized registered learner.
                assertTrue(f.default.delete())
                assertNull(inspect(f, binding))
                assertTrue(wal.delete())
                assertEquals(expected, inspect(f, binding))
            }
        }
    }

    @Test fun uncachedSymlinkHardlinkAndSidecarAliasesFailClosed() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val binding = binding(f)
                // The peer symlink does not increment active file's hardlink count.
                Os.symlink(f.active.path, f.default.path)
                assertEquals(1L, Os.lstat(f.active.path).st_nlink)
                assertNull(inspect(f, binding))
                assertTrue(f.default.delete())
                Os.symlink(File(f.dir, "missing").path, f.default.path)
                assertNull(inspect(f, binding))
                assertTrue(f.default.delete())
                Os.link(f.active.path, f.default.path)
                assertEquals(2L, Os.lstat(f.active.path).st_nlink)
                assertNull(inspect(f, binding))
                assertTrue(f.default.delete())
                assertEquals(1L, Os.lstat(f.active.path).st_nlink)
                val sidecar = File(f.active.path + "-journal")
                Os.symlink(File(f.dir, "missing").path, sidecar.path)
                assertNull(inspect(f, binding))
                assertTrue(sidecar.delete())
                assertNotNull(inspect(f, binding))
                // Replacement is present at the same path but not the original inode.
                val moved = File(f.dir, "original-fixture")
                assertTrue(f.active.renameTo(moved))
                f.active.writeText("replacement fixture")
                assertNull(inspect(f, binding))
                assertEquals("synthetic only", moved.readText())
            }
        }
    }

    @Test fun rawRegistryCasefoldCollisionAndUnknownDirectoryAreDenied() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val key = stringPreferencesKey("profiles_json")
                val raw = requireNotNull(f.store.data.first()[key])
                val profiles = FavoritesBackup.decodeProfileList(raw)
                val owner = profiles.single { it.id == f.registry.owner.learner.profileId }
                val alias = owner.copy(id = owner.id.uppercase(Locale.ROOT))
                check(alias.id != owner.id)
                f.store.edit { it[key] = FavoritesBackup.encodeProfileList(profiles + alias) }
                val collision = requireNotNull(f.settings.readQualifiedStoreRegistry(f.registry.owner))
                val binding = binding(f)
                assertNull(QualifiedStorePathAdmission.inspectExistingPaths(collision, f.name, binding, f::path))
                f.store.edit { it[key] = raw }
                val invalidParent = File(f.dir, "not-a-directory").also { it.writeText("fixture") }
                assertNull(QualifiedStorePathAdmission.inspectExistingPaths(f.registry, f.name, binding) {
                    File(invalidParent, it)
                })
                assertNull(QualifiedStorePathAdmission.inspectExistingPaths(f.registry, f.name, binding) {
                    if (it == f.name) f.active else File(invalidParent, it)
                })
                assertNotNull(inspect(f, binding))
            }
        }
    }

    @Test fun directPathObservationRejectsOutOfCanonicalCreationDomain() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val binding = binding(f)
                // Even a fabricated current observation and binding agreeing on
                // an out-of-domain creation timestamp cannot reach metadata.
                val owner = f.registry.owner.copy(createdAtMs = Long.MAX_VALUE)
                val active = f.registry.copy(owner = owner,
                    registeredProfiles = f.registry.registeredProfiles.map {
                        if (it.id == owner.learner.profileId) it.copy(createdAtMs = Long.MAX_VALUE) else it
                    })
                var pathCalls = 0
                assertNull(QualifiedStorePathAdmission.inspectExistingPaths(
                    active, f.name, binding.copy(profileCreatedAtMs = Long.MAX_VALUE),
                ) { pathCalls++; f.path(it) })
                assertEquals(0, pathCalls)
                val peer = f.registry.copy(registeredProfiles = f.registry.registeredProfiles.map {
                    if (it.id == "default") it.copy(createdAtMs = Long.MAX_VALUE) else it
                })
                assertNull(QualifiedStorePathAdmission.inspectExistingPaths(peer, f.name, binding) {
                    pathCalls++; f.path(it)
                })
                assertEquals(0, pathCalls)
                assertNotNull(inspect(f, binding))
            }
        }
    }

    @Test fun noHistoricalBindingNoKnownMountOrInMemoryDbNeverQualifiesAndNoLazyOpen() = runBlocking {
        withContext(Dispatchers.IO) {
            fixture().use { f ->
                val binding = binding(f)
                val db = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java).build()
                try {
                    val known = ExistingConfiguredQualifiedMount(db, f.name, f.dir)
                    assertFalse(db.isOpen)
                    assertNull(QualifiedStorePathAdmission.inspectExisting(f.settings, f.registry, known, null))
                    assertNull(QualifiedStorePathAdmission.inspectExisting(f.settings, f.registry, null, binding))
                    assertNull(QualifiedStorePathAdmission.inspectExisting(f.settings, f.registry, known, binding))
                    assertFalse(db.isOpen) // admission did not open the unopened Room DB
                    db.favorites().getAll() // explicitly test in-memory fixture only
                    assertTrue(db.isOpen)
                    assertNull(QualifiedStorePathAdmission.inspectExisting(f.settings, f.registry, known, binding))
                    // Main-thread direct metadata helper rejects before reading any path.
                    withContext(Dispatchers.Main) {
                        var pathCalls = 0
                        assertNull(QualifiedStorePathAdmission.inspectExistingPaths(f.registry, f.name, binding) {
                            pathCalls++; f.path(it)
                        })
                        assertEquals(0, pathCalls)
                    }
                } finally {
                    db.close()
                }
            }
        }
    }
}
