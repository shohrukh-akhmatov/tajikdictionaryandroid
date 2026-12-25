package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import com.shohlabs.langlearn.ui.study.GameDeckSource
import com.shohlabs.langlearn.ui.study.WordGameLaunchTicket
import com.shohlabs.langlearn.ui.study.WordGameLaunchOperation
import com.shohlabs.langlearn.ui.study.dictionaryLaunchRequiresNoMutation
import com.shohlabs.langlearn.ui.study.WordGameLaunchTickets
import com.shohlabs.langlearn.ui.study.sourceComebackPlan
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WordGameLaunchSnapshotTest {
    private fun database(): UserDatabase =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java)
            .build()

    private fun card(id: Long, suspended: Boolean = false, known: Boolean = false) =
        FlashcardEntity(id, "tg", "fixture$id", "fixture", 0, 0, 2.5, id,
            isSuspended = if (suspended) 1 else 0, isKnownSkipped = known)

    @Test
    fun actualRoomSnapshotSeparatesEmptyUnknownAndPersistedPriorityIdentity() = runBlocking {
        val db = database()
        try {
            val store = MemoryStore()
            val settings = SettingsRepository(store)
            val userData = UserDataRepository(db)
            userData.attachSettings(settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            assertNull(userData.captureLearnOwnerReceipt(owner)) // No actual switch/open yet.
            userData.switchProfile(owner.learner.profileId)
            db.flashcards().getAll() // Open only the synthetic in-memory store.
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val empty = requireNotNull(userData.readWordGameLaunchSnapshot(receipt, includeSaved = true))
            assertTrue(empty.rows.flashcards.isEmpty())
            assertTrue(empty.rows.dailyStats.isEmpty())
            assertEquals(emptyList<Long>(), empty.rows.savedEntryIds)
            assertNull(requireNotNull(userData.readWordGameLaunchSnapshot(receipt, false)).rows.savedEntryIds)

            db.flashcards().upsert(card(7))
            db.flashcards().upsert(card(8, suspended = true))
            db.flashcards().upsert(card(9, known = true))
            db.favorites().upsert(FavoriteEntity(7, "tg", "fixture7", "fixture", 1))
            store.edit { it[stringPreferencesKey("recurring_mistakes_v2")] = "{\"legacy\":9}" }
            assertTrue(requireNotNull(userData.readWordGameLaunchSnapshot(receipt, true)).settings.focusHeadwords.isEmpty())
            settings.recordMistakeWord("fixture7")
            settings.recordMistakeWord("fixture7")
            val snapshot = requireNotNull(userData.readWordGameLaunchSnapshot(receipt, true))
            assertEquals(listOf(7L, 8L, 9L), snapshot.rows.flashcards.map { it.entryId })
            assertEquals(listOf(7L), snapshot.rows.savedEntryIds)
            assertEquals(setOf("fixture7"), snapshot.settings.focusHeadwords)
            assertTrue(snapshot.rows.admitsPriorityIds(listOf(7L)))
            assertFalse(snapshot.rows.admitsPriorityIds(emptyList()))
            assertFalse(snapshot.rows.admitsPriorityIds(listOf(8L)))
            assertFalse(snapshot.rows.admitsPriorityIds(listOf(9L)))
            assertFalse(snapshot.rows.admitsPriorityIds(listOf(77L)))
            assertFalse(snapshot.rows.admitsPriorityIds(listOf(7L, 7L)))
            assertFalse(snapshot.rows.admitsPriorityIds(listOf(0L)))
            store.failRead = true
            assertNull(userData.readWordGameLaunchSnapshot(receipt, true))
            store.failRead = false

            userData.deleteProfileData(null, LearnerProfile.DEFAULT_PROFILE_ID)
            assertNull(userData.readWordGameLaunchSnapshot(receipt, true))
            val replacement = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            assertTrue(requireNotNull(userData.readWordGameLaunchSnapshot(replacement, true)).rows.flashcards.isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun actualRoomSnapshotRejectsLearnerStoreAndSettingsAttachmentAba() = runBlocking {
        val first = database()
        val second = database()
        try {
            val store = MemoryStore()
            val settings = SettingsRepository(store)
            settings.updatePurchases(StudyPlan.PRO, false)
            val userData = UserDataRepository(first) { second }
            userData.attachSettings(settings)
            val guest = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(guest.learner.profileId)
            first.flashcards().upsert(card(7))
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(guest))
            val child = requireNotNull(settings.addProfile("Child", "", "", ProfileKind.CHILD))
            userData.switchProfile(child.id)
            second.flashcards().upsert(card(11))
            val childOwner = requireNotNull(settings.generalLearningOwnership.first())
            val childReceipt = requireNotNull(userData.captureLearnOwnerReceipt(childOwner))
            assertNull(userData.readWordGameLaunchSnapshot(receipt, false))
            assertEquals(listOf(11L),
                requireNotNull(userData.readWordGameLaunchSnapshot(childReceipt, false)).rows.flashcards.map { it.entryId })
            settings.switchProfile(guest.learner.profileId)
            userData.switchProfile(guest.learner.profileId)
            assertNull(userData.readWordGameLaunchSnapshot(receipt, false))
            assertNull(userData.readWordGameLaunchSnapshot(childReceipt, false))
            val freshGuest = requireNotNull(settings.generalLearningOwnership.first())
            val freshReceipt = requireNotNull(userData.captureLearnOwnerReceipt(freshGuest))
            userData.attachSettings(SettingsRepository(store))
            userData.attachSettings(settings)
            assertNull(userData.readWordGameLaunchSnapshot(freshReceipt, false))

            // A separate repository factory returns the same object for two learner IDs.
            val alias = UserDataRepository(first)
            alias.attachSettings(settings)
            alias.switchProfile(freshGuest.learner.profileId)
            settings.switchProfile(child.id)
            alias.switchProfile(child.id)
            assertNull(alias.captureLearnOwnerReceipt(requireNotNull(settings.generalLearningOwnership.first())))
        } finally {
            first.close()
            second.close()
        }
    }

    @Test
    fun cancellationQueuedBehindRestoreCannotReadOrPublishSuccessorRows() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db)
            userData.attachSettings(settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            db.flashcards().getAll()
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val holding = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val restore = launch(start = CoroutineStart.UNDISPATCHED) {
                settings.withSavedRowsRestore {
                    holding.complete(Unit)
                    release.await()
                }
            }
            holding.await()
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                userData.readWordGameLaunchSnapshot(receipt, true)
            }
            pending.cancel()
            release.complete(Unit)
            restore.join()
            pending.join()
            assertTrue(pending.isCancelled)
            assertNull(userData.readWordGameLaunchSnapshot(receipt, true))
            val current = requireNotNull(settings.generalLearningOwnership.first())
            val currentReceipt = requireNotNull(userData.captureLearnOwnerReceipt(current))
            settings.setStudyMode(DictionaryMode.TJ_RU)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            assertNull(userData.readWordGameLaunchSnapshot(currentReceipt, true))
        } finally {
            db.close()
        }
    }

    @Test
    fun processLocalTicketIsSingleUseAndComebackComesFromReviewedEligibleRows() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db)
            userData.attachSettings(settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val now = System.currentTimeMillis()
            val old = now - 5 * 24 * 60 * 60 * 1000L
            for (id in 1L..10L) {
                db.flashcards().upsert(card(id).copy(lastReviewedAt = old, stabilityDays = 7.0))
            }
            db.flashcards().upsert(card(11, suspended = true).copy(lastReviewedAt = old))
            db.flashcards().upsert(card(12, known = true).copy(lastReviewedAt = old))
            db.flashcards().upsert(card(13)) // Not previously reviewed.
            db.dailyStats().upsert(DailyStatsEntity(LocalDate.now().minusDays(5).toString(), 1, 1, 0, 1))
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val snapshot = requireNotNull(userData.readWordGameLaunchSnapshot(receipt, false))
            val plan = requireNotNull(sourceComebackPlan(snapshot, now))
            assertTrue(plan.cardIds.isNotEmpty())
            assertTrue(plan.cardIds.size <= 7)
            assertTrue(plan.cardIds.all { it in 1L..10L })

            val mutableIds = plan.cardIds.toMutableList()
            val ticket = WordGameLaunchTicket(snapshot, GameDeckSource.SmartMix, plan.cardIds.size, false, mutableIds)
            mutableIds.clear()
            assertEquals(plan.cardIds, ticket.priorityCardIds)
            assertTrue(ticket.acceptsPriorityIn(snapshot))
            val invalid = WordGameLaunchTicket(snapshot, GameDeckSource.SmartMix, 1, false, listOf(13L))
            assertFalse(invalid.acceptsPriorityIn(snapshot))
            val registry = WordGameLaunchTickets()
            val oldKey = registry.issue(ticket)
            val currentKey = registry.issue(ticket)
            assertNull(registry.take(oldKey))
            assertNull(WordGameLaunchTickets().take(currentKey)) // Process-restored route has no offer.
            assertTrue(registry.take(currentKey) === ticket)
            assertNull(registry.take(currentKey))

            db.flashcards().upsert(card(plan.cardIds.first(), suspended = true).copy(lastReviewedAt = old))
            val changed = requireNotNull(userData.readWordGameLaunchSnapshot(receipt, false))
            assertFalse(ticket.acceptsPriorityIn(changed))
        } finally {
            db.close()
        }
    }

    @Test
    fun dictionaryLaunchRequiresMatchingStudyAndRejectsDelayedRevokedOrigin() = runBlocking {
        val db = database()
        try {
            val store = MemoryStore()
            val settings = SettingsRepository(store)
            val userData = UserDataRepository(db)
            userData.attachSettings(settings)
            val differing = requireNotNull(settings.dictionaryStudyOrigin.first())
            val writes = store.writes
            assertFalse(dictionaryLaunchRequiresNoMutation(differing, differing.owner))
            assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
            assertEquals(writes, store.writes)

            // Explicit ordinary language selection, not automatic navigation mutation.
            settings.setStudyMode(differing.dictionaryMode)
            val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
            assertTrue(dictionaryLaunchRequiresNoMutation(origin, origin.owner))
            userData.switchProfile(origin.owner.learner.profileId)
            db.flashcards().getAll()
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(origin.owner))
            val operation = WordGameLaunchOperation()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            store.beforeRead = {
                entered.complete(Unit)
                release.await()
            }
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                var valid = false
                val admitted = settings.withCurrentDictionaryStudyOrigin(origin) { valid = operation.isActive() }
                admitted && valid
            }
            entered.await()
            val beforeDeparture = store.writes
            operation.revoke()
            release.complete(Unit)
            assertFalse(pending.await())
            store.beforeRead = {}
            assertEquals(beforeDeparture, store.writes)
            assertEquals(origin.owner.mode, settings.studyMode.first())

            // No replacement receipt can be authorized by the stale source after clear.
            userData.deleteProfileData(null, LearnerProfile.DEFAULT_PROFILE_ID)
            assertFalse(userData.withCurrentLearnOwnerReceipt(receipt) {})
            assertEquals(origin.owner.mode, settings.studyMode.first())
        } finally {
            db.close()
        }
    }

    @Test
    fun actualQueueFinalPublicationRejectsSameOwnerChangedFavoriteAndOptOut() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db)
            userData.attachSettings(settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            db.favorites().upsert(FavoriteEntity(7, "tg", "fixture7", "original meaning", 1))
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val snapshot = requireNotNull(userData.readWordGameLaunchSnapshot(receipt, true))
            assertEquals("original meaning", snapshot.rows.savedFavorites?.single()?.preview)
            var published = 0
            assertTrue(userData.withUnchangedWordGameLaunchSnapshot(snapshot, null) { published++ })
            db.favorites().upsert(FavoriteEntity(7, "tg", "fixture7", "changed meaning", 1))
            assertFalse(userData.withUnchangedWordGameLaunchSnapshot(snapshot, null) { error("reused meaning") })
            val changed = requireNotNull(userData.readWordGameLaunchSnapshot(receipt, true))
            assertEquals("changed meaning", changed.rows.savedFavorites?.single()?.preview)
            settings.setAnalyticsOptIn(!changed.settings.analyticsOptIn)
            assertFalse(userData.withUnchangedWordGameLaunchSnapshot(changed, null) { error("stale opt-out") })
            val current = requireNotNull(userData.readWordGameLaunchSnapshot(receipt, true))
            assertTrue(userData.withUnchangedWordGameLaunchSnapshot(current, null) { published++ })
            assertEquals(2, published)
        } finally {
            db.close()
        }
    }

    @Test
    fun ownedRoomCommitSerializesSettingsTransitionsAndAttachmentReplacement() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val differing = requireNotNull(settings.dictionaryStudyOrigin.first())
            settings.setStudyMode(differing.dictionaryMode)
            val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
            userData.switchProfile(origin.owner.learner.profileId)
            db.flashcards().getAll()
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(origin.owner))
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val committed = async {
                userData.withOwnedWordGameTransaction(receipt, origin) { exactDb ->
                    assertTrue(exactDb === db)
                    exactDb.flashcards().upsert(card(7))
                    started.complete(Unit)
                    release.await()
                    exactDb.dailyStats().upsert(DailyStatsEntity("2026-12-22", 1, 1, 0, 1))
                    "committed"
                }
            }
            kotlinx.coroutines.withTimeout(10_000) { started.await() }
            val modeChange = launch(start = CoroutineStart.UNDISPATCHED) {
                settings.setStudyMode(DictionaryMode.TJ_EN)
            }
            val dictionaryChange = launch(start = CoroutineStart.UNDISPATCHED) {
                settings.setMode(DictionaryMode.TJ_EN)
            }
            val attachment = launch(start = CoroutineStart.UNDISPATCHED) {
                userData.attachSettings(SettingsRepository(MemoryStore()))
            }
            try {
                assertFalse(modeChange.isCompleted)
                assertFalse(dictionaryChange.isCompleted)
                assertFalse(attachment.isCompleted)
                assertEquals(origin.owner.mode, settings.studyMode.first())
            } finally {
                release.complete(Unit)
            }
            assertEquals("committed", committed.await())
            modeChange.join()
            dictionaryChange.join()
            attachment.join()
            assertEquals(listOf(7L), db.flashcards().getAll().map { it.entryId })
            assertEquals(1, db.dailyStats().getAll().size)
            assertNull(userData.withOwnedWordGameTransaction(receipt, origin) { error("stale write") })
        } finally {
            db.close()
        }
    }

    @Test
    fun ownedRoomTransactionRollsBackAfterCardFailureAndCancellation() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            db.flashcards().getAll()
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val failure = runCatching {
                userData.withOwnedWordGameTransaction(receipt) { exactDb ->
                    exactDb.flashcards().upsert(card(7))
                    throw IllegalStateException("fixture after card before daily")
                }
            }.exceptionOrNull()
            assertEquals("fixture after card before daily", failure?.message)
            assertTrue(db.flashcards().getAll().isEmpty())
            assertTrue(db.dailyStats().getAll().isEmpty())

            val inserted = CompletableDeferred<Unit>()
            val hold = CompletableDeferred<Unit>()
            val cancelled = async {
                userData.withOwnedWordGameTransaction(receipt) { exactDb ->
                    exactDb.flashcards().upsert(card(8))
                    inserted.complete(Unit)
                    hold.await()
                    true
                }
            }
            kotlinx.coroutines.withTimeout(10_000) { inserted.await() }
            cancelled.cancel()
            cancelled.join()
            assertTrue(cancelled.isCancelled)
            assertTrue(db.flashcards().getAll().isEmpty())
            assertTrue(db.dailyStats().getAll().isEmpty())
            // This test fixture proves rollback at this injection point only.
            assertEquals(true, userData.withOwnedWordGameTransaction(receipt) { exactDb ->
                exactDb.flashcards().upsert(card(9))
                true
            })
            assertEquals(listOf(9L), db.flashcards().getAll().map { it.entryId })
        } finally {
            db.close()
        }
    }

    @Test
    fun ownedRoomAdmissionRejectsRoleModeDictionaryAbaUnknownAndRestore() = runBlocking {
        val db = database()
        try {
            val store = MemoryStore()
            val settings = SettingsRepository(store)
            val userData = UserDataRepository(db, initialSettings = settings)
            val differing = requireNotNull(settings.dictionaryStudyOrigin.first())
            userData.switchProfile(differing.owner.learner.profileId)
            db.flashcards().getAll()
            val differingReceipt = requireNotNull(userData.captureLearnOwnerReceipt(differing.owner))
            assertFalse(differing.dictionaryMode == differing.owner.mode)
            var mismatchedDirectionInvoked = false
            assertNull(userData.withOwnedWordGameTransaction(differingReceipt, differing) { exactDb ->
                mismatchedDirectionInvoked = true
                exactDb.flashcards().upsert(card(99))
                true
            })
            assertFalse(mismatchedDirectionInvoked)
            assertTrue(db.flashcards().getAll().isEmpty())
            settings.setStudyMode(differing.dictionaryMode)
            val start = requireNotNull(settings.dictionaryStudyOrigin.first())
            userData.switchProfile(start.owner.learner.profileId)
            db.flashcards().getAll()
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(start.owner))
            settings.setMode(DictionaryMode.TJ_EN)
            settings.setMode(start.dictionaryMode)
            var invoked = false
            suspend fun denied(expected: LearnOwnerReceipt, origin: com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin? = null) {
                assertNull(userData.withOwnedWordGameTransaction(expected, origin) {
                    invoked = true
                    true
                })
            }
            denied(receipt, start)
            val current = requireNotNull(settings.dictionaryStudyOrigin.first())
            val currentReceipt = requireNotNull(userData.captureLearnOwnerReceipt(current.owner))
            store.failRead = true
            denied(currentReceipt, current)
            store.failRead = false
            settings.setStudyMode(DictionaryMode.TJ_EN)
            settings.setStudyMode(current.owner.mode)
            denied(currentReceipt)
            val ownerBeforeRole = requireNotNull(settings.generalLearningOwnership.first())
            val roleReceipt = requireNotNull(userData.captureLearnOwnerReceipt(ownerBeforeRole))
            settings.updateProfile(ownerBeforeRole.learner.profileId, "Child", "", "", ProfileKind.CHILD)
            settings.updateProfile(ownerBeforeRole.learner.profileId, "Adult", "", "", ProfileKind.ADULT)
            denied(roleReceipt)
            val ownerBeforeRestore = requireNotNull(settings.generalLearningOwnership.first())
            val restoreReceipt = requireNotNull(userData.captureLearnOwnerReceipt(ownerBeforeRestore))
            val holding = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val restore = launch(start = CoroutineStart.UNDISPATCHED) {
                settings.withSavedRowsRestore {
                    holding.complete(Unit)
                    release.await()
                }
            }
            holding.await()
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                userData.withOwnedWordGameTransaction(restoreReceipt) {
                    invoked = true
                    true
                }
            }
            assertFalse(pending.isCompleted)
            release.complete(Unit)
            restore.join()
            assertNull(pending.await())
            assertFalse(invoked)
            assertTrue(db.flashcards().getAll().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun ownedRoomCommitSerializesStoreSwitchAndDeniesRegisteredAlias() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            settings.updatePurchases(StudyPlan.PRO, false)
            // Deliberately invalid factory: two profile IDs return the same DB.
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            val child = requireNotNull(settings.addProfile("Child", "", "", ProfileKind.CHILD, switchToNew = false))
            val currentOwner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(currentOwner.learner.profileId)
            db.flashcards().getAll()
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(currentOwner))
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val writer = async {
                userData.withOwnedWordGameTransaction(receipt) { exactDb ->
                    exactDb.flashcards().upsert(card(7))
                    started.complete(Unit)
                    release.await()
                    true
                }
            }
            kotlinx.coroutines.withTimeout(10_000) { started.await() }
            val switching = launch(start = CoroutineStart.UNDISPATCHED) {
                userData.switchProfile(child.id)
                userData.switchProfile(owner.learner.profileId)
            }
            try {
                assertFalse(switching.isCompleted)
            } finally {
                release.complete(Unit)
            }
            assertEquals(true, writer.await())
            switching.join()
            assertNull(userData.captureLearnOwnerReceipt(currentOwner))
            assertNull(userData.withOwnedWordGameTransaction(receipt) { error("alias write") })
            assertEquals(listOf(7L), db.flashcards().getAll().map { it.entryId })
        } finally {
            db.close()
        }
    }

    private fun gradeCandidate(row: FlashcardEntity, preview: String = row.preview) =
        com.shohlabs.langlearn.domain.model.WordCardCandidate(
            entryId = row.entryId,
            language = com.shohlabs.langlearn.domain.model.Language.TAJIK,
            headword = row.headword,
            preview = preview,
            pos = null, frequency = 1, topic = null, exampleTg = null, examplePartner = null,
        )

    private fun gradeRequest(
        receipt: LearnOwnerReceipt,
        row: FlashcardEntity,
        correct: Boolean = true,
        hint: Boolean = false,
        retry: Boolean = false,
        confidence: UserDataRepository.Confidence? = null,
        candidate: com.shohlabs.langlearn.domain.model.WordCardCandidate = gradeCandidate(row),
        origin: com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin? = null,
        lastInQueue: Boolean = false,
    ) = UserDataRepository.OwnedWordGameGradeRequest(
        receipt = receipt, dictionaryOrigin = origin, expectedCard = row,
        candidate = candidate, isCorrect = correct, usedHintOrNearMiss = hint,
        responseMs = 1000, wasRetriedInRound = retry,
        skill = com.shohlabs.langlearn.domain.model.LearningSkill.PRODUCTION,
        assessment = confidence,
        error = if (correct) null else UserDataRepository.OwnedWordGameError("round-fixture", "fixture", "wrong"),
        lastInQueue = lastInQueue,
    )

    @Test
    fun actualOwnedGradeCommitsWrongCardDailyAndLocalErrorExactlyOnce() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val original = card(7)
            db.flashcards().upsert(original)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val request = gradeRequest(receipt, original, correct = false, confidence = UserDataRepository.Confidence.CERTAIN)
            val ack = userData.recordOwnedWordGameGrade(request) as UserDataRepository.OwnedWordGameGradeOutcome.Committed
            assertEquals(0, ack.xp)
            assertFalse(ack.newlyLearned)
            assertFalse(ack.independentCorrect)
            assertEquals(ack.savedCard, db.flashcards().get(7))
            assertEquals(1, ack.savedCard.lapses)
            assertEquals(1, ack.savedCard.overconfidentErrors)
            assertNull(ack.savedCard.lastReviewedAt)
            val daily = db.dailyStats().getAll().single()
            assertEquals(1, daily.wordsReviewed)
            assertEquals(0, daily.wordsLearned)
            assertEquals(0, daily.correctReviews)
            assertEquals(0, daily.xpEarned)
            val error = db.errorEvents().getAll().single()
            assertEquals("word_game", error.source)
            assertEquals("7", error.itemId)
            assertEquals("round-fixture", error.sessionId)
            assertEquals("fixture", error.expectedText)
            assertEquals("wrong", error.actualText)
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordOwnedWordGameGrade(request))
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied,
                userData.recordOwnedWordGameGrade(gradeRequest(receipt, original, correct = false)))
            assertEquals(listOf(daily), db.dailyStats().getAll())
            assertEquals(listOf(error), db.errorEvents().getAll())
        } finally {
            db.close()
        }
    }

    @Test
    fun actualOwnedGradeRetainsNewErrorWhenPriorJournalIsFullOfFutureAndTiedDates() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val original = card(7)
            db.flashcards().upsert(original)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val dao = db.errorEvents()
            // The old policy ordered by wall-clock timestamps and could trim
            // the current low-timestamp error, rolling back an otherwise valid grade.
            for (i in 0 until 500) {
                dao.upsert(ErrorEventEntity(
                    id = "old-${i.toString().padStart(3, '0')}", category = "fixture",
                    source = "fixture", itemId = "old", sessionId = "old",
                    expectedText = "expected", actualText = "actual", createdAtMs = Long.MAX_VALUE - 100L,
                ))
            }
            val request = gradeRequest(receipt, original, correct = false)
            val ack = userData.recordOwnedWordGameGrade(request) as UserDataRepository.OwnedWordGameGradeOutcome.Committed
            assertEquals(ack.savedCard, db.flashcards().get(7))
            assertEquals(1, db.dailyStats().getAll().single().wordsReviewed)
            val rows = dao.getAll()
            assertEquals(500, rows.size)
            val current = rows.single { it.source == "word_game" }
            assertEquals("round-fixture", current.sessionId)
            assertEquals(current, dao.getById(current.id))
            assertNull(dao.getById("old-499")) // deterministic tie-break among the other rows
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordOwnedWordGameGrade(request))
            assertEquals(500, dao.getAll().size)
            assertEquals(1, db.dailyStats().getAll().single().wordsReviewed)
        } finally {
            db.close()
        }
    }

    @Test
    fun ownedGrammarTestAttemptIdCollisionAcrossTargetsCannotReplaceEarlierEvidence() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            db.grammarTestAttempts().getAll()
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val prior = GrammarTestAttemptEntity(
                id = "already-used", scope = "topic", targetId = "old-topic",
                scorePct = 100, correctCount = 1, totalCount = 1,
                passed = true, createdAtMs = 1L,
            )
            val dao = db.grammarTestAttempts()
            dao.upsert(prior)
            val evidence = UserDataRepository.GrammarExerciseEvidence(
                scope = "topic", targetId = "new-topic", unitId = "fixture-unit", levelId = "A1",
                practiceStage = 0, correct = 1, total = 1, passMark = 0.8,
                receptive = 1.0, productive = null, freeWrite = false,
                missedTargets = emptyList(), mistakes = emptyList(),
            )
            val collision = UserDataRepository.OwnedGrammarExerciseAttempt(receipt, prior.id)
            assertEquals(UserDataRepository.GrammarExerciseOutcome.Denied,
                userData.recordOwnedGrammarExercise(collision, evidence, 100L))
            assertEquals(prior, dao.getById(prior.id))
            assertNull(db.grammarTopicProgress().get("new-topic"))
            assertTrue(db.dailyStats().getAll().isEmpty())
            val distinct = UserDataRepository.OwnedGrammarExerciseAttempt(receipt, "new-id")
            assertEquals(UserDataRepository.GrammarExerciseOutcome.Committed("new-id", true),
                userData.recordOwnedGrammarExercise(distinct, evidence, 200L))
            assertEquals(prior, dao.getById(prior.id))
            assertEquals("new-topic", dao.getById("new-id")?.targetId)
            assertEquals(1, db.dailyStats().getAll().single().roundsCompleted)
        } finally {
            db.close()
        }
    }

    @Test
    fun actualOwnedHintRetryGuessScheduleHardWithoutIndependentSkillOrLearnedCredit() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val originals = (1L..3L).map { card(it).copy(
                repetitions = 2, stabilityDays = 30.0, masteryStage = 2,
                recognitionReps = 2, vocabState = "REVIEW",
            ) }
            for (row in originals) db.flashcards().upsert(row)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val results = originals.mapIndexed { index, row ->
                userData.recordOwnedWordGameGrade(gradeRequest(
                    receipt, row, hint = index == 0, retry = index == 1,
                    confidence = if (index == 2) UserDataRepository.Confidence.GUESSED else null,
                )) as UserDataRepository.OwnedWordGameGradeOutcome.Committed
            }
            for ((index, ack) in results.withIndex()) {
                val row = originals[index]
                val scheduled = com.shohlabs.langlearn.domain.model.FsrsScheduler.review(
                    current = row.toFsrsState(),
                    rating = com.shohlabs.langlearn.domain.model.FsrsRating.HARD,
                    elapsedDays = 0.0,
                    nowMs = 1L,
                    skill = com.shohlabs.langlearn.domain.model.LearningSkill.PRODUCTION,
                    isFormPrompt = true,
                    confidence = if (index == 2) com.shohlabs.langlearn.domain.model.ConfidenceLevel.GUESSED else null,
                )
                assertEquals(5, ack.xp)
                assertFalse(ack.independentCorrect)
                assertFalse(ack.newlyLearned)
                assertEquals(row.recognitionReps, ack.savedCard.recognitionReps)
                assertEquals(row.productionReps, ack.savedCard.productionReps)
                assertEquals(row.contextReps, ack.savedCard.contextReps)
                assertEquals(row.formReps, ack.savedCard.formReps)
                assertEquals(row.listeningReps, ack.savedCard.listeningReps)
                assertEquals(row.collocationReps, ack.savedCard.collocationReps)
                assertEquals(row.masteryStage, ack.savedCard.masteryStage)
                assertEquals("REVIEW", ack.savedCard.vocabState)
                assertEquals(scheduled.state.stabilityDays, ack.savedCard.stabilityDays, 0.000001)
                assertEquals(scheduled.state.reps, ack.savedCard.repetitions)
                assertNull(ack.savedCard.lastReviewedAt)
            }
            val assistedDaily = db.dailyStats().getAll().single()
            assertEquals(3, assistedDaily.wordsReviewed)
            assertEquals(0, assistedDaily.wordsLearned)
            assertEquals(0, assistedDaily.correctReviews)
            val independent = userData.recordOwnedWordGameGrade(
                gradeRequest(receipt, results.first().savedCard),
            ) as UserDataRepository.OwnedWordGameGradeOutcome.Committed
            assertTrue(independent.independentCorrect)
            assertTrue(independent.newlyLearned)
            assertEquals(1, independent.savedCard.productionReps)
            assertEquals(1, independent.savedCard.formReps)
            val after = db.dailyStats().getAll().single()
            assertEquals(4, after.wordsReviewed)
            assertEquals(1, after.wordsLearned)
            assertEquals(1, after.correctReviews)
            assertTrue(db.errorEvents().getAll().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun actualOwnedGradeRejectsMissingReusedChangedSuspendedKnownAndStaleOwner() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val ordinary = card(7)
            val suspended = card(8, suspended = true)
            val known = card(9, known = true)
            for (row in listOf(ordinary, suspended, known)) db.flashcards().upsert(row)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val changed = ordinary.copy(preview = "different meaning")
            db.flashcards().upsert(changed)
            val requests = listOf(
                gradeRequest(receipt, card(99)),
                gradeRequest(receipt, ordinary),
                gradeRequest(receipt, changed, candidate = gradeCandidate(changed, preview = "unrelated")),
                gradeRequest(receipt, suspended),
                gradeRequest(receipt, known),
            )
            for (request in requests) assertEquals(
                UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordOwnedWordGameGrade(request),
            )
            settings.setStudyMode(DictionaryMode.TJ_RU)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied,
                userData.recordOwnedWordGameGrade(gradeRequest(receipt, changed)))
            assertEquals(listOf(changed, suspended, known).sortedBy { it.entryId },
                db.flashcards().getAll().sortedBy { it.entryId })
            assertTrue(db.dailyStats().getAll().isEmpty())
            assertTrue(db.errorEvents().getAll().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun actualOwnedGradeErrorInsertFailureRollsBackCardAndDailyAndRetiresRequest() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val original = card(7)
            db.flashcards().upsert(original)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            // Real SQLite fixture: fail at the error write after card + daily writes.
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER fixture_reject_error BEFORE INSERT ON error_events " +
                    "BEGIN SELECT RAISE(ABORT, 'fixture error write failure'); END",
            )
            val request = gradeRequest(receipt, original, correct = false)
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Unknown, userData.recordOwnedWordGameGrade(request))
            assertEquals(original, db.flashcards().get(7))
            assertTrue(db.dailyStats().getAll().isEmpty())
            assertTrue(db.errorEvents().getAll().isEmpty())
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER fixture_reject_error")
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordOwnedWordGameGrade(request))
            assertEquals(original, db.flashcards().get(7))
        } finally {
            db.close()
        }
    }

    private fun gradeItem(row: FlashcardEntity) =
        com.shohlabs.langlearn.domain.model.GameRoundItem(
            card = gradeCandidate(row),
            challengeKind = com.shohlabs.langlearn.domain.model.ChallengeKind.MULTIPLE_CHOICE,
            choices = listOf("fixture", "different"), tiles = emptyList(), clozeSentence = null,
            isNewWord = false,
        )

    @Test
    fun readerRejectsRetirementAndDuplicateIdWithoutReplacement() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val doc = ReaderDocumentEntity("example", "Book", "txt", "китоб", updatedAtMs = 42L)
            assertFalse(userData.insertReaderDocument(receipt, doc) { false })
            assertNull(db.readerDocuments().get(doc.id))
            var checks = 0
            try {
                userData.insertReaderDocument(receipt, doc) { ++checks == 1 }
                org.junit.Assert.fail("Retired import must roll back")
            } catch (_: IllegalStateException) { assertEquals(2, checks) }
            assertNull(db.readerDocuments().get(doc.id))
            assertTrue(userData.insertReaderDocument(receipt, doc) { true })
            assertFalse(userData.insertReaderDocument(receipt, doc.copy(bodyText = "different")) { true })
            assertEquals(doc, db.readerDocuments().get(doc.id))
        } finally { db.close() }
    }

    @Test
    fun terminalAnswerCommitsOnceAndOnlyPublishedRoundCanAdvance() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val original = card(7)
            db.flashcards().upsert(original)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val visit = UserDataRepository.WordGameGradeVisit(receipt, null)
            val round = Any()
            val item = gradeItem(original)
            assertNull(visit.show(round, item, original))
            visit.activate()
            val exercise = requireNotNull(visit.show(round, item, original))
            val operation = requireNotNull(visit.begin(exercise, gradeRequest(receipt, original, lastInQueue = true)))
            val ack = userData.recordMountedOwnedWordGameGrade(operation) as UserDataRepository.OwnedWordGameGradeOutcome.Committed
            assertEquals(1, requireNotNull(ack.completedDay).roundsCompleted)
            val next = Any()
            assertFalse(visit.advanceRound(round, next))
            assertTrue(userData.withCurrentMountedGradeAcknowledgement(operation, ack) {})
            assertFalse(userData.withCurrentMountedGradeAcknowledgement(operation, ack) {})
            assertTrue(visit.retireShown(exercise))
            assertNull(visit.show(round, gradeItem(ack.savedCard), ack.savedCard))
            assertFalse(visit.advanceRound(Any(), next))
            assertTrue(visit.advanceRound(round, next))
            assertFalse(visit.advanceRound(round, Any()))
            requireNotNull(visit.show(next, gradeItem(ack.savedCard), ack.savedCard))
            assertEquals(1, db.dailyStats().getAll().single().roundsCompleted)
        } finally {
            db.close()
        }
    }

    @Test
    fun mountedGradePublishesOnlyExactAckAndRetiresRenderedExercise() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val original = card(7)
            db.flashcards().upsert(original)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val visit = UserDataRepository.WordGameGradeVisit(receipt, null)
            val round = Any()
            val item = gradeItem(original)
            assertNull(visit.show(round, item, original))
            visit.activate()
            val exercise = requireNotNull(visit.show(round, item, original))
            val request = gradeRequest(receipt, original)
            val operation = requireNotNull(visit.begin(exercise, request))
            assertNull(visit.begin(exercise, gradeRequest(receipt, original)))
            assertNull(visit.show(round, gradeItem(original), original))
            assertFalse(visit.retireShown(exercise))
            val ack = userData.recordMountedOwnedWordGameGrade(operation) as UserDataRepository.OwnedWordGameGradeOutcome.Committed
            var published = 0
            assertFalse(userData.withCurrentMountedGradeAcknowledgement(operation, ack.copy()) { published++ })
            assertTrue(userData.withCurrentMountedGradeAcknowledgement(operation, ack) { published++ })
            assertFalse(userData.withCurrentMountedGradeAcknowledgement(operation, ack) { published++ })
            assertEquals(1, published)
            assertTrue(visit.retireShown(exercise))
            assertNull(visit.show(round, item, ack.savedCard))
            assertNull(visit.show(Any(), gradeItem(ack.savedCard), ack.savedCard))
            val nextItem = gradeItem(ack.savedCard)
            val next = requireNotNull(visit.show(round, nextItem, ack.savedCard))
            assertFalse(visit.isShown(exercise))
            assertTrue(visit.isShown(next))
            assertNull(visit.begin(exercise, gradeRequest(receipt, original)))
            val successor = requireNotNull(visit.begin(next, gradeRequest(receipt, ack.savedCard)))
            assertTrue(userData.recordMountedOwnedWordGameGrade(successor) is UserDataRepository.OwnedWordGameGradeOutcome.Committed)
            assertEquals(2, db.dailyStats().getAll().single().wordsReviewed)
        } finally {
            db.close()
        }
    }

    @Test
    fun mountedGradeQueuedBehindRoomLockCannotStartAfterDepartureOrReactivate() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val original = card(7)
            db.flashcards().upsert(original)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val visit = UserDataRepository.WordGameGradeVisit(receipt, null)
            visit.activate()
            val exercise = requireNotNull(visit.show(Any(), gradeItem(original), original))
            val operation = requireNotNull(visit.begin(exercise, gradeRequest(receipt, original)))
            val holder = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val lock = async {
                userData.withOwnedWordGameTransaction(receipt) {
                    holder.complete(Unit)
                    release.await()
                    true
                }
            }
            kotlinx.coroutines.withTimeout(10_000) { holder.await() }
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                userData.recordMountedOwnedWordGameGrade(operation)
            }
            try {
                assertFalse(pending.isCompleted)
                visit.revoke()
                visit.activate()
                assertEquals(UserDataRepository.WordGameGradeVisit.State.REVOKED, visit.state.value)
                assertFalse(visit.isShown(exercise))
            } finally {
                release.complete(Unit)
            }
            assertEquals(true, lock.await())
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, pending.await())
            assertEquals(original, db.flashcards().get(7))
            assertTrue(db.dailyStats().getAll().isEmpty())
            assertTrue(db.errorEvents().getAll().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun mountedGradeCommittedBeforeDepartureCannotPublishOffscreenOrReplay() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val original = card(7)
            db.flashcards().upsert(original)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val visit = UserDataRepository.WordGameGradeVisit(receipt, null)
            visit.activate()
            val exercise = requireNotNull(visit.show(Any(), gradeItem(original), original))
            val operation = requireNotNull(visit.begin(exercise, gradeRequest(receipt, original)))
            val ack = userData.recordMountedOwnedWordGameGrade(operation) as UserDataRepository.OwnedWordGameGradeOutcome.Committed
            visit.revoke()
            assertEquals(ack.savedCard, db.flashcards().get(7))
            assertFalse(userData.withCurrentMountedGradeAcknowledgement(operation, ack) { error("offscreen feedback") })
            assertFalse(userData.withCurrentMountedGradeExercise(exercise) { error("offscreen advance") })
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordMountedOwnedWordGameGrade(operation))
            assertEquals(1, db.dailyStats().getAll().single().wordsReviewed)
        } finally {
            db.close()
        }
    }

    @Test
    fun mountedGradeUnknownAllowsReadOnlyContinuationButNeverReplacementGrade() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val original = card(7)
            db.flashcards().upsert(original)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val visit = UserDataRepository.WordGameGradeVisit(receipt, null)
            visit.activate()
            val round = Any()
            val exercise = requireNotNull(visit.show(round, gradeItem(original), original))
            val operation = requireNotNull(visit.begin(exercise, gradeRequest(receipt, original, correct = false)))
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER fixture_mounted_reject_error BEFORE INSERT ON error_events " +
                    "BEGIN SELECT RAISE(ABORT, 'fixture mounted error failure'); END",
            )
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Unknown, userData.recordMountedOwnedWordGameGrade(operation))
            assertEquals(UserDataRepository.WordGameGradeVisit.State.SAVE_UNAVAILABLE, visit.state.value)
            assertFalse(visit.isShown(exercise))
            visit.activate()
            assertNull(visit.show(round, gradeItem(original), original))
            assertNull(visit.begin(exercise, gradeRequest(receipt, original)))
            var localAccepted = false
            assertTrue(userData.withCurrentMountedLocalPractice(visit) { localAccepted = visit.startLocalPractice() })
            assertTrue(localAccepted)
            assertEquals(UserDataRepository.WordGameGradeVisit.State.LOCAL_ONLY, visit.state.value)
            assertFalse(visit.startLocalPractice())
            assertNull(visit.show(round, gradeItem(original), original))
            assertNull(visit.begin(exercise, gradeRequest(receipt, original)))
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordMountedOwnedWordGameGrade(operation))
            assertEquals(UserDataRepository.WordGameGradeVisit.State.LOCAL_ONLY, visit.state.value)
            assertTrue(userData.withCurrentMountedLocalPractice(visit) {})
            settings.setStudyMode(if (owner.mode == DictionaryMode.TJ_EN) DictionaryMode.TJ_RU else DictionaryMode.TJ_EN)
            settings.setStudyMode(owner.mode)
            assertFalse(userData.withCurrentMountedLocalPractice(visit) { error("Stale owner must not continue") })
            visit.revoke()
            visit.activate()
            assertFalse(userData.withCurrentMountedLocalPractice(visit) { error("Retired visit must not continue") })
            assertEquals(UserDataRepository.WordGameGradeVisit.State.REVOKED, visit.state.value)
            assertEquals(original, db.flashcards().get(7))
            assertTrue(db.dailyStats().getAll().isEmpty())
            assertTrue(db.errorEvents().getAll().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun progressiveHintsAreFreeAssistedGradesMapToHardAndMissedDaysApplyZeroPenalty() = runBlocking {
        val db = database()
        try {
            val settings = SettingsRepository(MemoryStore())
            val userData = UserDataRepository(db, initialSettings = settings)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val original = card(15).copy(
                repetitions = 2, stabilityDays = 10.0, masteryStage = 2,
                recognitionReps = 2, productionReps = 0, vocabState = "REVIEW",
            )
            db.flashcards().upsert(original)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))

            // All 3 progressive hint tiers advance sequentially without any coin debit.
            var progress = com.shohlabs.langlearn.ui.study.WordGameProgressiveHintProgress()
            for (tier in listOf(
                com.shohlabs.langlearn.domain.model.ProgressiveHintTier.CATEGORY,
                com.shohlabs.langlearn.domain.model.ProgressiveHintTier.COLLOCATION,
                com.shohlabs.langlearn.domain.model.ProgressiveHintTier.FORM,
            )) {
                progress = requireNotNull(progress.reveal(tier, "clue-${tier.tier}", currentRenderedExercise = true))
                assertTrue(progress.assistanceForGrade(false))
            }
            assertTrue(db.coinLedger().getAll().isEmpty())

            // Assisted correct production grade maps to Hard without earning independent productive credit.
            val assistedAck = userData.recordOwnedWordGameGrade(
                gradeRequest(receipt, original, hint = progress.assistanceForGrade(false)),
            ) as UserDataRepository.OwnedWordGameGradeOutcome.Committed
            assertFalse(assistedAck.independentCorrect)
            assertFalse(assistedAck.newlyLearned)
            assertEquals(original.recognitionReps, assistedAck.savedCard.recognitionReps)
            assertEquals(0, assistedAck.savedCard.productionReps)
            assertEquals(0, assistedAck.savedCard.formReps)

            // Independent receptive review does not grant productive credit.
            val receptive = com.shohlabs.langlearn.domain.model.FsrsScheduler.review(
                current = assistedAck.savedCard.toFsrsState(),
                rating = com.shohlabs.langlearn.domain.model.FsrsRating.GOOD,
                elapsedDays = 1.0,
                nowMs = 86_400_000L,
                skill = com.shohlabs.langlearn.domain.model.LearningSkill.RECOGNITION,
            )
            assertEquals(original.recognitionReps + 1, receptive.state.recognitionReps)
            assertEquals(0, receptive.state.productionReps)

            // Missed days pause weekly habit via rest week without resetting or penalizing XP/cards.
            val monday = LocalDate.of(2026, 12, 14)
            val logs = listOf(
                com.shohlabs.langlearn.domain.model.DailyStudySnapshot("2026-11-30", 3, 1, 20, 1),
                com.shohlabs.langlearn.domain.model.DailyStudySnapshot("2026-12-02", 3, 1, 20, 1),
                com.shohlabs.langlearn.domain.model.DailyStudySnapshot("2026-12-04", 3, 1, 20, 1),
            )
            val habit = com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine.computeWeeklyHabit(logs, goalDays = 3, today = monday)
            assertEquals(1, habit.weeklyStreakWeeks)
            assertTrue(habit.isPausedThisWeek)
        } finally {
            db.close()
        }
    }

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        var failRead = false
        var writes = 0
            private set
        var beforeRead: suspend () -> Unit = {}
        override val data: Flow<Preferences> = flow {
            beforeRead()
            if (failRead) throw IOException("fixture read unavailable")
            emitAll(state)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                val next = transform(state.value)
                writes++
                state.value = next
                next
            }
    }

    @Test
    fun actualFreshMountedSmartMixGradeCreatesOnlyOneCardAndRejectsConcurrentInsertion() = runBlocking {
        val db = database()
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val dictionary = com.shohlabs.langlearn.data.dictionary.DictionaryRepository(
                com.shohlabs.langlearn.data.dictionary.DictionaryDatabase(context))
            val store = MemoryStore()
            val settings = SettingsRepository(store)
            settings.setMode(DictionaryMode.TJ_EN)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            val userData = UserDataRepository(db, initialSettings = settings)
            userData.attachDictionary(dictionary)
            val owner = requireNotNull(settings.generalLearningOwnership.first())
            userData.switchProfile(owner.learner.profileId)
            val receipt = requireNotNull(userData.captureLearnOwnerReceipt(owner))
            val snapshot = requireNotNull(userData.readWordGameLaunchSnapshot(receipt, includeSaved = true))
            assertTrue(snapshot.rows.flashcards.isEmpty())
            assertTrue(requireNotNull(snapshot.rows.savedFavorites).isEmpty())
            val pool = dictionary.learningCandidates(topic = null, mode = DictionaryMode.TJ_EN, limit = 10)
            val proven = mutableListOf<Pair<com.shohlabs.langlearn.domain.model.WordCardCandidate, UserDataRepository.FreshWordGamePreimage>>()
            for (candidate in pool) {
                val proof = dictionary.qualifyCurrentEntry(candidate.entryId, DictionaryMode.TJ_EN.partner) ?: continue
                val preimage = UserDataRepository.FreshWordGamePreimage.capture(snapshot, candidate, proof) ?: continue
                proven += candidate to preimage
            }
            assertTrue("real bundled dictionary must supply fresh training candidates", proven.size >= 2)
            fun item(candidate: com.shohlabs.langlearn.domain.model.WordCardCandidate) =
                com.shohlabs.langlearn.domain.model.GameRoundItem(card = candidate,
                    challengeKind = com.shohlabs.langlearn.domain.model.ChallengeKind.MULTIPLE_CHOICE,
                    choices = listOf(candidate.preview, "fixture distractor"), tiles = emptyList(),
                    clozeSentence = null, isNewWord = true)
            fun request(candidate: com.shohlabs.langlearn.domain.model.WordCardCandidate,
                        preimage: UserDataRepository.FreshWordGamePreimage) = UserDataRepository.OwnedWordGameGradeRequest(
                receipt = receipt, dictionaryOrigin = null, expectedCard = null, candidate = candidate,
                isCorrect = true, usedHintOrNearMiss = false, responseMs = 1000,
                wasRetriedInRound = false, skill = com.shohlabs.langlearn.domain.model.LearningSkill.RECOGNITION,
                assessment = null, freshPreimage = preimage)
            val (candidate, preimage) = proven[0]
            fun operationFor(c: com.shohlabs.langlearn.domain.model.WordCardCandidate,
                             pre: UserDataRepository.FreshWordGamePreimage): UserDataRepository.WordGameGradeOperation {
                val visit = UserDataRepository.WordGameGradeVisit(receipt, null, allowsFreshCards = true)
                visit.activate()
                return requireNotNull(visit.begin(requireNotNull(visit.showFresh(Any(), item(c), pre)), request(c, pre)))
            }
            // Same package bytes in a replacement repository do not authorize the old pin.
            val replaced = operationFor(candidate, preimage)
            userData.attachDictionary(com.shohlabs.langlearn.data.dictionary.DictionaryRepository(
                com.shohlabs.langlearn.data.dictionary.DictionaryDatabase(context)))
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordMountedOwnedWordGameGrade(replaced))
            userData.attachDictionary(dictionary)
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordMountedOwnedWordGameGrade(replaced))
            val tombstoneKey = stringPreferencesKey("deleted_fav_ids_${owner.learner.profileId}")
            store.edit { it[tombstoneKey] = "${candidate.entryId}:100" }
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied,
                userData.recordMountedOwnedWordGameGrade(operationFor(candidate, preimage)))
            assertNull(db.flashcards().get(candidate.entryId))
            assertTrue(db.dailyStats().getAll().isEmpty())
            store.edit { it.remove(tombstoneKey) }
            val wrongSource = UserDataRepository.WordGameGradeVisit(receipt, null)
            wrongSource.activate()
            assertNull(wrongSource.showFresh(Any(), item(candidate), preimage))
            val visit = UserDataRepository.WordGameGradeVisit(receipt, null, allowsFreshCards = true)
            visit.activate()
            val exercise = requireNotNull(visit.showFresh(Any(), item(candidate), preimage))
            assertNull(db.flashcards().get(candidate.entryId))
            val operation = requireNotNull(visit.begin(exercise, request(candidate, preimage)))
            val outcome = userData.recordMountedOwnedWordGameGrade(operation)
                as UserDataRepository.OwnedWordGameGradeOutcome.Committed
            assertTrue(outcome.independentCorrect)
            assertTrue(outcome.newlyLearned)
            assertEquals(candidate.headword, outcome.savedCard.headword)
            assertEquals(candidate.preview, outcome.savedCard.preview)
            assertEquals(outcome.savedCard, db.flashcards().get(candidate.entryId))
            assertEquals(1, db.flashcards().getAll().size)
            assertEquals(requireNotNull(outcome.freshDay), db.dailyStats().get(requireNotNull(outcome.freshDay).dateKey))
            assertTrue(userData.withCurrentMountedGradeAcknowledgement(operation, outcome) {})
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordMountedOwnedWordGameGrade(operation))
            val (second, secondPreimage) = proven[1]
            val secondVisit = UserDataRepository.WordGameGradeVisit(receipt, null, allowsFreshCards = true)
            secondVisit.activate()
            val secondExercise = requireNotNull(secondVisit.showFresh(Any(), item(second), secondPreimage))
            val secondOp = requireNotNull(secondVisit.begin(secondExercise, request(second, secondPreimage)))
            val conflicting = card(second.entryId).copy(headword = "already belonged to another stored sense")
            db.flashcards().upsert(conflicting)
            val beforeStats = db.dailyStats().getAll()
            assertEquals(UserDataRepository.OwnedWordGameGradeOutcome.Denied, userData.recordMountedOwnedWordGameGrade(secondOp))
            assertEquals(conflicting, db.flashcards().get(second.entryId))
            assertEquals(beforeStats, db.dailyStats().getAll())
        } finally { db.close() }
    }
}
