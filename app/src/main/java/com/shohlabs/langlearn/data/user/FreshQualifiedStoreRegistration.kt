package com.shohlabs.langlearn.data.user

import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.shohlabs.langlearn.data.settings.MAX_QUALIFIED_STORE_CREATION_MS
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.util.UUID
import java.util.Locale
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Explicit NEW local learner intent, never inferred from an implicit default,
 * restored row, absent file, previous process object or network account.
 * No production constructor/activation path is supplied by this candidate.
 */
internal class FreshLocalQualifiedIntent(
    val requestUuid: String,
    val incarnationUuid: String,
    val createdAtMs: Long,
    val kind: ProfileKind,
) {
    val profileId: String = LearnerProfile.DEFAULT_PROFILE_ID
    private val consumed = AtomicBoolean(false)
    internal fun consume(): Boolean = consumed.compareAndSet(false, true)
    internal fun isUnconsumed(): Boolean = !consumed.get()
}

/**
 * Exact known, originally configured private paths from the future PRE-OPEN
 * startup adapter. That adapter must establish that all legacy DB/Settings/
 * restore/backup domains are covered; this object is not proof of completeness.
 * Do not derive the default path from a guessed files directory, or use
 * Context.getDatabasePath (which can ensure a directory as a side effect).
 */
internal data class FreshQualifiedPrivateConfiguration(
    val appPrivateRoot: File,
    val registrationRoot: File,
    val legacyDatabaseDirectory: File,
    val exactLegacyDefaultDatabase: File,
    val knownRawAndBackupDirectories: List<File>,
)

/**
 * Read-only original raw Settings/domain observations plus the exclusive startup
 * visit. The future adapter must prevent the existing eager legacy Room startup
 * while this visit owns the fresh operation. No production producer here.
 */
internal class FreshQualifiedPristineFrame(
    internal val startupVisit: Any,
    internal val intent: FreshLocalQualifiedIntent,
    configuration: FreshQualifiedPrivateConfiguration,
    rawSettings: Preferences,
    rawOtherDomains: Map<String, Map<String, Any?>>,
    // Optional original pre-open Settings witness. Existing non-publication
    // source/fixtures remain unchanged; publication without it is denied.
    internal val publicationOrigin: FreshQualifiedPublicationOrigin? = null,
) {
    internal val configuration = configuration.copy(
        knownRawAndBackupDirectories = configuration.knownRawAndBackupDirectories.toList(),
    )
    private val rawSettings = rawSettings.asMap().toMap()
    private val rawOtherDomains = rawOtherDomains.mapValues { (_, domain) -> domain.toMap() }.toMap()

    internal fun rawEmpty(): Boolean =
        rawSettings.isEmpty() && rawOtherDomains.isNotEmpty() &&
            rawOtherDomains.keys.all { it.isNotBlank() } && rawOtherDomains.values.all { it.isEmpty() }

    internal fun matches(expected: FreshQualifiedPristineFrame): Boolean =
        startupVisit === expected.startupVisit && intent === expected.intent &&
            publicationOrigin === expected.publicationOrigin && configuration == expected.configuration && rawEmpty() && expected.rawEmpty() &&
            rawSettings == expected.rawSettings &&
            rawOtherDomains == expected.rawOtherDomains

    override fun toString(): String = "FreshQualifiedPristineFrame"
}

/** Future actual startup adapter, externally exclusive until the helper returns. */
internal fun interface FreshQualifiedPristineSource {
    suspend fun readCurrentPreOpenFrame(): FreshQualifiedPristineFrame?
}

internal class FreshCommittedQualifiedStoreBinding internal constructor(
    val registration: QualifiedLearnerIncarnationEntity,
    val databasePath: String,
    val databaseDevice: Long,
    val databaseInode: Long,
    val pendingRecordPath: String,
    val committedRecordPath: String,
    val pendingSha256: String,
    val committedSha256: String,
) {
    // An actual future mount/registration adapter must still verify both immutable
    // records and the persisted registration before publishing Settings or Room.
    override fun toString(): String = "FreshCommittedQualifiedStoreBinding"
}

internal sealed interface FreshQualifiedRegistrationResult {
    data object Denied : FreshQualifiedRegistrationResult
    data object PendingOrUnknownHold : FreshQualifiedRegistrationResult
    data class Committed(val binding: FreshCommittedQualifiedStoreBinding) : FreshQualifiedRegistrationResult
}

/**
 * Future source-only explicit fresh producer: keep old account-free guest
 * startup unchanged until independently verified pre-open authority exists.
 * A failure/cancellation never deletes a pending record, reserved directory,
 * committed row or binding and never retries a fresh allocation automatically.
 *
 * The exclusive startup lease and original complete pristine evidence are
 * intentionally missing production dependencies. No normal AppContainer or
 * Settings/backup/legacy writer calls this candidate.
 */
internal class FreshQualifiedStoreRegistration(
    private val afterOwnerCommitForTest: () -> Unit = {},
) {
    // Only this actual producer instance can mint a publication attempt from
    // its successful return. Matching visible fields or constructing a new
    // binding object cannot manufacture this private reference.
    private class PublicationSuccess(
        val binding: FreshCommittedQualifiedStoreBinding,
        val frame: FreshQualifiedPristineFrame,
        val layout: Layout,
        val app: Node,
        val root: Node,
        val directory: Node,
        val database: Node,
        val pending: Node,
        val committed: Node,
        val pendingBytes: ByteArray,
        val committedBytes: ByteArray,
        val closedImage: ClosedImage,
    )
    private val publicationSuccessIssued = AtomicBoolean(false)
    private val publicationSuccess = AtomicReference<PublicationSuccess?>(null)

    internal fun consumePublicationSuccess(
        binding: FreshCommittedQualifiedStoreBinding,
        frame: FreshQualifiedPristineFrame,
    ): (suspend () -> Boolean)? {
        // Any attempt consumes this exact producer's retained success, including
        // mismatched arguments, verification denial, cancellation or unknown ACK.
        val actual = publicationSuccess.getAndSet(null) ?: return null
        if (actual.binding !== binding || actual.frame !== frame) return null
        // This read-only verifier closes over the private original successful
        // image and nodes, never a caller-constructed hash or marker inference.
        return { verifyPublicationImage(actual) }
    }

    private suspend fun verifyPublicationImage(actual: PublicationSuccess): Boolean = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val layout = actual.layout
        val allowed = setOf(layout.pending.name, layout.directory.name, layout.committed.name)
        try {
            if (Looper.myLooper() == Looper.getMainLooper() ||
                !legacyPristine(actual.frame.configuration, actual.app) ||
                !rootFootprint(layout, actual.root, allowed) ||
                !matchesExact(layout.pending, actual.pending, actual.pendingBytes) ||
                !matchesExact(layout.committed, actual.committed, actual.committedBytes)
            ) return@withContext false
            // Existing exact closed image includes original optional zero-length
            // TRUNCATE rollback journal. New/changed journal (even zero), WAL,
            // SHM, altered size/bytes, inode or directory all fail closed.
            if (closedImage(layout, actual.database, actual.directory) != actual.closedImage) {
                return@withContext false
            }
            currentCoroutineContext().ensureActive()
            legacyPristine(actual.frame.configuration, actual.app) &&
                rootFootprint(layout, actual.root, allowed) &&
                matchesExact(layout.pending, actual.pending, actual.pendingBytes) &&
                matchesExact(layout.committed, actual.committed, actual.committedBytes)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private data class Node(val device: Long, val inode: Long)
    private data class Layout(
        val root: File,
        val pending: File,
        val committed: File,
        val directory: File,
        val database: File,
        val registration: QualifiedLearnerIncarnationEntity,
    )

    suspend fun create(
        context: Context,
        frame: FreshQualifiedPristineFrame?,
        source: FreshQualifiedPristineSource,
    ): FreshQualifiedRegistrationResult = withContext(Dispatchers.IO) {
        val expected = frame ?: return@withContext FreshQualifiedRegistrationResult.Denied
        val intent = expected.intent
        if (Looper.myLooper() == Looper.getMainLooper() || !expected.rawEmpty() ||
            publicationSuccessIssued.get() || !validIntent(intent) || !intent.consume()
        ) return@withContext FreshQualifiedRegistrationResult.Denied
        var pendingMayExist = false
        try {
            currentCoroutineContext().ensureActive()
            if (!isCurrent(source, expected)) return@withContext FreshQualifiedRegistrationResult.Denied
            val layout = layout(context, expected) ?: return@withContext FreshQualifiedRegistrationResult.Denied
            val root = directoryNode(layout.root) ?: return@withContext FreshQualifiedRegistrationResult.Denied
            val app = directoryNode(expected.configuration.appPrivateRoot)
                ?: return@withContext FreshQualifiedRegistrationResult.Denied
            // The future adapter must supply a positively known, dedicated empty
            // registration root. An arbitrary old backup or orphan (even without
            // a qualified filename) means HOLD. Never read or clean its contents.
            val originalRootEntries = layout.root.list()?.toSet()
                ?: return@withContext FreshQualifiedRegistrationResult.PendingOrUnknownHold
            if (originalRootEntries.isNotEmpty()) {
                return@withContext FreshQualifiedRegistrationResult.PendingOrUnknownHold
            }
            if (!legacyPristine(expected.configuration, app) ||
                !rootFootprint(layout, root, emptySet())
            ) {
                return@withContext FreshQualifiedRegistrationResult.Denied
            }

            currentCoroutineContext().ensureActive()
            val pendingBytes = pendingBytes(expected, layout)
            // Bound both exact marker encodings before creating even a pending
            // file. This is capacity, not proof that the known path inventory
            // is complete. A future reader must share these conservative limits.
            val bindingSize = bindingBytes(pendingBytes, Node(0L, 1L)).size
            if (pendingBytes.size > 524_288 || bindingSize > 524_288) {
                return@withContext FreshQualifiedRegistrationResult.Denied
            }
            // May fail after O_EXCL creates an incomplete record. That record is
            // deliberately preserved and prevents another fresh registration.
            pendingMayExist = true
            val pending = writeExclusive(layout.pending, pendingBytes)
            syncDirectory(layout.root, root)
            if (!matchesExact(layout.pending, pending, pendingBytes)) throw IOException("pending acknowledgement")
            if (!isCurrent(source, expected) || !legacyPristine(expected.configuration, app) ||
                !rootFootprint(layout, root, setOf(layout.pending.name)) ||
                !matchesExact(layout.pending, pending, pendingBytes)
            ) throw IOException("pristine startup changed")

            // No directory or SQLite file is allocated until exact pending bytes
            // have received file+parent directory sync and readback.
            currentCoroutineContext().ensureActive()
            Os.mkdir(layout.directory.path, 448) // 0700, exclusive (existing path fails)
            val allocatedDirectory = directoryNode(layout.directory, privateMode = true)
                ?: throw IOException("reserved directory")
            syncDirectory(layout.root, root)
            requireAllocatedDirectory(layout.directory, allocatedDirectory)
            if (layout.directory.list()?.isNotEmpty() != false) throw IOException("unexpected reserved contents")
            currentCoroutineContext().ensureActive()
            val reserved = writeExclusive(layout.database, byteArrayOf())
            syncDirectory(layout.directory, allocatedDirectory)
            val reservedEntries = setOf(layout.pending.name, layout.directory.name)
            // Raw startup callback is FIRST. Check every exact path/namespace
            // afterward; never open a replacement supplied during the callback.
            if (!isCurrent(source, expected) || !legacyPristine(expected.configuration, app) ||
                !rootFootprint(layout, root, reservedEntries) ||
                layout.directory.list()?.toSet() != setOf(layout.database.name) ||
                !matchesExact(layout.database, reserved, byteArrayOf()) ||
                !databaseSidecarsAbsent(layout.database) ||
                !matchesExact(layout.pending, pending, pendingBytes)
            ) throw IOException("fresh allocation changed")
            requireSameDirectory(layout.root, root)
            requireAllocatedDirectory(layout.directory, allocatedDirectory)

            // Actual native Room transaction, only the newly reserved empty path.
            // No old DB is opened, no existing learner data is read or transformed.
            currentCoroutineContext().ensureActive()
            insertInitialOwner(context, layout, reserved, allocatedDirectory) {
                // No suspend/Settings callback while Room transaction holds its
                // lock. Recheck only captured path/legacy/record evidence.
                legacyPristine(expected.configuration, app) &&
                    rootFootprint(layout, root, reservedEntries) &&
                    matchesExact(layout.pending, pending, pendingBytes)
            }
            afterOwnerCommitForTest()

            // Cross-store acknowledgement is NOT atomic. A crash after Room
            // commit but before durable binding leaves the pending/orphan held.
            // Revalidate raw startup evidence BEFORE a fresh sibling opens the
            // committed file; compare exact path and footprint afterwards.
            if (!isCurrent(source, expected) || !legacyPristine(expected.configuration, app) ||
                !rootFootprint(layout, root, reservedEntries) ||
                !matchesExact(layout.pending, pending, pendingBytes)
            ) throw IOException("publication origin changed")
            syncCommittedDatabase(layout, reserved, allocatedDirectory)
            confirmCommittedOwner(context, layout, reserved, allocatedDirectory)
            syncCommittedDatabase(layout, reserved, allocatedDirectory)
            val exactImage = closedImage(layout, reserved, allocatedDirectory)
            if (!legacyPristine(expected.configuration, app) ||
                !rootFootprint(layout, root, reservedEntries) ||
                !matchesExact(layout.pending, pending, pendingBytes) ||
                closedJournal(layout, reserved, allocatedDirectory) != exactImage.journal
            ) throw IOException("publication footprint changed")
            requireAllocatedDirectory(layout.directory, allocatedDirectory)
            currentCoroutineContext().ensureActive()
            val bindingBytes = bindingBytes(pendingBytes, reserved)
            val bindingNode = writeExclusive(layout.committed, bindingBytes)
            syncDirectory(layout.root, root)
            if (!matchesExact(layout.committed, bindingNode, bindingBytes)) throw IOException("binding readback")

            // LAST raw callback, then all exact metadata/bytes are checked again.
            // No subsequent callback between this evidence and the returned ACK.
            if (!isCurrent(source, expected) || !legacyPristine(expected.configuration, app) ||
                !rootFootprint(layout, root, reservedEntries + layout.committed.name) ||
                !matchesExact(layout.committed, bindingNode, bindingBytes) ||
                !matchesExact(layout.pending, pending, pendingBytes) ||
                closedImage(layout, reserved, allocatedDirectory) != exactImage ||
                !legacyPristine(expected.configuration, app) ||
                !rootFootprint(layout, root, reservedEntries + layout.committed.name) ||
                !matchesExact(layout.committed, bindingNode, bindingBytes) ||
                !matchesExact(layout.pending, pending, pendingBytes)
            ) throw IOException("binding acknowledgement")
            requireSameDirectory(layout.root, root)
            requireAllocatedDirectory(layout.directory, allocatedDirectory)
            currentCoroutineContext().ensureActive()
            val binding = FreshCommittedQualifiedStoreBinding(
                layout.registration, layout.database.path, reserved.device, reserved.inode,
                layout.pending.path, layout.committed.path,
                sha256(pendingBytes), sha256(bindingBytes),
            )
            if (!publicationSuccessIssued.compareAndSet(false, true)) {
                throw IOException("fresh producer already returned a success")
            }
            publicationSuccess.set(PublicationSuccess(
                binding, expected, layout, app, root, allocatedDirectory, reserved,
                pending, bindingNode, pendingBytes, bindingBytes, exactImage,
            ))
            FreshQualifiedRegistrationResult.Committed(binding)
        } catch (cancelled: CancellationException) {
            // A cancelled caller cannot announce success. Any durable pending or
            // committed record remains for an explicitly reviewed recovery path.
            throw cancelled
        } catch (_: Exception) {
            if (pendingMayExist) FreshQualifiedRegistrationResult.PendingOrUnknownHold
            else FreshQualifiedRegistrationResult.Denied
        }
    }

    private suspend fun isCurrent(
        source: FreshQualifiedPristineSource,
        expected: FreshQualifiedPristineFrame,
    ): Boolean {
        currentCoroutineContext().ensureActive()
        return source.readCurrentPreOpenFrame()?.matches(expected) == true
    }

    private fun validIntent(intent: FreshLocalQualifiedIntent): Boolean =
        intent.profileId == LearnerProfile.DEFAULT_PROFILE_ID &&
            intent.createdAtMs in 1L..MAX_QUALIFIED_STORE_CREATION_MS &&
            canonicalUuid(intent.requestUuid) && canonicalUuid(intent.incarnationUuid) &&
            intent.requestUuid != intent.incarnationUuid

    private fun canonicalUuid(value: String): Boolean =
        runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

    private fun layout(context: Context, frame: FreshQualifiedPristineFrame): Layout? {
        val c = frame.configuration
        val root = c.registrationRoot
        val app = c.appPrivateRoot
        // The application metadata's existing private data directory is a path
        // observation, not a legacy DB resolver or directory-creation API.
        val actualAppRoot = File(context.applicationInfo.dataDir).canonicalFile
        if (context.applicationInfo.uid != Process.myUid() || app != actualAppRoot ||
            directoryNode(app) == null || directoryNode(root) == null ||
            root == app || !strictChild(app, root) ||
            !strictChild(app, c.legacyDatabaseDirectory) ||
            c.exactLegacyDefaultDatabase != File(c.legacyDatabaseDirectory,
                UserDatabase.dbFileName(LearnerProfile.DEFAULT_PROFILE_ID)) ||
            c.knownRawAndBackupDirectories.size !in 1..64 ||
            c.knownRawAndBackupDirectories.distinct().size != c.knownRawAndBackupDirectories.size
        ) return null
        val older = c.knownRawAndBackupDirectories + c.legacyDatabaseDirectory
        if (older.any { !strictChild(app, it) || it == root || strictChild(it, root) || strictChild(root, it) }) {
            return null
        }
        // Both marker filenames are fixed and one-time, not per-retry names.
        val dir = File(root, "qualified-new-" + frame.intent.incarnationUuid)
        val database = File(dir, UserDatabase.dbFileName(frame.intent.profileId))
        return Layout(root, File(root, "qualified-registration.pending"),
            File(root, "qualified-registration.binding"), dir, database,
            QualifiedLearnerIncarnationEntity(1, frame.intent.profileId,
                frame.intent.createdAtMs, frame.intent.incarnationUuid))
    }

    private fun strictChild(parent: File, child: File): Boolean =
        parent.isAbsolute && child.isAbsolute && child.path.startsWith(parent.path + File.separator) &&
            child.path.removePrefix(parent.path + File.separator).split(File.separator)
                .all { it.isNotEmpty() && it != "." && it != ".." }

    private fun rootFootprint(layout: Layout, root: Node, added: Set<String>): Boolean =
        directoryNode(layout.root) == root &&
            layout.root.list()?.toSet() == added && directoryNode(layout.root) == root

    /** Exact known old directories only; no reading any old database bytes. */
    private fun legacyPristine(c: FreshQualifiedPrivateConfiguration, app: Node): Boolean {
        if (directoryNode(c.appPrivateRoot) != app) return false
        val dirs = c.knownRawAndBackupDirectories + c.legacyDatabaseDirectory
        if (dirs.any { !emptyOrAbsentKnownDirectory(c.appPrivateRoot, it) }) return false
        val old = c.exactLegacyDefaultDatabase
        return absent(old) && databaseSidecarsAbsent(old) && directoryNode(c.appPrivateRoot) == app
    }

    // Traverse known relative directory components from the actual private root.
    // A known absent ancestor proves this path cannot currently contain a file;
    // no-follow rejects symlink/unknown/non-directory intermediate components.
    private fun emptyOrAbsentKnownDirectory(root: File, target: File): Boolean {
        if (!strictChild(root, target)) return false
        var current = root
        for (part in target.path.removePrefix(root.path + File.separator).split(File.separator)) {
            current = File(current, part)
            if (absent(current)) return true
            if (directoryNode(current) == null) return false
        }
        return target.list()?.isEmpty() == true
    }

    private fun databaseSidecarsAbsent(db: File): Boolean =
        listOf("-wal", "-shm", "-journal").all { absent(File(db.path + it)) }

    private fun absent(file: File): Boolean = try {
        Os.lstat(file.path)
        false
    } catch (e: ErrnoException) {
        e.errno == OsConstants.ENOENT
    } catch (_: SecurityException) {
        false
    }

    private fun node(stat: StructStat): Node? =
        Node(stat.st_dev, stat.st_ino).takeIf { stat.st_ino != 0L }

    private fun directoryNode(path: File, privateMode: Boolean = false): Node? = try {
        val s = Os.lstat(path.path)
        if (!path.isAbsolute || path.canonicalFile != path || !OsConstants.S_ISDIR(s.st_mode) || s.st_uid != Process.myUid() ||
            (privateMode && (s.st_mode and 511) != 448)
        ) null else node(s)
    } catch (_: Exception) { null }

    private fun regularNode(stat: StructStat): Node? =
        if (OsConstants.S_ISREG(stat.st_mode) && stat.st_nlink == 1L && stat.st_uid == Process.myUid()) node(stat) else null

    private fun databaseNode(path: File): Node? = try {
        if (path.canonicalFile != path) null else regularNode(Os.lstat(path.path))
    } catch (_: Exception) { null }

    private fun requireSameDirectory(path: File, expected: Node) {
        if (directoryNode(path) != expected) throw IOException("directory changed")
    }

    private fun requireAllocatedDirectory(path: File, expected: Node) {
        if (directoryNode(path, privateMode = true) != expected) throw IOException("reserved directory changed")
    }

    private val openCloexec: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) OsConstants.O_CLOEXEC else 0x80000

    private fun syncDirectory(path: File, expected: Node) {
        requireSameDirectory(path, expected)
        val fd = Os.open(path.path, OsConstants.O_RDONLY or
            OsConstants.O_NOFOLLOW or openCloexec, 0)
        try {
            val s = Os.fstat(fd)
            if (!OsConstants.S_ISDIR(s.st_mode) || node(s) != expected) throw IOException("directory descriptor changed")
            Os.fsync(fd)
        } finally {
            Os.close(fd)
        }
        requireSameDirectory(path, expected)
    }

    private fun writeExclusive(path: File, bytes: ByteArray): Node {
        if (!path.isAbsolute || !absent(path) || path.parentFile?.canonicalFile != path.parentFile) {
            throw IOException("unexpected path")
        }
        val fd = Os.open(path.path, OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_EXCL or
            OsConstants.O_NOFOLLOW or openCloexec, 384) // 0600
        val created = try {
            val createdNode = regularNode(Os.fstat(fd)) ?: throw IOException("not an exclusive regular file")
            var offset = 0
            while (offset < bytes.size) {
                val n = Os.write(fd, bytes, offset, bytes.size - offset)
                if (n <= 0) throw IOException("short write")
                offset += n
            }
            Os.fsync(fd)
            if (regularNode(Os.fstat(fd)) != createdNode) throw IOException("written descriptor changed")
            createdNode
        } finally {
            Os.close(fd)
        }
        if (!matchesExact(path, created, bytes)) throw IOException("written bytes unconfirmed")
        return created
    }

    private fun matchesExact(path: File, expected: Node, bytes: ByteArray): Boolean = try {
        if (databaseNode(path) != expected) false else {
            val fd = Os.open(path.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or openCloexec, 0)
            try {
                val stat = Os.fstat(fd)
                if (regularNode(stat) != expected || stat.st_size != bytes.size.toLong()) false
                else readExact(fd, bytes) && regularNode(Os.fstat(fd)) == expected && databaseNode(path) == expected
            } finally { Os.close(fd) }
        }
    } catch (_: Exception) { false }

    /** All expected reserved-directory entries, and no hidden/unknown sidecars. */
    private fun closedJournal(layout: Layout, reserved: Node, directory: Node): Node? {
        requireAllocatedDirectory(layout.directory, directory)
        if (databaseNode(layout.database) != reserved ||
            !absent(File(layout.database.path + "-wal")) || !absent(File(layout.database.path + "-shm"))
        ) throw IOException("unexpected closed SQLite path or sidecars")
        val journal = File(layout.database.path + "-journal")
        val journalNode = if (absent(journal)) null else {
            val stat = Os.lstat(journal.path)
            val n = regularNode(stat) ?: throw IOException("unknown rollback journal")
            if (journal.canonicalFile != journal || n == reserved || stat.st_size != 0L) {
                throw IOException("nonempty or aliased rollback journal")
            }
            n
        }
        val entries = if (journalNode == null) setOf(layout.database.name) else setOf(layout.database.name, journal.name)
        if (layout.directory.list()?.toSet() != entries) throw IOException("unexpected reserved footprint")
        requireAllocatedDirectory(layout.directory, directory)
        return journalNode
    }

    /** Flush the exact closed SQLite file and any empty rollback journal before publishing. */
    private fun syncCommittedDatabase(layout: Layout, reserved: Node, directory: Node) {
        // The explicit fresh Room mode is TRUNCATE, not WAL. A nonempty
        // rollback journal or changed sidecar means uncertain publication.
        val journalNode = closedJournal(layout, reserved, directory)
        if (journalNode != null) syncExactFile(File(layout.database.path + "-journal"), journalNode, requireEmpty = true)
        syncExactFile(layout.database, reserved, requireEmpty = false)
        syncDirectory(layout.directory, directory)
        if (closedJournal(layout, reserved, directory) != journalNode) throw IOException("SQLite sidecars changed")
    }

    private data class ClosedImage(val size: Long, val sha256: String, val journal: Node?)

    /**
     * Exact byte observation of ONLY the tiny freshly created, closed owner DB.
     * Do not hash legacy learning data or the dictionary. This detects an in-place
     * changed image as well as path replacement across the final raw callback;
     * it is not a future proof that arbitrary DB contents never changed.
     */
    private suspend fun closedImage(layout: Layout, reserved: Node, directory: Node): ClosedImage {
        val journal = closedJournal(layout, reserved, directory)
        val fd = Os.open(layout.database.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or openCloexec, 0)
        val image = try {
            val stat = Os.fstat(fd)
            if (regularNode(stat) != reserved || stat.st_size !in 1L..16_777_216L) throw IOException("unknown fresh image size")
            val hash = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65536)
            var total = 0L
            while (total < stat.st_size) {
                currentCoroutineContext().ensureActive()
                val n = Os.read(fd, buffer, 0, minOf(buffer.size.toLong(), stat.st_size - total).toInt())
                if (n <= 0) throw IOException("short fresh image")
                hash.update(buffer, 0, n)
                total += n.toLong()
            }
            val end = Os.fstat(fd)
            if (Os.read(fd, ByteArray(1), 0, 1) != 0 || regularNode(end) != reserved || end.st_size != stat.st_size) {
                throw IOException("fresh image changed")
            }
            ClosedImage(total, hash.digest().joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 255) }, journal)
        } finally { Os.close(fd) }
        if (closedJournal(layout, reserved, directory) != journal) throw IOException("fresh image footprint changed")
        return image
    }

    private fun syncExactFile(path: File, expected: Node, requireEmpty: Boolean) {
        if (databaseNode(path) != expected) throw IOException("file changed")
        val fd = Os.open(path.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or openCloexec, 0)
        try {
            val stat = Os.fstat(fd)
            if (regularNode(stat) != expected || (requireEmpty && stat.st_size != 0L) ||
                (!requireEmpty && stat.st_size <= 0L)
            ) throw IOException("file descriptor changed")
            Os.fsync(fd)
        } finally { Os.close(fd) }
        if (databaseNode(path) != expected) throw IOException("file changed")
    }

    private fun readExact(fd: FileDescriptor, expected: ByteArray): Boolean {
        val read = ByteArray(expected.size)
        var offset = 0
        while (offset < read.size) {
            val n = Os.read(fd, read, offset, read.size - offset)
            if (n <= 0) return false
            offset += n
        }
        return read.contentEquals(expected) && Os.read(fd, ByteArray(1), 0, 1) == 0
    }

    // Immutable length-prefixed local records, no legacy backup wire reuse.
    // Pending includes the complete exact plan and explicit local intent BEFORE
    // allocation; binding embeds exact pending bytes and actual file identity.
    private fun pendingBytes(frame: FreshQualifiedPristineFrame, layout: Layout): ByteArray =
        bytes {
            field("jahon-android-fresh-registration-pending-v1")
            field(frame.intent.requestUuid)
            field(frame.intent.incarnationUuid)
            field(frame.intent.profileId)
            writeLong(frame.intent.createdAtMs)
            field(frame.intent.kind.code)
            field(frame.configuration.appPrivateRoot.path)
            field(frame.configuration.registrationRoot.path)
            field(frame.configuration.exactLegacyDefaultDatabase.path)
            writeInt(frame.configuration.knownRawAndBackupDirectories.size)
            for (dir in frame.configuration.knownRawAndBackupDirectories) field(dir.path)
            field(layout.directory.path)
            field(layout.database.path)
        }

    private fun bindingBytes(pending: ByteArray, node: Node): ByteArray =
        bytes {
            field("jahon-android-fresh-registration-binding-v1")
            writeInt(pending.size)
            write(pending)
            writeLong(node.device)
            writeLong(node.inode)
            writeInt(9) // actual source Room schema version; confirmed in native transaction
        }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 255) }

    private fun bytes(action: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().let { buffer ->
            DataOutputStream(buffer).use { it.action() }
            buffer.toByteArray()
        }

    private fun DataOutputStream.field(value: String) {
        val encoded = value.toByteArray(Charsets.UTF_8)
        if (encoded.size > 4096 || value.contains('\u0000') ||
            encoded.toString(Charsets.UTF_8) != value
        ) throw IOException("invalid marker field")
        writeInt(encoded.size)
        write(encoded)
    }

    /** Exact new reserved database; no legacy migration fallback. */
    private fun newRoom(context: Context, layout: Layout, reserved: Node, directory: Node): UserDatabase {
        requireAllocatedDirectory(layout.directory, directory)
        if (databaseNode(layout.database) != reserved) throw IOException("allocated database changed")
        val db = Room.databaseBuilder(context, UserDatabase::class.java, layout.database.path)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    // Fresh reserved DB only; reject an unexpected actual path
                    // before changing connection settings, and don't knowingly
                    // commit owner registration with asynchronous durability.
                    requireAllocatedDirectory(layout.directory, directory)
                    if (db.inTransaction() || databaseNode(layout.database) != reserved ||
                        db.path?.let { File(it).canonicalFile } != layout.database ||
                        !db.query("PRAGMA journal_mode=TRUNCATE").use {
                            it.moveToFirst() && it.getString(0).lowercase(Locale.ROOT) == "truncate" && !it.moveToNext()
                        }
                    ) throw IOException("unexpected opened fresh database or journal mode")
                    db.execSQL("PRAGMA synchronous=FULL")
                }
            }).build()
        try {
            // Name is a configuration check only; native descriptor proof remains
            // gated. Never use the framework's guessed legacy database path.
            if (db.openHelper.databaseName != layout.database.path) throw IOException("unexpected SQLite configuration")
            return db
        } catch (failure: Exception) {
            db.close()
            throw failure
        }
    }

    private fun openFootprint(layout: Layout, reserved: Node, directory: Node): Boolean {
        requireAllocatedDirectory(layout.directory, directory)
        if (databaseNode(layout.database) != reserved ||
            !absent(File(layout.database.path + "-wal")) || !absent(File(layout.database.path + "-shm"))
        ) return false
        val journal = File(layout.database.path + "-journal")
        val allowed = if (absent(journal)) setOf(layout.database.name) else {
            val journalNode = regularNode(Os.lstat(journal.path)) ?: return false
            if (journalNode == reserved || journal.canonicalFile != journal) return false
            setOf(layout.database.name, journal.name)
        }
        return layout.directory.list()?.toSet() == allowed
    }

    private suspend fun insertInitialOwner(
        context: Context, layout: Layout, reserved: Node, directory: Node,
        precommitEvidence: () -> Boolean,
    ) {
        val db = newRoom(context, layout, reserved, directory)
        try {
            db.withTransaction {
                val sql = exactOpenedDatabase(db, layout, reserved, directory)
                requireEmptyExceptOwner(sql, ownerCount = 0L)
                val dao = db.qualifiedFavorites()
                if (dao.registrations().isNotEmpty() || !precommitEvidence() ||
                    !openFootprint(layout, reserved, directory)
                ) throw IOException("unexpected registration or precommit evidence")
                currentCoroutineContext().ensureActive()
                dao.insertRegistration(layout.registration)
                if (dao.registrations() != listOf(layout.registration)) throw IOException("owner row mismatch")
                requireEmptyExceptOwner(sql, ownerCount = 1L)
                if (!precommitEvidence() || !openFootprint(layout, reserved, directory)) {
                    throw IOException("registration origin changed before commit")
                }
                currentCoroutineContext().ensureActive()
            }
        } finally { db.close() }
    }

    // Separate actual Room instance after the first throwing transaction returns.
    private suspend fun confirmCommittedOwner(context: Context, layout: Layout, reserved: Node, directory: Node) {
        val db = newRoom(context, layout, reserved, directory)
        try {
            db.withTransaction {
                val sql = exactOpenedDatabase(db, layout, reserved, directory)
                if (db.qualifiedFavorites().registrations() != listOf(layout.registration)) {
                    throw IOException("committed owner unconfirmed")
                }
                requireEmptyExceptOwner(sql, ownerCount = 1L)
            }
        } finally { db.close() }
    }

    private fun exactOpenedDatabase(
        db: UserDatabase, layout: Layout, reserved: Node, directory: Node,
    ): SupportSQLiteDatabase {
        // Called only inside withTransaction on this explicitly reserved fresh DB.
        // This is an intentional local creation, not a read-only path probe.
        val sql = db.openHelper.writableDatabase
        requireAllocatedDirectory(layout.directory, directory)
        if (!db.isOpen || databaseNode(layout.database) != reserved ||
            sql.path?.let { File(it).canonicalFile } != layout.database
        ) throw IOException("unexpected opened database")
        var mainCount = 0
        sql.query("PRAGMA database_list").use { cursor ->
            while (cursor.moveToNext()) {
                when (cursor.getString(1)) {
                    "main" -> {
                        mainCount++
                        if (cursor.isNull(2) || File(cursor.getString(2)).canonicalFile != layout.database) {
                            throw IOException("unexpected main path")
                        }
                    }
                    "temp" -> if (!cursor.isNull(2) && cursor.getString(2).isNotEmpty()) throw IOException("unexpected temp path")
                    else -> throw IOException("unexpected attached database")
                }
            }
        }
        if (mainCount != 1 || scalar(sql, "PRAGMA user_version") != 9L ||
            scalar(sql, "PRAGMA synchronous") < 2L ||
            !sql.query("PRAGMA journal_mode").use {
                it.moveToFirst() && it.getString(0).lowercase(Locale.ROOT) == "truncate" && !it.moveToNext()
            }
        ) throw IOException("unexpected Room version or durability configuration")
        return sql
    }

    private fun scalar(sql: SupportSQLiteDatabase, query: String): Long =
        sql.query(query).use { rows ->
            if (!rows.moveToFirst() || rows.isNull(0)) throw IOException("missing scalar")
            val count = rows.getLong(0)
            if (rows.moveToNext()) throw IOException("ambiguous scalar")
            count
        }

    private fun requireEmptyExceptOwner(sql: SupportSQLiteDatabase, ownerCount: Long) {
        val actualUsers = sql.query("SELECT name FROM sqlite_master WHERE type='table'").use {
            buildSet {
                while (it.moveToNext()) {
                    val name = it.getString(0)
                    if (name !in setOf("room_master_table", "android_metadata", "sqlite_sequence")) add(name)
                }
            }
        }
        if (actualUsers != allUserTables.toSet()) throw IOException("unexpected fresh table set")
        for (name in allUserTables) {
            val expected = if (name == "qualified_learner_incarnation") ownerCount else 0L
            if (scalar(sql, "SELECT COUNT(*) FROM " + name) != expected) throw IOException("nonempty newly reserved database")
        }
    }

    private companion object {
        // Actual v9 registered entities: all 15 legacy + all 4 qualified tables.
        val allUserTables = listOf(
            "favorites", "history", "flashcards", "daily_stats", "weekly_challenges",
            "leaderboard_peers", "coin_ledger", "weekly_habit_state", "grammar_topic_progress",
            "grammar_test_attempts", "error_events", "reader_documents", "media_lesson_progress",
            "chunk_cards", "graded_story_progress", "qualified_learner_incarnation",
            "qualified_favorite_ops", "qualified_favorite_state", "qualified_backup_inbox",
        )
    }
}
