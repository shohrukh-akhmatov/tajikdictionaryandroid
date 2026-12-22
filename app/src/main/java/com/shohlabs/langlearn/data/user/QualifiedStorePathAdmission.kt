package com.shohlabs.langlearn.data.user

import android.os.Looper
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import com.shohlabs.langlearn.data.settings.MAX_QUALIFIED_STORE_CREATION_MS
import com.shohlabs.langlearn.data.settings.QualifiedStoreRegistryObservation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Independently established historical binding, NOT one inferred from current
 * Settings, a Room instance, the current filename, or numeric file metadata.
 *
 * No producer is provided here. An eventual caller must obtain authentic
 * historical registration evidence and independently verify the persisted
 * incarnation in this exact mounted store. Inodes can be reused.
 */
internal data class TrustedQualifiedStoreBinding(
    val profileId: String,
    val profileCreatedAtMs: Long,
    val incarnationUuid: String,
    val canonicalDatabasePath: String,
    val device: Long,
    val inode: Long,
) {
    override fun toString(): String = "TrustedQualifiedStoreBinding"
}

internal data class QualifiedStorePathObservation(
    val canonicalDatabasePath: String,
    val device: Long,
    val inode: Long,
) {
    override fun toString(): String = "QualifiedStorePathObservation"
}

/**
 * Already-captured configuration of an existing registered mount. Future
 * registration adapter must supply the original app-private database directory,
 * not derive this from a caller path or probe an absent/pristine profile.
 * No producer here; the helper does not call Context.getDatabasePath because
 * framework implementations may ensure the directory as a side effect.
 */
internal class ExistingConfiguredQualifiedMount(
    internal val database: UserDatabase,
    internal val databaseName: String,
    internal val databaseDirectory: File,
)

/** Read-only, point-in-time observation; not a writer permit or persisted proof. */
internal class ExistingQualifiedStoreObservation internal constructor(
    internal val registry: QualifiedStoreRegistryObservation,
    internal val mountedDatabase: UserDatabase,
    internal val historicalBinding: TrustedQualifiedStoreBinding,
    internal val path: QualifiedStorePathObservation,
)

/**
 * Existing registered learner only. No allocation, identity guessing, restore,
 * migration, Room query, or filesystem mutation. Caller must later re-admit the
 * mounted store, its exact persisted owner record and this path observation
 * under its repository ownership fence before consuming qualified data.
 */
internal object QualifiedStorePathAdmission {
    private val rawId = Regex("[A-Za-z0-9_-]{1,64}")
    private val sidecars = listOf("-wal", "-shm", "-journal")

    private data class Node(val device: Long, val inode: Long)
    private sealed interface PathRead {
        data object Absent : PathRead
        data class Present(val stat: StructStat) : PathRead
        data object Unknown : PathRead
    }

    private fun readPath(file: File): PathRead = try {
        PathRead.Present(Os.lstat(file.path))
    } catch (error: ErrnoException) {
        if (error.errno == OsConstants.ENOENT) PathRead.Absent else PathRead.Unknown
    } catch (_: SecurityException) {
        PathRead.Unknown
    }

    private fun node(stat: StructStat): Node? =
        Node(stat.st_dev, stat.st_ino).takeIf { stat.st_ino != 0L }

    private fun sameRegular(first: PathRead, second: PathRead): Node? {
        val a = (first as? PathRead.Present)?.stat ?: return null
        val b = (second as? PathRead.Present)?.stat ?: return null
        if (!OsConstants.S_ISREG(a.st_mode) || !OsConstants.S_ISREG(b.st_mode) ||
            a.st_nlink != 1L || b.st_nlink != 1L
        ) return null
        return node(a)?.takeIf { it == node(b) }
    }

    private fun sameDirectory(first: PathRead, second: PathRead): Node? {
        val a = (first as? PathRead.Present)?.stat ?: return null
        val b = (second as? PathRead.Present)?.stat ?: return null
        if (!OsConstants.S_ISDIR(a.st_mode) || !OsConstants.S_ISDIR(b.st_mode)) return null
        return node(a)?.takeIf { it == node(b) }
    }

    private fun bothAbsent(first: PathRead, second: PathRead): Boolean =
        first === PathRead.Absent && second === PathRead.Absent

    private fun isCanonicalUuid(value: String): Boolean =
        runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

    /**
     * The actual openHelper databaseName is only a configuration observation;
     * isOpen must already be true. No writableDatabase/readableDatabase call.
     * Recheck the same originally-rendered registry before and after filesystem
     * inspection, without holding the Settings transition fence during I/O.
     */
    suspend fun inspectExisting(
        settings: SettingsRepository,
        registry: QualifiedStoreRegistryObservation,
        configuredMount: ExistingConfiguredQualifiedMount?,
        historicalBinding: TrustedQualifiedStoreBinding?,
    ): ExistingQualifiedStoreObservation? {
        val binding = historicalBinding ?: return null
        val mount = configuredMount ?: return null
        val mountedDatabase = mount.database
        if (settings.readQualifiedStoreRegistry(registry.owner) != registry) return null
        val observation = try {
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                if (Looper.myLooper() == Looper.getMainLooper() || !mountedDatabase.isOpen) {
                    return@withContext null
                }
                val name = mountedDatabase.openHelper.databaseName ?: return@withContext null
                if (name != mount.databaseName || !mount.databaseDirectory.isAbsolute) return@withContext null
                val path = inspectExistingPaths(registry, name, binding) { expectedName ->
                    File(mount.databaseDirectory, expectedName)
                } ?: return@withContext null
                if (!mountedDatabase.isOpen || mountedDatabase.openHelper.databaseName != name) {
                    return@withContext null
                }
                currentCoroutineContext().ensureActive()
                path
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        if (settings.readQualifiedStoreRegistry(registry.owner) != registry) return null
        // Not atomic with a future database close or path replacement; no permission
        // to consume rows is conveyed by this observation.
        if (!mountedDatabase.isOpen) return null
        currentCoroutineContext().ensureActive()
        return ExistingQualifiedStoreObservation(registry, mountedDatabase, binding, observation)
    }

    /**
     * Actual no-follow metadata checks, also used by synthetic filesystem tests.
     * Derive names from the known configured database directory in production,
     * never Context path initialization or a user path.
     * ENOENT for a non-current peer is allowed only if its sidecars are absent too;
     * it is not proof that the peer (or any future learner) was never initialized.
     */
    internal fun inspectExistingPaths(
        registry: QualifiedStoreRegistryObservation,
        configuredDatabaseName: String,
        binding: TrustedQualifiedStoreBinding,
        pathFor: (String) -> File,
    ): QualifiedStorePathObservation? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val owner = registry.owner
        val current = owner.learner.profileId
        val profiles = registry.registeredProfiles
        if (!owner.registered || owner.createdAtMs !in 1L..MAX_QUALIFIED_STORE_CREATION_MS ||
            !isCanonicalUuid(binding.incarnationUuid) ||
            binding.profileId != current || binding.profileCreatedAtMs != owner.createdAtMs ||
            binding.inode == 0L || profiles.isEmpty() || profiles.any {
                !rawId.matches(it.id) || it.createdAtMs !in 0L..MAX_QUALIFIED_STORE_CREATION_MS
            } ||
            profiles.map { it.id }.distinct().size != profiles.size ||
            profiles.count { it.id == current && it.createdAtMs == owner.createdAtMs && it.kind == owner.kind } != 1
        ) return null
        // dbFileName sanitizes arbitrary IDs; admit only already-valid raw IDs
        // and reject case-folded collisions even on a case-sensitive filesystem.
        val names = profiles.associate { it.id to UserDatabase.dbFileName(it.id) }
        if (names.values.map { it.lowercase(Locale.ROOT) }.distinct().size != names.size ||
            names[current] != configuredDatabaseName
        ) return null
        return try {
            val activeFile = pathFor(configuredDatabaseName)
            if (!activeFile.isAbsolute || activeFile.name != configuredDatabaseName) return null
            val rawParent = activeFile.parentFile ?: return null
            val parent = rawParent.canonicalFile
            val directory = sameDirectory(readPath(rawParent), readPath(parent)) ?: return null
            val expectedPath = File(parent, configuredDatabaseName)
            if (expectedPath.path != binding.canonicalDatabasePath) return null

            fun inspectAll(): Map<String, Node>? {
                val present = mutableMapOf<String, Node>()
                val allNodes = mutableSetOf<Node>()
                for ((id, name) in names) {
                    val raw = pathFor(name)
                    if (!raw.isAbsolute || raw.name != name || raw.parentFile != rawParent) return null
                    val canonical = File(parent, name)
                    // Both original and canonical final names are checked by lstat.
                    // In particular, a dangling peer symlink is present, not absent.
                    val first = readPath(raw)
                    val second = readPath(canonical)
                    val missing = bothAbsent(first, second)
                    if (missing) {
                        if (id == current) return null
                    } else {
                        val actual = sameRegular(first, second) ?: return null
                        if (raw.canonicalFile != canonical || !allNodes.add(actual)) return null
                        present[id] = actual
                    }
                    for (suffix in sidecars) {
                        val rawSidecar = File(raw.path + suffix)
                        val canonicalSidecar = File(canonical.path + suffix)
                        val a = readPath(rawSidecar)
                        val b = readPath(canonicalSidecar)
                        if (bothAbsent(a, b)) continue
                        if (missing) return null
                        val actual = sameRegular(a, b) ?: return null
                        if (rawSidecar.canonicalFile != canonicalSidecar || !allNodes.add(actual)) return null
                    }
                }
                return present
            }

            val first = inspectAll() ?: return null
            val second = inspectAll() ?: return null
            val actual = second[current] ?: return null
            if (first != second || sameDirectory(readPath(rawParent), readPath(parent)) != directory ||
                rawParent.canonicalFile != parent || actual.device != binding.device || actual.inode != binding.inode
            ) return null
            QualifiedStorePathObservation(expectedPath.path, actual.device, actual.inode)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
}
