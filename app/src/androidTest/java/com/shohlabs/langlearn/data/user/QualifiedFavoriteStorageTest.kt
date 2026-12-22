package com.shohlabs.langlearn.data.user

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.QualifiedFavoriteBackup as Q
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.StudyPlan
import java.security.MessageDigest
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QualifiedFavoriteStorageTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val incarnation = "00000000-0000-4000-8000-000000000001"
    private fun op(n: Int) = "00000000-0000-4000-8000-" + n.toString().padStart(12, '0')
    private fun identity(id: Long = 42L) = Q.Identity("a".repeat(64), id,
        "36a0013ffe72a6daf0da775b257c8e690ae545eedd1287af7fbf9e7fbf7487ae")
    private fun rendered(id: Long = 42L, preview: String = "book") =
        RenderedQualifiedFavoriteEntry(identity(id), "tg", "китоб", preview, "en")
    private fun createInput(id: Long = 42L, operationId: String = op(2)) =
        QualifiedFavoriteStorageInput(QualifiedFavoriteRegistration.NewLocal(incarnation), rendered(id),
            null, operationId, Q.Kind.SAVE, 100L)
    private fun existing(state: QualifiedFavoriteStateEntity, operationId: String, kind: Q.Kind,
                         preview: String = "book", time: Long = 200L) =
        QualifiedFavoriteStorageInput(QualifiedFavoriteRegistration.ExistingVerified(incarnation),
            rendered(state.entryId, preview), state, operationId, kind, time)
    private fun memoryDb() = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java).build()

    private class Fixture(
        val store: MemoryStore, val settings: SettingsRepository, val user: UserDataRepository,
        val defaultDb: UserDatabase, val db: UserDatabase, val profileId: String,
        val origin: DictionaryStudyOrigin, val receipt: LearnOwnerReceipt,
    ) : Closeable {
        override fun close() { defaultDb.close(); db.close() }
        suspend fun submit(input: QualifiedFavoriteStorageInput) =
            user.recordQualifiedFavoriteStorageFixture(receipt, origin, input)
    }

    private suspend fun fixture(providedDb: UserDatabase? = null): Fixture {
        val store = MemoryStore()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, null) // synthetic local preference only
        val learner = requireNotNull(settings.addProfile("Qualified fixture", "", "", ProfileKind.ADULT, nowMs = 42L))
        settings.setMode(DictionaryMode.TJ_EN)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val defaultDb = memoryDb()
        val db = providedDb ?: memoryDb()
        val user = UserDataRepository(defaultDb, initialSettings = settings) { db }
        user.switchProfile(learner.id)
        db.favorites().getAll() // actual captured database must be open
        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertTrue(origin.owner.registered)
        assertEquals(42L, origin.owner.createdAtMs)
        val receipt = requireNotNull(user.captureLearnOwnerReceipt(origin.owner))
        return Fixture(store, settings, user, defaultDb, db, learner.id, origin, receipt)
    }

    @Test fun actualCapturedStoreRegistrationSaveDeleteAndReaddPreserveExactSnapshotsAndHistory() = runBlocking {
        fixture().use { f ->
            val legacy = FavoriteEntity(99L, "tg", "legacy", "old meaning", 3L)
            val card = FlashcardEntity(42L, "tg", "legacy", "old learning", 4, 9, 2.3, 15L,
                masteryStage = 3, recognitionReps = 5, isSuspended = 1)
            f.db.favorites().upsert(legacy)
            f.db.flashcards().upsert(card)
            val key = stringPreferencesKey("deleted_fav_ids_" + f.profileId)
            f.store.edit { it[key] = "99:7" }
            val save = f.submit(createInput()) as QualifiedFavoriteOutcome.Committed
            assertEquals(incarnation, save.registration.incarnationUuid)
            assertEquals(f.profileId, save.registration.profileId)
            assertEquals(42L, save.registration.profileCreatedAtMs)
            assertEquals("save", save.state.kind)
            assertEquals("book", save.state.preview)
            assertEquals(100L, save.state.addedAtMs)
            assertNull(save.operation.parentOperationId)
            val deletion = f.submit(existing(save.state, op(3), Q.Kind.DELETE, "a different displayed preview"))
                as QualifiedFavoriteOutcome.Committed
            assertEquals("delete", deletion.state.kind)
            assertEquals("book", deletion.operation.preview) // saved snapshot, not current display
            assertEquals(100L, deletion.operation.addedAtMs)
            assertEquals(save.operation.operationId, deletion.operation.parentOperationId)
            assertEquals(deletion.operation.operationId, deletion.state.tipOperationId)
            val readd = f.submit(existing(deletion.state, op(4), Q.Kind.SAVE, "new exact preview", 300L))
                as QualifiedFavoriteOutcome.Committed
            assertEquals("new exact preview", readd.state.preview)
            assertEquals(300L, readd.state.addedAtMs)
            assertEquals(deletion.operation.operationId, readd.operation.parentOperationId)
            assertEquals(listOf(save.operation, deletion.operation, readd.operation),
                f.db.qualifiedFavorites().allOperations())
            assertEquals(listOf(readd.state), f.db.qualifiedFavorites().allStates())
            assertEquals(listOf(legacy), f.db.favorites().getAll())
            assertEquals(card, f.db.flashcards().get(42L))
            assertEquals("99:7", f.store.data.first()[key])
            assertTrue(f.db.dailyStats().getAll().isEmpty())
        }
    }

    @Test fun rawLegacyCollisionMalformedUnknownAndTargetMarkersNeverCreateQualifiedRecords() = runBlocking {
        fixture().use { f ->
            val legacy = FavoriteEntity(42L, "tg", "китоб", "book", 1L)
            f.db.favorites().upsert(legacy)
            assertEquals(QualifiedFavoriteOutcome.Denied(QualifiedFavoriteDenial.LEGACY_UNRESOLVED),
                f.submit(createInput()))
            val key = stringPreferencesKey("deleted_fav_ids_" + f.profileId)
            for (raw in listOf("43:2", "broken", "99:1,99:2", "99:9223372036854775808", "")) {
                f.store.edit { it[key] = raw }
                assertTrue(f.submit(createInput(43L)) is QualifiedFavoriteOutcome.Denied)
                assertEquals(raw, f.store.data.first()[key])
                assertTrue(f.db.qualifiedFavorites().registrations().isEmpty())
                assertTrue(f.db.qualifiedFavorites().allOperations().isEmpty())
            }
            f.store.edit { it[key] = "99:7" }
            assertTrue(f.submit(createInput(43L)) is QualifiedFavoriteOutcome.Committed)
            assertEquals("99:7", f.store.data.first()[key])
            assertEquals(legacy, f.db.favorites().get(42L))
            assertNull(f.db.favorites().get(43L))
        }
    }

    @Test fun qualifiedDisplayProofRequiresActualOppositePairNotDefaultBaseFallback() {
        for (mode in DictionaryMode.entries) {
            for (source in Language.entries) for (target in Language.entries) {
                val expected = (source == mode.base && target == mode.partner) ||
                    (source == mode.partner && target == mode.base)
                assertEquals(expected, qualifiedFavoriteDirectionMatches(mode, source, target))
            }
        }
        // Actual existing translationTarget returns TAJIK for this out-of-mode
        // source; it cannot itself authorize the authentic proof/rendered tuple.
        assertEquals(Language.TAJIK, DictionaryMode.TJ_EN.translationTarget(Language.RUSSIAN))
        assertFalse(qualifiedFavoriteDirectionMatches(DictionaryMode.TJ_EN, Language.RUSSIAN, Language.TAJIK))
    }

    @Test fun postcommitReadbackDeniesNewlyUnresolvedInboxWithoutChangingCommittedOperation() = runBlocking {
        fixture().use { f ->
            val committed = f.submit(createInput()) as QualifiedFavoriteOutcome.Committed
            assertTrue(f.db.withTransaction {
                QualifiedFavoriteStoreTransaction.matchesCommittedReadback(f.db, committed)
            })
            // Synthetic raw custody row simulates a new unresolved input after
            // the original valid commit, before current acknowledgement.
            val raw = byteArrayOf(91, 93)
            val digest = MessageDigest.getInstance("SHA-256").digest(raw)
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            f.db.qualifiedFavorites().appendInbox(QualifiedBackupInboxEntity(
                incarnation, digest, "legacy_list", raw.size, raw, 200L,
            ))
            assertFalse(f.db.withTransaction {
                QualifiedFavoriteStoreTransaction.matchesCommittedReadback(f.db, committed)
            })
            assertEquals(committed.operation, f.db.qualifiedFavorites().operation(committed.operation.operationId))
            assertEquals(listOf(committed.state), f.db.qualifiedFavorites().allStates())
        }
    }

    @Test fun collisionAndStaleExpectedStateNeverReplaceExistingQualifiedTipOrOperation() = runBlocking {
        fixture().use { f ->
            val saved = f.submit(createInput()) as QualifiedFavoriteOutcome.Committed
            val duplicate = existing(saved.state, saved.operation.operationId, Q.Kind.DELETE)
            assertTrue(f.submit(duplicate) is QualifiedFavoriteOutcome.Denied)
            val stale = existing(saved.state.copy(preview = "not original"), op(3), Q.Kind.DELETE)
            assertTrue(f.submit(stale) is QualifiedFavoriteOutcome.Denied)
            val differentPackage = existing(saved.state, op(4), Q.Kind.DELETE).copy(
                rendered = rendered().copy(identity = identity().copy(packageSha256 = "b".repeat(64))),
            )
            assertTrue(f.submit(differentPackage) is QualifiedFavoriteOutcome.Denied)
            val wrongRegistry = existing(saved.state, op(5), Q.Kind.DELETE).copy(
                registration = QualifiedFavoriteRegistration.ExistingVerified(op(9)),
            )
            assertEquals(QualifiedFavoriteOutcome.Denied(QualifiedFavoriteDenial.REGISTRATION), f.submit(wrongRegistry))
            assertEquals(listOf(saved.registration), f.db.qualifiedFavorites().registrations())
            assertEquals(listOf(saved.operation), f.db.qualifiedFavorites().allOperations())
            assertEquals(listOf(saved.state), f.db.qualifiedFavorites().allStates())
        }
    }

    @Test fun actualAtomicJournalStateFailureRollsBackNewRegistrationAndAppend() = runBlocking {
        fixture().use { f ->
            f.db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER qualified_fixture_abort BEFORE INSERT ON qualified_favorite_state " +
                    "BEGIN SELECT RAISE(ABORT, 'fixture materialization failure'); END",
            )
            assertEquals(QualifiedFavoriteOutcome.Unknown(op(2)), f.submit(createInput()))
            assertTrue(f.db.qualifiedFavorites().registrations().isEmpty())
            assertTrue(f.db.qualifiedFavorites().allOperations().isEmpty())
            assertTrue(f.db.qualifiedFavorites().allStates().isEmpty())
            assertTrue(f.db.favorites().getAll().isEmpty())
            // Unknown is not retried; a separate authorized new action would
            // need a fresh actual storage readback, not the same request again.
        }
    }

    @Test fun registeredOwnerModeRestoreAndOtherProfileStaleReceiptsCannotMutate() = runBlocking {
        fixture().use { f ->
            val saved = f.submit(createInput()) as QualifiedFavoriteOutcome.Committed
            val deletion = existing(saved.state, op(3), Q.Kind.DELETE)
            f.settings.setStudyMode(DictionaryMode.TJ_RU)
            f.settings.setStudyMode(DictionaryMode.TJ_EN)
            assertTrue(f.submit(deletion) is QualifiedFavoriteOutcome.Denied)
            val current = requireNotNull(f.settings.dictionaryStudyOrigin.first())
            val receipt = requireNotNull(f.user.captureLearnOwnerReceipt(current.owner))
            f.settings.withSavedRowsRestore {} // synthetic fence event, no backup data
            assertTrue(f.user.recordQualifiedFavoriteStorageFixture(receipt, current, deletion) is QualifiedFavoriteOutcome.Denied)
            f.settings.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
            f.user.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
            assertTrue(f.submit(deletion) is QualifiedFavoriteOutcome.Denied)
            assertTrue(f.defaultDb.qualifiedFavorites().allOperations().isEmpty())
            assertEquals(listOf(saved.operation), f.db.qualifiedFavorites().allOperations())
            assertEquals(listOf(saved.state), f.db.qualifiedFavorites().allStates())
        }
    }

    @Test fun implicitDefaultGuestCannotCreateDurableQualifiedIncarnation() = runBlocking {
        val db = memoryDb()
        try {
            val settings = SettingsRepository(MemoryStore())
            settings.setMode(DictionaryMode.TJ_EN)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            val user = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.dictionaryStudyOrigin.first())
            user.switchProfile(owner.owner.learner.profileId)
            db.favorites().getAll()
            val receipt = requireNotNull(user.captureLearnOwnerReceipt(owner.owner))
            assertEquals(QualifiedFavoriteOutcome.Denied(QualifiedFavoriteDenial.OWNER_UNREGISTERED),
                user.recordQualifiedFavoriteStorageFixture(receipt, owner, createInput()))
            assertTrue(db.qualifiedFavorites().registrations().isEmpty())
        } finally { db.close() }
    }

    @Test fun explicitSyntheticDefaultProfileClearRetiresQualifiedUuidAndOldReceipt() = runBlocking {
        val db = memoryDb()
        try {
            val store = MemoryStore()
            val registeredDefault = LearnerProfile.defaultProfile().copy(createdAtMs = 43L)
            store.edit { prefs ->
                prefs[stringPreferencesKey("profiles_json")] = FavoritesBackup.encodeProfileList(listOf(registeredDefault))
                prefs[stringPreferencesKey("active_profile_id")] = LearnerProfile.DEFAULT_PROFILE_ID
            }
            val settings = SettingsRepository(store)
            settings.setMode(DictionaryMode.TJ_EN)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            val user = UserDataRepository(db, initialSettings = settings)
            val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
            assertTrue(origin.owner.registered)
            user.switchProfile(LearnerProfile.DEFAULT_PROFILE_ID)
            db.favorites().getAll()
            val receipt = requireNotNull(user.captureLearnOwnerReceipt(origin.owner))
            val saved = user.recordQualifiedFavoriteStorageFixture(receipt, origin, createInput()) as QualifiedFavoriteOutcome.Committed
            // Deliberate clear on synthetic data only; actual migration never
            // invokes this existing profile-deletion path.
            user.deleteProfileData(null, LearnerProfile.DEFAULT_PROFILE_ID)
            assertTrue(db.qualifiedFavorites().registrations().isEmpty())
            assertTrue(db.qualifiedFavorites().allOperations().isEmpty())
            assertTrue(db.qualifiedFavorites().allStates().isEmpty())
            assertTrue(user.recordQualifiedFavoriteStorageFixture(receipt, origin,
                existing(saved.state, op(3), Q.Kind.DELETE)) is QualifiedFavoriteOutcome.Denied)
            val freshOrigin = requireNotNull(settings.dictionaryStudyOrigin.first())
            val freshReceipt = requireNotNull(user.captureLearnOwnerReceipt(freshOrigin.owner))
            // No automatic old-scope binding on the fresh registered store.
            assertEquals(QualifiedFavoriteOutcome.Denied(QualifiedFavoriteDenial.REGISTRATION),
                user.recordQualifiedFavoriteStorageFixture(freshReceipt, freshOrigin,
                    createInput().copy(registration = QualifiedFavoriteRegistration.ExistingVerified(incarnation))))
            assertTrue(db.qualifiedFavorites().registrations().isEmpty())
        } finally { db.close() }
    }

    @Test fun oneUseVisitAndDepartureWhileQueuedBehindSettingsDenyWithoutWriting() = runBlocking {
        fixture().use { f ->
            val visit = UserDataRepository.QualifiedFavoriteWriteVisit(f.receipt, f.origin)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            f.store.beforeRead = { entered.complete(Unit); release.await() }
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                f.user.recordQualifiedFavoriteStorageFixture(f.receipt, f.origin, createInput(), visit)
            }
            try {
                withTimeout(5_000) { entered.await() }
                visit.revoke()
            } finally { release.complete(Unit) }
            assertTrue(pending.await() is QualifiedFavoriteOutcome.Denied)
            f.store.beforeRead = {}
            assertTrue(f.db.qualifiedFavorites().allOperations().isEmpty())
            assertTrue(f.db.qualifiedFavorites().registrations().isEmpty())
            assertTrue(f.user.recordQualifiedFavoriteStorageFixture(f.receipt, f.origin,
                createInput(operationId = op(3)), visit) is QualifiedFavoriteOutcome.Denied)
            val fresh = UserDataRepository.QualifiedFavoriteWriteVisit(f.receipt, f.origin)
            val saved = f.user.recordQualifiedFavoriteStorageFixture(f.receipt, f.origin, createInput(), fresh)
                as QualifiedFavoriteOutcome.Committed
            // A consumed visit cannot authorize a later action even with the
            // exact new row; future UI reload must render a separate visit.
            assertTrue(f.user.recordQualifiedFavoriteStorageFixture(f.receipt, f.origin,
                existing(saved.state, op(3), Q.Kind.DELETE), fresh) is QualifiedFavoriteOutcome.Denied)
            assertEquals(listOf(saved.operation), f.db.qualifiedFavorites().allOperations())
        }
    }

    @Test fun alreadyAdmittedOriginalStoreMayCommitAfterDepartureButAcknowledgementIsUnknown() = runBlocking {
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
            fixture(db).use { f ->
                val visit = UserDataRepository.QualifiedFavoriteWriteVisit(f.receipt, f.origin)
                armed.set(true)
                val pending = async {
                    f.user.recordQualifiedFavoriteStorageFixture(f.receipt, f.origin, createInput(), visit)
                }
                try {
                    withTimeout(5_000) { entered.await() }
                    // This query is inside the captured actual Room transaction,
                    // after synchronous visit admission. No retroactive cancellation.
                    visit.revoke()
                } finally { release.countDown() }
                assertEquals(QualifiedFavoriteOutcome.Unknown(op(2)), pending.await())
                val original = requireNotNull(f.db.qualifiedFavorites().operation(op(2)))
                assertEquals("book", original.preview)
                assertEquals(incarnation, original.learnerIncarnationUuid)
                assertEquals(1, f.db.qualifiedFavorites().allStates().size)
                assertTrue(f.defaultDb.qualifiedFavorites().allOperations().isEmpty())
                assertTrue(f.user.recordQualifiedFavoriteStorageFixture(f.receipt, f.origin, createInput(), visit)
                    is QualifiedFavoriteOutcome.Denied)
            }
        } finally { release.countDown(); if (db.isOpen) db.close() }
    }

    private val qualifiedTables = setOf("qualified_learner_incarnation", "qualified_favorite_ops",
        "qualified_favorite_state", "qualified_backup_inbox")
    private val legacyTables = setOf("favorites", "history", "flashcards", "daily_stats",
        "weekly_challenges", "leaderboard_peers", "coin_ledger", "weekly_habit_state",
        "grammar_topic_progress", "grammar_test_attempts", "error_events", "reader_documents",
        "media_lesson_progress", "chunk_cards", "graded_story_progress")

    // Query synthetic local fixture only. Raw TEXT/BLOB bytes and types are
    // preserved; stable rowid ordering is available for all preexisting tables.
    private fun legacySnapshot(database: SupportSQLiteDatabase): Map<String, List<List<String>>> {
        val names = database.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            buildList {
                while (c.moveToNext()) {
                    val name = c.getString(0)
                    if (name !in qualifiedTables && !name.startsWith("sqlite_") &&
                        name !in setOf("room_master_table", "android_metadata")) add(name)
                }
            }
        }
        return names.associateWith { name ->
            require(name.matches(Regex("[A-Za-z0-9_]+")))
            val columns = database.query("PRAGMA table_info($name)").use { c ->
                buildList { while (c.moveToNext()) add(c.getString(1)) }
            }
            require(columns.all { it.matches(Regex("[A-Za-z0-9_]+")) })
            val projection = columns.joinToString(",") { "typeof(\"$it\"),hex(CAST(\"$it\" AS BLOB))" }
            database.query("SELECT $projection FROM \"$name\" ORDER BY rowid").use { c ->
                listOf(columns) + buildList {
                    while (c.moveToNext()) add((0 until c.columnCount).map { c.getString(it) })
                }
            }
        }
    }

    @Test fun syntheticOldFileActualRoomUpgradeAddsEmptyTablesAndPreservesAllLegacyTableRows() = runBlocking {
        // Synthetic file from exact unchanged old entity schema; NOT a captured
        // installed v8 database or exported v8 identity hash. Downgrade only
        // this new test file to exercise real Room v8→9 validation and DDL.
        val fixtureId = "qualified_fixture_" + UUID.randomUUID().toString().replace("-", "")
        val fileName = UserDatabase.dbFileName(fixtureId)
        val path = context.getDatabasePath(fileName).absolutePath
        try {
            val first = UserDatabase.create(context, fixtureId)
            val expected = try {
                first.favorites().upsert(FavoriteEntity(42L, "tg", "китоб", "book", 7L))
                first.history().upsert(HistoryEntity(43L, "uz", "oʻqish", "read", 11L, 3))
                first.flashcards().upsert(FlashcardEntity(42L, "tg", "old", "legacy meaning", 7, 4, 2.1, 15L,
                    masteryStage = 3, stabilityDays = 8.0, recognitionReps = 5, isKnownSkipped = true,
                    formReps = 2, collocationReps = 1, calibratedGuesses = 4))
                first.dailyStats().upsert(DailyStatsEntity("2026-12-01", 5, 3, 20, 1, 90, 4))
                first.grammarTopicProgress().upsert(GrammarTopicProgressEntity("topic", "unit", "A1", lessonStageMask = 7))
                first.chunkCards().upsert(ChunkCardEntity("chunk", "legacy phrase", "legacy", 42L, reps = 5))
                first.readerDocuments().insert(ReaderDocumentEntity("doc", "Fixture", "txt", "old raw body", updatedAtMs = 9L))
                first.gradedStoryProgress().upsert(GradedStoryProgressEntity("story", true, 75, 10L, false))
                first.coinLedger().upsert(CoinLedgerEntity("old-coin", 9, "old", "fixture", "credited", 11L))
                first.weeklyHabit().upsert(WeeklyHabitEntity("2026-W01", 3, 2, 1))
                first.grammarTestAttempts().upsert(GrammarTestAttemptEntity("attempt", "topic", "topic",
                    71, 5, 7, true, createdAtMs = 12L))
                first.errorEvents().upsert(ErrorEventEntity("err", "fixture", "fixture", "42", "s",
                    "cafe\u0301", "", 13L))
                first.mediaLessonProgress().upsert(MediaLessonProgressEntity("lesson", "series", 14L,
                    true, 80, true, 15L, 16L))
                first.weeklyChallenges().upsert(WeeklyChallengeEntity("2026-W01", 11, 80, 1, 2, 70,
                    17L, true, false, true, false))
                first.leaderboardPeers().upsert(LeaderboardPeerEntity(123, null, 1, "2026-W01", 1,
                    11, 80, 2, 70, "ios", 18L))
                legacySnapshot(first.openHelper.writableDatabase).also { old ->
                    assertEquals(15, legacyTables.size)
                    assertEquals(legacyTables, old.keys)
                    assertTrue(old.values.all { it.size >= 2 }) // header plus actual row in EVERY old table
                    assertTrue(old.getValue("error_events").flatten().contains("63616665CC81"))
                    assertTrue(old.getValue("error_events").flatten().contains(""))
                    assertTrue(old.getValue("leaderboard_peers").flatten().contains("null"))
                }
            } finally { first.close() }
            SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
                // Remove ONLY new test-created tables, never legacy rows or files.
                for (name in qualifiedTables) old.execSQL("DROP TABLE \"$name\"")
                old.version = 8
            }
            val migrated = UserDatabase.create(context, fixtureId)
            try {
                assertEquals(expected, legacySnapshot(migrated.openHelper.writableDatabase))
                assertEquals(9, migrated.openHelper.writableDatabase.version)
                assertTrue(migrated.qualifiedFavorites().registrations().isEmpty())
                assertTrue(migrated.qualifiedFavorites().allOperations().isEmpty())
                assertTrue(migrated.qualifiedFavorites().allStates().isEmpty())
                assertEquals(0, migrated.qualifiedFavorites().inboxCount())
            } finally { migrated.close() }
            val reopened = UserDatabase.create(context, fixtureId)
            try {
                assertEquals(expected, legacySnapshot(reopened.openHelper.writableDatabase))
                assertEquals(9, reopened.openHelper.writableDatabase.version)
                assertTrue(reopened.qualifiedFavorites().registrations().isEmpty())
                assertTrue(reopened.qualifiedFavorites().allOperations().isEmpty())
                assertTrue(reopened.qualifiedFavorites().allStates().isEmpty())
                assertEquals(0, reopened.qualifiedFavorites().inboxCount())
            } finally { reopened.close() }
        } finally { context.deleteDatabase(fileName) }
    }

    @Test fun opaqueInboxDaoRetainsExactBytesAndCannotReplaceDigestIdentity() = runBlocking {
        val db = memoryDb()
        try {
            val payload = byteArrayOf(0xff.toByte(), 0, 65, 10)
            val digest = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it.toInt() and 255) }
            val row = QualifiedBackupInboxEntity(incarnation, digest, "legacy_v1", payload.size, payload, 1L)
            // Synthetic DAO schema test only; no real opaque import/owner admission.
            db.qualifiedFavorites().appendInbox(row)
            val observed = requireNotNull(db.qualifiedFavorites().inbox(incarnation, digest, "legacy_v1"))
            assertArrayEquals(payload, observed.rawPayload)
            assertEquals(payload.size, observed.byteLength)
            try {
                db.qualifiedFavorites().appendInbox(row.copy(rawPayload = byteArrayOf(9)))
                fail("Immutable same-key inbox should reject replacement")
            } catch (_: Exception) { /* actual insert ABORT */ }
            assertArrayEquals(payload, requireNotNull(db.qualifiedFavorites().inbox(incarnation, digest, "legacy_v1")).rawPayload)
        } finally { db.close() }
    }

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        var beforeRead: suspend () -> Unit = {}
        override val data: Flow<Preferences> = flow { beforeRead(); emitAll(state) }
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }
}
