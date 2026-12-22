package com.shohlabs.langlearn.data.dictionary

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.system.Os
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.domain.model.Language
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QualifiedDictionaryEntryFixtureTest {
    private fun database(): SQLiteDatabase =
        SQLiteDatabase.create(null).also { db ->
            db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY, lang TEXT, headword TEXT, pos TEXT)")
            db.execSQL("CREATE TABLE translations(id INTEGER PRIMARY KEY, from_id INTEGER, to_id INTEGER, position INTEGER, note TEXT)")
            db.execSQL("INSERT INTO entries VALUES(42, 'tg', 'китоб', NULL)")
            db.execSQL("INSERT INTO entries VALUES(91, 'en', 'book', 'n')")
            db.execSQL("INSERT INTO entries VALUES(92, 'ru', 'книга', NULL)")
            // Insert out of order; actual query orders by raw relation ID.
            db.execSQL("INSERT INTO translations VALUES(11, 42, 92, 1, '')")
            db.execSQL("INSERT INTO translations VALUES(7, 42, 91, 0, NULL)")
        }

    @Test
    fun actualSqlReadsEntireEntryAndSeparatesDisplayTarget() {
        database().use { db ->
            val en = requireNotNull(readQualifiedEntryRows(db, 42, Language.ENGLISH))
            val ru = requireNotNull(readQualifiedEntryRows(db, 42, Language.RUSSIAN))
            assertEquals("36a0013ffe72a6daf0da775b257c8e690ae545eedd1287af7fbf9e7fbf7487ae", en.fingerprint)
            assertEquals(en.fingerprint, ru.fingerprint)
            assertEquals("book", en.preview)
            assertEquals("книга", ru.preview)
            assertEquals(1, en.partnerRelationCount)
            assertEquals(1, ru.partnerRelationCount)
            assertNull(readQualifiedEntryRows(db, 42, Language.UZBEK))
            assertNull(readQualifiedEntryRows(db, 42, Language.TAJIK))
            assertNull(readQualifiedEntryRows(db, 99, Language.ENGLISH))
        }
    }

    @Test
    fun actualSqlRejectsOrphanDuplicateBadTypesAndInvalidRawUtf8() {
        database().use { db ->
            db.execSQL("INSERT INTO translations VALUES(15, 42, 999, 2, NULL)")
            assertNull(readQualifiedEntryRows(db, 42, Language.ENGLISH))
            db.execSQL("DELETE FROM translations WHERE id = 15")
            db.execSQL("INSERT INTO translations VALUES(15, 42, 91, 2, NULL)")
            assertNull(readQualifiedEntryRows(db, 42, Language.ENGLISH))
            db.execSQL("DELETE FROM translations WHERE id = 15")
            db.execSQL("UPDATE translations SET position = 'invalid' WHERE id = 7")
            assertNull(readQualifiedEntryRows(db, 42, Language.ENGLISH))
            db.execSQL("UPDATE translations SET position = 0 WHERE id = 7")
            db.execSQL("UPDATE entries SET headword = CAST(X'C3' AS TEXT) WHERE id = 91")
            assertNull(readQualifiedEntryRows(db, 42, Language.ENGLISH))
            db.execSQL("UPDATE entries SET headword = CAST(X'410042' AS TEXT) WHERE id = 91")
            assertNull(readQualifiedEntryRows(db, 42, Language.ENGLISH))
            db.execSQL("UPDATE entries SET headword = 'book' WHERE id = 91")
            db.execSQL("UPDATE translations SET note = X'41' WHERE id = 7")
            assertNull(readQualifiedEntryRows(db, 42, Language.ENGLISH))
        }
    }

    @Test
    fun actualSqlDeclinesNonUtf8DatabaseBeforeRawTextQualification() {
        SQLiteDatabase.create(null).use { db ->
            db.execSQL("PRAGMA encoding = 'UTF-16le'")
            db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY, lang TEXT, headword TEXT, pos TEXT)")
            db.rawQuery("PRAGMA encoding", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("UTF-16le", cursor.getString(0))
            }
            db.execSQL("INSERT INTO entries VALUES(42, 'tg', 'китоб', NULL)")
            assertNull(readQualifiedEntryRows(db, 42, Language.ENGLISH))
        }
    }

    @Test
    fun packageProofDeclinesMainThreadBeforeOpeningOrHashing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // The real loader must return nil before touching the shipped asset.
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            assertNull(DictionaryDatabase(context).immutablePackagePin())
        }
    }

    @Test
    fun packageSidecarProbeRejectsDanglingSymlinkAndUnknownStatError() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(context.cacheDir, "package-sidecar-fixture-${java.util.UUID.randomUUID()}")
        assertTrue(dir.mkdirs())
        try {
            val target = File(dir, "fixture.sqlite")
            target.writeText("abc")
            assertTrue(dictionaryPackageNoSidecars(target.canonicalPath))
            val sidecar = File(target.path + "-wal")
            // A dangling link is present even though File.exists() follows it.
            Os.symlink(File(dir, "not-present").absolutePath, sidecar.absolutePath)
            assertFalse(sidecar.exists())
            assertFalse(dictionaryPackageNoSidecars(target.canonicalPath))
            assertNull(dictionaryPackageFileStamp(target))
            assertTrue(sidecar.delete())
            // ENOTDIR, not ENOENT, must not count as proven absence.
            assertFalse(dictionaryPackageNoSidecars(File(target, "child").absolutePath))
            assertNotEquals(null, dictionaryPackageFileStamp(target))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun packageFileStampRejectsSidecarsAndDistinguishesReplacement() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(context.cacheDir, "package-pin-fixture-${java.util.UUID.randomUUID()}")
        assertTrue(dir.mkdirs())
        try {
            val target = File(dir, "fixture.sqlite")
            target.writeText("abc")
            val original = requireNotNull(dictionaryPackageFileStamp(target))
            assertEquals(original, dictionaryPackageFileStamp(target))
            for (suffix in listOf("-wal", "-shm", "-journal")) {
                val sidecar = File(target.path + suffix)
                sidecar.writeText("fixture")
                assertNull(dictionaryPackageFileStamp(target))
                assertTrue(sidecar.delete())
            }
            val old = File(dir, "old.sqlite")
            assertTrue(target.renameTo(old))
            target.writeText("abc") // Same bytes/size, different live file identity.
            assertNotEquals(original, dictionaryPackageFileStamp(target))
        } finally {
            dir.deleteRecursively()
        }
    }
}
