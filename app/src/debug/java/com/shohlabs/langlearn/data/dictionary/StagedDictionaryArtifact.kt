package com.shohlabs.langlearn.data.dictionary

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest

/** Explicit Debug staging only: use this handle and its witness together. */
internal class WitnessedDictionary private constructor(
    override val database: SQLiteDatabase,
    override val sha256: String,
) : StagedDictionaryWitness {
    fun repository(context: Context): DictionaryRepository =
        DictionaryRepository(DictionaryDatabase.forStagedWitness(context.applicationContext, this))

    companion object {
        fun open(
            context: Context,
            packagedSha256: String,
            packagedBytes: Long,
        ): WitnessedDictionary? = try {
            val path = StagedDictionaryArtifact.admit(
                File(context.noBackupFilesDir, "core05-dictionary-witness-v1"),
                packagedSha256, packagedBytes,
            ) { context.assets.open("dictionary.sqlite") }
            path?.let {
                val db = SQLiteDatabase.openDatabase(
                    it.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                )
                WitnessedDictionary(db, packagedSha256)
            }
        } catch (_: SQLiteException) {
            null
        }
    }
}

/** Only this private namespace writes candidates. Published slots are never repointed. */
internal object StagedDictionaryArtifact {
    private val hex = Regex("[0-9a-f]{64}")
    private val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private val writable = setOf(
        PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_WRITE, PosixFilePermission.OTHERS_WRITE,
    )
    private const val MAX_TEST_BYTES = 64L * 1024 * 1024

    fun admit(directory: File, expectedSha: String, expectedBytes: Long, asset: () -> InputStream): File? {
        if (!hex.matches(expectedSha) || expectedBytes !in 100L..MAX_TEST_BYTES) return null
        return try {
            admitInside(directory, expectedSha, expectedBytes, asset)
        } catch (_: IOException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun admitInside(directory: File, expectedSha: String, expectedBytes: Long, asset: () -> InputStream): File? {
        val root = directory.toPath()
        Files.createDirectories(root)
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) return null
        val slot = root.resolve("dictionary.sqlite")
        if (hasSidecars(slot.toFile())) return null
        if (Files.exists(slot, NOFOLLOW_LINKS)) {
            return slot.toFile().takeIf { sealed(it) && matches(it, expectedSha, expectedBytes) }
        }

        // Fixed candidate bounds disk use and gives only one publisher ownership.
        val pending = root.resolve("dictionary.copying")
        try {
            Files.createFile(pending)
        } catch (_: FileAlreadyExistsException) {
            return null
        }
        try {
            asset().use { input ->
                FileOutputStream(pending.toFile()).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var remaining = expectedBytes
                    while (remaining > 0) {
                        val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (n <= 0) return null
                        output.write(buffer, 0, n)
                        remaining -= n
                    }
                    if (input.read() != -1) return null
                    output.fd.sync()
                }
            }
            Files.setPosixFilePermissions(pending, setOf(PosixFilePermission.OWNER_READ))
            if (!matches(pending.toFile(), expectedSha, expectedBytes)) return null
            // Publish the verified inode without replacing an existing file. The private
            // namespace and lack of other writers are required; the link is not an OS seal.
            Files.createLink(slot, pending)
            return slot.toFile().takeIf(::sealed)
        } finally {
            Files.deleteIfExists(pending)
        }
    }

    private fun sealed(file: File): Boolean {
        val path = file.toPath()
        return Files.isRegularFile(path, NOFOLLOW_LINKS) &&
            Files.getPosixFilePermissions(path, NOFOLLOW_LINKS).none { it in writable } &&
            !hasSidecars(file)
    }

    private fun hasSidecars(file: File): Boolean = listOf("-wal", "-shm", "-journal").any { suffix ->
        Files.exists(file.toPath().resolveSibling(file.name + suffix), NOFOLLOW_LINKS)
    }

    private fun matches(file: File, expectedSha: String, expectedBytes: Long): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        DataInputStream(file.inputStream().buffered()).use { input ->
            val header = ByteArray(100)
            input.readFully(header)
            if (!header.copyOfRange(0, magic.size).contentEquals(magic) ||
                header[18] != 1.toByte() || header[19] != 1.toByte()) return false
            digest.update(header)
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var remaining = expectedBytes - header.size
            while (remaining > 0) {
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (n <= 0) return false
                digest.update(buffer, 0, n)
                remaining -= n
            }
            if (input.read() != -1) return false
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == expectedSha
    }
}
