package com.shohlabs.langlearn.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyPlan
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishPracticeOwnershipTest {
    private suspend fun SettingsRepository.snapshot(): EnglishPracticeSnapshot =
        (englishPracticeRead.first() as EnglishPracticeRead.Ready).snapshot

    private fun EnglishPracticeVisit.fresh() = checkNotNull(issue(initialAttempt))

    private suspend fun SettingsRepository.draft(
        origin: PracticeOwnership,
        visit: EnglishPracticeVisit,
        value: String,
    ) = saveOwnedEnglishPracticeDraft(origin, visit, visit.fresh(), value) { true }

    private suspend fun SettingsRepository.report(
        origin: PracticeOwnership,
        visit: EnglishPracticeVisit,
        value: String,
    ) = saveOwnedEnglishPracticeReport(origin, visit, visit.fresh(), value) { true }

    @Test
    fun initializedGuestAndChildBothUseOneLocalOwnerAndKeepDataSeparate() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val guest = settings.snapshot().identity
        assertEquals(settings.activeProfile.first().id, guest.learner.profileId)
        assertEquals(DictionaryMode.TJ_EN, guest.mode)
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(guest, EnglishPracticeVisit(), "guest draft"))
        assertEquals("guest draft", settings.snapshot().draft)

        settings.updatePurchases(StudyPlan.PRO, false)
        val child = settings.addProfile("Tester", "", "", kind = ProfileKind.CHILD, switchToNew = true)!!
        settings.setStudyMode(DictionaryMode.UZ_EN)
        val childOwner = settings.snapshot().identity
        assertEquals(child.id, childOwner.learner.profileId)
        assertEquals(ProfileKind.CHILD, childOwner.kind)
        assertEquals(DictionaryMode.UZ_EN, childOwner.mode)
        assertNull(settings.snapshot().draft)
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(childOwner, EnglishPracticeVisit(), "child report").state)
        assertTrue(settings.withOwnedEnglishPractice(childOwner) {
            assertEquals("child report", it.report)
            assertNull(it.draft)
        })
        assertFalse(settings.withOwnedEnglishPractice(guest) { error("foreign retained report") })
        settings.switchProfile(guest.learner.profileId)
        assertEquals("guest draft", settings.snapshot().draft)
        assertNull(settings.snapshot().report)
    }

    @Test
    fun dictionaryDirectionDoesNotChangeInitializedGuestOrExplicitStudyOwnership() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val guest = settings.snapshot().identity
        settings.setMode(DictionaryMode.TJ_RU)
        settings.setMode(DictionaryMode.TJ_EN)
        assertEquals(guest, settings.snapshot().identity)
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(guest, EnglishPracticeVisit(), "guest"))

        settings.setStudyMode(DictionaryMode.UZ_EN)
        val explicit = settings.snapshot().identity
        settings.setMode(DictionaryMode.TJ_RU)
        settings.setMode(DictionaryMode.TJ_EN)
        assertEquals(DictionaryMode.UZ_EN, explicit.mode)
        assertEquals(explicit, settings.snapshot().identity)
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(explicit, EnglishPracticeVisit(), "still current"))
    }

    @Test
    fun explicitStudyABAAndSameIdRestoreBothRetireOldDraftAndReportAuthority() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val original = settings.snapshot().identity
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val beforeRestore = settings.snapshot().identity
        assertEquals(original.mode, beforeRestore.mode)
        assertNotEquals(original.studyModeEpoch, beforeRestore.studyModeEpoch)
        assertEquals(EnglishPracticeSave.DENIED, settings.draft(original, EnglishPracticeVisit(), "stale"))

        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(beforeRestore, EnglishPracticeVisit(), "old owned report").state)
        val profile = settings.activeProfile.first()
        val backup = settings.getProfileSettingsBackup(profile.id)
        settings.withSavedRowsRestore {
            settings.upsertImportedProfileDuringRestore(profile, backup, makeActive = true)
        }
        val restored = settings.snapshot().identity
        assertEquals(beforeRestore.learner.profileId, restored.learner.profileId)
        assertNotEquals(beforeRestore.learner.epoch, restored.learner.epoch)
        assertEquals(EnglishPracticeReportState.BLOCKED,
            settings.report(beforeRestore, EnglishPracticeVisit(), "stale").state)
        assertFalse(settings.withOwnedEnglishPractice(beforeRestore) { error("stale display") })
        assertEquals("old owned report", settings.snapshot().report)
    }

    @Test
    fun aWriteQueuedBehindRestoreCannotAdoptTheRestoredSameId() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val before = settings.snapshot().identity
        val holding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val restore = launch(start = CoroutineStart.UNDISPATCHED) {
            settings.withSavedRowsRestore {
                holding.complete(Unit)
                release.await()
            }
        }
        holding.await()
        val waiting = async(start = CoroutineStart.UNDISPATCHED) {
            settings.report(before, EnglishPracticeVisit(), "old result")
        }
        release.complete(Unit)
        restore.join()
        assertEquals(EnglishPracticeReportState.BLOCKED, waiting.await().state)
        assertNull(settings.snapshot().report)
    }

    @Test
    fun queuedOrReplayedMutationsDoNotResurrectTheDraftAfterAnAcceptedResult() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val owner = settings.snapshot().identity
        val visit = EnglishPracticeVisit()
        val oldDraft = visit.fresh()
        val newDraft = visit.fresh()
        assertEquals(EnglishPracticeSave.DENIED,
            settings.saveOwnedEnglishPracticeDraft(owner, visit, oldDraft, "obsolete") { true })
        assertEquals(EnglishPracticeSave.SAVED,
            settings.saveOwnedEnglishPracticeDraft(owner, visit, newDraft, "current") { true })
        val result = visit.fresh()
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.saveOwnedEnglishPracticeReport(owner, visit, result, "result") { true }.state)
        assertEquals(EnglishPracticeReportState.BLOCKED,
            settings.saveOwnedEnglishPracticeReport(owner, visit, result, "overwrite") { true }.state)
        assertEquals(EnglishPracticeSave.DENIED,
            settings.saveOwnedEnglishPracticeDraft(owner, visit, newDraft, "resurrect") { true })
        assertNull(settings.snapshot().draft)
        assertEquals("result", settings.snapshot().report)
        assertTrue(visit.advance(visit.initialAttempt) != null)
        assertFalse(visit.admits(result))
    }

    private class FaultStore : DataStore<Preferences> {
        private val inner = InMemoryPreferences()
        var appliedEdits = 0
        var requestedEdits = 0
        var loseAfterCommit = false
        var loseBeforeCommit = false
        var failRead = false
        var replaceDraftBeforeNextTransform: Pair<String, String>? = null
        override val data: Flow<Preferences> = flow {
            if (failRead) throw IOException("synthetic read unavailable")
            emitAll(inner.data)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            requestedEdits++
            replaceDraftBeforeNextTransform?.let { (key, draft) ->
                replaceDraftBeforeNextTransform = null
                inner.edit { it[stringPreferencesKey(key)] = draft }
            }
            if (loseBeforeCommit) {
                loseBeforeCommit = false
                transform(inner.data.first())
                throw IOException("synthetic loss after transform, before commit")
            }
            val committed = inner.updateData(transform)
            appliedEdits++
            if (loseAfterCommit) {
                loseAfterCommit = false
                throw IOException("synthetic loss after commit")
            }
            return committed
        }
    }

    @Test
    fun initialDraftComparesExactNullAndNonNullDurablePreimages() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val owner = settings.snapshot().identity
        val initial = EnglishPracticeVisit()
        assertEquals(EnglishPracticeSave.SAVED, settings.saveOwnedEnglishPracticeDraft(
            owner, initial, initial.fresh(), "initial", EnglishPracticeDraftExpectation.Exact(null),
        ) { true })
        val refused = EnglishPracticeVisit()
        assertEquals(EnglishPracticeSave.DENIED, settings.saveOwnedEnglishPracticeDraft(
            owner, refused, refused.fresh(), "must not replace", EnglishPracticeDraftExpectation.Exact(null),
        ) { true })
        assertEquals("initial", settings.snapshot().draft)
        val replacement = EnglishPracticeVisit()
        assertEquals(EnglishPracticeSave.SAVED, settings.saveOwnedEnglishPracticeDraft(
            owner, replacement, replacement.fresh(), "replacement", EnglishPracticeDraftExpectation.Exact("initial"),
        ) { true })
        assertEquals("replacement", settings.snapshot().draft)
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(owner, replacement, "ordinary in-round save"))
        assertEquals("ordinary in-round save", settings.snapshot().draft)
    }

    @Test
    fun initialDraftRejectsInterveningDurableValueInsideEditAndKeepsPriorReport() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val owner = settings.snapshot().identity
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(owner, EnglishPracticeVisit(), "prior report").state)
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(owner, EnglishPracticeVisit(), "rendered draft"))
        val key = "english_practice_owned_draft_v2_${settings.snapshot().storageScope}"
        store.replaceDraftBeforeNextTransform = key to "unsafe intervening draft"
        val newVisit = EnglishPracticeVisit()
        assertEquals(EnglishPracticeSave.DENIED, settings.saveOwnedEnglishPracticeDraft(
            owner, newVisit, newVisit.fresh(), "empty new attempt",
            EnglishPracticeDraftExpectation.Exact("rendered draft"),
        ) { true })
        assertEquals("unsafe intervening draft", settings.snapshot().draft)
        assertEquals("prior report", settings.snapshot().report)

        val emptyStore = FaultStore()
        val emptySettings = SettingsRepository(emptyStore)
        val emptyOwner = emptySettings.snapshot().identity
        assertNull(emptySettings.snapshot().draft)
        val emptyKey = "english_practice_owned_draft_v2_${emptySettings.snapshot().storageScope}"
        emptyStore.replaceDraftBeforeNextTransform = emptyKey to "arrived after empty read"
        val emptyVisit = EnglishPracticeVisit()
        assertEquals(EnglishPracticeSave.DENIED, emptySettings.saveOwnedEnglishPracticeDraft(
            emptyOwner, emptyVisit, emptyVisit.fresh(), "new draft", EnglishPracticeDraftExpectation.Exact(null),
        ) { true })
        assertEquals("arrived after empty read", emptySettings.snapshot().draft)
    }

    @Test
    fun initialDraftLostAcknowledgmentDoesNotBecomeSaved() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val owner = settings.snapshot().identity
        val visit = EnglishPracticeVisit()
        store.loseAfterCommit = true
        assertEquals(EnglishPracticeSave.UNCONFIRMED, settings.saveOwnedEnglishPracticeDraft(
            owner, visit, visit.fresh(), "maybe committed", EnglishPracticeDraftExpectation.Exact(null),
        ) { true })
        assertEquals("maybe committed", settings.snapshot().draft)
    }

    @Test
    fun freshRetryTokenRecoversAfterCommittedLostAcknowledgmentWithoutAnySecondEdit() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val owner = settings.snapshot().identity
        val visit = EnglishPracticeVisit()
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(owner, visit, "draft"))
        store.loseAfterCommit = true
        val initial = settings.report(owner, visit, "new report")
        assertEquals(EnglishPracticeReportState.UNCONFIRMED, initial.state)
        val plan = checkNotNull(initial.plan)
        val afterFirst = store.requestedEdits

        val freshRetry = visit.fresh()
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.retryOwnedEnglishPracticeReport(plan, visit, freshRetry) { true }.state)
        var published = false
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.inspectOwnedEnglishPracticeReport(plan, visit, freshRetry, { true }) { published = true })
        assertTrue(published)
        assertEquals(afterFirst, store.requestedEdits)
        assertEquals("new report", settings.snapshot().report)
        assertNull(settings.snapshot().draft)
    }

    @Test
    fun interveningDraftAndContentABAInvalidateTheOldPlanWithoutClearingAnything() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val owner = settings.snapshot().identity
        val oldVisit = EnglishPracticeVisit()
        store.loseAfterCommit = true
        val original = settings.report(owner, oldVisit, "old report")
        assertEquals(EnglishPracticeReportState.UNCONFIRMED, original.state)
        val plan = checkNotNull(original.plan)
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(owner, EnglishPracticeVisit(), "new draft"))
        val afterDraft = store.requestedEdits
        assertEquals(EnglishPracticeReportState.BLOCKED,
            settings.retryOwnedEnglishPracticeReport(plan, oldVisit, oldVisit.fresh()) { true }.state)
        assertEquals(afterDraft, store.requestedEdits)
        assertEquals("new draft", settings.snapshot().draft)

        // A legacy write cannot clear the owned draft or authenticate legacy data.
        assertTrue(settings.saveEnglishPracticeResult(owner.learner.profileId, owner.mode, "old report"))
        assertEquals("new draft", settings.snapshot().draft)
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(owner, EnglishPracticeVisit(), "old report").state)
        assertEquals("old report", settings.snapshot().report)
        assertNull(settings.snapshot().draft)
        val afterABA = store.requestedEdits
        assertEquals(EnglishPracticeReportState.BLOCKED,
            settings.retryOwnedEnglishPracticeReport(plan, oldVisit, oldVisit.fresh()) { true }.state)
        assertEquals(afterABA, store.requestedEdits)
    }

    @Test
    fun exactAuthoritativePreimagePermitsOneExplicitRetryAfterKnownNoncommit() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val owner = settings.snapshot().identity
        val visit = EnglishPracticeVisit()
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(owner, visit, "retain until commit"))
        store.loseBeforeCommit = true
        val initial = settings.report(owner, visit, "new report")
        assertEquals(EnglishPracticeReportState.UNCONFIRMED, initial.state)
        val plan = checkNotNull(initial.plan)
        val edits = store.requestedEdits
        val committed = store.appliedEdits
        assertEquals(EnglishPracticeReportState.RETRYABLE,
            settings.inspectOwnedEnglishPracticeReport(plan, visit, visit.fresh(), { true }) { error("no commit") })
        assertEquals(edits, store.requestedEdits)
        assertEquals("retain until commit", settings.snapshot().draft)

        val retry = visit.fresh()
        val completion = settings.retryOwnedEnglishPracticeReport(plan, visit, retry) { true }
        assertEquals(EnglishPracticeReportState.CONFIRMED, completion.state)
        assertEquals(edits + 1, store.requestedEdits)
        assertEquals(committed + 1, store.appliedEdits)
        var published = false
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.inspectOwnedEnglishPracticeReport(checkNotNull(completion.plan), visit, retry, { true }) {
                published = true
            })
        assertTrue(published)
        assertEquals("new report", settings.snapshot().report)
        assertNull(settings.snapshot().draft)
    }

    @Test
    fun retryRechecksThePreimageWithinTheEditRatherThanOnlyDuringInspection() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val owner = settings.snapshot().identity
        val visit = EnglishPracticeVisit()
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(owner, visit, "original"))
        store.loseBeforeCommit = true
        val initial = settings.report(owner, visit, "planned report")
        val plan = checkNotNull(initial.plan)
        // Inject a different committed value *after* the inspection, before the
        // editing transform. Normal in-process writers share the repository fence.
        val key = "english_practice_owned_draft_v2_${settings.snapshot().storageScope}"
        store.replaceDraftBeforeNextTransform = key to "intervening"
        assertEquals(EnglishPracticeReportState.BLOCKED,
            settings.retryOwnedEnglishPracticeReport(plan, visit, visit.fresh()) { true }.state)
        assertEquals("intervening", settings.snapshot().draft)
        assertNull(settings.snapshot().report)
    }

    @Test
    fun readFailureIsNotAbsenceAndIdenticalOldResultIsNotAReceipt() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val owner = settings.snapshot().identity
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(owner, EnglishPracticeVisit(), "same report").state)
        val visit = EnglishPracticeVisit()
        store.loseAfterCommit = true
        val initial = settings.report(owner, visit, "same report")
        assertEquals(EnglishPracticeReportState.UNCONFIRMED, initial.state)
        val plan = checkNotNull(initial.plan)
        val edits = store.requestedEdits
        store.failRead = true
        assertEquals(EnglishPracticeReportState.UNCONFIRMED,
            settings.retryOwnedEnglishPracticeReport(plan, visit, visit.fresh()) { true }.state)
        store.failRead = false
        assertEquals(EnglishPracticeReportState.BLOCKED,
            settings.retryOwnedEnglishPracticeReport(plan, visit, visit.fresh()) { true }.state)
        assertEquals(edits, store.requestedEdits)
    }

    @Test
    fun closingTheRenderedVisitWhileDataStoreWaitsPreventsTheActualEdit() = runBlocking {
        val inner = InMemoryPreferences()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var hold = false
        val mock = object : DataStore<Preferences> by inner {
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                if (hold) {
                    entered.complete(Unit)
                    release.await()
                }
                return inner.updateData(transform)
            }
        }
        val settings = SettingsRepository(mock)
        val owner = settings.snapshot().identity
        val visit = EnglishPracticeVisit()
        hold = true
        val result = async(start = CoroutineStart.UNDISPATCHED) { settings.report(owner, visit, "stale") }
        entered.await()
        visit.close()
        release.complete(Unit)
        assertEquals(EnglishPracticeReportState.BLOCKED, result.await().state)
        assertNull(settings.snapshot().report)
    }

    @Test
    fun legacyBytesRemainUntouchedAndCannotBecomeOwnedDraftOrReport() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val owner = settings.snapshot().identity
        val legacyDraft = stringPreferencesKey("english_practice_draft_v1_default_TJ_EN")
        val legacyReport = stringPreferencesKey("english_practice_result_v1_default_TJ_EN")
        store.edit { it[legacyDraft] = "unknown draft"; it[legacyReport] = "unknown report" }
        val unknown = settings.snapshot()
        assertTrue(unknown.hasLegacyData)
        assertNull(unknown.draft)
        assertNull(unknown.report)
        val visit = EnglishPracticeVisit()
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(owner, visit, "owned draft"))
        assertEquals(EnglishPracticeReportState.CONFIRMED, settings.report(owner, visit, "owned report").state)
        assertEquals("owned report", settings.snapshot().report)
        assertNull(settings.snapshot().draft)
        assertEquals("unknown draft", store.data.first()[legacyDraft])
        assertEquals("unknown report", store.data.first()[legacyReport])
    }

    @Test
    fun sameRegistrationRestoreRetiresReceiptButPreservesOwnedResult() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val before = settings.snapshot()
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(before.identity, EnglishPracticeVisit(), "old owned report").state)
        val oldKey = stringPreferencesKey("english_practice_owned_report_v2_${before.storageScope}")
        assertEquals("old owned report", store.data.first()[oldKey])
        settings.withSavedRowsRestore { }
        val after = settings.snapshot()
        assertEquals(before.identity.learner.profileId, after.identity.learner.profileId)
        assertEquals(before.storageScope, after.storageScope)
        assertEquals("old owned report", after.report)
        assertEquals("old owned report", store.data.first()[oldKey])
        assertFalse(settings.withOwnedEnglishPractice(before.identity) { error("old incarnation") })
    }

    @Test
    fun initialRestoreAckFailurePreservesOldDataAndOnlyUnconfirmedMarkerBlocks() = runBlocking {
        for (afterCommit in listOf(false, true)) {
            val store = FaultStore()
            val settings = SettingsRepository(store)
            val first = settings.snapshot()
            assertEquals(EnglishPracticeReportState.CONFIRMED,
                settings.report(first.identity, EnglishPracticeVisit(), "old owned").state)
            if (afterCommit) store.loseAfterCommit = true else store.loseBeforeCommit = true
            assertTrue(runCatching { settings.withSavedRowsRestore { error("initial edit did not acknowledge") } }.isFailure)
            val current = settings.practiceOwnership.first()!!
            settings.refreshPracticePresentation()
            if (afterCommit) {
                assertEquals(EnglishPracticeRead.Failed, settings.englishPracticeRead.first())
                assertFalse(settings.practicePresentation.value.allows(current))
                assertFalse(settings.withOwnedEnglishPractice(current) { error("unconfirmed restore") })
                assertEquals(EnglishPracticeReportState.BLOCKED,
                    settings.report(current, EnglishPracticeVisit(), "new unauthorized").state)
            } else {
                assertTrue(settings.practicePresentation.value.allows(current))
                assertTrue(settings.withOwnedEnglishPractice(current) { assertEquals("old owned", it.report) })
            }
            settings.withSavedRowsRestore { }
            val recovered = settings.snapshot()
            assertTrue(settings.practicePresentation.value.allows(recovered.identity))
            assertEquals("old owned", recovered.report)
            assertTrue(settings.withOwnedEnglishPractice(recovered.identity) {})
        }
    }

    @Test
    fun finalRestoreFailureUsesExactCommittedBoundaryOrRemainsPending() = runBlocking {
        for (afterCommit in listOf(false, true)) {
            val store = FaultStore()
            val settings = SettingsRepository(store)
            val first = settings.snapshot().identity
            assertEquals(EnglishPracticeReportState.CONFIRMED,
                settings.report(first, EnglishPracticeVisit(), "old report").state)
            assertTrue(runCatching {
                settings.withSavedRowsRestore {
                    if (afterCommit) store.loseAfterCommit = true else store.loseBeforeCommit = true
                }
            }.isFailure)
            val current = settings.practiceOwnership.first()!!
            settings.refreshPracticePresentation()
            if (afterCommit) {
                assertTrue(settings.practicePresentation.value.allows(current))
                assertTrue(settings.withOwnedEnglishPractice(current) { assertEquals("old report", it.report) })
            } else {
                assertEquals(EnglishPracticeRead.Failed, settings.englishPracticeRead.first())
                assertFalse(settings.practicePresentation.value.allows(current))
                assertFalse(settings.withOwnedEnglishPractice(current) { error("unconfirmed final boundary") })
            }
            settings.withSavedRowsRestore { }
            val recovered = settings.snapshot()
            assertTrue(settings.practicePresentation.value.allows(recovered.identity))
            assertEquals("old report", recovered.report)
            assertTrue(settings.withOwnedEnglishPractice(recovered.identity) {})
        }
    }

    @Test
    fun stalePresentationFrameCannotAuthorizeModeAbaAndClosedVisitCannotPublishCommittedResult() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val first = settings.snapshot().identity
        val frame = settings.practicePresentation.value
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val current = settings.snapshot().identity
        assertFalse(settings.practicePresentation.value === frame)
        assertFalse(settings.practicePresentation.value.allows(first))
        assertTrue(settings.practicePresentation.value.allows(current))
        val visit = EnglishPracticeVisit()
        val mutation = visit.fresh()
        val saved = settings.saveOwnedEnglishPracticeReport(current, visit, mutation, "committed") { true }
        assertEquals(EnglishPracticeReportState.CONFIRMED, saved.state)
        val plan = checkNotNull(saved.plan)
        visit.close()
        assertEquals(EnglishPracticeReportState.BLOCKED,
            settings.inspectOwnedEnglishPracticeReport(plan, visit, mutation, { true }) { error("closed visit") })
        assertEquals("committed", settings.snapshot().report)
    }

    @Test
    fun persistedPendingRestoreDeniesNewRepositoryAfterLostInitialCommitAck() = runBlocking {
        val store = FaultStore()
        val original = SettingsRepository(store)
        val first = original.snapshot().identity
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            original.report(first, EnglishPracticeVisit(), "old owned").state)
        store.loseAfterCommit = true
        assertTrue(runCatching { original.withSavedRowsRestore {} }.isFailure)
        val restarted = SettingsRepository(store)
        val current = restarted.practiceOwnership.first()!!
        assertEquals(EnglishPracticeRead.Failed, restarted.englishPracticeRead.first())
        assertFalse(restarted.withCurrentPracticeOwnership(current) { error("persisted pending restore") })
        assertNull(restarted.generalLearningOwnership.first())
        assertFalse(restarted.withCurrentGeneralLearningOwnership(current) { error("persisted pending restore") })
        assertFalse(restarted.withOwnedEnglishPractice(current) { error("persisted pending restore") })
        restarted.withSavedRowsRestore {}
        val recovered = restarted.snapshot()
        assertEquals("old owned", recovered.report)
        assertTrue(restarted.withCurrentPracticeOwnership(recovered.identity) {})
        assertEquals(recovered.identity, restarted.generalLearningOwnership.first())
        assertTrue(restarted.withCurrentGeneralLearningOwnership(recovered.identity) {})
    }

    @Test
    fun malformedAndLimitFailurePreserveSameRegistrationAndUntouchedLearnerData() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.updatePurchases(StudyPlan.PRO, false)
        val guest = settings.snapshot().identity
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(guest, EnglishPracticeVisit(), "guest report").state)
        val child = settings.addProfile("Child", "", "", ProfileKind.CHILD)!!
        val childOwner = settings.snapshot().identity
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(childOwner, EnglishPracticeVisit(), "child draft"))
        settings.addProfile("Third", "", "", switchToNew = false)!!
        val backup = settings.getProfileSettingsBackup(child.id)
        assertTrue(runCatching {
            settings.withSavedRowsRestore { FavoritesBackup.decodeFull("{") }
        }.isFailure)
        assertEquals("child draft", settings.snapshot().draft)
        assertNull(settings.upsertImportedProfile(child.copy(id = "p_fourth", name = "Fourth"), backup))
        assertEquals("child draft", settings.snapshot().draft)
        assertFalse(settings.withOwnedEnglishPractice(childOwner) { error("old activation") })
        assertTrue(runCatching {
            settings.withSavedRowsRestore {
                settings.upsertImportedProfileDuringRestore(child.copy(name = "New display"), backup, makeActive = false)
                throw IOException("subsequent merge failed")
            }
        }.isFailure)
        assertEquals("child draft", settings.snapshot().draft)
        settings.switchProfile(guest.learner.profileId)
        assertEquals("guest report", settings.snapshot().report)
    }

    @Test
    fun ambiguousExistingRegistrationMergeHoldsOnlyThatProfileWithoutErasingItsReport() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, false)
        val guest = settings.snapshot().identity
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(guest, EnglishPracticeVisit(), "guest report").state)
        val child = settings.addProfile("Child", "", "", ProfileKind.CHILD)!!
        val before = settings.snapshot()
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(before.identity, EnglishPracticeVisit(), "child report").state)
        val existingReport = stringPreferencesKey("english_practice_owned_report_v2_${before.storageScope}")
        val backup = settings.getProfileSettingsBackup(child.id)
        settings.upsertImportedProfile(child.copy(createdAtMs = child.createdAtMs + 1), backup, makeActive = true)
        val ambiguous = settings.practiceOwnership.first()!!
        assertEquals(EnglishPracticeRead.Failed, settings.englishPracticeRead.first())
        assertFalse(settings.withCurrentPracticeOwnership(ambiguous) { error("ambiguous learner") })
        assertEquals(ambiguous, settings.generalLearningOwnership.first())
        assertTrue(settings.withCurrentGeneralLearningOwnership(ambiguous) {
            assertEquals(ambiguous, it)
        })
        store.loseBeforeCommit = true
        assertTrue(runCatching { settings.setStudyMode(DictionaryMode.TJ_RU) }.isFailure)
        assertFalse(settings.practicePresentation.value.allows(ambiguous))
        assertNull(settings.generalLearningOwnership.first())
        settings.refreshPracticePresentation()
        assertTrue(settings.practicePresentation.value.allows(ambiguous))
        assertEquals(ambiguous, settings.generalLearningOwnership.first())
        assertEquals(EnglishPracticeRead.Failed, settings.englishPracticeRead.first())
        assertFalse(settings.withCurrentPracticeOwnership(ambiguous) { error("frame is not strict admission") })
        assertFalse(settings.withCurrentGeneralLearningOwnership(before.identity) { error("old activation") })
        assertEquals(EnglishPracticeReportState.BLOCKED,
            settings.report(ambiguous, EnglishPracticeVisit(), "new unauthorized").state)
        assertEquals("child report", store.data.first()[existingReport])
        settings.switchProfile(guest.learner.profileId)
        assertEquals("guest report", settings.snapshot().report)
    }

    @Test
    fun singleSlotDifferentIncomingIdHoldsCurrentRegistrationInsteadOfReattributingReport() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val local = settings.activeProfile.first()
        val before = settings.snapshot()
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(before.identity, EnglishPracticeVisit(), "local report").state)
        val oldKey = stringPreferencesKey("english_practice_owned_report_v2_${before.storageScope}")
        val backup = settings.getProfileSettingsBackup(local.id)
        val target = settings.upsertImportedProfile(local.copy(id = "p_external"), backup)!!
        assertEquals(local.id, target.id)
        val ambiguous = settings.practiceOwnership.first()!!
        assertEquals(EnglishPracticeRead.Failed, settings.englishPracticeRead.first())
        assertFalse(settings.withOwnedEnglishPractice(ambiguous) { error("incoming ID differs") })
        assertEquals("local report", store.data.first()[oldKey])
    }

    @Test
    fun generalLearningAdmissionIsReadOnlyAndRejectsStaleOrUncertainOwner() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val original = settings.practiceOwnership.first()!!
        val edits = store.requestedEdits
        var calls = 0
        assertTrue(settings.withCurrentGeneralLearningOwnership(original) {
            assertEquals(original, it)
            calls++
        })
        assertEquals(edits, store.requestedEdits)
        settings.setMode(DictionaryMode.TJ_RU)
        assertTrue(settings.withCurrentGeneralLearningOwnership(original) { calls++ })
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertFalse(settings.withCurrentGeneralLearningOwnership(original) { error("study ABA") })
        val current = settings.practiceOwnership.first()!!
        assertFalse(SettingsRepository(store).withCurrentGeneralLearningOwnership(current) {
            error("other Settings instance")
        })
        store.failRead = true
        assertNull(settings.generalLearningOwnership.first())
        assertFalse(settings.withCurrentGeneralLearningOwnership(current) { error("unknown read") })
        store.failRead = false
        store.loseAfterCommit = true
        assertTrue(runCatching { settings.withSavedRowsRestore {} }.isFailure)
        val pending = settings.practiceOwnership.first()!!
        assertNull(settings.generalLearningOwnership.first())
        assertFalse(settings.withCurrentGeneralLearningOwnership(pending) { error("unconfirmed restore") })
        settings.withSavedRowsRestore {}
        val recovered = settings.practiceOwnership.first()!!
        assertEquals(recovered, settings.generalLearningOwnership.first())
        assertFalse(settings.withCurrentGeneralLearningOwnership(pending) { error("stale recovery") })
        assertTrue(settings.withCurrentGeneralLearningOwnership(recovered) { calls++ })
        assertEquals(3, calls)
    }

    @Test
    fun queuedGeneralLearningAdmissionCannotAdoptRestoredOwner() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val before = settings.practiceOwnership.first()!!
        val holding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val restore = launch(start = CoroutineStart.UNDISPATCHED) {
            settings.withSavedRowsRestore {
                holding.complete(Unit)
                release.await()
            }
        }
        holding.await()
        val waiting = async(start = CoroutineStart.UNDISPATCHED) {
            settings.withCurrentGeneralLearningOwnership(before) { error("stale queued navigation") }
        }
        release.complete(Unit)
        restore.join()
        assertFalse(waiting.await())
        val current = settings.practiceOwnership.first()!!
        assertTrue(settings.withCurrentGeneralLearningOwnership(current) {})
    }

    @Test
    fun dictionaryAdoptionUsesExactRenderedModeAndRetiresOnlyActualModeChanges() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val initial = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertEquals(DictionaryMode.TJ_RU, initial.dictionaryMode)
        assertEquals(DictionaryMode.TJ_EN, initial.owner.mode)
        settings.setMode(DictionaryMode.TJ_RU)
        assertEquals(initial, settings.dictionaryStudyOrigin.first())
        val adopted = requireNotNull(settings.adoptDictionaryStudyMode(initial))
        assertEquals(DictionaryMode.TJ_RU, adopted.mode)
        assertNotEquals(initial.owner.studyModeEpoch, adopted.studyModeEpoch)
        assertEquals(DictionaryMode.TJ_RU, settings.mode.first())
        val same = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertEquals(adopted, settings.adoptDictionaryStudyMode(same))
        settings.setMode(DictionaryMode.TJ_EN)
        settings.setMode(DictionaryMode.TJ_RU)
        val back = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertEquals(same.dictionaryMode, back.dictionaryMode)
        assertEquals(same.owner, back.owner)
        assertNotEquals(same.dictionaryModeEpoch, back.dictionaryModeEpoch)
        val edits = store.requestedEdits
        assertNull(settings.adoptDictionaryStudyMode(same))
        assertEquals(edits, store.requestedEdits)
        assertEquals(back.owner, settings.adoptDictionaryStudyMode(back))
    }

    @Test
    fun dictionaryAdoptionRejectsProfileRoleRestoreAndDefaultModeRemoval() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.updatePurchases(StudyPlan.PRO, false)
        settings.setMode(DictionaryMode.TJ_EN)
        val guest = requireNotNull(settings.dictionaryStudyOrigin.first())
        val child = requireNotNull(settings.addProfile("Child", "", "", ProfileKind.CHILD))
        val childOrigin = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertNull(settings.adoptDictionaryStudyMode(guest))
        settings.updateProfile(child.id, child.name, child.avatar, child.colorHex, ProfileKind.ADULT)
        settings.updateProfile(child.id, child.name, child.avatar, child.colorHex, ProfileKind.CHILD)
        val roleBack = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertEquals(childOrigin.owner.kind, roleBack.owner.kind)
        assertNull(settings.adoptDictionaryStudyMode(childOrigin))
        settings.withSavedRowsRestore {}
        assertNull(settings.adoptDictionaryStudyMode(roleBack))
        val beforeRemoval = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertTrue(settings.deleteProfile(guest.owner.learner.profileId))
        val afterRemoval = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertEquals(child.id, afterRemoval.owner.learner.profileId)
        assertEquals(DictionaryMode.TJ_RU, afterRemoval.dictionaryMode)
        assertNotEquals(beforeRemoval.dictionaryModeEpoch, afterRemoval.dictionaryModeEpoch)
        assertNull(settings.adoptDictionaryStudyMode(beforeRemoval))
        assertEquals(DictionaryMode.TJ_RU,
            requireNotNull(settings.adoptDictionaryStudyMode(afterRemoval)).mode)
    }

    @Test
    fun dictionaryAdoptionRechecksInsideEditAndDoesNotPublishUnknownAcknowledgment() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val first = requireNotNull(settings.dictionaryStudyOrigin.first())
        store.replaceDraftBeforeNextTransform = "dictionary_mode" to DictionaryMode.UZ_EN.name
        assertNull(settings.adoptDictionaryStudyMode(first))
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())

        val current = requireNotNull(settings.dictionaryStudyOrigin.first())
        store.loseBeforeCommit = true
        assertNull(settings.adoptDictionaryStudyMode(current))
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
        assertNull(settings.dictionaryStudyOrigin.first())
        settings.refreshPracticePresentation()
        val retry = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertEquals(current, retry)
        store.loseAfterCommit = true
        assertNull(settings.adoptDictionaryStudyMode(retry))
        assertEquals(DictionaryMode.UZ_EN, settings.studyMode.first())
        assertNull(settings.adoptDictionaryStudyMode(retry))
        val confirmed = requireNotNull(settings.dictionaryStudyOrigin.first())
        assertEquals(DictionaryMode.UZ_EN, confirmed.owner.mode)
    }

    @Test
    fun dictionaryAdoptionCancelledBehindRestoreDoesNotAdoptLaterLearner() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val first = requireNotNull(settings.dictionaryStudyOrigin.first())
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
            settings.adoptDictionaryStudyMode(first)
        }
        pending.cancel()
        release.complete(Unit)
        restore.join()
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
        assertNull(settings.adoptDictionaryStudyMode(first))
    }

    @Test
    fun wordGameLaunchSettingsUsesOnlyExactOwnerModeQualifiedGrade() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val expected = requireNotNull(settings.generalLearningOwnership.first())
        val id = expected.learner.profileId
        store.edit {
            it[stringPreferencesKey("placement_level_$id")] = "C2"
            it[intPreferencesKey("placement_baseline_words_$id")] = 5000
            it[booleanPreferencesKey("has_completed_placement_$id")] = true
        }
        val legacy = requireNotNull(settings.readWordGameLaunchSettings(expected))
        assertNull(legacy.placementLevel)
        assertEquals(0, legacy.placementStartOffset)
        val mode = expected.mode.name
        store.edit {
            it[stringPreferencesKey("placement_level_${id}_$mode")] = "A2"
            it[intPreferencesKey("placement_baseline_words_${id}_$mode")] = 250
            it[booleanPreferencesKey("has_completed_placement_${id}_$mode")] = true
        }
        val verified = requireNotNull(settings.readWordGameLaunchSettings(expected))
        assertEquals(com.shohlabs.langlearn.domain.model.CefrLevel.A2, verified.placementLevel)
        assertEquals(250, verified.placementStartOffset)
        store.edit { it[stringPreferencesKey("diag_grammar_${id}_$mode")] = "A2" }
        assertEquals(0, requireNotNull(settings.readWordGameLaunchSettings(expected)).placementStartOffset)
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertNull(settings.readWordGameLaunchSettings(expected))
    }

    @Test
    fun wordGameLaunchSettingsRejectsUnknownRestoreAndForeignInstance() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val expected = requireNotNull(settings.generalLearningOwnership.first())
        val edits = store.requestedEdits
        assertEquals(expected, requireNotNull(settings.readWordGameLaunchSettings(expected)).owner)
        assertEquals(edits, store.requestedEdits)
        assertNull(SettingsRepository(store).readWordGameLaunchSettings(expected))
        store.failRead = true
        assertNull(settings.readWordGameLaunchSettings(expected))
        store.failRead = false
        store.loseAfterCommit = true
        assertTrue(runCatching { settings.withSavedRowsRestore {} }.isFailure)
        val restarted = SettingsRepository(store)
        val pending = requireNotNull(restarted.practiceOwnership.first())
        assertNull(restarted.readWordGameLaunchSettings(pending))
        restarted.withSavedRowsRestore {}
        val confirmed = requireNotNull(restarted.generalLearningOwnership.first())
        assertNull(restarted.readWordGameLaunchSettings(pending))
        assertEquals(confirmed, requireNotNull(restarted.readWordGameLaunchSettings(confirmed)).owner)
    }

    @Test
    fun dictionaryReadOnlyGateRejectsAbaAndUnknownWithoutAdoptingStudyDirection() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        val edits = store.requestedEdits
        assertTrue(settings.withCurrentDictionaryStudyOrigin(origin) {})
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
        assertEquals(edits, store.requestedEdits)
        settings.setMode(DictionaryMode.UZ_EN)
        settings.setMode(DictionaryMode.TJ_RU)
        assertFalse(settings.withCurrentDictionaryStudyOrigin(origin) { error("dictionary ABA") })
        val current = requireNotNull(settings.dictionaryStudyOrigin.first())
        store.failRead = true
        assertFalse(settings.withCurrentDictionaryStudyOrigin(current) { error("unknown read") })
        store.failRead = false
        assertTrue(settings.withCurrentDictionaryStudyOrigin(current) {})
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
    }

    @Test
    fun wordGameFinalSettingsAdmissionRejectsSameOwnerChangedInputsAndDirection() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setMode(DictionaryMode.TJ_EN)
        val origin = requireNotNull(settings.dictionaryStudyOrigin.first())
        val first = requireNotNull(settings.readWordGameLaunchSettings(origin.owner))
        assertTrue(settings.withCurrentWordGameLaunchSettings(first, origin) {})
        settings.setAiMemoryEnabled(!first.aiMemoryEnabled)
        assertFalse(settings.withCurrentWordGameLaunchSettings(first, origin) { error("old memory policy") })
        val second = requireNotNull(settings.readWordGameLaunchSettings(origin.owner))
        settings.setAnalyticsOptIn(!second.analyticsOptIn)
        assertFalse(settings.withCurrentWordGameLaunchSettings(second, origin) { error("old opt-out") })
        val third = requireNotNull(settings.readWordGameLaunchSettings(origin.owner))
        assertTrue(settings.withCurrentWordGameLaunchSettings(third, origin) {})
        settings.setMode(DictionaryMode.TJ_RU)
        settings.setMode(DictionaryMode.TJ_EN)
        assertFalse(settings.withCurrentWordGameLaunchSettings(third, origin) { error("dictionary ABA") })
        assertTrue(settings.withCurrentWordGameLaunchSettings(third) {}) // Ordinary Learn is independent.
    }

    @Test
    fun explicitDeletionRemovesOnlyExactOwnedV2ProfileKeysAndReimportGetsNewScope() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        settings.updatePurchases(StudyPlan.PRO, false)
        val guest = settings.snapshot().identity
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(guest, EnglishPracticeVisit(), "guest report").state)
        val backup = settings.getProfileSettingsBackup(guest.learner.profileId)
        val first = LearnerProfile("p_abc", "First", "", "", createdAtMs = 42)
        val second = LearnerProfile("p_abcd", "Second", "", "", createdAtMs = 43)
        settings.upsertImportedProfile(first, backup, makeActive = true)!!
        val before = settings.snapshot()
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(before.identity, EnglishPracticeVisit(), "first report").state)
        assertEquals(EnglishPracticeSave.SAVED, settings.draft(before.identity, EnglishPracticeVisit(), "first draft"))
        val firstReport = stringPreferencesKey("english_practice_owned_report_v2_${before.storageScope}")
        val firstDraft = stringPreferencesKey("english_practice_owned_draft_v2_${before.storageScope}")
        val legacy = stringPreferencesKey("english_practice_result_v1_${first.id}_TJ_EN")
        store.edit { it[legacy] = "untouched legacy" }
        settings.upsertImportedProfile(second, backup, makeActive = true)!!
        val other = settings.snapshot()
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            settings.report(other.identity, EnglishPracticeVisit(), "second report").state)
        val otherReport = stringPreferencesKey("english_practice_owned_report_v2_${other.storageScope}")
        assertTrue(settings.deleteProfile(first.id))
        assertNull(store.data.first()[firstReport])
        assertNull(store.data.first()[firstDraft])
        assertEquals("untouched legacy", store.data.first()[legacy])
        assertEquals("second report", store.data.first()[otherReport])
        assertTrue(settings.withOwnedEnglishPractice(other.identity) { assertEquals("second report", it.report) })
        settings.upsertImportedProfile(first, backup, makeActive = true)!!
        val recreated = settings.snapshot()
        assertNotEquals(before.storageScope, recreated.storageScope)
        assertNull(recreated.report)
        assertNull(recreated.draft)
        settings.switchProfile(guest.learner.profileId)
        assertEquals("guest report", settings.snapshot().report)
    }

    private suspend fun SettingsRepository.confirmQuickPlan(owner: PracticeOwnership, visit: EnglishPracticeVisit): EnglishPracticeReportPlan {
        assertEquals(EnglishPracticeSave.SAVED, draft(owner, visit, "quick draft"))
        val mutation = visit.fresh()
        val outcome = saveOwnedEnglishPracticeReport(owner, visit, mutation, "quick report") { true }
        assertEquals(EnglishPracticeReportState.CONFIRMED, outcome.state)
        val plan = checkNotNull(outcome.plan)
        var published = false
        assertEquals(EnglishPracticeReportState.CONFIRMED,
            inspectOwnedEnglishPracticeReport(plan, visit, mutation, { true }) { published = true })
        assertTrue(published)
        return plan
    }

    @Test
    fun continuationPreservesConfirmedReportAndRejectsDuplicateOrNewOwner() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        val owner = settings.snapshot().identity
        val visit = EnglishPracticeVisit()
        val plan = settings.confirmQuickPlan(owner, visit)
        val current = checkNotNull(visit.advance(visit.initialAttempt))
        val mutation = checkNotNull(visit.issue(current))
        val expectation = EnglishPracticeDraftExpectation.Continuation(plan, visit.initialAttempt)
        assertEquals(EnglishPracticeSave.SAVED, settings.saveOwnedEnglishPracticeDraft(owner, visit, mutation,
            "full prefix", expectation) { true })
        assertEquals("quick report", settings.snapshot().report)
        assertEquals("full prefix", settings.snapshot().draft)
        assertEquals(EnglishPracticeSave.DENIED, settings.saveOwnedEnglishPracticeDraft(owner, visit, mutation,
            "duplicate", expectation) { true })
        assertEquals("full prefix", settings.snapshot().draft)

        val stale = EnglishPracticeVisit()
        val stalePlan = settings.confirmQuickPlan(owner, stale)
        val staleAttempt = checkNotNull(stale.advance(stale.initialAttempt))
        val staleMutation = checkNotNull(stale.issue(staleAttempt))
        settings.setStudyMode(DictionaryMode.TJ_RU)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        assertEquals(EnglishPracticeSave.DENIED, settings.saveOwnedEnglishPracticeDraft(owner, stale, staleMutation,
            "foreign full", EnglishPracticeDraftExpectation.Continuation(stalePlan, stale.initialAttempt)) { true })
        assertNull(settings.snapshot().draft)
        assertEquals("quick report", settings.snapshot().report)
    }

    @Test
    fun continuationComparesRawReportInsideEditAndRejectsLostAcknowledgement() = runBlocking {
        val store = FaultStore()
        val settings = SettingsRepository(store)
        val owner = settings.snapshot().identity
        val visit = EnglishPracticeVisit()
        val plan = settings.confirmQuickPlan(owner, visit)
        val next = checkNotNull(visit.advance(visit.initialAttempt))
        val mutation = checkNotNull(visit.issue(next))
        store.replaceDraftBeforeNextTransform = "english_practice_owned_report_v2_${settings.snapshot().storageScope}" to "different report"
        assertEquals(EnglishPracticeSave.DENIED, settings.saveOwnedEnglishPracticeDraft(owner, visit, mutation,
            "full prefix", EnglishPracticeDraftExpectation.Continuation(plan, visit.initialAttempt)) { true })
        assertEquals("different report", settings.snapshot().report)
        assertNull(settings.snapshot().draft)

        val other = EnglishPracticeVisit()
        val otherPlan = settings.confirmQuickPlan(owner, other)
        val otherNext = checkNotNull(other.advance(other.initialAttempt))
        val otherMutation = checkNotNull(other.issue(otherNext))
        store.loseAfterCommit = true
        assertEquals(EnglishPracticeSave.UNCONFIRMED, settings.saveOwnedEnglishPracticeDraft(owner, other, otherMutation,
            "maybe full prefix", EnglishPracticeDraftExpectation.Continuation(otherPlan, other.initialAttempt)) { true })
        assertEquals("quick report", settings.snapshot().report)
        assertEquals("maybe full prefix", settings.snapshot().draft)
    }
}
