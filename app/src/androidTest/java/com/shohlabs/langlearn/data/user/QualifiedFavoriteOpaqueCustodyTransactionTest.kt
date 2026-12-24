package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QualifiedFavoriteOpaqueCustodyTransactionTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val registration = QualifiedLearnerIncarnationEntity(
        1, "fixture-a", 42L, "11111111-1111-1111-1111-111111111111",
    )
    private val foreign = registration.copy(profileId = "fixture-b",
        incarnationUuid = "22222222-2222-2222-2222-222222222222")
    private val legacy = """{"favorites":[{"entryId":42,"headword":"old"}],"deletedFavoriteIds":[42],"future":{"n":1.25e2}}"""
        .toByteArray(Charsets.UTF_8)
    private val qualified = """{"format":"jahon-qualified-favorite-operations","version":3,"qualifiedFavoriteVersion":2,"learnerIncarnation":"11111111-1111-1111-1111-111111111111","operations":[],"legacyUnresolved":["old:42"]}"""
        .toByteArray(Charsets.UTF_8)

    private fun memoryDb() = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java).build()
    private fun digest(raw: ByteArray) = MessageDigest.getInstance("SHA-256").digest(raw)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private fun capture(db: UserDatabase, raw: ByteArray = legacy,
                        expected: QualifiedLearnerIncarnationEntity = registration, now: Long = 100L) =
        requireNotNull(QualifiedFavoriteOpaqueCustodyTransaction.Capture.create(
            db, true, expected, raw, digest(raw), now,
        ))
    private suspend fun submit(db: UserDatabase, raw: ByteArray = legacy, now: Long = 100L) =
        QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, capture(db, raw, now = now))
    private fun assertCustodied(result: QualifiedFavoriteOpaqueCustodyTransaction.Outcome, raw: ByteArray, kind: String) {
        assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Custodied(digest(raw), kind, raw.size), result)
    }

    @Test fun exactOpaqueLocalFileAndOldNumericRowsStayUnchangedOnCustodyAndReplay() = runBlocking {
        val db = memoryDb()
        val file = File.createTempFile("custody-fixture", ".json", context.cacheDir)
        try {
            file.writeBytes(legacy)
            val original = file.readBytes()
            val dao = db.qualifiedFavorites()
            dao.insertRegistration(registration)
            val favorite = FavoriteEntity(42L, "tg", "old", "old meaning", 3L)
            val card = FlashcardEntity(42L, "tg", "old", "old learning", 4, 9, 2.3, 15L,
                masteryStage = 3, recognitionReps = 5, isSuspended = 1)
            db.favorites().upsert(favorite)
            db.flashcards().upsert(card)
            val request = capture(db, original)
            original.fill(0) // capture must freeze its own exact copy.
            assertCustodied(QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, request),
                legacy, "legacy_single_unversioned")
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, request))
            assertCustodied(submit(db, now = 222L), legacy, "legacy_single_unversioned")
            val stored = requireNotNull(dao.inbox(registration.incarnationUuid, digest(legacy), "legacy_single_unversioned"))
            assertArrayEquals(legacy, stored.rawPayload)
            assertEquals(100L, stored.receivedAtMs)
            assertEquals(1, dao.inboxCount())
            assertEquals(listOf(registration), dao.registrations())
            assertArrayEquals(legacy, file.readBytes())
            assertEquals(favorite, db.favorites().get(42L))
            assertEquals(card, db.flashcards().get(42L))
            assertTrue(dao.allOperations().isEmpty())
            assertTrue(dao.allStates().isEmpty())
            assertTrue(db.dailyStats().getAll().isEmpty())
        } finally { db.close(); file.delete() }
    }

    @Test fun distinctSameOwnerFilesAreSeparateAndV3RemainsOpaque() = runBlocking {
        val db = memoryDb()
        try {
            val dao = db.qualifiedFavorites()
            dao.insertRegistration(registration)
            val array = """[{"entryId":42,"unknown":true}]""".toByteArray()
            assertCustodied(submit(db, array), array, "legacy_list")
            assertCustodied(submit(db, qualified), qualified, "qualified_v3_unresolved")
            val v1 = """{"version":1,"favorites":[]}""".toByteArray()
            val v2 = """{"version":2,"favorites":[]}""".toByteArray()
            assertCustodied(submit(db, v1), v1, "legacy_v1")
            assertCustodied(submit(db, v2), v2, "legacy_v2")
            assertEquals(4, dao.inboxCount())
            assertArrayEquals(qualified, requireNotNull(dao.inbox(registration.incarnationUuid,
                digest(qualified), "qualified_v3_unresolved")).rawPayload)
            assertTrue(dao.allOperations().isEmpty())
            assertTrue(dao.allStates().isEmpty())
            assertTrue(db.favorites().getAll().isEmpty())
        } finally { db.close() }
    }

    @Test fun malformedForeignWholeProfileAndWrongDigestNeverBecomeCustody() = runBlocking {
        val db = memoryDb()
        try {
            val dao = db.qualifiedFavorites()
            dao.insertRegistration(registration)
            val invalid = listOf(
                """{"profiles":[{"favorites":[]}]}""",
                """{"version":3,"favorites":[]}""",
                """{"version":1,"version":2,"favorites":[]}""",
                """{"favorites":[]} trailing""",
                """{"favorites":[],"future":"\u+041"}""",
                String(qualified, Charsets.UTF_8).replace(registration.incarnationUuid, foreign.incarnationUuid),
            )
            for (value in invalid) {
                val raw = value.toByteArray(Charsets.UTF_8)
                assertNull(QualifiedFavoriteOpaqueCustodyTransaction.Capture.create(
                    db, true, registration, raw, digest(raw), 100L))
            }
            assertNull(QualifiedFavoriteOpaqueCustodyTransaction.Capture.create(
                db, true, registration, legacy, "a".repeat(64), 100L))
            assertNull(QualifiedFavoriteOpaqueCustodyTransaction.Capture.create(
                db, false, registration, legacy, digest(legacy), 100L))
            assertEquals(0, dao.inboxCount())
        } finally { db.close() }
    }

    @Test fun noBootstrapWrongStoreOrRetiredCaptureCanWrite() = runBlocking {
        val db = memoryDb()
        val other = memoryDb()
        try {
            val dao = db.qualifiedFavorites()
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied, submit(db))
            assertTrue(dao.registrations().isEmpty())
            dao.insertRegistration(registration)
            other.qualifiedFavorites().insertRegistration(registration)
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(other, registration, capture(db)))
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(db, foreign, capture(db)))
            val revoked = capture(db)
            revoked.revoke()
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, revoked))
            assertEquals(0, dao.inboxCount())
            assertEquals(0, other.qualifiedFavorites().inboxCount())
        } finally { db.close(); other.close() }
    }

    @Test fun conflictingDigestSourceBytesAndForeignInboxDenyWithoutReplacing() = runBlocking {
        for (kind in 0..2) {
            val db = memoryDb()
            try {
                val dao = db.qualifiedFavorites()
                dao.insertRegistration(registration)
                val row = when (kind) {
                    0 -> QualifiedBackupInboxEntity(foreign.incarnationUuid, digest(legacy),
                        "legacy_single_unversioned", legacy.size, legacy, 55L)
                    1 -> QualifiedBackupInboxEntity(registration.incarnationUuid, digest(legacy),
                        "legacy_list", legacy.size, legacy, 55L)
                    else -> QualifiedBackupInboxEntity(registration.incarnationUuid, digest(legacy),
                        "legacy_single_unversioned", legacy.size, ByteArray(legacy.size) { 0x2A }, 55L)
                }
                dao.appendInbox(row)
                assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied, submit(db))
                val actual = requireNotNull(dao.inbox(row.learnerIncarnationUuid, row.payloadSha256, row.sourceKind))
                assertArrayEquals(row.rawPayload, actual.rawPayload)
                assertEquals(55L, actual.receivedAtMs)
                assertEquals(1, dao.inboxCount())
            } finally { db.close() }
        }
    }

    @Test fun actualSqlFailureAfterInsertRollsBackAndConsumesCapture() = runBlocking {
        val db = memoryDb()
        try {
            val dao = db.qualifiedFavorites()
            dao.insertRegistration(registration)
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER fixture_abort AFTER INSERT ON qualified_backup_inbox " +
                    "BEGIN UPDATE qualified_backup_inbox SET rawPayload = x'00'; END",
            )
            val request = capture(db)
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Unknown,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, request))
            assertEquals(0, dao.inboxCount())
            assertEquals(listOf(registration), dao.registrations())
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, request))
        } finally { db.close() }
    }

    @Test fun nestedRoomTransactionCannotMutateOrAcknowledgeAndConsumesCapture() = runBlocking {
        val db = memoryDb()
        try {
            val dao = db.qualifiedFavorites()
            dao.insertRegistration(registration)
            val direct = capture(db)
            db.withTransaction {
                assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                    QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, direct))
                assertEquals(0, dao.inboxCount())
            }
            assertEquals(0, dao.inboxCount())
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, direct))

            // This deliberately inherits Room's coroutine transaction context
            // while changing dispatcher. The fixture must pass natively before
            // any future mounted adapter can claim this entrance is denied.
            val hopped = capture(db)
            db.withTransaction {
                val outcome = withContext(Dispatchers.IO) {
                    QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, hopped)
                }
                assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied, outcome)
                assertEquals(0, dao.inboxCount())
            }
            assertEquals(0, dao.inboxCount())
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, hopped))
        } finally { db.close() }
    }

    @Test fun unopenedCapturedStoreIsDeniedWithoutOpeningOrReuse() = runBlocking {
        val db = memoryDb()
        try {
            assertTrue(!db.isOpen)
            val request = capture(db)
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, request))
            assertTrue(!db.isOpen)
            db.qualifiedFavorites().insertRegistration(registration)
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, request))
            assertEquals(0, db.qualifiedFavorites().inboxCount())
        } finally { db.close() }
    }

    @Test fun queuedCaptureRetiredBeforeActualRoomAdmissionCannotWrite() = runBlocking {
        val armed = AtomicBoolean(false)
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val db = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            .setQueryCallback(object : RoomDatabase.QueryCallback {
                override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) {
                    if (sqlQuery.trim().equals("SELECT * FROM qualified_learner_incarnation LIMIT 2", ignoreCase = true) &&
                        armed.compareAndSet(true, false)
                    ) {
                        entered.complete(Unit)
                        check(release.await(10, TimeUnit.SECONDS))
                    }
                }
            }, Executor { it.run() }).build()
        try {
            db.qualifiedFavorites().insertRegistration(registration)
            val request = capture(db)
            armed.set(true)
            val pending = async { QualifiedFavoriteOpaqueCustodyTransaction.apply(db, registration, request) }
            try {
                withTimeout(5_000) { entered.await() }
                request.revoke()
            } finally { release.countDown() }
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied, pending.await())
            assertEquals(0, db.qualifiedFavorites().inboxCount())
        } finally { release.countDown(); db.close() }
    }

    @Test fun aggregateByteLimitDeniesNewFileWithoutEviction() = runBlocking {
        val db = memoryDb()
        try {
            val dao = db.qualifiedFavorites()
            dao.insertRegistration(registration)
            // Synthetic fixed-length BLOBs test metadata accounting without
            // materializing unrelated payloads into a CursorWindow.
            for (i in 1..4) {
                db.openHelper.writableDatabase.execSQL(
                    """INSERT INTO qualified_backup_inbox
                       (learnerIncarnationUuid,payloadSha256,sourceKind,byteLength,rawPayload,receivedAtMs)
                       VALUES (?,?,?,?,zeroblob(?),?)""",
                    arrayOf<Any>(registration.incarnationUuid, i.toString().repeat(64), "legacy_single_unversioned",
                        5_000_000, 5_000_000, 100L),
                )
            }
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied, submit(db))
            assertEquals(4, dao.inboxCount())
            assertEquals(listOf(registration), dao.registrations())
        } finally { db.close() }
    }

    @Test fun largeOpaquePayloadUsesBoundedReadbackAndFiniteSlotCount() = runBlocking {
        val db = memoryDb()
        try {
            val dao = db.qualifiedFavorites()
            dao.insertRegistration(registration)
            val large = ("{\"favorites\":[],\"future\":\"" + "x".repeat(2_200_000) + "\"}")
                .toByteArray()
            assertCustodied(submit(db, large), large, "legacy_single_unversioned")
            assertCustodied(submit(db, large, 200L), large, "legacy_single_unversioned")
            for (i in 1 until QualifiedFavoriteOpaqueCustodyTransaction.MAX_FILES) {
                val raw = """{"favorites":[],"future":$i}""".toByteArray()
                assertCustodied(submit(db, raw), raw, "legacy_single_unversioned")
            }
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.MAX_FILES, dao.inboxCount())
            assertEquals(QualifiedFavoriteOpaqueCustodyTransaction.Outcome.Denied,
                submit(db, """{"favorites":[],"future":"overflow"}""".toByteArray()))
            assertCustodied(submit(db, large, 300L), large, "legacy_single_unversioned")
        } finally { db.close() }
    }
}
