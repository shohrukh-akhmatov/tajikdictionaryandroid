package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.domain.model.LearnerProfile
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.util.Locale

enum class PreOpenInventoryClassification {
    PRISTINE,
    LEGACY_DETECTED,
    AMBIGUOUS_SIDECAR,
    UNREADABLE,
}

enum class PreOpenFileKind {
    DEFAULT_DB,
    PROFILE_SCOPED_DB,
    HIDDEN_DEFAULT_OR_GUEST_DB,
    SIDECAR_WAL,
    SIDECAR_SHM,
    SIDECAR_JOURNAL,
    OPAQUE_V1_V2_BACKUP,
    QUALIFIED_V3_BACKUP_CANDIDATE,
    UNKNOWN_OPAQUE_FILE,
    SYMLINK_ENTRY,
}

enum class PreOpenBackupFormat {
    OPAQUE_V1_V2,
    QUALIFIED_V3_CANDIDATE,
    UNKNOWN_OPAQUE,
}

/**
 * Caller-supplied proof summary for v3 qualified restore gating.
 * Opaque v1/v2 backups or unresolved legacy entries must never pass this gate.
 */
data class PreOpenBackupProof(
    val format: PreOpenBackupFormat,
    val isV3Qualified: Boolean,
    val learnerIncarnationUuid: String?,
    val sourceSha256: String?,
    val hasLegacyUnresolved: Boolean = false,
)

data class PreOpenFileEntry(
    val name: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val kind: PreOpenFileKind,
    val isHidden: Boolean,
    val headerClassification: String,
    val isOrphanSidecar: Boolean = false,
)

/**
 * Pure, read-only pre-open storage snapshot captured before [UserDatabase.create] runs.
 * Never deletes, moves, overwrites, opens SQLite/Room, or remaps numeric entry IDs.
 */
data class PreOpenStorageInventory(
    val classification: PreOpenInventoryClassification,
    val scannedAtEpochMs: Long,
    val databasesDirPath: String?,
    val filesDirPath: String?,
    val knownLegacyBackupDirPaths: List<String>,
    val entries: List<PreOpenFileEntry>,
    val unreadablePaths: List<String>,
    val ambiguousReasons: List<String>,
) {
    val isPristine: Boolean
        get() = classification == PreOpenInventoryClassification.PRISTINE

    val hasDefaultDb: Boolean
        get() = entries.any { it.kind == PreOpenFileKind.DEFAULT_DB }

    val hasProfileScopedDbs: Boolean
        get() = entries.any { it.kind == PreOpenFileKind.PROFILE_SCOPED_DB }

    val hasHiddenOrGuestDbs: Boolean
        get() = entries.any { it.kind == PreOpenFileKind.HIDDEN_DEFAULT_OR_GUEST_DB }

    val hasSidecars: Boolean
        get() = entries.any {
            it.kind == PreOpenFileKind.SIDECAR_WAL ||
                it.kind == PreOpenFileKind.SIDECAR_SHM ||
                it.kind == PreOpenFileKind.SIDECAR_JOURNAL
        }

    val hasOrphanSidecars: Boolean
        get() = entries.any { it.isOrphanSidecar }

    val hasOpaqueBackups: Boolean
        get() = entries.any {
            it.kind == PreOpenFileKind.OPAQUE_V1_V2_BACKUP ||
                it.kind == PreOpenFileKind.UNKNOWN_OPAQUE_FILE
        }

    val hasV3BackupCandidates: Boolean
        get() = entries.any { it.kind == PreOpenFileKind.QUALIFIED_V3_BACKUP_CANDIDATE }

    companion object {
        private const val DICTIONARY_DB_NAME = "dictionary.sqlite"
        private const val MAX_HEADER_BYTES = 4096
        private const val MAX_FILES_PER_DIR = 512
        private val SIDECAR_SUFFIXES = listOf("-wal", "-shm", "-journal")
        private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        private val PROFILE_DB_REGEX = Regex("^learning_[A-Za-z0-9_-]+\\.db$")
        private val DB_EXTENSIONS = listOf(".db", ".sqlite", ".sqlite3")
        private val BACKUP_EXTENSIONS = listOf(".json", ".bak", ".backup")
        private val BACKUP_NAME_MARKERS = listOf("backup", "favorites", "profile", "legacy", "guest", "export")
        private val IGNORED_FILES = setOf(
            DICTIONARY_DB_NAME,
            "$DICTIONARY_DB_NAME-wal",
            "$DICTIONARY_DB_NAME-shm",
            "$DICTIONARY_DB_NAME-journal",
        )
        private val DEFAULT_DB_NAME: String = UserDatabase.dbFileName(LearnerProfile.DEFAULT_PROFILE_ID)

        /**
         * Scans app-private storage directories strictly read-only without calling
         * `Context.getDatabasePath(...)` or `Context.getFilesDir()` (which may create dirs).
         */
        fun scan(
            databasesDir: File?,
            filesDir: File?,
            knownLegacyBackupDirs: List<File> = emptyList(),
            nowEpochMs: Long = System.currentTimeMillis(),
        ): PreOpenStorageInventory {
            val entries = mutableListOf<PreOpenFileEntry>()
            val unreadablePaths = mutableListOf<String>()
            val ambiguousReasons = mutableListOf<String>()

            if (databasesDir == null) {
                unreadablePaths += "databasesDir:null"
            } else {
                scanDatabaseDirectory(databasesDir, entries, unreadablePaths, ambiguousReasons)
            }

            val filesDirUnreadableBefore = unreadablePaths.size
            if (filesDir == null) {
                unreadablePaths += "filesDir:null"
            } else {
                scanFilesDirectory(filesDir, entries, unreadablePaths, ambiguousReasons)
            }
            val filesDirPositivelyAbsent = filesDir != null && !isSymlink(filesDir) &&
                !filesDir.exists() && unreadablePaths.size == filesDirUnreadableBefore
            val normalizedFilesDir = if (filesDirPositivelyAbsent) filesDir.toPath().normalize() else null

            val distinctBackupDirs = knownLegacyBackupDirs.distinctBy { it.path }
            for (backupDir in distinctBackupDirs) {
                if (normalizedFilesDir != null && !isSymlink(backupDir) && !backupDir.exists() &&
                    backupDir.toPath().normalize().startsWith(normalizedFilesDir)
                ) {
                    continue
                }
                scanBackupDirectory(backupDir, entries, unreadablePaths, ambiguousReasons)
            }

            val classification = when {
                unreadablePaths.isNotEmpty() -> PreOpenInventoryClassification.UNREADABLE
                ambiguousReasons.isNotEmpty() -> PreOpenInventoryClassification.AMBIGUOUS_SIDECAR
                entries.isNotEmpty() -> PreOpenInventoryClassification.LEGACY_DETECTED
                else -> PreOpenInventoryClassification.PRISTINE
            }

            return PreOpenStorageInventory(
                classification = classification,
                scannedAtEpochMs = nowEpochMs,
                databasesDirPath = databasesDir?.path,
                filesDirPath = filesDir?.path,
                knownLegacyBackupDirPaths = distinctBackupDirs.map { it.path },
                entries = entries.sortedBy { it.absolutePath },
                unreadablePaths = unreadablePaths.distinct(),
                ambiguousReasons = ambiguousReasons.distinct(),
            )
        }

        private fun listDirSafely(
            dir: File,
            unreadablePaths: MutableList<String>,
        ): Array<File>? = try {
            if (isSymlink(dir)) {
                unreadablePaths += "${dir.path}:symlink-root"
                null
            } else if (!dir.exists()) {
                val parent = dir.parentFile
                if (parent != null && !isSymlink(parent) && parent.exists() && parent.isDirectory && parent.canRead()) {
                    // Positively absent directory under a readable parent.
                    emptyArray()
                } else {
                    unreadablePaths += "${dir.path}:absent-with-unreadable-parent"
                    null
                }
            } else if (!dir.isDirectory) {
                unreadablePaths += "${dir.path}:not-a-directory"
                null
            } else if (!dir.canRead()) {
                unreadablePaths += "${dir.path}:unreadable"
                null
            } else {
                val children = dir.listFiles()
                if (children == null) {
                    unreadablePaths += "${dir.path}:list-failed"
                    null
                } else if (children.size > MAX_FILES_PER_DIR) {
                    unreadablePaths += "${dir.path}:entry-limit-exceeded"
                    null
                } else {
                    children
                }
            }
        } catch (_: SecurityException) {
            unreadablePaths += "${dir.path}:security-exception"
            null
        } catch (_: Exception) {
            unreadablePaths += "${dir.path}:io-exception"
            null
        }

        private fun scanDatabaseDirectory(
            dir: File,
            entries: MutableList<PreOpenFileEntry>,
            unreadablePaths: MutableList<String>,
            ambiguousReasons: MutableList<String>,
        ) {
            val children = listDirSafely(dir, unreadablePaths) ?: return
            if (children.isEmpty()) return

            val regularBaseNames = children
                .filter { !isSymlink(it) && it.isFile }
                .map { it.name }
                .toSet()

            for (child in children) {
                val name = child.name
                val lower = name.lowercase(Locale.ROOT)
                if (lower in IGNORED_FILES) continue

                if (isSymlink(child)) {
                    ambiguousReasons += "Symlink in databases dir: $name"
                    entries += PreOpenFileEntry(
                        name = name,
                        absolutePath = child.path,
                        sizeBytes = 0L,
                        kind = PreOpenFileKind.SYMLINK_ENTRY,
                        isHidden = name.startsWith("."),
                        headerClassification = "symlink-unfollowed",
                    )
                    continue
                }

                val sidecarSuffix = SIDECAR_SUFFIXES.firstOrNull { lower.endsWith(it) }
                if (sidecarSuffix != null) {
                    val baseName = name.dropLast(sidecarSuffix.length)
                    val baseExists = baseName in regularBaseNames
                    val size = safeLength(child, unreadablePaths) ?: continue
                    val kind = when (sidecarSuffix) {
                        "-wal" -> PreOpenFileKind.SIDECAR_WAL
                        "-shm" -> PreOpenFileKind.SIDECAR_SHM
                        else -> PreOpenFileKind.SIDECAR_JOURNAL
                    }
                    val orphan = !baseExists
                    if (orphan) {
                        ambiguousReasons += "Orphan sidecar without base DB: $name"
                    }
                    if (sidecarSuffix == "-journal" && size > 0L) {
                        ambiguousReasons += "Non-empty rollback journal: $name"
                    }
                    entries += PreOpenFileEntry(
                        name = name,
                        absolutePath = child.path,
                        sizeBytes = size,
                        kind = kind,
                        isHidden = name.startsWith("."),
                        headerClassification = if (size == 0L) "empty-sidecar" else "sidecar-bytes",
                        isOrphanSidecar = orphan,
                    )
                    continue
                }

                if (child.isDirectory) {
                    ambiguousReasons += "Unexpected subdirectory in databases dir: $name"
                    entries += PreOpenFileEntry(
                        name = name,
                        absolutePath = child.path,
                        sizeBytes = 0L,
                        kind = PreOpenFileKind.UNKNOWN_OPAQUE_FILE,
                        isHidden = name.startsWith("."),
                        headerClassification = "unexpected-directory",
                    )
                    continue
                }

                val size = safeLength(child, unreadablePaths) ?: continue
                val header = readHeaderClassification(child, size, unreadablePaths) ?: continue
                val kind = classifyDatabaseOrBackupFile(name, header)
                entries += PreOpenFileEntry(
                    name = name,
                    absolutePath = child.path,
                    sizeBytes = size,
                    kind = kind,
                    isHidden = name.startsWith("."),
                    headerClassification = header,
                )
            }
        }

        private fun scanFilesDirectory(
            dir: File,
            entries: MutableList<PreOpenFileEntry>,
            unreadablePaths: MutableList<String>,
            ambiguousReasons: MutableList<String>,
        ) {
            val children = listDirSafely(dir, unreadablePaths) ?: return
            if (children.isEmpty()) return

            val regularBaseNames = children
                .filter { !isSymlink(it) && it.isFile }
                .map { it.name }
                .toSet()

            for (child in children) {
                val name = child.name
                val lower = name.lowercase(Locale.ROOT)
                if (lower in IGNORED_FILES) continue
                if (child.isDirectory && !isSymlink(child)) continue

                val sidecarSuffix = SIDECAR_SUFFIXES.firstOrNull { lower.endsWith(it) }
                val isDbCandidate = DB_EXTENSIONS.any { lower.endsWith(it) } || lower.contains("user.db")
                val isBackupCandidate = BACKUP_EXTENSIONS.any { lower.endsWith(it) } ||
                    BACKUP_NAME_MARKERS.any { lower.contains(it) }

                if (!isDbCandidate && sidecarSuffix == null && !isBackupCandidate) continue

                if (isSymlink(child)) {
                    ambiguousReasons += "Symlink in files dir: $name"
                    entries += PreOpenFileEntry(
                        name = name,
                        absolutePath = child.path,
                        sizeBytes = 0L,
                        kind = PreOpenFileKind.SYMLINK_ENTRY,
                        isHidden = name.startsWith("."),
                        headerClassification = "symlink-unfollowed",
                    )
                    continue
                }

                val size = safeLength(child, unreadablePaths) ?: continue
                if (sidecarSuffix != null) {
                    val baseName = name.dropLast(sidecarSuffix.length)
                    val orphan = baseName !in regularBaseNames
                    val kind = when (sidecarSuffix) {
                        "-wal" -> PreOpenFileKind.SIDECAR_WAL
                        "-shm" -> PreOpenFileKind.SIDECAR_SHM
                        else -> PreOpenFileKind.SIDECAR_JOURNAL
                    }
                    if (orphan) {
                        ambiguousReasons += "Orphan sidecar in files dir: $name"
                    }
                    if (sidecarSuffix == "-journal" && size > 0L) {
                        ambiguousReasons += "Non-empty rollback journal in files dir: $name"
                    }
                    entries += PreOpenFileEntry(
                        name = name,
                        absolutePath = child.path,
                        sizeBytes = size,
                        kind = kind,
                        isHidden = name.startsWith("."),
                        headerClassification = if (size == 0L) "empty-sidecar" else "sidecar-bytes",
                        isOrphanSidecar = orphan,
                    )
                    continue
                }

                val header = readHeaderClassification(child, size, unreadablePaths) ?: continue
                val kind = classifyDatabaseOrBackupFile(name, header)
                entries += PreOpenFileEntry(
                    name = name,
                    absolutePath = child.path,
                    sizeBytes = size,
                    kind = kind,
                    isHidden = name.startsWith("."),
                    headerClassification = header,
                )
            }
        }

        private fun scanBackupDirectory(
            dir: File,
            entries: MutableList<PreOpenFileEntry>,
            unreadablePaths: MutableList<String>,
            ambiguousReasons: MutableList<String>,
        ) {
            val children = listDirSafely(dir, unreadablePaths) ?: return
            if (children.isEmpty()) return

            val regularBaseNames = children
                .filter { !isSymlink(it) && it.isFile }
                .map { it.name }
                .toSet()

            for (child in children) {
                val name = child.name
                val lower = name.lowercase(Locale.ROOT)
                if (isSymlink(child)) {
                    ambiguousReasons += "Symlink in backup dir: $name"
                    entries += PreOpenFileEntry(
                        name = name,
                        absolutePath = child.path,
                        sizeBytes = 0L,
                        kind = PreOpenFileKind.SYMLINK_ENTRY,
                        isHidden = name.startsWith("."),
                        headerClassification = "symlink-unfollowed",
                    )
                    continue
                }
                if (child.isDirectory) {
                    // Preserve nested opaque backup directory presence without deleting or descending blindly.
                    entries += PreOpenFileEntry(
                        name = name,
                        absolutePath = child.path,
                        sizeBytes = 0L,
                        kind = PreOpenFileKind.UNKNOWN_OPAQUE_FILE,
                        isHidden = name.startsWith("."),
                        headerClassification = "opaque-subdirectory",
                    )
                    continue
                }
                val size = safeLength(child, unreadablePaths) ?: continue
                val sidecarSuffix = SIDECAR_SUFFIXES.firstOrNull { lower.endsWith(it) }
                if (sidecarSuffix != null) {
                    val baseName = name.dropLast(sidecarSuffix.length)
                    val orphan = baseName !in regularBaseNames
                    val kind = when (sidecarSuffix) {
                        "-wal" -> PreOpenFileKind.SIDECAR_WAL
                        "-shm" -> PreOpenFileKind.SIDECAR_SHM
                        else -> PreOpenFileKind.SIDECAR_JOURNAL
                    }
                    if (orphan) {
                        ambiguousReasons += "Orphan sidecar in backup dir: $name"
                    }
                    if (sidecarSuffix == "-journal" && size > 0L) {
                        ambiguousReasons += "Non-empty rollback journal in backup dir: $name"
                    }
                    entries += PreOpenFileEntry(
                        name = name,
                        absolutePath = child.path,
                        sizeBytes = size,
                        kind = kind,
                        isHidden = name.startsWith("."),
                        headerClassification = if (size == 0L) "empty-sidecar" else "sidecar-bytes",
                        isOrphanSidecar = orphan,
                    )
                    continue
                }
                val header = readHeaderClassification(child, size, unreadablePaths) ?: continue
                val kind = classifyDatabaseOrBackupFile(name, header)
                entries += PreOpenFileEntry(
                    name = name,
                    absolutePath = child.path,
                    sizeBytes = size,
                    kind = kind,
                    isHidden = name.startsWith("."),
                    headerClassification = header,
                )
            }
        }

        private fun classifyDatabaseOrBackupFile(name: String, header: String): PreOpenFileKind {
            val lower = name.lowercase(Locale.ROOT)
            val isHidden = name.startsWith(".")
            return when {
                !isHidden && name == DEFAULT_DB_NAME -> PreOpenFileKind.DEFAULT_DB
                !isHidden && PROFILE_DB_REGEX.matches(name) -> PreOpenFileKind.PROFILE_SCOPED_DB
                isHidden && (DB_EXTENSIONS.any { lower.endsWith(it) } || lower.contains("user.db") || lower.contains("guest") || lower.contains("learning_")) ->
                    PreOpenFileKind.HIDDEN_DEFAULT_OR_GUEST_DB
                DB_EXTENSIONS.any { lower.endsWith(it) } || header == "sqlite3" ->
                    PreOpenFileKind.HIDDEN_DEFAULT_OR_GUEST_DB
                header == "qualified-v3-json-header" ->
                    PreOpenFileKind.QUALIFIED_V3_BACKUP_CANDIDATE
                header == "profiles-v1-json-header" || header == "legacy-json-header" ||
                    BACKUP_EXTENSIONS.any { lower.endsWith(it) } ->
                    PreOpenFileKind.OPAQUE_V1_V2_BACKUP
                else -> PreOpenFileKind.UNKNOWN_OPAQUE_FILE
            }
        }

        private fun isSymlink(file: File): Boolean = try {
            Files.isSymbolicLink(file.toPath())
        } catch (_: Exception) {
            false
        }

        private fun safeLength(file: File, unreadablePaths: MutableList<String>): Long? = try {
            file.length()
        } catch (_: SecurityException) {
            unreadablePaths += "${file.path}:length-security-exception"
            null
        } catch (_: Exception) {
            unreadablePaths += "${file.path}:length-io-exception"
            null
        }

        private fun readHeaderClassification(
            file: File,
            sizeBytes: Long,
            unreadablePaths: MutableList<String>,
        ): String? {
            if (!file.canRead()) {
                unreadablePaths += "${file.path}:unreadable-file"
                return null
            }
            if (sizeBytes == 0L) return "empty"
            return try {
                val limit = minOf(sizeBytes, MAX_HEADER_BYTES.toLong()).toInt()
                val buf = ByteArray(limit)
                val read = FileInputStream(file).use { input ->
                    var offset = 0
                    while (offset < limit) {
                        val n = input.read(buf, offset, limit - offset)
                        if (n <= 0) break
                        offset += n
                    }
                    offset
                }
                if (read <= 0) return "empty"
                val slice = buf.copyOf(read)
                if (slice.size >= SQLITE_MAGIC.size &&
                    slice.copyOfRange(0, SQLITE_MAGIC.size).contentEquals(SQLITE_MAGIC)
                ) {
                    return "sqlite3"
                }
                val text = slice.toString(Charsets.UTF_8)
                val trimmed = text.trimStart()
                when {
                    text.contains(QualifiedFavoriteBackup.FORMAT) || text.contains("qualifiedFavoriteVersion") ->
                        "qualified-v3-json-header"
                    text.contains(FavoritesBackup.PROFILE_BACKUP_FORMAT) ->
                        "profiles-v1-json-header"
                    trimmed.startsWith("[") || (trimmed.startsWith("{") && (
                        text.contains("\"favorites\"") ||
                            text.contains("\"flashcards\"") ||
                            text.contains("\"dailyLogs\"") ||
                            text.contains("\"profiles\"") ||
                            text.contains("\"version\"")
                        )) ->
                        "legacy-json-header"
                    else -> "opaque-bytes"
                }
            } catch (_: SecurityException) {
                unreadablePaths += "${file.path}:header-security-exception"
                null
            } catch (_: Exception) {
                unreadablePaths += "${file.path}:header-io-exception"
                null
            }
        }
    }
}

private val CANONICAL_UUID_REGEX =
    Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")

/**
 * Strict fail-closed restore gate for v3 qualified favorite backups.
 * Rejects unreadable/ambiguous inventory, opaque v1/v2 auto-merge, unresolved
 * legacy markers, missing owner match, or unverified readback.
 */
fun canAuthorizeV3QualifiedRestore(
    inventory: PreOpenStorageInventory,
    backupProof: PreOpenBackupProof?,
    currentOwnerMatches: Boolean,
    readbackVerified: Boolean,
): Boolean {
    if (inventory.classification == PreOpenInventoryClassification.UNREADABLE ||
        inventory.classification == PreOpenInventoryClassification.AMBIGUOUS_SIDECAR
    ) return false
    val proof = backupProof ?: return false
    if (!proof.isV3Qualified || proof.format != PreOpenBackupFormat.QUALIFIED_V3_CANDIDATE) return false
    if (proof.hasLegacyUnresolved) return false
    val incarnation = proof.learnerIncarnationUuid ?: return false
    if (!CANONICAL_UUID_REGEX.matches(incarnation)) return false
    val sha = proof.sourceSha256 ?: return false
    if (!SHA256_HEX_REGEX.matches(sha)) return false
    if (!currentOwnerMatches) return false
    if (!readbackVerified) return false
    return true
}
