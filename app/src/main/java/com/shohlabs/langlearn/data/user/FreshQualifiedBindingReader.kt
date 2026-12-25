package com.shohlabs.langlearn.data.user

import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import com.shohlabs.langlearn.data.settings.MAX_QUALIFIED_STORE_CREATION_MS
import com.shohlabs.langlearn.data.settings.QualifiedStoreRegistryObservation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Independently verified SUCCESSFUL publication receipt. Future actual durable
 * profile publisher must persist this exact scope/path/digests from the
 * producer's returned Committed binding; a pending/unknown result, marker
 * reread, current row or current process object is NOT a producer.
 * No production publication adapter is supplied here.
 */
internal data class PublishedFreshBindingExpectation(
    val scope: QualifiedFavoriteReadScope,
    val databasePath: String,
    val databaseDevice: Long,
    val databaseInode: Long,
    val pendingRecordPath: String,
    val committedRecordPath: String,
    val pendingSha256: String,
    val committedSha256: String,
) {
    override fun toString(): String = "PublishedFreshBindingExpectation"
}

/**
 * Exact byte/shape comparison fields only. This is NOT a published receipt.
 * The prepublication inspector uses them only after the Settings adapter
 * consumes the actual producer's private success capability.
 */
private data class FreshMarkerComparisonFields(
    val scope: QualifiedFavoriteReadScope,
    val databasePath: String,
    val databaseDevice: Long,
    val databaseInode: Long,
    val pendingRecordPath: String,
    val committedRecordPath: String,
    val pendingSha256: String,
    val committedSha256: String,
)

private fun PublishedFreshBindingExpectation.comparisonFields() = FreshMarkerComparisonFields(
    scope, databasePath, databaseDevice, databaseInode, pendingRecordPath, committedRecordPath,
    pendingSha256, committedSha256,
)

private fun FreshCommittedQualifiedStoreBinding.comparisonFields() = FreshMarkerComparisonFields(
    QualifiedFavoriteReadScope(registration.profileId, registration.profileCreatedAtMs, registration.incarnationUuid),
    databasePath, databaseDevice, databaseInode, pendingRecordPath, committedRecordPath,
    pendingSha256, committedSha256,
)

/** Raw current reader receipt, never constructed from marker content. */
internal class FreshMountedQualifiedOwnerProof(
    internal val receipt: LearnOwnerReceipt,
    internal val registry: QualifiedStoreRegistryObservation,
    internal val persistedScope: QualifiedFavoriteReadScope,
)

/**
 * Future adapter must provide the actual successful mounted owner/registration
 * read under the same frozen LearnOwnerReceipt and current frame (for example
 * the existing qualified reader's exact persisted scope). Do not reread all old
 * learning rows merely to mint this proof, open a store, or infer it from a marker.
 */
internal fun interface FreshMountedQualifiedOwnerProofSource {
    suspend fun readCurrentMountedOwner(): FreshMountedQualifiedOwnerProof?
}

/** Parsed immutable local marker shape, not authorization to read any learner. */
internal data class FreshPendingMarker(
    val requestUuid: String,
    val incarnationUuid: String,
    val profileId: String,
    val createdAtMs: Long,
    val initialRole: String,
    val appRoot: String,
    val registrationRoot: String,
    val legacyDefaultPath: String,
    val rawAndBackupDirectories: List<String>,
    val reservedDirectory: String,
    val databasePath: String,
) {
    override fun toString(): String = "FreshPendingMarker"
}

internal data class FreshDecodedBinding(
    val pending: FreshPendingMarker,
    val databaseDevice: Long,
    val databaseInode: Long,
    val pendingSha256: String,
    val committedSha256: String,
) {
    override fun toString(): String = "FreshDecodedBinding"
}

/** Strict bounded decoder of the actual fresh producer's binary v1 records. */
internal object FreshQualifiedBindingCodec {
    const val MAX_RECORD_BYTES = 524_288
    private const val MAX_FIELD_BYTES = 4096
    private const val PENDING_TAG = "jahon-android-fresh-registration-pending-v1"
    private const val BINDING_TAG = "jahon-android-fresh-registration-binding-v1"
    private val sha = Regex("[0-9a-f]{64}")

    internal fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 255) }

    /**
     * Authenticating both byte digests is necessary but not sufficient: require
     * the exact canonical content, embedded pending record, expected scope and
     * paths. Decoder accepts no unconfirmed or marker-derived expectation.
     */
    fun decode(
        pendingBytes: ByteArray,
        committedBytes: ByteArray,
        published: PublishedFreshBindingExpectation?,
    ): FreshDecodedBinding? {
        val expected = published ?: return null
        return decodeExactComparison(pendingBytes, committedBytes, expected.comparisonFields())
    }

    /** Raw retained-success shape only, not a published expectation. */
    internal fun decodeRetainedSuccess(
        pendingBytes: ByteArray,
        committedBytes: ByteArray,
        binding: FreshCommittedQualifiedStoreBinding,
    ): FreshDecodedBinding? = decodeExactComparison(pendingBytes, committedBytes, binding.comparisonFields())

    // Raw shape validation only, never a publication/owner permission.
    private fun decodeExactComparison(
        pendingBytes: ByteArray,
        committedBytes: ByteArray,
        expected: FreshMarkerComparisonFields,
    ): FreshDecodedBinding? {
        if (pendingBytes.size !in 1..MAX_RECORD_BYTES || committedBytes.size !in 1..MAX_RECORD_BYTES ||
            !sha.matches(expected.pendingSha256) || !sha.matches(expected.committedSha256)
        ) return null
        // Freeze exact bounded arrays before hashing/parsing; never authenticate
        // one mutable buffer and parse a later changed one.
        val pendingInput = pendingBytes.copyOf()
        val committedInput = committedBytes.copyOf()
        if (sha256(pendingInput) != expected.pendingSha256 || sha256(committedInput) != expected.committedSha256) return null
        return try {
            val pending = parsePending(pendingInput) ?: return null
            if (pending.profileId != expected.scope.profileId ||
                pending.createdAtMs != expected.scope.profileCreatedAtMs ||
                pending.incarnationUuid != expected.scope.incarnationUuid ||
                pending.databasePath != expected.databasePath ||
                wireChild(pending.registrationRoot, "qualified-registration.pending") != expected.pendingRecordPath ||
                wireChild(pending.registrationRoot, "qualified-registration.binding") != expected.committedRecordPath ||
                !encodePending(pending).contentEquals(pendingInput)
            ) return null
            DataInputStream(ByteArrayInputStream(committedInput)).use { input ->
                if (input.field() != BINDING_TAG || input.readInt() != pendingInput.size) return null
                val embedded = ByteArray(pendingInput.size).also { input.readFully(it) }
                if (!embedded.contentEquals(pendingInput)) return null
                val device = input.readLong()
                val inode = input.readLong()
                if (inode == 0L || device != expected.databaseDevice || inode != expected.databaseInode ||
                    input.readInt() != 9 || input.read() != -1 ||
                    !encodeBinding(pendingInput, device, inode).contentEquals(committedInput)
                ) return null
                FreshDecodedBinding(pending, device, inode, expected.pendingSha256, expected.committedSha256)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parsePending(bytes: ByteArray): FreshPendingMarker? =
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            if (input.field() != PENDING_TAG) return null
            val request = input.field()
            val incarnation = input.field()
            val profile = input.field()
            val created = input.readLong()
            val role = input.field()
            val app = input.field()
            val root = input.field()
            val legacy = input.field()
            val count = input.readInt()
            if (count !in 1..64) return null
            val directories = List(count) { input.field() }
            val reserved = input.field()
            val database = input.field()
            if (input.read() != -1 || !canonicalUuid(request) || !canonicalUuid(incarnation) || request == incarnation ||
                profile != LearnerProfile.DEFAULT_PROFILE_ID || created !in 1L..MAX_QUALIFIED_STORE_CREATION_MS ||
                ProfileKind.entries.none { it.code == role } ||
                !absolutePath(app) || !strictChild(app, root) ||
                !absolutePath(legacy) || directories.distinct().size != count
            ) return null
            val legacyDirectory = wireParent(legacy) ?: return null
            val old = directories + legacyDirectory
            if (wireChild(legacyDirectory, UserDatabase.dbFileName(profile)) != legacy ||
                old.any { !strictChild(app, it) || it == root || strictChild(it, root) || strictChild(root, it) } ||
                reserved != wireChild(root, "qualified-new-" + incarnation) ||
                database != wireChild(reserved, UserDatabase.dbFileName(profile))
            ) return null
            FreshPendingMarker(request, incarnation, profile, created, role, app, root, legacy,
                directories.toList(), reserved, database)
        }

    private fun canonicalUuid(raw: String): Boolean =
        runCatching { UUID.fromString(raw).toString() == raw }.getOrDefault(false)

    // Android persists canonical POSIX paths regardless of the JVM host used to
    // inspect their wire bytes. Real file identity/descriptor checks remain separate.
    internal fun absolutePath(raw: String): Boolean =
        raw.startsWith('/') && raw.length > 1 && !raw.contains('\u0000') &&
            raw.substring(1).split('/').all { it.isNotEmpty() && it != "." && it != ".." }

    internal fun wireParent(path: String): String? =
        if (!absolutePath(path)) null else path.substringBeforeLast('/').ifEmpty { "/" }

    internal fun wireChild(parent: String, leaf: String): String =
        if (parent == "/") "/$leaf" else "$parent/$leaf"

    internal fun strictChild(parent: String, child: String): Boolean =
        absolutePath(parent) && absolutePath(child) && child.startsWith("$parent/")

    private fun DataInputStream.field(): String {
        val size = readInt()
        if (size !in 0..MAX_FIELD_BYTES) throw IOException("invalid marker field size")
        val bytes = ByteArray(size).also { readFully(it) }
        val decoded = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
        if (decoded.contains('\u0000') || !decoded.toByteArray(Charsets.UTF_8).contentEquals(bytes)) {
            throw IOException("invalid marker field")
        }
        return decoded
    }

    private fun encodePending(p: FreshPendingMarker): ByteArray = bytes {
        field(PENDING_TAG)
        field(p.requestUuid)
        field(p.incarnationUuid)
        field(p.profileId)
        writeLong(p.createdAtMs)
        field(p.initialRole)
        field(p.appRoot)
        field(p.registrationRoot)
        field(p.legacyDefaultPath)
        writeInt(p.rawAndBackupDirectories.size)
        for (directory in p.rawAndBackupDirectories) field(directory)
        field(p.reservedDirectory)
        field(p.databasePath)
    }

    private fun encodeBinding(pending: ByteArray, device: Long, inode: Long): ByteArray = bytes {
        field(BINDING_TAG)
        writeInt(pending.size)
        write(pending)
        writeLong(device)
        writeLong(inode)
        writeInt(9)
    }

    private fun bytes(action: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().let { buffer ->
            DataOutputStream(buffer).use { it.action() }
            buffer.toByteArray()
        }

    private fun DataOutputStream.field(value: String) {
        val encoded = value.toByteArray(Charsets.UTF_8)
        if (encoded.size > MAX_FIELD_BYTES || value.contains('\u0000')) throw IOException("invalid field")
        writeInt(encoded.size)
        write(encoded)
    }
}

/** Point-in-time read-only proof, not a durable permission or mounted writer. */
internal class VerifiedPublishedFreshBinding internal constructor(
    internal val historical: TrustedQualifiedStoreBinding,
    internal val published: PublishedFreshBindingExpectation,
    internal val receipt: LearnOwnerReceipt,
    internal val registry: QualifiedStoreRegistryObservation,
)

/**
 * Future fresh-specific read adapter. Only the first explicit registered default
 * layout is admitted; other registered-profile layouts need their own actual
 * mapping/provenance. No fallback to ordinary user.db or the old path helper's
 * logical basename. No Room creation/query, migration, marker repair or publish.
 */
internal object FreshQualifiedBindingReader {
    private data class Node(val device: Long, val inode: Long)
    private data class Read(val node: Node, val bytes: ByteArray)
    private data class FileEvidence(
        val decoded: FreshDecodedBinding,
        val root: Node,
        val directory: Node,
        val database: Node,
        val pending: Node,
        val committed: Node,
    )

    /**
     * Actual existing current owner/store fence and exact raw registry both
     * sides of marker IO/independent persisted owner verification. This helper
     * remains unmounted and cannot establish startup/descriptor exclusivity by
     * itself. The owner proof provider is a separate held future dependency.
     */
    suspend fun inspectForCurrentOwner(
        context: Context,
        userData: UserDataRepository,
        settings: SettingsRepository,
        registry: QualifiedStoreRegistryObservation,
        receipt: LearnOwnerReceipt,
        configured: FreshQualifiedPrivateConfiguration,
        mount: ExistingConfiguredQualifiedMount?,
        published: PublishedFreshBindingExpectation?,
        ownerProof: FreshMountedQualifiedOwnerProofSource,
    ): VerifiedPublishedFreshBinding? {
        val expected = published ?: return null
        val exactMount = mount ?: return null
        val configuration = configured.copy(knownRawAndBackupDirectories = configured.knownRawAndBackupDirectories.toList())
        if (registry.owner != receipt.settingsOwner || !registry.owner.registered ||
            receipt.mountedStore.profileId != receipt.profileId ||
            registry.owner.createdAtMs != expected.scope.profileCreatedAtMs ||
            receipt.profileId != expected.scope.profileId ||
            receipt.profileId != LearnerProfile.DEFAULT_PROFILE_ID ||
            receipt.mountedStore.database !== exactMount.database ||
            registry.registeredProfiles.size != 1 ||
            registry.registeredProfiles.single().let {
                it.id != receipt.profileId || it.createdAtMs != registry.owner.createdAtMs || it.kind != registry.owner.kind
            }
        ) return null
        if (!current(userData, settings, registry, receipt)) return null
        val first = withContext(Dispatchers.IO) {
            inspectMountedFiles(context, configuration, exactMount, expected)
        } ?: return null
        val persisted = try {
            ownerProof.readCurrentMountedOwner()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        if (persisted.receipt !== receipt || persisted.registry != registry ||
            persisted.persistedScope != expected.scope
        ) return null
        // Actual admission is not held over file I/O and final observation
        // does not authorize a future async read without re-admitting.
        if (!current(userData, settings, registry, receipt)) return null
        val second = withContext(Dispatchers.IO) {
            inspectMountedFiles(context, configuration, exactMount, expected)
        } ?: return null
        // The final IO can suspend with the old DB still open and a seemingly
        // unchanged Settings frame. Re-admit the exact raw registry and actual
        // repository attachment/mount AFTER the last metadata observation.
        // These are separate point-in-time checks, not an atomic future permit.
        if (first != second || !current(userData, settings, registry, receipt)) return null
        currentCoroutineContext().ensureActive()
        val stillOpen = try {
            exactMount.database.isOpen
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { false }
        if (settings.practicePresentation.value !== registry.presentation ||
            !registry.presentation.allows(registry.owner) || !stillOpen
        ) return null
        val binding = TrustedQualifiedStoreBinding(expected.scope.profileId, expected.scope.profileCreatedAtMs,
            expected.scope.incarnationUuid, expected.databasePath, second.database.device, second.database.inode)
        return VerifiedPublishedFreshBinding(binding, expected, receipt, registry)
    }

    private suspend fun current(
        userData: UserDataRepository,
        settings: SettingsRepository,
        registry: QualifiedStoreRegistryObservation,
        receipt: LearnOwnerReceipt,
    ): Boolean {
        currentCoroutineContext().ensureActive()
        return try {
            settings.readQualifiedStoreRegistry(registry.owner) == registry &&
                userData.withCurrentLearnOwnerReceipt(receipt) { } &&
                settings.readQualifiedStoreRegistry(registry.owner) == registry
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private fun inspectMountedFiles(
        context: Context,
        configured: FreshQualifiedPrivateConfiguration,
        mount: ExistingConfiguredQualifiedMount,
        expected: PublishedFreshBindingExpectation,
    ): FileEvidence? = try {
        if (Looper.myLooper() == Looper.getMainLooper() || !mount.database.isOpen ||
            mount.databaseName != expected.databasePath ||
            mount.database.openHelper.databaseName != mount.databaseName ||
            mount.databaseDirectory.path != File(expected.databasePath).parent
        ) null else {
            val result = inspectFiles(context, configured, expected.comparisonFields()) { pending, committed ->
                FreshQualifiedBindingCodec.decode(pending, committed, expected)
            }
            result?.takeIf {
                mount.database.isOpen && mount.database.openHelper.databaseName == mount.databaseName
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    /**
     * Actual bounded marker IO and native path observation used by synthetic
     * tests. This exposes decoded bytes only as evidence, never a trust binding.
     * The public internal owner method additionally verifies current mount,
     * raw registry and independent persisted owner proof.
     */
    internal fun inspectPublishedFiles(
        context: Context,
        configured: FreshQualifiedPrivateConfiguration,
        published: PublishedFreshBindingExpectation?,
    ): FreshDecodedBinding? {
        val expected = published ?: return null
        return inspectFiles(context, configured, expected.comparisonFields()) { pending, committed ->
            FreshQualifiedBindingCodec.decode(pending, committed, expected)
        }?.decoded
    }

    /**
     * Raw prepublication marker/path evidence from retained success fields.
     * Never constructs PublishedFreshBindingExpectation or historical trust.
     * The only write-capable caller consumes the producer's private success
     * before asking for this evidence, then verifies exact original startup.
     */
    internal fun inspectRetainedSuccess(
        context: Context,
        configured: FreshQualifiedPrivateConfiguration,
        binding: FreshCommittedQualifiedStoreBinding,
    ): FreshDecodedBinding? =
        inspectFiles(context, configured, binding.comparisonFields(), requirePristineRawDirectories = true) { pending, committed ->
            FreshQualifiedBindingCodec.decodeRetainedSuccess(pending, committed, binding)
        }?.decoded

    private fun inspectFiles(
        context: Context,
        configuration: FreshQualifiedPrivateConfiguration,
        expected: FreshMarkerComparisonFields,
        requirePristineRawDirectories: Boolean = false,
        decode: (ByteArray, ByteArray) -> FreshDecodedBinding?,
    ): FileEvidence? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        return try {
            val app = configuration.appPrivateRoot
            val root = configuration.registrationRoot
            if (context.applicationInfo.uid != Process.myUid() ||
                File(context.applicationInfo.dataDir).canonicalFile != app ||
                !FreshQualifiedBindingCodec.strictChild(app.path, root.path)
            ) return null
            val appNode = directory(app) ?: return null
            val rootNode = directory(root) ?: return null
            val pendingPath = File(root, "qualified-registration.pending")
            val committedPath = File(root, "qualified-registration.binding")
            if (pendingPath.path != expected.pendingRecordPath || committedPath.path != expected.committedRecordPath) return null
            val pending = readMarker(pendingPath) ?: return null
            val committed = readMarker(committedPath) ?: return null
            if (pending.node == committed.node) return null
            val decoded = decode(pending.bytes, committed.bytes) ?: return null
            val p = decoded.pending
            if (p.appRoot != app.path || p.registrationRoot != root.path ||
                p.legacyDefaultPath != configuration.exactLegacyDefaultDatabase.path ||
                p.rawAndBackupDirectories != configuration.knownRawAndBackupDirectories.map { it.path } ||
                configuration.exactLegacyDefaultDatabase != File(configuration.legacyDatabaseDirectory,
                    UserDatabase.dbFileName(LearnerProfile.DEFAULT_PROFILE_ID))
            ) return null
            // If ordinary legacy default startup has created anything in its old
            // DB directory, there is now an unresolved competing store.
            if (!legacyDirectoryEmptyOrAbsent(app, configuration.legacyDatabaseDirectory) ||
                (requirePristineRawDirectories &&
                    configuration.knownRawAndBackupDirectories.any { !legacyDirectoryEmptyOrAbsent(app, it) }) ||
                !absent(configuration.exactLegacyDefaultDatabase) ||
                !sidecars.all { absent(File(configuration.exactLegacyDefaultDatabase.path + it)) }
            ) return null
            // Role is not a durable learner identity: marker role is the original
            // creation role; current owner role is governed by the current receipt.
            val reserved = File(root, "qualified-new-" + expected.scope.incarnationUuid)
            val database = File(reserved, UserDatabase.dbFileName(expected.scope.profileId))
            if (reserved.path != p.reservedDirectory || database.path != expected.databasePath ||
                root.list()?.toSet() != setOf(pendingPath.name, committedPath.name, reserved.name)
            ) return null
            val reservedNode = directory(reserved, requirePrivate = true) ?: return null
            val db = regularPath(database) ?: return null
            if (db.device != expected.databaseDevice || db.inode != expected.databaseInode ||
                db == pending.node || db == committed.node ||
                !validDatabaseFootprint(reserved, database, db)
            ) return null
            // Re-read both exact bounded marker bytes after all path checks.
            // Same-inode mutation during the inspection cannot be accepted just
            // because inode metadata still looks unchanged.
            val pendingAgain = readMarker(pendingPath) ?: return null
            val committedAgain = readMarker(committedPath) ?: return null
            if (pendingAgain.node != pending.node || committedAgain.node != committed.node ||
                !pendingAgain.bytes.contentEquals(pending.bytes) || !committedAgain.bytes.contentEquals(committed.bytes) ||
                directory(app) != appNode || directory(root) != rootNode ||
                directory(reserved, requirePrivate = true) != reservedNode ||
                regularPath(database) != db || regularPath(pendingPath) != pending.node ||
                regularPath(committedPath) != committed.node ||
                root.list()?.toSet() != setOf(pendingPath.name, committedPath.name, reserved.name) ||
                !validDatabaseFootprint(reserved, database, db) ||
                !legacyDirectoryEmptyOrAbsent(app, configuration.legacyDatabaseDirectory) ||
                (requirePristineRawDirectories &&
                    configuration.knownRawAndBackupDirectories.any { !legacyDirectoryEmptyOrAbsent(app, it) })
            ) return null
            FileEvidence(decoded, rootNode, reservedNode, db, pending.node, committed.node)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private val sidecars = listOf("-wal", "-shm", "-journal")

    private fun node(stat: StructStat): Node? =
        Node(stat.st_dev, stat.st_ino).takeIf { stat.st_ino != 0L && stat.st_uid == Process.myUid() }

    private fun regular(stat: StructStat): Node? =
        if (OsConstants.S_ISREG(stat.st_mode) && stat.st_nlink == 1L) node(stat) else null

    private fun regularPath(file: File): Node? =
        if (!file.isAbsolute || file.canonicalFile != file) null else regular(Os.lstat(file.path))

    private fun directory(file: File, requirePrivate: Boolean = false): Node? {
        val stat = Os.lstat(file.path)
        return if (!file.isAbsolute || file.canonicalFile != file || !OsConstants.S_ISDIR(stat.st_mode) ||
            (requirePrivate && (stat.st_mode and 511) != 448)
        ) null else node(stat)
    }

    private fun absent(file: File): Boolean = try {
        Os.lstat(file.path)
        false
    } catch (e: ErrnoException) {
        e.errno == OsConstants.ENOENT
    }

    private fun legacyDirectoryEmptyOrAbsent(root: File, legacy: File): Boolean {
        if (!FreshQualifiedBindingCodec.strictChild(root.path, legacy.path)) return false
        var current = root
        for (part in legacy.path.removePrefix(root.path + File.separator).split(File.separator)) {
            current = File(current, part)
            if (absent(current)) return true
            if (directory(current) == null) return false
        }
        return legacy.list()?.isEmpty() == true
    }

    private fun validDatabaseFootprint(directory: File, database: File, node: Node): Boolean {
        val allowed = mutableSetOf(database.name)
        val nodes = mutableSetOf(node)
        for (suffix in sidecars) {
            val file = File(database.path + suffix)
            if (absent(file)) continue
            val n = regularPath(file) ?: return false
            if (!nodes.add(n)) return false
            allowed += file.name
        }
        return directory.list()?.toSet() == allowed
    }

    private fun readMarker(file: File): Read? {
        val expected = regularPath(file) ?: return null
        val oCloexec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) OsConstants.O_CLOEXEC else 0x80000
        val fd = Os.open(file.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or oCloexec, 0)
        try {
            val stat = Os.fstat(fd)
            if (regular(stat) != expected || stat.st_size !in 1L..FreshQualifiedBindingCodec.MAX_RECORD_BYTES.toLong()) return null
            val bytes = ByteArray(stat.st_size.toInt())
            var offset = 0
            while (offset < bytes.size) {
                val got = Os.read(fd, bytes, offset, bytes.size - offset)
                if (got <= 0) return null
                offset += got
            }
            val finalStat = Os.fstat(fd)
            if (Os.read(fd, ByteArray(1), 0, 1) != 0 || regular(finalStat) != expected ||
                finalStat.st_size != stat.st_size || regularPath(file) != expected
            ) return null
            return Read(expected, bytes)
        } finally { Os.close(fd) }
    }
}
