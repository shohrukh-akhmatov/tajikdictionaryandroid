package com.shohlabs.langlearn.ui.today

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.data.settings.DelayedTransferCodec
import com.shohlabs.langlearn.data.settings.DelayedTransferCommitResult
import com.shohlabs.langlearn.data.settings.DelayedTransferGuidedReplayResult
import com.shohlabs.langlearn.data.settings.DelayedTransferLoadResult
import com.shohlabs.langlearn.data.settings.DelayedTransferScheduleResult
import com.shohlabs.langlearn.data.settings.FirstResponseCommitResult
import com.shohlabs.langlearn.data.settings.InMemoryPreferences
import com.shohlabs.langlearn.data.settings.ProfileActivationToken
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.SlotLoadResult
import com.shohlabs.langlearn.data.today.CandidateDelayedProbe
import com.shohlabs.langlearn.domain.model.DelayedTransfer.Availability
import com.shohlabs.langlearn.domain.model.DelayedTransfer.Scope
import com.shohlabs.langlearn.domain.model.DelayedTransfer.VettedFirst
import com.shohlabs.langlearn.domain.model.DelayedTransfer.VettedProbe
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
import com.shohlabs.langlearn.ui.today.PrivateDelayedTransfer.SubmitOutcome
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateDelayedTransferTest {
    private val candidateId = "request-01"
    private val revision = "r1"
    private val originalContextId = "training-A"
    private val unseenContextId = "unseen-B"
    private val unseenPrompt = "From memory, ask a colleague to bring tea tomorrow and explain why."
    private val initialAtMs = Instant.parse("2027-03-10T12:00:00.000Z").toEpochMilli()
    private val dueAtMs = Instant.parse("2027-03-17T12:00:00.000Z").toEpochMilli()

    private fun probeFor(scope: Scope) = VettedProbe(
        scope = scope,
        unseenContextId = unseenContextId,
        prompt = unseenPrompt,
        sameSkillAndUnseenReviewed = true,
    )

    private fun presentation(
        transfer: PrivateDelayedTransfer.State? = null,
        nowMs: Long = dueAtMs - 1,
        required: Boolean = true,
        live: Boolean = true,
        loaded: Boolean = true,
        corrupt: Boolean = false,
        openFailed: Boolean = false,
        deadlineObserved: Boolean = false,
    ) = privateDelayedPresentation(live, loaded, corrupt, required, transfer, openFailed, nowMs, deadlineObserved)

    @Test
    fun originalContentWaitsForAuthoritativeStorageAndFailsClosed() {
        assertEquals(PrivateDelayedPresentation.Checking, presentation(required = false, loaded = false))
        assertEquals(PrivateDelayedPresentation.Unavailable, presentation(required = false, corrupt = true))
        assertEquals(PrivateDelayedPresentation.Checking, presentation())
        assertEquals(PrivateDelayedPresentation.Checking, presentation(PrivateDelayedTransfer.State()))
        assertEquals(PrivateDelayedPresentation.Unavailable, presentation(openFailed = true))
        assertEquals(PrivateDelayedPresentation.Unavailable,
            presentation(PrivateDelayedTransfer.State(loaded = true, saveFailed = true)))
        assertEquals(PrivateDelayedPresentation.Unavailable,
            presentation(PrivateDelayedTransfer.State(loaded = true, corrupt = true)))
        assertEquals(PrivateDelayedPresentation.Unavailable,
            presentation(PrivateDelayedTransfer.State(loaded = true)))
        assertEquals(PrivateDelayedPresentation.Hidden,
            presentation(PrivateDelayedTransfer.State(rejectedStale = true)))
        assertEquals(PrivateDelayedPresentation.Hidden, presentation(required = false, live = false))
        assertEquals(PrivateDelayedPresentation.Original, presentation(required = false))
    }

    @Test
    fun freshDeadlineSuppressesOriginalEvenBeforeCoordinatorRefreshes() {
        val publishedBeforeDue = PrivateDelayedTransfer.State(
            loaded = true,
            dueAtEpochMs = dueAtMs,
            availability = Availability.HiddenNotDue(dueAtMs),
        )
        assertEquals(PrivateDelayedPresentation.Original, presentation(publishedBeforeDue))
        assertEquals(PrivateDelayedPresentation.Transfer, presentation(publishedBeforeDue, nowMs = dueAtMs))
        assertEquals(PrivateDelayedPresentation.Transfer,
            presentation(publishedBeforeDue, nowMs = dueAtMs + 1))
        assertEquals(PrivateDelayedPresentation.Unavailable,
            presentation(publishedBeforeDue.copy(submitting = true)))
    }

    @Test
    fun deadlineRollbackNeverReopensOriginalForSameActivationAndRoute() {
        val publishedBeforeDue = PrivateDelayedTransfer.State(
            loaded = true,
            dueAtEpochMs = dueAtMs,
            availability = Availability.HiddenNotDue(dueAtMs),
        )
        val profile = "profile-a"
        val firstActivation = ProfileActivationToken("store-1", profile, 1L, Any())
        val route = Scope(profile, candidateId, revision)
        val memory = PrivateDelayedDeadlineMemory()
        val opened = memory.forRoute(firstActivation, route)
        fun now(latch: PrivateDelayedDeadlineLatch, ms: Long, state: PrivateDelayedTransfer.State? = publishedBeforeDue) =
            presentation(state, nowMs = ms, deadlineObserved = latch.observe(state, ms))

        assertEquals(PrivateDelayedPresentation.Original, now(opened, dueAtMs - 1))
        assertEquals(PrivateDelayedPresentation.Transfer, now(opened, dueAtMs))
        assertEquals(PrivateDelayedPresentation.Checking, now(opened, dueAtMs - 1, state = null))

        // A new dialog for the same exact route receives an unresolved storage result, then its
        // own coordinator. Neither restores original material after the prior due observation.
        val reopened = memory.forRoute(firstActivation.copy(), route.copy())
        assertTrue(opened === reopened)
        assertEquals(PrivateDelayedPresentation.Checking, now(reopened, dueAtMs - 1, state = null))
        assertEquals(PrivateDelayedPresentation.WaitingForDeadline, now(reopened, dueAtMs - 1))
        assertEquals(PrivateDelayedPresentation.Transfer, now(reopened, dueAtMs))

        val evidence = com.shohlabs.langlearn.domain.model.DelayedTransfer.Evidence(
            route, "first-attempt", unseenContextId, "Authoritative saved answer", dueAtMs,
        )
        val completed = publishedBeforeDue.copy(
            availability = Availability.Completed(evidence), committedEvidence = evidence,
        )
        assertEquals(PrivateDelayedPresentation.Original, now(reopened, dueAtMs - 1, completed))

        val nextActivation = firstActivation.copy(activationGeneration = 2L, previewToken = Any())
        val next = memory.forRoute(nextActivation, route)
        assertEquals(PrivateDelayedPresentation.Original, now(next, dueAtMs - 1))
        assertEquals(PrivateDelayedPresentation.Transfer, now(next, dueAtMs))

        val changedLesson = memory.forRoute(nextActivation, Scope(profile, "different-lesson", revision))
        assertEquals(PrivateDelayedPresentation.Original, now(changedLesson, dueAtMs - 1))
    }

    @Test
    fun transferReadFailureClearsSavingAndRetryKeepsExistingEvidence() = runBlocking {
        val backing = InMemoryPreferences()
        var readsBeforeFailure: Int? = null
        val failingStore = object : DataStore<Preferences> by backing {
            override val data: Flow<Preferences> = flow {
                val remaining = readsBeforeFailure
                if (remaining == 0) {
                    readsBeforeFailure = null
                    throw IOException("temporary read error")
                }
                readsBeforeFailure = remaining?.minus(1)
                emit(backing.data.first())
            }
        }
        val settings = SettingsRepository(failingStore)
        val profileId = settings.activeProfileId.first()
        val scope = Scope(profileId, candidateId, revision)
        val token = checkNotNull(settings.capturePrivatePreviewToken())
        assertTrue(settings.commitFirstResponse(
            token, scope.toLearningSlotKey(), "Original first response", initialAtMs,
        ) is FirstResponseCommitResult.Committed)
        val coordinator = checkNotNull(PrivateDelayedTransfer.open(
            settings, candidateId, revision, originalContextId, probeFor(scope), dueAtMs,
        ))
        val draft = "A draft worth keeping for retry"
        val existing = "An independent response already saved"
        coordinator.editDraft(draft)

        // Fail the preflight DataStore read. There is nothing to reveal and the draft must survive.
        readsBeforeFailure = 0
        assertTrue(coordinator.submitTransfer(dueAtMs) is SubmitOutcome.Failed)
        assertFalse(coordinator.state.value.submitting)
        assertTrue(coordinator.state.value.saveFailed)
        assertNull(coordinator.state.value.committedEvidence)
        assertEquals(draft, coordinator.state.value.draft.text)

        assertTrue(settings.commitDelayedTransfer(
            token, scope, existing, dueAtMs, wasUnaided = true,
        ) is DelayedTransferCommitResult.Committed)

        // Let preflight find the prior write but fail the acknowledgement reload.
        readsBeforeFailure = 1
        assertTrue(coordinator.submitTransfer(dueAtMs) is SubmitOutcome.Failed)
        assertFalse(coordinator.state.value.submitting)
        assertTrue(coordinator.state.value.saveFailed)
        assertNull(coordinator.state.value.committedEvidence)
        assertEquals(draft, coordinator.state.value.draft.text)

        assertTrue(coordinator.submitTransfer(dueAtMs) is SubmitOutcome.AlreadyCommitted)
        assertEquals(existing, coordinator.state.value.committedEvidence?.originalResponse)
        assertFalse(coordinator.state.value.submitting)
        assertFalse(coordinator.state.value.saveFailed)
    }

    @Test
    fun missingEditorialProofPermitsOrdinaryReviewOnlyBeforeKnownDueTime() {
        val latch = PrivateDelayedDeadlineLatch()
        fun present(now: Long, due: Long? = dueAtMs, ready: Boolean = true, blocked: Boolean = false) =
            privateDelayedPresentation(
            routeCurrent = true, firstResponseLoaded = true, firstResponseCorrupt = false,
            transferRequired = false, transfer = null, openFailed = false, nowMs = now,
            deadlineObserved = latch.observeUnattestedDueAt(due, now),
            missingEditorialProof = true, unattestedDueAtMs = due,
            unattestedReadReady = ready, unattestedReadBlocked = blocked,
        )
        assertEquals(PrivateDelayedPresentation.Checking, present(dueAtMs - 1, ready = false))
        assertEquals(PrivateDelayedPresentation.Unavailable, present(dueAtMs - 1, blocked = true))
        assertEquals(PrivateDelayedPresentation.Unavailable, present(dueAtMs - 1, null))
        assertEquals(PrivateDelayedPresentation.Original, present(dueAtMs - 1))
        assertEquals(PrivateDelayedPresentation.Unavailable, present(dueAtMs))
        assertEquals(PrivateDelayedPresentation.Unavailable, present(dueAtMs - 1))
        assertEquals(PrivateDelayedPresentation.Unavailable, present(dueAtMs + 1))
    }

    @Test
    fun editorialAdmissionRequiresASeparateExactAttestation() {
        val scope = Scope("profile", candidateId, "a".repeat(64))
        val decoded = CandidateDelayedProbe(7L, unseenPrompt, "No help")
        val record = PrivateD7EditorialEvidence(
            candidateId, scope.revision, originalContextId, unseenContextId, decoded, "b".repeat(64),
            sameSkillConfirmed = true, unseenConfirmed = true,
        )
        fun admit(evidence: PrivateD7EditorialEvidence) =
            admitPrivateD7Probe(scope, originalContextId, decoded, listOf(evidence))

        // A real decoded candidate alone (or wording permission) does not schedule anything.
        assertNull(admitPrivateD7Probe(scope, originalContextId, decoded))
        assertNull(admit(record.copy(sameSkillConfirmed = false)))
        assertNull(admit(record.copy(unseenConfirmed = false)))
        assertNull(admit(record.copy(reviewEvidenceSha256 = "")))
        assertNull(admit(record.copy(artifactSha256 = "c".repeat(64))))
        assertNull(admit(record.copy(lessonId = "wrong-lesson")))
        assertNull(admit(record.copy(originalContextId = "wrong-original")))
        assertNull(admit(record.copy(unseenContextId = originalContextId)))
        assertNull(admit(record.copy(exactProbe = decoded.copy(prompt = "Different prompt"))))
        assertNull(admit(record.copy(exactProbe = decoded.copy(conditions = "Help allowed"))))
        assertNull(admitPrivateD7Probe(scope, originalContextId, decoded, listOf(record, record)))
        val approved = checkNotNull(admit(record))
        assertEquals(scope, approved.scope)
        assertEquals(unseenPrompt, approved.prompt)
        assertTrue(approved.unseenContextId.startsWith("$unseenContextId:editorial-v1:"))
        val changed = decoded.copy(conditions = "Another edited condition")
        val reapproved = checkNotNull(admitPrivateD7Probe(
            scope, originalContextId, changed, listOf(record.copy(exactProbe = changed)),
        ))
        assertNotEquals(approved.unseenContextId, reapproved.unseenContextId)
    }

    @Test
    fun staleRecordCannotRevealOrAcceptAnEditedProbe() = runBlocking {
        val backing = InMemoryPreferences()
        val settings = SettingsRepository(backing)
        val profile = settings.activeProfileId.first()
        val scope = Scope(profile, candidateId, revision)
        val token = checkNotNull(settings.capturePrivatePreviewToken())
        val oldProbe = probeFor(scope)
        assertTrue(settings.commitFirstResponse(
            token, scope.toLearningSlotKey(), "Original response", initialAtMs,
        ) is FirstResponseCommitResult.Committed)

        val old = checkNotNull(PrivateDelayedTransfer.open(
            settings, candidateId, revision, originalContextId, oldProbe, dueAtMs,
        ))
        old.editDraft("Transfer draft")
        val key = stringPreferencesKey(DelayedTransferCodec.name(scope))
        val oldRaw = checkNotNull(backing.data.first()[key])
        val approved = oldProbe.copy(unseenContextId = "$unseenContextId:editorial-v1:proof")
        for ((context, probe) in listOf(
            originalContextId to approved,
            originalContextId to oldProbe.copy(prompt = "Edited prompt"),
            "different-original" to oldProbe,
        )) {
            val reopened = checkNotNull(PrivateDelayedTransfer.open(
                settings, candidateId, revision, context, probe, dueAtMs,
            ))
            assertTrue(reopened.state.value.corrupt)
            assertNull(reopened.state.value.promptView)
            assertNull(reopened.state.value.committedEvidence)
            assertEquals(SubmitOutcome.Rejected, reopened.submitTransfer(dueAtMs))
            assertEquals(oldRaw, backing.data.first()[key])
        }

        // The older coordinator was valid at open. A replacement under the same exact storage
        // key must not accept its response or guided evidence.
        backing.edit { it.remove(key) }
        checkNotNull(PrivateDelayedTransfer.open(
            settings, candidateId, revision, originalContextId, approved, dueAtMs,
        ))
        val replacement = checkNotNull(backing.data.first()[key])
        assertNotEquals(oldRaw, replacement)
        assertEquals(SubmitOutcome.Corrupt, old.submitTransfer(dueAtMs))
        assertEquals(replacement, backing.data.first()[key])
    }

    @Test
    fun guidedReplayRechecksCurrentProbeAndProfileInsideWriteWithoutMutatingEvidence() = runBlocking {
        for (change in listOf("prompt", "conditions", "profile")) {
            val backing = InMemoryPreferences()
            val settings = SettingsRepository(backing)
            val profile = settings.activeProfileId.first()
            val other = checkNotNull(settings.addProfile("Other learner", "", "", switchToNew = false))
            val scope = Scope(profile, candidateId, revision)
            val token = checkNotNull(settings.capturePrivatePreviewToken())
            assertTrue(settings.commitFirstResponse(
                token, scope.toLearningSlotKey(), "Original response", initialAtMs,
            ) is FirstResponseCommitResult.Committed)
            val coordinator = checkNotNull(PrivateDelayedTransfer.open(
                settings, candidateId, revision, originalContextId, probeFor(scope), dueAtMs,
            ))
            coordinator.editDraft("Unaided response")
            val independent =
                (coordinator.submitTransfer(dueAtMs) as SubmitOutcome.Committed).evidence
            assertTrue(coordinator.recordGuidedReplay(
                dueAtMs + 1, "Existing guided replay",
            ) is DelayedTransferGuidedReplayResult.Recorded)
            val key = stringPreferencesKey(DelayedTransferCodec.name(scope))
            val original = (settings.loadDelayedTransferStatus(scope)
                as DelayedTransferLoadResult.Ready).transfer.toRecord()
            assertEquals(independent, original.evidence)
            assertEquals(1, original.guidedReplays.size)
            val changedConditionId = "$unseenContextId:test-changed-conditions"
            val expectedRecord = when (change) {
                "prompt" -> original.copy(transferPrompt = "Replacement prompt")
                "conditions" -> original.copy(
                    unseenContextId = changedConditionId,
                    evidence = independent.copy(unseenContextId = changedConditionId),
                    guidedReplays = original.guidedReplays.map {
                        it.copy(unseenContextId = changedConditionId)
                    },
                )
                else -> original
            }

            var beforeStaleWrite: Preferences? = null
            val result = coordinator.recordGuidedReplay(dueAtMs + 2, "Stale guided replay") { write ->
                if (change == "profile") {
                    settings.switchProfile(other.id)
                    settings.switchProfile(profile)
                    assertEquals(profile, settings.activeProfileId.first())
                } else {
                    backing.edit { it[key] = DelayedTransferCodec.encode(expectedRecord) }
                }
                val ready = settings.loadDelayedTransferStatus(scope) as DelayedTransferLoadResult.Ready
                assertEquals(expectedRecord, ready.transfer.toRecord())
                beforeStaleWrite = backing.data.first()
                write()
            }
            val expectedResult = if (change == "profile") {
                DelayedTransferGuidedReplayResult.Rejected(
                    DelayedTransferCommitResult.RejectionReason.STALE_TOKEN,
                )
            } else {
                DelayedTransferGuidedReplayResult.CorruptPayload
            }
            assertEquals(change, expectedResult, result)
            val before = checkNotNull(beforeStaleWrite)
            val after = backing.data.first()
            assertEquals(change, checkNotNull(before[key]), after[key])
            assertEquals(change, before.asMap(), after.asMap())
            val current = (settings.loadDelayedTransferStatus(scope)
                as DelayedTransferLoadResult.Ready).transfer
            assertEquals(expectedRecord.evidence, current.committed(scope))
            assertEquals(expectedRecord.guidedReplays, current.guidedReplays(scope))
        }
    }

    @Test
    fun dictionaryModeRoundTripFencesRetainedPrivateActionsWithoutResettingLearning() = runBlocking {
        val backing = InMemoryPreferences()
        val settings = SettingsRepository(backing)
        val secondFacade = SettingsRepository(backing)
        settings.setMode(DictionaryMode.TJ_EN)
        settings.setStudyMode(DictionaryMode.TJ_EN)
        val activation = checkNotNull(settings.capturePrivatePreviewToken())
        val memory = PrivateDelayedDeadlineMemory()
        val scope = Scope(activation.profileId, candidateId, revision)
        val deadline = memory.forRoute(activation, scope)
        deadline.observeUnattestedDueAt(dueAtMs, dueAtMs)
        val fence = settings.privatePreviewDictionaryModeActivation
        val oldMode = checkNotNull(fence.currentTokenOrNull())
        var invoked = false
        val retainedAction = { fence.whileCurrent(oldMode) { invoked = true } }

        secondFacade.setMode(DictionaryMode.TJ_RU)
        assertEquals(DictionaryMode.TJ_RU, settings.mode.first())
        assertFalse(retainedAction())
        secondFacade.setMode(DictionaryMode.TJ_EN)
        assertEquals(DictionaryMode.TJ_EN, settings.mode.first())
        assertFalse(retainedAction())
        assertFalse(invoked)

        val current = checkNotNull(fence.currentTokenOrNull())
        assertNotEquals(oldMode, current)
        assertTrue(fence.whileCurrent(current) { invoked = true })
        assertTrue(invoked)
        assertTrue(settings.isActivationTokenLive(activation))
        assertEquals(DictionaryMode.TJ_EN, settings.studyMode.first())
        assertTrue(deadline === memory.forRoute(activation, scope))
        assertTrue(deadline.observeUnattestedDueAt(dueAtMs, dueAtMs - 1))
    }

    @Test
    fun inFlightPrivateFirstWriteCannotCrossDictionaryModeRoundTrip() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setMode(DictionaryMode.TJ_EN)
        val profile = checkNotNull(settings.capturePrivatePreviewToken())
        val fence = settings.privatePreviewDictionaryModeActivation
        fun proof() = profile.copy(previewDictionaryModeToken = checkNotNull(fence.currentTokenOrNull()))
        val oldProof = proof()
        val key = Scope(profile.profileId, candidateId, revision).toLearningSlotKey()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var result: FirstResponseCommitResult? = null
        val staleWrite = launch(start = CoroutineStart.UNDISPATCHED) {
            result = settings.commitFirstResponse(oldProof, key, "Previous mode answer", initialAtMs) { persist ->
                entered.complete(Unit)
                release.await()
                persist()
            }
        }
        entered.await()
        settings.setMode(DictionaryMode.TJ_RU)
        assertEquals(
            FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.STALE_TOKEN),
            settings.commitFirstResponse(proof(), key, "Wrong current mode", initialAtMs),
        )
        settings.setMode(DictionaryMode.TJ_EN)
        release.complete(Unit)
        staleWrite.join()
        assertEquals(
            FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.STALE_TOKEN),
            result,
        )
        assertNull((settings.loadSlotStatus(key) as SlotLoadResult.Ready).slot.submission)
        assertTrue(settings.commitFirstResponse(proof(), key, "Fresh retry", initialAtMs) is FirstResponseCommitResult.Committed)
        assertTrue(settings.isActivationTokenLive(profile))
    }

    @Test
    fun d7_01_deduplicatedSchedulingFromPacket2SubmissionAndRejectionOfNonQualifying() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val profileA = settings.activeProfileId.first()
        val scopeA = Scope(profileA, candidateId, revision)
        val slotKeyA = scopeA.toLearningSlotKey()
        val tokenA = checkNotNull(settings.capturePrivatePreviewToken())

        // 1. No committed first attempt (or blank/non-qualifying) -> no D7 schedule created.
        val noSlotResult = settings.scheduleDelayedTransferFromSlot(
            token = tokenA,
            scope = scopeA,
            originalContextId = originalContextId,
            probe = probeFor(scopeA),
        )
        assertEquals(
            DelayedTransferScheduleResult.Rejected(
                DelayedTransferScheduleResult.RejectionReason.INVALID_EVIDENCE_OR_PROBE,
            ),
            noSlotResult,
        )
        assertEquals(DelayedTransferLoadResult.Absent, settings.loadDelayedTransferStatus(scopeA))

        // 2. Commit qualifying Packet 2 first response at 2027-03-10T12:00:00.000Z.
        val firstCommit = settings.commitFirstResponse(
            token = tokenA,
            key = slotKeyA,
            firstAttempt = "Could you please bring water for the walk?",
            nowMs = initialAtMs,
        )
        assertTrue(firstCommit is FirstResponseCommitResult.Committed)

        // 3. First D7 scheduling succeeds with dueAtEpochMs = initialAtMs + 604_800_000L.
        val scheduled = settings.scheduleDelayedTransferFromSlot(
            token = tokenA,
            scope = scopeA,
            originalContextId = originalContextId,
            probe = probeFor(scopeA),
            attemptId = "attempt-1",
        ) as DelayedTransferScheduleResult.Scheduled
        assertEquals(initialAtMs, scheduled.transfer.initialQualifyingAtMs)
        assertEquals(dueAtMs, scheduled.transfer.dueAtEpochMs)

        // 4. Repeat scheduling attempt (even with different attemptId / later timestamp) deduplicates
        // and retains the initial qualifying timestamp & dueAtEpochMs.
        val repeatFromSlot = settings.scheduleDelayedTransferFromSlot(
            token = tokenA,
            scope = scopeA,
            originalContextId = originalContextId,
            probe = probeFor(scopeA),
            attemptId = "attempt-2",
        )
        assertTrue(repeatFromSlot is DelayedTransferScheduleResult.AlreadyScheduled)
        val preserved = (repeatFromSlot as DelayedTransferScheduleResult.AlreadyScheduled).existing
        assertEquals("attempt-1", preserved.firstAttemptId)
        assertEquals(initialAtMs, preserved.initialQualifyingAtMs)
        assertEquals(dueAtMs, preserved.dueAtEpochMs)

        val repeatDirect = settings.scheduleDelayedTransfer(
            token = tokenA,
            first = VettedFirst(scopeA, "attempt-3", originalContextId, initialAtMs + 50_000L),
            probe = probeFor(scopeA),
        )
        assertTrue(repeatDirect is DelayedTransferScheduleResult.AlreadyScheduled)
        assertEquals(initialAtMs, (repeatDirect as DelayedTransferScheduleResult.AlreadyScheduled).existing.initialQualifyingAtMs)
        assertEquals(dueAtMs, repeatDirect.existing.dueAtEpochMs)
    }

    @Test
    fun d7_02_03_04_boundaryOverdueOfflineRestartClockRollbackAndWhitespaceRejection() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val profileA = settings.activeProfileId.first()
        val scopeA = Scope(profileA, candidateId, revision)
        val tokenA = checkNotNull(settings.capturePrivatePreviewToken())

        settings.commitFirstResponse(
            token = tokenA,
            key = scopeA.toLearningSlotKey(),
            firstAttempt = "Original first answer that must stay hidden",
            nowMs = initialAtMs,
        )

        // D7-02 step 1: 2027-03-17T11:59:59.999Z (due - 1 ms) -> hidden.
        val beforeDue = Instant.parse("2027-03-17T11:59:59.999Z").toEpochMilli()
        assertEquals(dueAtMs - 1, beforeDue)
        val coordinatorBefore = checkNotNull(
            PrivateDelayedTransfer.open(settings, candidateId, revision, originalContextId, probeFor(scopeA), beforeDue),
        )
        assertTrue(coordinatorBefore.state.value.isScheduled)
        assertTrue(coordinatorBefore.state.value.isHiddenNotDue)
        assertFalse(coordinatorBefore.state.value.isEligible)
        assertNull(coordinatorBefore.state.value.promptView)
        assertEquals(SubmitOutcome.NotDue, coordinatorBefore.submitTransfer(beforeDue, wasUnaided = true))

        // D7-02 step 2: 2027-03-17T12:00:00.000Z -> unseen prompt only, no penalty.
        coordinatorBefore.refreshClock(dueAtMs)
        val atDueState = coordinatorBefore.state.value
        assertTrue(atDueState.isEligible)
        assertEquals(unseenContextId, atDueState.promptView?.transferPromptId)
        assertNotEquals(originalContextId, atDueState.promptView?.transferPromptId)
        assertEquals(unseenPrompt, atDueState.promptView?.prompt)
        assertFalse(atDueState.promptView?.isOverdue ?: true)
        assertEquals(0, atDueState.promptView?.missedDayPenalty)

        // D7-02 step 3 & 4: +05:00 offset equivalence and +1 day overdue with zero penalty.
        val offsetDue = OffsetDateTime.parse("2027-03-17T17:00:00.000+05:00").toInstant().toEpochMilli()
        coordinatorBefore.refreshClock(offsetDue)
        assertEquals(unseenPrompt, coordinatorBefore.state.value.promptView?.prompt)
        assertFalse(coordinatorBefore.state.value.promptView?.isOverdue ?: true)

        val plusOneDay = Instant.parse("2027-03-18T12:00:00.000Z").toEpochMilli()
        coordinatorBefore.refreshClock(plusOneDay)
        assertEquals(unseenPrompt, coordinatorBefore.state.value.promptView?.prompt)
        assertTrue(coordinatorBefore.state.value.promptView?.isOverdue ?: false)
        assertEquals(0, coordinatorBefore.state.value.promptView?.missedDayPenalty)

        // D7-03: Offline restart with clock before due hides without changing dueAtEpochMs,
        // then recovering at due restores the same eligible attempt.
        val restarted = SettingsRepository(store)
        val restartedBeforeDue = checkNotNull(
            PrivateDelayedTransfer.open(restarted, candidateId, revision, originalContextId, probeFor(scopeA), beforeDue),
        )
        assertTrue(restartedBeforeDue.state.value.isHiddenNotDue)
        assertEquals(dueAtMs, restartedBeforeDue.state.value.dueAtEpochMs)
        assertNull(restartedBeforeDue.state.value.promptView)

        restartedBeforeDue.refreshClock(dueAtMs)
        assertTrue(restartedBeforeDue.state.value.isEligible)
        assertEquals(unseenPrompt, restartedBeforeDue.state.value.promptView?.prompt)

        // D7-04: Read before commit has no original answer/hint/model/feedback and rejects whitespace.
        restartedBeforeDue.editDraft(" \t\n\u0085\u00A0\u2003\u3000 ")
        assertFalse(restartedBeforeDue.state.value.canSubmit)
        assertEquals(SubmitOutcome.Rejected, restartedBeforeDue.submitTransfer(dueAtMs, wasUnaided = true))
        assertNull(restartedBeforeDue.state.value.committedEvidence)
        assertEquals(
            null,
            (restarted.loadDelayedTransferStatus(scopeA) as DelayedTransferLoadResult.Ready).transfer.committed(scopeA),
        )
    }

    @Test
    fun d7_05_profileRevisionIsolationABAFencingAndProfileDeletionCleanup() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val profileA = settings.activeProfileId.first()
        val profileB = checkNotNull(settings.addProfile("Beta", "🦉", "#1E6F9F", ProfileKind.ADULT))
        settings.switchProfile(profileA)

        val scopeA = Scope(profileA, candidateId, revision)
        val tokenA1 = checkNotNull(settings.capturePrivatePreviewToken())
        settings.commitFirstResponse(tokenA1, scopeA.toLearningSlotKey(), "Profile A answer", initialAtMs)
        val coordA = checkNotNull(
            PrivateDelayedTransfer.open(settings, candidateId, revision, originalContextId, probeFor(scopeA), dueAtMs),
        )
        assertTrue(coordA.state.value.isEligible)

        // Switch to profile B: no inherited D7 schedule or evidence from A.
        settings.switchProfile(profileB.id)
        val scopeB = Scope(profileB.id, candidateId, revision)
        assertEquals(DelayedTransferLoadResult.InactiveProfile, settings.loadDelayedTransferStatus(scopeA))
        assertEquals(DelayedTransferLoadResult.Absent, settings.loadDelayedTransferStatus(scopeB))
        val coordB = checkNotNull(
            PrivateDelayedTransfer.open(settings, candidateId, revision, originalContextId, probeFor(scopeB), dueAtMs),
        )
        assertFalse(coordB.state.value.isScheduled)
        assertFalse(coordB.state.value.isEligible)

        // Switch back to profile A (A -> B -> A): stale tokenA1 and coordA are rejected; fresh coordinator restores pending A.
        settings.switchProfile(profileA)
        assertFalse(settings.isActivationTokenLive(tokenA1))
        assertEquals(
            DelayedTransferCommitResult.Rejected(DelayedTransferCommitResult.RejectionReason.STALE_TOKEN),
            settings.commitDelayedTransfer(tokenA1, scopeA, "stale write", dueAtMs),
        )
        coordA.editDraft("stale session draft")
        assertEquals(SubmitOutcome.Stale, coordA.submitTransfer(dueAtMs, wasUnaided = true))

        // Different revision on profile A is isolated too.
        val otherRevScope = Scope(profileA, candidateId, "r2")
        assertEquals(DelayedTransferLoadResult.Absent, settings.loadDelayedTransferStatus(otherRevScope))

        // Returning to same (profileA, candidateId, revision) restores pending A cleanly.
        val restoredA = checkNotNull(
            PrivateDelayedTransfer.open(settings, candidateId, revision, originalContextId, probeFor(scopeA), dueAtMs),
        )
        assertTrue(restoredA.state.value.isEligible)
        assertEquals(dueAtMs, restoredA.state.value.dueAtEpochMs)

        // Schedule and commit for B, then delete B -> clears B's D7 records while preserving A's.
        settings.switchProfile(profileB.id)
        val tokenB = checkNotNull(settings.capturePrivatePreviewToken())
        settings.commitFirstResponse(tokenB, scopeB.toLearningSlotKey(), "Profile B answer", initialAtMs)
        settings.scheduleDelayedTransferFromSlot(tokenB, scopeB, originalContextId, probeFor(scopeB))
        val prefB = stringPreferencesKey(DelayedTransferCodec.name(scopeB))
        assertNotNull(store.data.first()[prefB])

        assertTrue(settings.deleteProfile(profileB.id))
        assertNull(store.data.first()[prefB])
        settings.switchProfile(profileA)
        assertTrue(settings.loadDelayedTransferStatus(scopeA) is DelayedTransferLoadResult.Ready)
    }

    @Test
    fun d7_06_singleImmutableCommitReplayProtectionGuidedSeparationAndZeroForbiddenSideEffects() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val profileA = settings.activeProfileId.first()
        val scopeA = Scope(profileA, candidateId, revision)
        val slotKeyA = scopeA.toLearningSlotKey()

        // Seed stats before D7 so we can verify zero XP/streak/mastery/FSRS/original mutations.
        settings.updateProfileStats(
            ProfileStatsSnapshot(
                profileId = profileA,
                currentStreakDays = 4,
                longestStreakDays = 7,
                totalXp = 120,
                masteredCount = 3,
            ),
        )
        val tokenA = checkNotNull(settings.capturePrivatePreviewToken())
        val originalFirstText = "Original LU-03 answer"
        settings.commitFirstResponse(tokenA, slotKeyA, originalFirstText, initialAtMs)

        val snapshotBeforeSchedule = store.data.first().asMap().toMap()
        val coordinator = checkNotNull(
            PrivateDelayedTransfer.open(settings, candidateId, revision, originalContextId, probeFor(scopeA), dueAtMs),
        )
        val d7PrefKey = stringPreferencesKey(DelayedTransferCodec.name(scopeA))
        val snapshotAfterSchedule = store.data.first().asMap().toMap()
        assertEquals(
            snapshotBeforeSchedule.keys + d7PrefKey,
            snapshotAfterSchedule.keys,
        )
        for ((k, v) in snapshotBeforeSchedule) {
            assertEquals("Forbidden mutation to key ${k.name} during schedule", v, snapshotAfterSchedule[k])
        }

        // Guided attempt cannot commit as independent evidence.
        assertEquals(
            DelayedTransferCommitResult.Rejected(DelayedTransferCommitResult.RejectionReason.GUIDED_NOT_INDEPENDENT),
            settings.commitDelayedTransfer(tokenA, scopeA, "guided response", dueAtMs, wasUnaided = false),
        )
        assertEquals(SubmitOutcome.GuidedNotIndependent, coordinator.submitTransfer(dueAtMs, wasUnaided = false))

        // Separate guided replay before commit keeps committedEvidence null.
        val guidedRes = coordinator.recordGuidedReplay(dueAtMs, "guided practice before transfer")
        assertTrue(guidedRes is DelayedTransferGuidedReplayResult.Recorded)
        assertNull(coordinator.state.value.committedEvidence)
        assertEquals(1, coordinator.state.value.guidedReplays.size)
        assertFalse(coordinator.state.value.guidedReplays.single().isIndependentEvidence)

        // Commit-before-reveal barrier: while write is in flight, committedEvidence stays null.
        val transferText = "  Could you bring green tea tomorrow because we have guests?  "
        coordinator.editDraft(transferText)
        val writeEntered = CompletableDeferred<Unit>()
        val releaseWrite = CompletableDeferred<Unit>()
        var firstOutcome: SubmitOutcome? = null
        val commitJob = launch(start = CoroutineStart.UNDISPATCHED) {
            firstOutcome = coordinator.submitTransfer(dueAtMs, wasUnaided = true) { persist ->
                writeEntered.complete(Unit)
                releaseWrite.await()
                persist()
            }
        }
        writeEntered.await()
        assertTrue(coordinator.state.value.submitting)
        assertNull(coordinator.state.value.committedEvidence)
        assertEquals(SubmitOutcome.DuplicateIgnored, coordinator.submitTransfer(dueAtMs + 1, wasUnaided = true))
        releaseWrite.complete(Unit)
        commitJob.join()

        assertTrue(firstOutcome is SubmitOutcome.Committed)
        val committed = (firstOutcome as SubmitOutcome.Committed)
        assertTrue(committed.executedSideEffects.isEmpty())
        assertEquals(transferText, committed.evidence.originalResponse)
        assertEquals(dueAtMs, committed.evidence.submittedAtMs)

        // Verify zero forbidden side effects: ONLY d7PrefKey changed compared to snapshotBeforeSchedule!
        val snapshotAfterCommit = store.data.first().asMap().toMap()
        assertEquals(snapshotBeforeSchedule.keys + d7PrefKey, snapshotAfterCommit.keys)
        for ((k, v) in snapshotBeforeSchedule) {
            assertEquals("Forbidden side effect on key ${k.name} during D7 commit", v, snapshotAfterCommit[k])
        }
        assertEquals(
            originalFirstText,
            (settings.loadSlotStatus(slotKeyA) as SlotLoadResult.Ready).slot.submission?.firstAttempt,
        )

        // Replay same and different responses -> original first delayed attempt unchanged.
        assertEquals(SubmitOutcome.AlreadyCommitted(committed.evidence), coordinator.submitTransfer(dueAtMs + 100, wasUnaided = true))
        val replayCommit = settings.commitDelayedTransfer(
            token = checkNotNull(settings.capturePrivatePreviewToken()),
            scope = scopeA,
            response = "replacement response",
            nowMs = dueAtMs + 200,
        )
        assertTrue(replayCommit is DelayedTransferCommitResult.AlreadyCommitted)
        assertEquals(transferText, (replayCommit as DelayedTransferCommitResult.AlreadyCommitted).existing.originalResponse)

        // Offline restart & clock rollback -> stays Completed, never reopens!
        val restarted = SettingsRepository(store)
        val reopenedEarly = checkNotNull(
            PrivateDelayedTransfer.open(restarted, candidateId, revision, originalContextId, probeFor(scopeA), dueAtMs - 10_000L),
        )
        assertTrue(reopenedEarly.state.value.isCompleted)
        assertFalse(reopenedEarly.state.value.isEligible)
        assertNull(reopenedEarly.state.value.promptView)
        assertTrue(reopenedEarly.state.value.availability is Availability.Completed)
        assertEquals(transferText, reopenedEarly.state.value.committedEvidence?.originalResponse)

        // Post-commit guided replay remains separate without altering committed evidence.
        val guidedAfter = reopenedEarly.recordGuidedReplay(dueAtMs + 500, "guided replay after commit")
        assertTrue(guidedAfter is DelayedTransferGuidedReplayResult.Recorded)
        assertEquals(transferText, reopenedEarly.state.value.committedEvidence?.originalResponse)
        assertEquals(2, reopenedEarly.state.value.guidedReplays.size)
    }

    @Test
    fun postWriteStaleRecheckFailedWriteAndCorruptRecordFailClosed() = runBlocking {
        // 1. Post-write A -> B -> A epoch rotation refuses reveal in stale session while preserving disk record.
        val store1 = InMemoryPreferences()
        val settings1 = SettingsRepository(store1)
        val profileA = settings1.activeProfileId.first()
        val profileB = checkNotNull(settings1.addProfile("Beta", "🦁", "#1E6F9F", ProfileKind.ADULT))
        settings1.switchProfile(profileA)
        val scopeA = Scope(profileA, candidateId, revision)
        val tokenA = checkNotNull(settings1.capturePrivatePreviewToken())
        settings1.commitFirstResponse(tokenA, scopeA.toLearningSlotKey(), "First answer", initialAtMs)

        val coord1 = checkNotNull(
            PrivateDelayedTransfer.open(settings1, candidateId, revision, originalContextId, probeFor(scopeA), dueAtMs),
        )
        coord1.editDraft("Delayed answer before rotation")
        val staleOutcome = coord1.submitTransfer(dueAtMs, wasUnaided = true) { persist ->
            persist()
            settings1.switchProfile(profileB.id)
            settings1.switchProfile(profileA)
        }
        assertEquals(SubmitOutcome.StaleAfterWrite, staleOutcome)
        assertTrue(coord1.state.value.rejectedStale)
        assertNull(coord1.state.value.committedEvidence)
        assertNull(coord1.state.value.promptView)

        val diskAfter = settings1.loadDelayedTransferStatus(scopeA) as DelayedTransferLoadResult.Ready
        assertEquals("Delayed answer before rotation", diskAfter.transfer.committed(scopeA)?.originalResponse)

        // 2. Failed/cancelled write keeps committedEvidence null and draft intact.
        val store2 = InMemoryPreferences()
        val settings2 = SettingsRepository(store2)
        val scope2 = Scope(settings2.activeProfileId.first(), candidateId, revision)
        val token2 = checkNotNull(settings2.capturePrivatePreviewToken())
        settings2.commitFirstResponse(token2, scope2.toLearningSlotKey(), "First answer", initialAtMs)
        val coord2 = checkNotNull(
            PrivateDelayedTransfer.open(settings2, candidateId, revision, originalContextId, probeFor(scope2), dueAtMs),
        )
        coord2.editDraft("Keep this draft")
        val failed = coord2.submitTransfer(dueAtMs, wasUnaided = true) { throw IOException("disk full") }
        assertTrue(failed is SubmitOutcome.Failed)
        assertTrue(coord2.state.value.saveFailed)
        assertEquals("Keep this draft", coord2.state.value.draft.text)
        assertNull(coord2.state.value.committedEvidence)

        val entered = CompletableDeferred<Unit>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            coord2.submitTransfer(dueAtMs, wasUnaided = true) {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        entered.await()
        job.cancel()
        job.join()
        assertFalse(coord2.state.value.submitting)
        assertNull(coord2.state.value.committedEvidence)

        val threwCancel = runCatching {
            coord2.submitTransfer(dueAtMs, wasUnaided = true) {
                throw CancellationException("aborted")
            }
        }.exceptionOrNull()
        assertTrue(threwCancel is CancellationException)
        assertNull(coord2.state.value.committedEvidence)

        // 3. Corrupt stored D7 payload fails closed without overwriting.
        val pref = stringPreferencesKey(DelayedTransferCodec.name(scope2))
        store2.edit { it[pref] = "corrupt-d7-payload" }
        val corruptCoord = checkNotNull(
            PrivateDelayedTransfer.open(settings2, candidateId, revision, originalContextId, probeFor(scope2), dueAtMs),
        )
        assertTrue(corruptCoord.state.value.corrupt)
        assertFalse(corruptCoord.state.value.canEdit)
        assertFalse(corruptCoord.state.value.isEligible)
        assertNull(corruptCoord.state.value.promptView)
        assertEquals("corrupt-d7-payload", store2.data.first()[pref])

        val intPref = intPreferencesKey(pref.name)
        store2.edit { it[intPref] = 7 }
        val wrongTypeCoord = checkNotNull(
            PrivateDelayedTransfer.open(settings2, candidateId, revision, originalContextId, probeFor(scope2), dueAtMs),
        )
        assertTrue(wrongTypeCoord.state.value.corrupt)
        assertFalse(wrongTypeCoord.state.value.isEligible)
    }
}
