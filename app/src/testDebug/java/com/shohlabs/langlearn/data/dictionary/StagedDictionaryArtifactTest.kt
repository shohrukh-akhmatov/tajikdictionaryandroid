package com.shohlabs.langlearn.data.dictionary

import java.io.File
import java.security.MessageDigest
import java.sql.DriverManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StagedDictionaryArtifactTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun fixture(): ByteArray {
        val file = File(temporary.root, "source.sqlite")
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { db ->
            db.createStatement().use { stmt ->
                stmt.execute("CREATE TABLE item (id INTEGER PRIMARY KEY, meaning TEXT NOT NULL)")
                stmt.execute("INSERT INTO item VALUES (1, 'synthetic')")
            }
        }
        return file.readBytes()
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) }

    @Test fun verifiesOncePerAdmissionAndNeverReplacesPublishedSlot() {
        val bytes = fixture()
        val directory = temporary.newFolder()
        val slot = checkNotNull(StagedDictionaryArtifact.admit(directory, sha(bytes), bytes.size.toLong()) { bytes.inputStream() })
        assertArrayEquals(bytes, slot.readBytes())
        assertEquals(slot, StagedDictionaryArtifact.admit(directory, sha(bytes), bytes.size.toLong()) {
            error("Must not recopy a sealed slot")
        })
        assertNull(StagedDictionaryArtifact.admit(directory, "0".repeat(64), bytes.size.toLong()) {
            error("Must not replace a sealed slot")
        })
        File(directory, "dictionary.sqlite-wal").writeText("synthetic sidecar")
        assertNull(StagedDictionaryArtifact.admit(directory, sha(bytes), bytes.size.toLong()) { bytes.inputStream() })
        assertArrayEquals(bytes, slot.readBytes())
        assertEquals("synthetic sidecar", File(directory, "dictionary.sqlite-wal").readText())
    }

    @Test fun rejectsWrongHashWrongLengthWalHeaderAndAbandonedCandidate() {
        val bytes = fixture()
        val root = temporary.newFolder()
        assertNull(StagedDictionaryArtifact.admit(root, "0".repeat(64), bytes.size.toLong()) { bytes.inputStream() })
        assertNull(StagedDictionaryArtifact.admit(root, sha(bytes), bytes.size.toLong() - 1) { bytes.inputStream() })
        val wal = bytes.clone().also { it[18] = 2 }
        assertNull(StagedDictionaryArtifact.admit(root, sha(wal), wal.size.toLong()) { wal.inputStream() })
        assertFalse(File(root, "dictionary.sqlite").exists())
        assertFalse(File(root, "dictionary.copying").exists())
        File(root, "dictionary.copying").writeText("earlier caller")
        assertNull(StagedDictionaryArtifact.admit(root, sha(bytes), bytes.size.toLong()) { bytes.inputStream() })
        assertEquals("earlier caller", File(root, "dictionary.copying").readText())
    }
}
