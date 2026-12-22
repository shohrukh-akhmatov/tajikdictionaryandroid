package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.QualifiedFavoriteBackup as Q
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import java.io.Closeable
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QualifiedFavoriteStoreReaderTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val incarnation = "00000000-0000-4000-8000-000000000001"
    private fun id(number: Int) = "00000000-0000-4000-8000-" + number.toString().padStart(12, '0')
    private fun database() = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java).build()

    private class Fixture(
        val settings: SettingsRepository,
        val user: UserDataRepository,
        val defaultDb: UserDatabase,
        val db: UserDatabase,
        val origin: DictionaryStudyOrigin,
        val receipt: LearnOwnerReceipt,
        val frame: PracticePresentation,
        val scope: QualifiedFavoriteReadScope,
    ) : Closeable {
        override fun close() { defaultDb.close(); db.close() }

        suspend fun mountRead(
            routeCurrent: () -> Boolean,
            publish: (QualifiedFavoriteReadSnapshot) -> Unit,
        ): Boolean = user.readQualifiedLearningSnapshots(receipt, origin, frame, scope, routeCurrent, publish)
    }

    private suspend fun fixture(): Fixture {
        val settings = SettingsRepository(MemoryStore())
        settings.updatePurchases(StudyPlan.PRO, null)
        val learner = requireNotNull(settings.addProfile("Reader fixture", "", "", ProfileKind.ADULT, nowMs = 42L))
        settings.setMode(DictionaryMode.TJ_EN)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val defaultDb = database()
        val db = database()
        val user = UserDataRepository(defaultDb, initialSettings = settings) { db }
        user.switchProfile(learner.id)
        db.favorites().getAll()
        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        val receipt = requireNotNull(user.captureLearnOwnerReceipt(origin.owner))
        return Fixture(settings, user, defaultDb, db, origin, receipt, settings.practicePresentation.value,
            QualifiedFavoriteReadScope(learner.id, 42L, incarnation))
    }

    private suspend fun register(f: Fixture) {
        f.db.qualifiedFavorites().insertRegistration(QualifiedLearnerIncarnationEntity(
            1, f.scope.profileId, f.scope.profileCreatedAtMs, f.scope.incarnationUuid,
        ))
    }

    private fun row(n: Int, kind: Q.Kind = Q.Kind.SAVE, parent: Int? = null, packageKey: String = "a",
                    entry: Long = 42L, preview: String = "book", owner: String = incarnation) =
        QualifiedFavoriteOperationEntity(id(n), owner, parent?.let(::id), kind.wire,
            packageKey.repeat(64), entry, "b".repeat(64), "tg", "китоб", preview, "en", 100L, n.toLong())

    private fun state(row: QualifiedFavoriteOperationEntity) = QualifiedFavoriteStateEntity(
        row.learnerIncarnationUuid, row.packageSha256, row.entryId, row.rowFingerprint,
        row.operationId, row.kind, row.lang, row.headword, row.preview, row.previewTarget, row.addedAtMs,
    )

    private suspend fun putInbox(f: Fixture, owner: String): QualifiedBackupInboxEntity {
        val raw = byteArrayOf(91, 93)
        val digest = MessageDigest.getInstance("SHA-256").digest(raw)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        val inbox = QualifiedBackupInboxEntity(owner, digest, "legacy_list", raw.size, raw, 300L)
        f.db.qualifiedFavorites().appendInbox(inbox)
        return inbox
    }

    @Test fun actualRawLegacyAndQualifiedSameNumericIdentityRemainSeparateAndDeleteHidden() = runBlocking {
        fixture().use { f ->
            register(f)
            val raw = "cafe\u0301"
            val favorite = FavoriteEntity(42L, "historical", raw, "old gloss", 10L)
            val card = FlashcardEntity(42L, "unknown", raw, "old progress", 7, 9, 2.3, 15L,
                masteryStage = 3, stabilityDays = 4.5, lapses = 2, lastReviewedAt = 11L, isKnownSkipped = true,
                difficulty = 6.5, vocabState = "LEGACY_UNKNOWN", recognitionReps = 1,
                productionReps = 2, contextReps = 3, listeningReps = 4, isSuspended = 7,
                formReps = 5, collocationReps = 6, calibratedGuesses = 7, overconfidentErrors = 8)
            f.db.favorites().upsert(favorite)
            f.db.flashcards().upsert(card)
            val saved = row(2)
            val other = row(3, packageKey = "c")
            val deleted = row(4, kind = Q.Kind.DELETE, parent = 3, packageKey = "c")
            val dao = f.db.qualifiedFavorites()
            for (operation in listOf(saved, other, deleted)) dao.appendOperation(operation)
            dao.putState(state(saved)); dao.putState(state(deleted))
            val inbox = putInbox(f, incarnation)
            var seen: QualifiedFavoriteReadSnapshot? = null
            assertTrue(f.mountRead({ true }) { seen = it })
            val view = requireNotNull(seen)
            assertEquals(f.scope, view.scope)
            assertEquals(listOf(favorite), view.legacyFavorites)
            assertEquals(listOf(card), view.legacyCards)
            assertArrayEquals(raw.toByteArray(Charsets.UTF_8), view.legacyCards.single().headword.toByteArray(Charsets.UTF_8))
            assertEquals(listOf(saved.operationId), view.qualifiedSavedTips.map { it.operationId })
            assertTrue(view.hasUnresolvedInbox)
            assertEquals(listOf(favorite), f.db.favorites().getAll())
            assertEquals(listOf(card), f.db.flashcards().getAll())
            assertEquals(3, dao.allOperations().size)
            assertEquals(state(deleted), dao.state(incarnation, deleted.packageSha256, deleted.entryId, deleted.rowFingerprint))
            assertArrayEquals(inbox.rawPayload, requireNotNull(dao.inbox(incarnation, inbox.payloadSha256, inbox.sourceKind)).rawPayload)
        }
    }

    @Test fun absentOrWrongRegistrationAndForeignOpaqueInboxNeverBootstrapOrPublish() = runBlocking {
        fixture().use { f ->
            assertFalse(f.mountRead({ true }) { error("unregistered storage") })
            assertTrue(f.db.qualifiedFavorites().registrations().isEmpty())
            register(f)
            assertNull(QualifiedFavoriteStoreReader.read(f.db, f.scope.copy(profileId = "other")))
            assertNull(QualifiedFavoriteStoreReader.read(f.db, f.scope.copy(profileCreatedAtMs = 43L)))
            assertNull(QualifiedFavoriteStoreReader.read(f.db, f.scope.copy(incarnationUuid = id(9))))
            assertTrue(f.mountRead({ true }) { assertTrue(it.qualifiedSavedTips.isEmpty()) })
            putInbox(f, id(9))
            assertFalse(f.mountRead({ true }) { error("foreign inbox") })
            assertEquals(1, f.db.qualifiedFavorites().inboxCount())
            assertEquals(incarnation, f.db.qualifiedFavorites().registrations().single().incarnationUuid)
        }
    }

    @Test fun corruptOrphanBranchWrongTipAndForeignJournalDenyWithoutRepair() = runBlocking {
        for (variant in 0..3) fixture().use { f ->
            register(f)
            val dao = f.db.qualifiedFavorites()
            val first = row(2)
            val second = row(3, kind = Q.Kind.DELETE, parent = 2)
            when (variant) {
                0 -> { dao.appendOperation(second); dao.putState(state(second)) }
                1 -> {
                    dao.appendOperation(first); dao.appendOperation(second)
                    dao.appendOperation(row(4, kind = Q.Kind.DELETE, parent = 2)); dao.putState(state(second))
                }
                2 -> { dao.appendOperation(first); dao.appendOperation(second); dao.putState(state(first)) }
                else -> {
                    val foreign = row(2, owner = id(9))
                    dao.appendOperation(foreign); dao.putState(state(foreign))
                }
            }
            val before = dao.allOperations()
            val tips = dao.allStates()
            assertFalse(f.mountRead({ true }) { error("corrupted read") })
            assertEquals(before, dao.allOperations())
            assertEquals(tips, dao.allStates())
        }
    }

    @Test fun actualMountedRouteModeAbaAndRestoreDenyOldSnapshot() = runBlocking {
        fixture().use { f ->
            register(f)
            var calls = 0
            assertFalse(f.mountRead({ ++calls == 1 }) { error("departed route") })
            assertEquals(2, calls)
            f.settings.setMode(DictionaryMode.TJ_RU)
            f.settings.setMode(DictionaryMode.TJ_EN)
            assertFalse(f.mountRead({ true }) { error("old dictionary ABA") })
            val current = requireNotNull(f.settings.dictionaryStudyOrigin.first())
            val currentReceipt = requireNotNull(f.user.captureLearnOwnerReceipt(current.owner))
            val frame = f.settings.practicePresentation.value
            assertTrue(f.user.readQualifiedLearningSnapshots(currentReceipt, current, frame, f.scope,
                { true }) { assertEquals(f.scope, it.scope) })
            f.settings.withSavedRowsRestore {}
            assertFalse(f.user.readQualifiedLearningSnapshots(currentReceipt, current, frame, f.scope,
                { true }) { error("old restore owner") })
            assertEquals(incarnation, f.db.qualifiedFavorites().registrations().single().incarnationUuid)
        }
    }

    @Test fun actualInvalidTextAndFrameNeverYieldPartialSnapshot() = runBlocking {
        fixture().use { f ->
            register(f)
            val dao = f.db.qualifiedFavorites()
            assertTrue(f.mountRead({ true }) { assertTrue(it.qualifiedSavedTips.isEmpty()) })
            assertFalse(f.user.readQualifiedLearningSnapshots(f.receipt, f.origin,
                PracticePresentation(), f.scope, { true }) { error("replacement frame") })
            val invalid = row(2, preview = "x".repeat(Q.MAX_TEXT_BYTES + 1))
            dao.appendOperation(invalid); dao.putState(state(invalid))
            assertFalse(f.mountRead({ true }) { error("invalid v3 payload") })
            assertEquals(listOf(invalid), dao.allOperations())
        }
    }

    @Test fun malformedPersistedUtf8NeverSubstitutesAReplacementCharacterOrPublishes() = runBlocking {
        for (table in listOf("favorites", "flashcards", "qualified_favorite_ops", "qualified_favorite_state",
            "qualified_learner_incarnation")) fixture().use { f ->
            register(f)
            val op = row(2)
            f.db.qualifiedFavorites().appendOperation(op)
            f.db.qualifiedFavorites().putState(state(op))
            f.db.favorites().upsert(FavoriteEntity(42L, "tg", "word", "old gloss", 10L))
            f.db.flashcards().upsert(FlashcardEntity(42L, "tg", "word", "old progress", 7, 9, 2.3, 15L))
            val column = if (table == "qualified_learner_incarnation") "profileId" else "preview"
            f.db.openHelper.writableDatabase.execSQL("UPDATE $table SET $column = CAST(X'FF' AS TEXT)")
            val rawSql = "SELECT hex(CAST($column AS BLOB)) FROM $table"
            assertFalse(f.mountRead({ true }) { error("malformed UTF-8 in $table") })
            f.db.openHelper.writableDatabase.query(rawSql).use {
                assertTrue(it.moveToFirst())
                assertEquals("FF", it.getString(0))
            }
        }
    }

    @Test fun validLegacyNulAndDecomposedTextArePreservedByteForByteOrNeverPublished() = runBlocking {
        fixture().use { f ->
            register(f)
            val raw = "cafe\u0301\u0000tail"
            f.db.favorites().upsert(FavoriteEntity(42L, "tg", raw, "old gloss", 10L))
            f.db.flashcards().upsert(FlashcardEntity(42L, "tg", raw, "old progress", 7, 9, 2.3, 15L))
            val exact = raw.toByteArray(Charsets.UTF_8)
            // Write exact synthetic bytes independent of Room String binding.
            for (table in listOf("favorites", "flashcards")) {
                f.db.openHelper.writableDatabase.execSQL("UPDATE $table SET headword = CAST(X'63616665CC81007461696C' AS TEXT)")
            }
            val view = QualifiedFavoriteStoreReader.read(f.db, f.scope)
            // Some platform cursor projections may not round-trip embedded NUL.
            // They must refuse the snapshot, never publish a shortened string.
            if (view != null) {
                assertArrayEquals(exact, view.legacyFavorites.single().headword.toByteArray(Charsets.UTF_8))
                assertArrayEquals(exact, view.legacyCards.single().headword.toByteArray(Charsets.UTF_8))
            }
            for (table in listOf("favorites", "flashcards")) {
                f.db.openHelper.writableDatabase.query("SELECT CAST(headword AS BLOB) FROM $table").use {
                    assertTrue(it.moveToFirst())
                    assertArrayEquals(exact, it.getBlob(0))
                }
            }
        }
    }

    @Test fun malformedPersistedNumericTypesAndValuesNeverBecomeValidRoomProgress() = runBlocking {
        val variants = listOf(
            Triple("qualified_learner_incarnation", "profileCreatedAtMs", "42.5"),
            Triple("qualified_favorite_ops", "occurredAtMs", "2.5"),
            Triple("qualified_favorite_state", "addedAtMs", "100.5"),
            Triple("favorites", "addedAt", "10.5"),
            Triple("flashcards", "repetitions", "4294967303"), // Room Int could become 7
            Triple("flashcards", "isKnownSkipped", "2"), // Room Boolean could become true
            Triple("flashcards", "lastReviewedAt", "11.5"),
            Triple("flashcards", "easeFactor", "'not-a-number'"),
            Triple("flashcards", "difficulty", "1e999"), // nonfinite REAL
        )
        for ((table, column, expression) in variants) fixture().use { f ->
            register(f)
            val op = row(2)
            f.db.qualifiedFavorites().appendOperation(op)
            f.db.qualifiedFavorites().putState(state(op))
            f.db.favorites().upsert(FavoriteEntity(42L, "tg", "word", "old gloss", 10L))
            f.db.flashcards().upsert(FlashcardEntity(42L, "tg", "word", "old progress", 7, 9, 2.3, 15L,
                lastReviewedAt = 11L, isKnownSkipped = true))
            assertTrue(f.mountRead({ true }) { assertEquals(7, it.legacyCards.single().repetitions) })
            val db = f.db.openHelper.writableDatabase
            db.execSQL("UPDATE $table SET $column = $expression")
            val rawSql = "SELECT typeof($column), quote($column) FROM $table"
            fun observed(): Pair<String, String> = db.query(rawSql).use {
                check(it.moveToFirst())
                it.getString(0) to it.getString(1)
            }
            val before = observed()
            assertFalse(f.mountRead({ true }) { error("malformed number in $table.$column") })
            assertEquals(before, observed())
        }
    }

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }
}
