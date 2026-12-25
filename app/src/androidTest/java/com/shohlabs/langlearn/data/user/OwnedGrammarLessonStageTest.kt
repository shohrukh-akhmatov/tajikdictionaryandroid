package com.shohlabs.langlearn.data.user

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.GrammarTopicDetail
import com.shohlabs.langlearn.domain.model.GrammarExerciseSet
import com.shohlabs.langlearn.domain.model.GrammarTest
import com.shohlabs.langlearn.domain.model.GrammarTopicIndex
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OwnedGrammarLessonStageTest {
    private val topic = GrammarTopicDetail(
        GrammarTopicIndex("fixture-topic", "fixture-unit", "A1", "Fixture", "",
            emptyList(), emptyList(), emptyList(), 2, emptyList()),
        mapOf("Discover" to "sample", "Meaning and Use" to "   ", "Form" to "sample form",
            "Examples" to "sample example"),
        emptyList(), null,
    )
    private fun database() =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UserDatabase::class.java).build()
    private suspend fun mount(user: UserDataRepository, settings: SettingsRepository): LearnOwnerReceipt {
        val owner = requireNotNull(settings.generalLearningOwnership.first())
        user.switchProfile(owner.learner.profileId)
        // The actual mounted store must already be opened, not lazily created by capture.
        return requireNotNull(user.captureLearnOwnerReceipt(owner))
    }
    private fun ready(receipt: LearnOwnerReceipt, detail: GrammarTopicDetail = topic):
        Pair<UserDataRepository.GrammarLessonStageVisit, Any> {
        val visit = UserDataRepository.GrammarLessonStageVisit(receipt, detail.index.id)
        val ticket = Any()
        assertTrue(visit.startRead(ticket))
        assertTrue(visit.acceptRead(ticket, detail))
        return visit to ticket
    }

    @Test fun noFailedBlankWrongTopicOrStaleReadCanAward() = runBlocking {
        val db = database()
        try {
            db.grammarTopicProgress().getAll()
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val visit = UserDataRepository.GrammarLessonStageVisit(receipt, topic.index.id)
            val failedTicket = Any()
            val currentTicket = Any()
            assertTrue(visit.startRead(failedTicket))
            assertNull(visit.begin(failedTicket, topic, 0))
            assertTrue(visit.startRead(currentTicket)) // genuine retry replaces old read ticket
            assertFalse(visit.acceptRead(failedTicket, topic))
            val wrong = topic.copy(index = topic.index.copy(id = "wrong"))
            assertFalse(visit.acceptRead(currentTicket, wrong))
            assertTrue(visit.acceptRead(currentTicket, topic))
            assertNull(visit.begin(currentTicket, topic.copy(), 0))
            assertNull(visit.begin(currentTicket, topic, 1)) // blank real displayed section
            assertNull(visit.begin(currentTicket, topic, 4)) // practice bit not permitted
            assertNull(visit.begin(failedTicket, topic, 0))
            assertTrue(db.grammarTopicProgress().getAll().isEmpty())
            visit.revoke()
            assertNull(visit.begin(currentTicket, topic, 0))
        } finally { db.close() }
    }

    @Test fun lessonBadgeUsesActualTopicTestsNotLegacyTestedOutAndKeepsRawRow() = runBlocking {
        val db = database()
        try {
            val original = GrammarTopicProgressEntity(
                topicId = topic.index.id, unitId = topic.index.unitId, levelId = topic.index.level,
                lessonStageMask = 16, testedOut = true, passed = true, bestScorePct = 100,
                nextReviewAtMs = 5_000L,
            )
            db.grammarTopicProgress().upsert(original)
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val (visit, ticket) = ready(receipt)
            val signal = GrammarRoadmapInvalidation(receipt.mountedStore.witness)
            suspend fun read(): GrammarRoadmapTopicProgress {
                var badge: GrammarRoadmapTopicProgress? = null
                assertTrue(user.withCurrentGrammarLessonBadge(visit, ticket, topic.index.id, signal) { badge = it })
                return requireNotNull(badge)
            }
            val absent = read()
            assertFalse(absent.passed)
            assertEquals(0, absent.bestScorePct)
            assertEquals(0L, absent.nextReviewAtMs)
            assertEquals(original.lessonStageMask, absent.lessonStageMask)
            val attempts = db.grammarTestAttempts()
            attempts.upsert(GrammarTestAttemptEntity("bad", "topic", topic.index.id,
                100, 0, 0, true, createdAtMs = 1L))
            attempts.upsert(GrammarTestAttemptEntity("wrong-topic", "topic", "elsewhere",
                100, 1, 1, true, createdAtMs = 2L))
            attempts.upsert(GrammarTestAttemptEntity("wrong-scope", "unit", topic.index.id,
                100, 1, 1, true, createdAtMs = 3L))
            assertFalse(read().passed)
            assertEquals(0, read().bestScorePct)
            attempts.upsert(GrammarTestAttemptEntity("failed", "topic", topic.index.id,
                50, 1, 2, false, createdAtMs = 4L))
            val failed = read()
            assertFalse(failed.passed)
            assertEquals(50, failed.bestScorePct)
            attempts.upsert(GrammarTestAttemptEntity("earned", "topic", topic.index.id,
                100, 2, 2, true, createdAtMs = 5L))
            val earned = read()
            assertTrue(earned.passed)
            assertEquals(100, earned.bestScorePct)
            assertEquals(original.nextReviewAtMs, earned.nextReviewAtMs)
            assertEquals(original, db.grammarTopicProgress().get(topic.index.id))
            assertFalse(user.withCurrentGrammarLessonBadge(visit, ticket, topic.index.id,
                GrammarRoadmapInvalidation(Any())) { error("foreign store signal") })
            settings.setStudyMode(DictionaryMode.TJ_RU)
            assertFalse(user.withCurrentGrammarLessonBadge(visit, ticket, topic.index.id, signal) {
                error("stale owner")
            })
        } finally { db.close() }
    }

    @Test fun monotonicStageOnlyCommitPreservesExistingMasteryAndDuplicateDoesNotWrite() = runBlocking {
        val db = database()
        try {
            val original = GrammarTopicProgressEntity(topic.index.id, topic.index.unitId, topic.index.level,
                lessonStageMask = 16, bestScorePct = 80, passed = true, repetitions = 3,
                receptiveMastery = 0.8, updatedAtMs = 200L)
            db.grammarTopicProgress().upsert(original)
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val (visit, ticket) = ready(receipt)
            val request = requireNotNull(visit.begin(ticket, topic, 0))
            val changed = original.copy(lessonStageMask = 17, updatedAtMs = 200L)
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Committed(changed),
                user.recordOwnedGrammarLessonStage(request, 100L))
            assertEquals(changed, db.grammarTopicProgress().get(topic.index.id))
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied,
                user.recordOwnedGrammarLessonStage(request, 500L))
            assertNull(visit.begin(ticket, topic, 0))
            val (again, nextTicket) = ready(receipt)
            val duplicate = requireNotNull(again.begin(nextTicket, topic, 0))
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fixture_no_repeat BEFORE UPDATE ON grammar_topic_progress " +
                "BEGIN SELECT RAISE(ABORT, 'must not rewrite already-seen bit'); END")
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Committed(changed),
                user.recordOwnedGrammarLessonStage(duplicate, 500L))
            assertEquals(changed, db.grammarTopicProgress().get(topic.index.id))
            val form = requireNotNull(visit.begin(ticket, topic, 2))
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER fixture_no_repeat")
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Committed(changed.copy(lessonStageMask = 21, updatedAtMs = 500L)),
                user.recordOwnedGrammarLessonStage(form, 500L))
            assertTrue(db.dailyStats().getAll().isEmpty())
            assertTrue(db.errorEvents().getAll().isEmpty())
        } finally { db.close() }
    }

    @Test fun departureStepChangeAndModeAbaDenyOldQueueAndSameIdClear() = runBlocking {
        val db = database()
        try {
            db.grammarTopicProgress().getAll()
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val (step, t1) = ready(receipt)
            val superseded = requireNotNull(step.begin(t1, topic, 0))
            step.retireStage()
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied, user.recordOwnedGrammarLessonStage(superseded))
            assertNull(step.begin(t1, topic, 0))
            val (departed, t2) = ready(receipt)
            val queued = requireNotNull(departed.begin(t2, topic, 2))
            departed.revoke()
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied, user.recordOwnedGrammarLessonStage(queued))
            val (stale, t3) = ready(receipt)
            val prior = requireNotNull(stale.begin(t3, topic, 0))
            settings.setStudyMode(DictionaryMode.TJ_RU)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied, user.recordOwnedGrammarLessonStage(prior))
            val freshReceipt = mount(user, settings)
            val (clear, t4) = ready(freshReceipt)
            val old = requireNotNull(clear.begin(t4, topic, 2))
            user.deleteProfileData(null, LearnerProfile.DEFAULT_PROFILE_ID)
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied, user.recordOwnedGrammarLessonStage(old))
            assertTrue(db.grammarTopicProgress().getAll().isEmpty())
        } finally { db.close() }
    }

    @Test fun sameLearnerReadbackAndLegacyMetadataConflictRemainScoped() = runBlocking {
        val first = database()
        val second = database()
        try {
            first.grammarTopicProgress().getAll(); second.grammarTopicProgress().getAll()
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(first, initialSettings = settings) { second }
            val originalReceipt = mount(user, settings)
            val conflicting = GrammarTopicProgressEntity(topic.index.id, "legacy-unit", "A2", lessonStageMask = 32)
            first.grammarTopicProgress().upsert(conflicting)
            val (visit, ticket) = ready(originalReceipt)
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied,
                user.recordOwnedGrammarLessonStage(requireNotNull(visit.begin(ticket, topic, 0))))
            assertEquals(conflicting, first.grammarTopicProgress().get(topic.index.id))
            var observed: GrammarTopicProgressEntity? = null
            assertFalse(user.withCurrentGrammarLessonProgress(visit, ticket, topic.index.id) { observed = it })
            assertNull(observed)
            val matching = conflicting.copy(unitId = topic.index.unitId, levelId = topic.index.level)
            first.grammarTopicProgress().upsert(matching)
            assertTrue(user.withCurrentGrammarLessonProgress(visit, ticket, topic.index.id) { observed = it })
            assertEquals(matching, observed)
            assertFalse(user.withCurrentGrammarLessonProgress(visit, ticket, "other") { error("wrong topic") })
            val queued = requireNotNull(visit.begin(ticket, topic, 2))
            val child = requireNotNull(settings.addProfile("Child", "", "", ProfileKind.CHILD))
            settings.switchProfile(child.id)
            user.switchProfile(child.id)
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied, user.recordOwnedGrammarLessonStage(queued))
            assertFalse(user.withCurrentGrammarLessonProgress(visit, ticket, topic.index.id) { error("stale read") })
            assertTrue(second.grammarTopicProgress().getAll().isEmpty())
        } finally { first.close(); second.close() }
    }

    @Test fun abortTransactionUnknownConsumesRequestAndPreservesExistingRow() = runBlocking {
        val db = database()
        try {
            val row = GrammarTopicProgressEntity(topic.index.id, topic.index.unitId, topic.index.level,
                lessonStageMask = 16, updatedAtMs = 100)
            db.grammarTopicProgress().upsert(row)
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val (visit, ticket) = ready(receipt)
            val operation = requireNotNull(visit.begin(ticket, topic, 0))
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fixture_abort_stage BEFORE UPDATE ON grammar_topic_progress " +
                "BEGIN SELECT RAISE(ABORT, 'fixture failure'); END")
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Unknown, user.recordOwnedGrammarLessonStage(operation))
            assertEquals(row, db.grammarTopicProgress().get(topic.index.id))
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER fixture_abort_stage")
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied, user.recordOwnedGrammarLessonStage(operation))
            assertNull(visit.begin(ticket, topic, 0))
            assertEquals(row, db.grammarTopicProgress().get(topic.index.id))
        } finally { db.close() }
    }

    @Test fun queuedDepartureDuringActualSettingsReadDeniesBeforeRoomTransaction() = runBlocking {
        val db = database()
        try {
            db.grammarTopicProgress().getAll()
            val store = MemoryStore()
            val settings = SettingsRepository(store)
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val (visit, ticket) = ready(receipt)
            val operation = requireNotNull(visit.begin(ticket, topic, 0))
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            store.beforeRead = { entered.complete(Unit); release.await() }
            val pending = async(start = CoroutineStart.UNDISPATCHED) { user.recordOwnedGrammarLessonStage(operation) }
            try {
                withTimeout(5_000) { entered.await() }
                visit.revoke()
            } finally { release.complete(Unit) }
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied, pending.await())
            assertTrue(db.grammarTopicProgress().getAll().isEmpty())
        } finally { db.close() }
    }

    private fun navigableTopic() = topic.copy(
        index = topic.index.copy(prerequisites = listOf("prior"), recycles = listOf("review")),
        practice = listOf(GrammarExerciseSet("exercise", topic.index.id, "p1", "mcq", "", emptyList())),
        test = GrammarTest("test", "topic", topic.index.id, 0.7, "", emptyList()),
    )

    @Test fun exactCurrentReadTargetOneUseAndSupersededStageNeverNavigateOrWriteTwice() = runBlocking {
        val db = database()
        try {
            db.grammarTopicProgress().getAll()
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val detail = navigableTopic()
            val (visit, ticket) = ready(receipt, detail)
            val kind = UserDataRepository.GrammarLessonNavigationKind.PRACTICE
            assertNull(visit.beginNavigation(ticket, detail, kind, "unknown"))
            assertNull(visit.beginNavigation(ticket, detail.copy(), kind, "exercise"))
            assertNull(visit.beginNavigation(Any(), detail, kind, "exercise"))
            val stage = requireNotNull(visit.begin(ticket, detail, 0))
            val navigation = requireNotNull(visit.beginNavigation(ticket, detail, kind, "exercise"))
            assertNull(visit.beginNavigation(ticket, detail, kind, "exercise"))
            assertEquals(UserDataRepository.GrammarLessonStageOutcome.Denied, user.recordOwnedGrammarLessonStage(stage))
            var nav = 0
            assertTrue(user.withCurrentGrammarLessonNavigation(navigation, { true }) {
                assertEquals(kind, it.kind); assertEquals("exercise", it.target); nav++
            })
            assertFalse(user.withCurrentGrammarLessonNavigation(navigation, { true }) { nav++ })
            assertNull(visit.beginNavigation(ticket, detail, kind, "exercise"))
            assertEquals(1, nav)
            val (fresh, t2) = ready(receipt, detail)
            val topicNav = requireNotNull(fresh.beginNavigation(t2, detail,
                UserDataRepository.GrammarLessonNavigationKind.TOPIC, "prior"))
            assertTrue(user.withCurrentGrammarLessonNavigation(topicNav, { true }) {
                assertEquals("prior", it.target); nav++
            })
            val (another, t3) = ready(receipt, detail)
            val testNav = requireNotNull(another.beginNavigation(t3, detail,
                UserDataRepository.GrammarLessonNavigationKind.TOPIC_TEST, detail.index.id))
            assertTrue(user.withCurrentGrammarLessonNavigation(testNav, { true }) { nav++ })
            assertEquals(3, nav)
            assertTrue(db.grammarTopicProgress().getAll().isEmpty())
        } finally { db.close() }
    }

    @Test fun staleRouteRevisionOwnerModeAbaAndSameStoreClearDenyNavigation() = runBlocking {
        val db = database()
        try {
            db.grammarTopicProgress().getAll()
            val settings = SettingsRepository(MemoryStore())
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val detail = navigableTopic()
            val kind = UserDataRepository.GrammarLessonNavigationKind.TOPIC
            val (step, t1) = ready(receipt, detail)
            val old = requireNotNull(step.beginNavigation(t1, detail, kind, "review"))
            step.retireStage() // stage A→B→A cannot revive old rendered action
            val new = requireNotNull(step.beginNavigation(t1, detail, kind, "review"))
            assertFalse(user.withCurrentGrammarLessonNavigation(old, { true }) { error("old step") })
            assertFalse(user.withCurrentGrammarLessonNavigation(new, { false }) { error("old route epoch") })
            assertFalse(user.withCurrentGrammarLessonNavigation(new, { true }) { error("consumed denied request") })
            val (staleOwner, t2) = ready(receipt, detail)
            val queued = requireNotNull(staleOwner.beginNavigation(t2, detail, kind, "review"))
            settings.setStudyMode(DictionaryMode.TJ_RU)
            settings.setStudyMode(DictionaryMode.TJ_EN)
            assertFalse(user.withCurrentGrammarLessonNavigation(queued, { true }) { error("old mode") })
            val fresh = mount(user, settings)
            val (staleStore, t3) = ready(fresh, detail)
            val fromCleared = requireNotNull(staleStore.beginNavigation(t3, detail, kind, "prior"))
            user.deleteProfileData(null, LearnerProfile.DEFAULT_PROFILE_ID)
            assertFalse(user.withCurrentGrammarLessonNavigation(fromCleared, { true }) { error("old store") })
        } finally { db.close() }
    }

    @Test fun departureWhileNavigationAwaitsActualSettingsAdmissionCannotDispatch() = runBlocking {
        val db = database()
        try {
            db.grammarTopicProgress().getAll()
            val store = MemoryStore()
            val settings = SettingsRepository(store)
            val user = UserDataRepository(db, initialSettings = settings)
            val receipt = mount(user, settings)
            val detail = navigableTopic()
            val (visit, ticket) = ready(receipt, detail)
            val queued = requireNotNull(visit.beginNavigation(ticket, detail,
                UserDataRepository.GrammarLessonNavigationKind.TOPIC, "prior"))
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            store.beforeRead = { entered.complete(Unit); release.await() }
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                user.withCurrentGrammarLessonNavigation(queued, { true }) { error("departed route") }
            }
            try {
                withTimeout(5_000) { entered.await() }
                visit.revoke()
            } finally { release.complete(Unit) }
            assertFalse(pending.await())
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
