package com.shohlabs.langlearn.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class PreOpenLegacyInventoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sqliteHeader(payload: String = "fixture"): ByteArray {
        val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        return magic + payload.toByteArray(Charsets.UTF_8)
    }

    @Test
    fun pristineAbsentAndEmptyDirectoriesClassifyAsPristineWithoutCreatingFiles() {
        val appRoot = tempFolder.newFolder("app")
        val absentDbDir = File(appRoot, "databases")
        val absentFilesDir = File(appRoot, "files")
        val absentBackupDir = File(absentFilesDir, "backups")

        val absentInventory = PreOpenStorageInventory.scan(
            databasesDir = absentDbDir,
            filesDir = absentFilesDir,
            knownLegacyBackupDirs = listOf(absentBackupDir),
            nowEpochMs = 1_000L,
        )
        assertEquals(PreOpenInventoryClassification.PRISTINE, absentInventory.classification)
        assertTrue(absentInventory.isPristine)
        assertTrue(absentInventory.entries.isEmpty())
        assertTrue(absentInventory.unreadablePaths.isEmpty())
        assertTrue(absentInventory.ambiguousReasons.isEmpty())
        // Read-only invariant: scanning absent dirs must never create them.
        assertFalse(absentDbDir.exists())
        assertFalse(absentFilesDir.exists())
        assertFalse(absentBackupDir.exists())

        assertTrue(absentDbDir.mkdirs())
        assertTrue(absentFilesDir.mkdirs())
        val emptyInventory = PreOpenStorageInventory.scan(
            databasesDir = absentDbDir,
            filesDir = absentFilesDir,
            knownLegacyBackupDirs = listOf(absentBackupDir),
            nowEpochMs = 2_000L,
        )
        assertEquals(PreOpenInventoryClassification.PRISTINE, emptyInventory.classification)
        assertTrue(emptyInventory.isPristine)
    }

    @Test
    fun ignoresBundledDictionarySqliteAndItsSidecars() {
        val dbDir = tempFolder.newFolder("databases")
        val filesDir = tempFolder.newFolder("files")
        File(dbDir, "dictionary.sqlite").writeBytes(sqliteHeader("dict"))
        File(dbDir, "dictionary.sqlite-wal").writeBytes(byteArrayOf(1, 2, 3))
        File(dbDir, "dictionary.sqlite-shm").writeBytes(byteArrayOf(4, 5, 6))
        File(dbDir, "dictionary.sqlite-journal").writeBytes(byteArrayOf())
        File(filesDir, "dictionary.sqlite").writeBytes(sqliteHeader("dict"))

        val inventory = PreOpenStorageInventory.scan(dbDir, filesDir)
        assertEquals(PreOpenInventoryClassification.PRISTINE, inventory.classification)
        assertTrue(inventory.entries.isEmpty())
    }

    @Test
    fun detectsDefaultDbProfileScopedDbAndNormalWalShmSidecars() {
        val dbDir = tempFolder.newFolder("databases")
        val filesDir = tempFolder.newFolder("files")
        val defaultDb = File(dbDir, "user.db").apply { writeBytes(sqliteHeader("default")) }
        val wal = File(dbDir, "user.db-wal").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val shm = File(dbDir, "user.db-shm").apply { writeBytes(byteArrayOf(5, 6)) }
        val childDb = File(dbDir, "learning_child_1.db").apply { writeBytes(sqliteHeader("child")) }
        val emptyJournal = File(dbDir, "learning_child_1.db-journal").apply { writeBytes(byteArrayOf()) }

        val snapshotBefore = listOf(defaultDb, wal, shm, childDb, emptyJournal).associate {
            it.name to it.readBytes().toList()
        }

        val inventory = PreOpenStorageInventory.scan(dbDir, filesDir)
        assertEquals(PreOpenInventoryClassification.LEGACY_DETECTED, inventory.classification)
        assertFalse(inventory.isPristine)
        assertTrue(inventory.hasDefaultDb)
        assertTrue(inventory.hasProfileScopedDbs)
        assertTrue(inventory.hasSidecars)
        assertFalse(inventory.hasOrphanSidecars)
        assertTrue(inventory.ambiguousReasons.isEmpty())
        assertEquals(5, inventory.entries.size)
        assertEquals("sqlite3", inventory.entries.first { it.name == "user.db" }.headerClassification)

        // Zero mutation or deletion of existing files.
        for ((name, bytes) in snapshotBefore) {
            val file = File(dbDir, name)
            assertTrue(file.exists())
            assertEquals(bytes, file.readBytes().toList())
        }
    }

    @Test
    fun classifiesOrphanSidecarsAndNonEmptyJournalAsAmbiguous() {
        val dbDir = tempFolder.newFolder("databases")
        val filesDir = tempFolder.newFolder("files")
        File(dbDir, "user.db-wal").writeBytes(byteArrayOf(1, 2, 3))
        File(dbDir, "learning_orphan.db-shm").writeBytes(byteArrayOf(4, 5))

        val orphanInventory = PreOpenStorageInventory.scan(dbDir, filesDir)
        assertEquals(PreOpenInventoryClassification.AMBIGUOUS_SIDECAR, orphanInventory.classification)
        assertTrue(orphanInventory.hasOrphanSidecars)
        assertTrue(orphanInventory.ambiguousReasons.any { it.contains("user.db-wal") })
        assertTrue(orphanInventory.ambiguousReasons.any { it.contains("learning_orphan.db-shm") })

        // Non-empty rollback journal next to an existing DB is also ambiguous.
        val dbDir2 = tempFolder.newFolder("databases_dirty")
        File(dbDir2, "user.db").writeBytes(sqliteHeader("dirty"))
        File(dbDir2, "user.db-journal").writeBytes(byteArrayOf(9, 8, 7, 6))
        val dirtyInventory = PreOpenStorageInventory.scan(dbDir2, filesDir)
        assertEquals(PreOpenInventoryClassification.AMBIGUOUS_SIDECAR, dirtyInventory.classification)
        assertFalse(dirtyInventory.hasOrphanSidecars)
        assertTrue(dirtyInventory.ambiguousReasons.any { it.contains("Non-empty rollback journal") })
    }

    @Test
    fun detectsHiddenDefaultAndLegacyGuestDatabasesWithoutDeleting() {
        val dbDir = tempFolder.newFolder("databases")
        val filesDir = tempFolder.newFolder("files")
        val hiddenDefault = File(dbDir, ".user.db").apply { writeBytes(sqliteHeader("hidden")) }
        val legacyGuest = File(dbDir, "guest_legacy.sqlite").apply { writeBytes(sqliteHeader("guest")) }

        val inventory = PreOpenStorageInventory.scan(dbDir, filesDir)
        assertEquals(PreOpenInventoryClassification.LEGACY_DETECTED, inventory.classification)
        assertTrue(inventory.hasHiddenOrGuestDbs)
        assertTrue(inventory.entries.any { it.name == ".user.db" && it.isHidden })
        assertTrue(inventory.entries.any { it.name == "guest_legacy.sqlite" && !it.isHidden })
        assertTrue(hiddenDefault.exists())
        assertTrue(legacyGuest.exists())
    }

    @Test
    fun detectsOpaqueV1V2AndV3CandidateBackupFilesByHeaderWithoutMutation() {
        val dbDir = tempFolder.newFolder("databases")
        val filesDir = tempFolder.newFolder("files")
        val backupDir = File(filesDir, "backups").apply { mkdirs() }
        val v1File = File(filesDir, "favorites_v1.json").apply {
            writeText("""{"version":1,"favorites":[{"entryId":7,"lang":"tg","headword":"об","preview":"water","addedAt":1}]}""")
        }
        val v2File = File(backupDir, "learning_export.json").apply {
            writeText("""{"format":"tajikdictionary.profile-backup","version":1,"profiles":[]}""")
        }
        val v3File = File(backupDir, "qualified_ops.json").apply {
            writeText("""{"format":"jahon-qualified-favorite-operations","version":3,"qualifiedFavoriteVersion":2}""")
        }
        val opaqueFile = File(backupDir, "legacy_blob.dat").apply {
            writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04))
        }

        val inventory = PreOpenStorageInventory.scan(dbDir, filesDir, listOf(backupDir))
        assertEquals(PreOpenInventoryClassification.LEGACY_DETECTED, inventory.classification)
        assertTrue(inventory.hasOpaqueBackups)
        assertTrue(inventory.hasV3BackupCandidates)
        assertEquals(
            PreOpenFileKind.OPAQUE_V1_V2_BACKUP,
            inventory.entries.first { it.name == "favorites_v1.json" }.kind,
        )
        assertEquals(
            PreOpenFileKind.OPAQUE_V1_V2_BACKUP,
            inventory.entries.first { it.name == "learning_export.json" }.kind,
        )
        assertEquals(
            PreOpenFileKind.QUALIFIED_V3_BACKUP_CANDIDATE,
            inventory.entries.first { it.name == "qualified_ops.json" }.kind,
        )
        assertEquals(
            PreOpenFileKind.UNKNOWN_OPAQUE_FILE,
            inventory.entries.first { it.name == "legacy_blob.dat" }.kind,
        )
        assertTrue(v1File.exists() && v2File.exists() && v3File.exists() && opaqueFile.exists())
    }

    @Test
    fun unreadableOrNonDirectoryRootsAndNullPathsFailClosed() {
        val dbDir = tempFolder.newFolder("databases")
        val regularFileAsDir = tempFolder.newFile("not_a_dir")
        val filesDir = tempFolder.newFolder("files")

        val nullDb = PreOpenStorageInventory.scan(null, filesDir)
        assertEquals(PreOpenInventoryClassification.UNREADABLE, nullDb.classification)
        assertFalse(nullDb.isPristine)

        val nullFiles = PreOpenStorageInventory.scan(dbDir, null)
        assertEquals(PreOpenInventoryClassification.UNREADABLE, nullFiles.classification)

        val fileAsDir = PreOpenStorageInventory.scan(regularFileAsDir, filesDir)
        assertEquals(PreOpenInventoryClassification.UNREADABLE, fileAsDir.classification)
        assertTrue(fileAsDir.unreadablePaths.any { it.contains("not-a-directory") })

        val missingParent = File(File(tempFolder.root, "nonexistent_parent"), "databases")
        val absentParentScan = PreOpenStorageInventory.scan(missingParent, filesDir)
        assertEquals(PreOpenInventoryClassification.UNREADABLE, absentParentScan.classification)
    }

    @Test
    fun symlinkEntryInDatabasesDirFailsClosedAsAmbiguous() {
        val dbDir = tempFolder.newFolder("databases")
        val filesDir = tempFolder.newFolder("files")
        val target = tempFolder.newFile("outside.db").apply { writeBytes(sqliteHeader("outside")) }
        val link = File(dbDir, "user.db")
        val created = try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
            true
        } catch (_: Exception) {
            false
        }
        assumeTrue("Host filesystem does not permit unprivileged symlinks", created)

        val inventory = PreOpenStorageInventory.scan(dbDir, filesDir)
        assertEquals(PreOpenInventoryClassification.AMBIGUOUS_SIDECAR, inventory.classification)
        assertTrue(inventory.entries.any { it.kind == PreOpenFileKind.SYMLINK_ENTRY })
    }

    @Test
    fun v3QualifiedRestoreGateEnforcesStrictFailClosedRules() {
        val pristine = PreOpenStorageInventory(
            classification = PreOpenInventoryClassification.PRISTINE,
            scannedAtEpochMs = 1L,
            databasesDirPath = "/app/databases",
            filesDirPath = "/app/files",
            knownLegacyBackupDirPaths = emptyList(),
            entries = emptyList(),
            unreadablePaths = emptyList(),
            ambiguousReasons = emptyList(),
        )
        val unreadable = pristine.copy(classification = PreOpenInventoryClassification.UNREADABLE)
        val ambiguous = pristine.copy(classification = PreOpenInventoryClassification.AMBIGUOUS_SIDECAR)
        val validUuid = "11111111-2222-3333-4444-555555555555"
        val validSha = "a".repeat(64)
        val validV3Proof = PreOpenBackupProof(
            format = PreOpenBackupFormat.QUALIFIED_V3_CANDIDATE,
            isV3Qualified = true,
            learnerIncarnationUuid = validUuid,
            sourceSha256 = validSha,
            hasLegacyUnresolved = false,
        )

        assertTrue(canAuthorizeV3QualifiedRestore(pristine, validV3Proof, currentOwnerMatches = true, readbackVerified = true))
        // Rejects unreadable and ambiguous inventory.
        assertFalse(canAuthorizeV3QualifiedRestore(unreadable, validV3Proof, currentOwnerMatches = true, readbackVerified = true))
        assertFalse(canAuthorizeV3QualifiedRestore(ambiguous, validV3Proof, currentOwnerMatches = true, readbackVerified = true))
        // Rejects missing or opaque v1/v2 backup proof (no auto-merge).
        assertFalse(canAuthorizeV3QualifiedRestore(pristine, null, currentOwnerMatches = true, readbackVerified = true))
        assertFalse(
            canAuthorizeV3QualifiedRestore(
                pristine,
                validV3Proof.copy(format = PreOpenBackupFormat.OPAQUE_V1_V2, isV3Qualified = false),
                currentOwnerMatches = true,
                readbackVerified = true,
            ),
        )
        // Rejects unresolved legacy entries.
        assertFalse(
            canAuthorizeV3QualifiedRestore(
                pristine,
                validV3Proof.copy(hasLegacyUnresolved = true),
                currentOwnerMatches = true,
                readbackVerified = true,
            ),
        )
        // Rejects invalid UUID or hash.
        assertFalse(
            canAuthorizeV3QualifiedRestore(
                pristine,
                validV3Proof.copy(learnerIncarnationUuid = "not-a-uuid"),
                currentOwnerMatches = true,
                readbackVerified = true,
            ),
        )
        assertFalse(
            canAuthorizeV3QualifiedRestore(
                pristine,
                validV3Proof.copy(sourceSha256 = "short"),
                currentOwnerMatches = true,
                readbackVerified = true,
            ),
        )
        // Rejects missing owner match or unverified readback.
        assertFalse(canAuthorizeV3QualifiedRestore(pristine, validV3Proof, currentOwnerMatches = false, readbackVerified = true))
        assertFalse(canAuthorizeV3QualifiedRestore(pristine, validV3Proof, currentOwnerMatches = true, readbackVerified = false))
    }
}
