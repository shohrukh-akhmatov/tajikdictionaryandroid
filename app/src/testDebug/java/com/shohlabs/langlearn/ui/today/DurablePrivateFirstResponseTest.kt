package com.shohlabs.langlearn.ui.today

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shohlabs.langlearn.data.settings.FirstResponseCommitResult
import com.shohlabs.langlearn.data.settings.InMemoryPreferences
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.SlotLoadResult
import com.shohlabs.langlearn.data.settings.TodayLearningSlotCodec
import com.shohlabs.langlearn.data.today.CandidateSelfReview
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LearningSlotKey
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.ui.today.DurablePrivateFirstResponse.SubmitOutcome
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DurablePrivateFirstResponseTest {
    private val candidateId = "zt07.en.a2.request.v1"
    private val revision = "rev-1"
    private val selfReview = CandidateSelfReview(
        example = "Could you please bring some water for our walk?",
        exampleFeedbackTg = "Дар ин намуна дархости муаддабона ва сабаби он оварда шудааст.",
    )

    @Test
    fun markerMatcherRecognizesOnlyTheVettedOmissionAndBoundedWorkTemplate() {
        val example = "I'd like leave early on Tuesday because I have a class."
        val work = "I'd like leave work early on Tuesday because I have a class."
        assertTrue(isPrivateA2MarkerOmission(example))
        assertTrue(isPrivateA2MarkerOmission(work))
        assertTrue(isPrivateA2MarkerOmission(
            "\tI’D LIKE  LEAVE WORK EARLY ON TUESDAY BECAUSE I HAVE AN\u00A0APPOINTMENT. ",
        ))
        assertTrue(isPrivateA2MarkerOmission(
            "I'd like leave work early on Tuesday because I have a ${"a".repeat(32)}.",
        ))
        for (uncertain in listOf(
            work.replace("like leave", "like to leave"),
            "May I leave work early on Tuesday? I have a class.",
            "I would like leave work early on Tuesday because I have a class.",
            "I'd like leave early on Tuesday because I have an appointment.",
            "I'd like leave work early on Tuesday because I have a music class.",
            "\"$work\"",
            "$work I can finish tomorrow.",
            work.dropLast(1),
            work.replace("work early", "work\nearly"),
            "$work\r",
            "$work\u2028",
            work.replace("a class", "an \u212Aite"),
            work.replace("a class", "a ${"a".repeat(33)}"),
        )) assertFalse(uncertain, isPrivateA2MarkerOmission(uncertain))
    }

    @Test
    fun markerNoteRequiresAcknowledgedOrRestoredFirstResponseAndExplicitReview() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        settings.setMode(DictionaryMode.TJ_EN)
        val digest = "b51feffc2911eb4e9e7eb2d67995bc6f352e380f975687321c04a5f6dc18e476"
        val answer = "I'd like leave work early on Tuesday because I have an appointment."
        val note = "Пас аз “I’d like” калимаи “to”-ро илова кунед: “I’d like to leave”."

        suspend fun open(repo: SettingsRepository): DurablePrivateFirstResponse {
            val profile = checkNotNull(repo.capturePrivatePreviewToken())
            val mode = checkNotNull(repo.privatePreviewDictionaryModeActivation.currentTokenOrNull())
            return checkNotNull(DurablePrivateFirstResponse.open(
                repo, candidateId, digest, profile.copy(previewDictionaryModeToken = mode),
            ))
        }
        val session = open(settings)
        session.editDraft(answer)
        assertFalse(session.requestReview(selfReview))
        assertNull(session.visibleTargetMarkerNote(candidateId, digest, selfReview))
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val submit = launch(start = CoroutineStart.UNDISPATCHED) {
            assertEquals(SubmitOutcome.Committed(answer), session.submitFirstResponse(1_000L) { persist ->
                entered.complete(Unit)
                release.await()
                persist()
            })
        }
        entered.await()
        try {
            assertFalse(session.requestReview(selfReview))
            assertNull(session.visibleTargetMarkerNote(candidateId, digest, selfReview))
        } finally {
            release.complete(Unit)
        }
        submit.join()
        val stored = settings.loadSlot(session.slotKey)
        assertNull(stored.score)
        assertNull(session.visibleTargetMarkerNote(candidateId, digest, selfReview))
        assertTrue(session.requestReview(selfReview))
        assertEquals(note, session.visibleTargetMarkerNote(candidateId, digest, selfReview))
        assertNull(session.visibleTargetMarkerNote(candidateId, "a".repeat(64), selfReview))
        assertEquals(stored, settings.loadSlot(session.slotKey))

        val restarted = SettingsRepository(store)
        val restored = open(restarted)
        assertEquals(answer, restored.state.value.response.submitted)
        assertNull(restored.visibleTargetMarkerNote(candidateId, digest, selfReview))
        assertTrue(restored.requestReview(selfReview))
        assertEquals(note, restored.visibleTargetMarkerNote(candidateId, digest, selfReview))
        assertEquals(stored, restarted.loadSlot(restored.slotKey))
        restarted.setMode(DictionaryMode.TJ_RU)
        assertNull(restored.visibleTargetMarkerNote(candidateId, digest, selfReview))
    }

    @Test
    fun restartDurabilityRestoresImmutableFirstAttemptAndExplicitReviewAcrossProfiles() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val profileA = settings.activeProfileId.first()
        val exactLimitAnswer = "😀".repeat(1000) // 2000 UTF-16 code units

        val session1 = checkNotNull(DurablePrivateFirstResponse.open(settings, candidateId, revision))
        assertTrue(session1.state.value.canEdit)
        assertFalse(session1.state.value.canRequestReview)
        assertNull(session1.state.value.visibleReview(selfReview))

        session1.editDraft(exactLimitAnswer)
        assertTrue(session1.state.value.canSubmit)
        val outcome = session1.submitFirstResponse(nowMs = 1_000L)
        assertEquals(SubmitOutcome.Committed(exactLimitAnswer), outcome)
        assertEquals(exactLimitAnswer, session1.state.value.response.submitted)
        assertTrue(session1.state.value.canRequestReview)
        // Model answer + Tajik note remain hidden until explicit Review request.
        assertNull(session1.state.value.visibleReview(selfReview))
        assertTrue(session1.requestReview(selfReview))
        assertEquals(selfReview, session1.state.value.visibleReview(selfReview))

        // Restart: new SettingsRepository backed by the same Preferences store.
        val restarted = SettingsRepository(store)
        val restoredSession = checkNotNull(DurablePrivateFirstResponse.open(restarted, candidateId, revision))
        assertFalse(restoredSession.state.value.canEdit)
        assertFalse(restoredSession.state.value.canSubmit)
        assertEquals(exactLimitAnswer, restoredSession.state.value.response.submitted)
        assertTrue(restoredSession.state.value.canRequestReview)
        assertNull(restoredSession.state.value.visibleReview(selfReview))
        assertTrue(restoredSession.requestReview(selfReview))
        assertEquals(selfReview, restoredSession.state.value.visibleReview(selfReview))

        // Retry on restarted session cannot overwrite or grant fresh success.
        val retryOutcome = restarted.commitFirstResponse(
            token = checkNotNull(restarted.capturePrivatePreviewToken()),
            key = LearningSlotKey.forCandidate(profileA, candidateId, revision),
            firstAttempt = "replacement",
            nowMs = 2_000L,
        )
        assertTrue(retryOutcome is FirstResponseCommitResult.AlreadyCommitted)
        assertEquals(
            exactLimitAnswer,
            (retryOutcome as FirstResponseCommitResult.AlreadyCommitted).existing.firstAttempt,
        )

        // Different profile B is isolated.
        val profileB = checkNotNull(restarted.addProfile("Beta", "🦉", "#1E6F9F", ProfileKind.ADULT))
        val sessionB = checkNotNull(DurablePrivateFirstResponse.open(restarted, candidateId, revision))
        assertNull(sessionB.state.value.response.submitted)
        assertTrue(sessionB.state.value.canEdit)
        assertFalse(sessionB.state.value.canRequestReview)

        // Different revision for profile A is also isolated.
        restarted.switchProfile(profileA)
        val sessionOtherRev = checkNotNull(DurablePrivateFirstResponse.open(restarted, candidateId, "rev-2"))
        assertNull(sessionOtherRev.state.value.response.submitted)
    }

    @Test
    fun commitBeforeRevealKeepsReviewLockedUntilWriteAndRecheckComplete() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val session = checkNotNull(DurablePrivateFirstResponse.open(settings, candidateId, revision))
        session.editDraft("Could you bring water?")

        val writeEntered = CompletableDeferred<Unit>()
        val releaseWrite = CompletableDeferred<Unit>()
        val submitJob = launch(start = CoroutineStart.UNDISPATCHED) {
            session.submitFirstResponse(nowMs = 1_000L) { persist ->
                writeEntered.complete(Unit)
                releaseWrite.await()
                persist()
            }
        }
        writeEntered.await()
        // While durable commit is in flight, Review must remain locked.
        assertTrue(session.state.value.submitting)
        assertNull(session.state.value.response.submitted)
        assertFalse(session.state.value.canRequestReview)
        assertFalse(session.requestReview(selfReview))
        assertNull(session.state.value.visibleReview(selfReview))

        releaseWrite.complete(Unit)
        submitJob.join()

        assertFalse(session.state.value.submitting)
        assertEquals("Could you bring water?", session.state.value.response.submitted)
        assertTrue(session.state.value.canRequestReview)
        assertNull(session.state.value.visibleReview(selfReview))
    }

    @Test
    fun postWriteEpochRotationRefusesSuccessPreservesDiskRecordAndDeniesFreshSuccessOnRetry() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val profileA = settings.activeProfileId.first()
        val profileB = checkNotNull(settings.addProfile("Beta", "🦁", "#1E6F9F", ProfileKind.ADULT))
        settings.switchProfile(profileA)

        val session = checkNotNull(DurablePrivateFirstResponse.open(settings, candidateId, revision))
        val originalText = "Unaided answer before rotation"
        session.editDraft(originalText)

        // Persist durably, then rotate epoch A -> B -> A before post-write recheck runs.
        val outcome = session.submitFirstResponse(nowMs = 1_000L) { persist ->
            persist()
            settings.switchProfile(profileB.id)
            settings.switchProfile(profileA)
        }

        // Must refuse success and keep Review/model/feedback locked in this stale session.
        assertEquals(SubmitOutcome.StaleAfterWrite, outcome)
        assertTrue(session.state.value.rejectedStale)
        assertNull(session.state.value.response.submitted)
        assertFalse(session.state.value.canRequestReview)
        assertFalse(session.requestReview(selfReview))
        assertNull(session.state.value.visibleReview(selfReview))

        // Retrying on the stale session fails and never overwrites.
        assertEquals(SubmitOutcome.Rejected, session.submitFirstResponse(nowMs = 2_000L))
        assertFalse(session.state.value.canRequestReview)

        // The committed record IS preserved on disk for profile A.
        val slotKey = LearningSlotKey.forCandidate(profileA, candidateId, revision)
        val diskStatus = settings.loadSlotStatus(slotKey) as SlotLoadResult.Ready
        assertEquals(originalText, diskStatus.slot.submission?.firstAttempt)

        // Retrying commit on a fresh live token sees the existing record, grants NO fresh success, and never overwrites.
        val freshToken = checkNotNull(settings.capturePrivatePreviewToken())
        val retryCommit = settings.commitFirstResponse(
            token = freshToken,
            key = slotKey,
            firstAttempt = "Attempted overwrite after rotation",
            nowMs = 3_000L,
        )
        assertTrue(retryCommit is FirstResponseCommitResult.AlreadyCommitted)
        assertEquals(
            originalText,
            (retryCommit as FirstResponseCommitResult.AlreadyCommitted).existing.firstAttempt,
        )
        val afterRetryDisk = settings.loadSlotStatus(slotKey) as SlotLoadResult.Ready
        assertEquals(originalText, afterRetryDisk.slot.submission?.firstAttempt)
    }

    @Test
    fun postWriteInPlaceEligibilityChangeAndRestoreBothFailPostWriteRecheck() = runBlocking {
        // 1. In-place eligibility change ADULT -> CHILD mid-write
        val store1 = InMemoryPreferences()
        val settings1 = SettingsRepository(store1)
        val profileA = settings1.activeProfileId.first()
        val session1 = checkNotNull(DurablePrivateFirstResponse.open(settings1, candidateId, revision))
        session1.editDraft("Answer before child downgrade")
        val outcome1 = session1.submitFirstResponse(nowMs = 100L) { persist ->
            persist()
            settings1.updateProfile(profileA, "Child", "🐣", "#087653", ProfileKind.CHILD)
        }
        assertEquals(SubmitOutcome.StaleAfterWrite, outcome1)
        assertFalse(session1.state.value.canRequestReview)
        assertNull(session1.state.value.visibleReview(selfReview))
        // Child profile cannot capture a private preview token.
        assertNull(settings1.capturePrivatePreviewToken())
        assertNull(DurablePrivateFirstResponse.open(settings1, candidateId, revision))

        // 2. Restore via upsertImportedProfile mid-write
        val store2 = InMemoryPreferences()
        val settings2 = SettingsRepository(store2)
        val session2 = checkNotNull(DurablePrivateFirstResponse.open(settings2, candidateId, revision))
        session2.editDraft("Answer before restore")
        val outcome2 = session2.submitFirstResponse(nowMs = 200L) { persist ->
            persist()
            settings2.upsertImportedProfile(
                incoming = LearnerProfile.defaultProfile(),
                settingsBackup = FavoritesBackup.ProfileSettingsBackup(),
                makeActive = true,
            )
        }
        assertEquals(SubmitOutcome.StaleAfterWrite, outcome2)
        assertFalse(session2.state.value.canRequestReview)
        assertNull(session2.state.value.visibleReview(selfReview))
    }

    @Test
    fun failedAndCancelledWritesKeepReviewLocked() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val session = checkNotNull(DurablePrivateFirstResponse.open(settings, candidateId, revision))
        session.editDraft("Draft text")

        // 1. Failed write (IOException)
        val failed = session.submitFirstResponse(nowMs = 1_000L) {
            throw IOException("disk full")
        }
        assertTrue(failed is SubmitOutcome.Failed)
        assertTrue(session.state.value.saveFailed)
        assertEquals("Draft text", session.state.value.draft.text)
        assertNull(session.state.value.response.submitted)
        assertFalse(session.state.value.canRequestReview)
        assertNull(session.state.value.visibleReview(selfReview))
        val slotKey = LearningSlotKey.forCandidate(settings.activeProfileId.first(), candidateId, revision)
        assertNull((settings.loadSlotStatus(slotKey) as SlotLoadResult.Ready).slot.submission)

        // 2. Cancelled write while in flight
        val entered = CompletableDeferred<Unit>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            session.submitFirstResponse(nowMs = 2_000L) {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        entered.await()
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(session.state.value.submitting)
        assertNull(session.state.value.response.submitted)
        assertFalse(session.state.value.canRequestReview)
        assertNull(session.state.value.visibleReview(selfReview))

        // 3. Explicit CancellationException thrown by persistence hook
        val threwCancel = runCatching {
            session.submitFirstResponse(nowMs = 3_000L) {
                throw CancellationException("aborted")
            }
        }.exceptionOrNull()
        assertTrue(threwCancel is CancellationException)
        assertFalse(session.state.value.canRequestReview)

        // 4. Subsequent normal retry succeeds cleanly
        assertEquals(SubmitOutcome.Committed("Draft text"), session.submitFirstResponse(nowMs = 4_000L))
        assertTrue(session.state.value.canRequestReview)
    }

    @Test
    fun corruptStoredPayloadFailsClosedWithoutRevealingFeedbackOrOverwriting() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val profileId = settings.activeProfileId.first()
        val slotKey = LearningSlotKey.forCandidate(profileId, candidateId, revision)
        val pref = stringPreferencesKey(TodayLearningSlotCodec.name(slotKey))

        val corruptPayloads = listOf(
            "{\"firstAttempt\":\"corrupt json\"",
            "not-a-valid-slot",
            TodayLearningSlotCodec.encode(
                com.shohlabs.langlearn.domain.model.TodayLearningSlot(slotKey.copy(profileId = "other")),
            ),
        )
        for (raw in corruptPayloads) {
            store.edit { it[pref] = raw }
            val session = checkNotNull(DurablePrivateFirstResponse.open(settings, candidateId, revision))
            assertTrue(session.state.value.corrupt)
            assertFalse(session.state.value.canEdit)
            assertFalse(session.state.value.canSubmit)
            assertFalse(session.state.value.canRequestReview)
            assertFalse(session.requestReview(selfReview))
            assertNull(session.state.value.visibleReview(selfReview))
            assertEquals(SubmitOutcome.Rejected, session.submitFirstResponse(nowMs = 1_000L))
            // Corrupt payload remains untouched on disk.
            assertEquals(raw, store.data.first()[pref])

            val directCommit = settings.commitFirstResponse(
                token = checkNotNull(settings.capturePrivatePreviewToken()),
                key = slotKey,
                firstAttempt = "new attempt",
                nowMs = 1_000L,
            )
            assertEquals(FirstResponseCommitResult.CorruptPayload, directCommit)
            assertEquals(raw, store.data.first()[pref])
        }

        // Wrong preference type also fails closed.
        val intPref = intPreferencesKey(pref.name)
        store.edit { it[intPref] = 99 }
        val wrongTypeSession = checkNotNull(DurablePrivateFirstResponse.open(settings, candidateId, revision))
        assertTrue(wrongTypeSession.state.value.corrupt)
        assertFalse(wrongTypeSession.state.value.canRequestReview)
        assertNull(wrongTypeSession.state.value.visibleReview(selfReview))
    }

    @Test
    fun duplicateCallbacksAndStaleABATokensAreRejectedWithoutOverwrite() = runBlocking {
        val store = InMemoryPreferences()
        val settings = SettingsRepository(store)
        val profileA = settings.activeProfileId.first()
        val profileB = checkNotNull(settings.addProfile("Beta", "🦉", "#1E6F9F", ProfileKind.ADULT))
        settings.switchProfile(profileA)

        // 1. Pre-write A -> B -> A stale token rejection
        val staleTokenFromA = checkNotNull(settings.capturePrivatePreviewToken())
        settings.switchProfile(profileB.id)
        settings.switchProfile(profileA)
        assertFalse(settings.isActivationTokenLive(staleTokenFromA))
        val staleAttempt = settings.commitFirstResponse(
            token = staleTokenFromA,
            key = LearningSlotKey.forCandidate(profileA, candidateId, revision),
            firstAttempt = "stale callback",
            nowMs = 1_000L,
        )
        assertEquals(
            FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.STALE_TOKEN),
            staleAttempt,
        )

        // 2. Concurrent duplicate callback while commit is in flight
        val session = checkNotNull(DurablePrivateFirstResponse.open(settings, candidateId, revision))
        session.editDraft("First valid answer")
        val entered = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        var secondOutcome: SubmitOutcome? = null

        val firstJob = launch(start = CoroutineStart.UNDISPATCHED) {
            val res = session.submitFirstResponse(nowMs = 2_000L) { persist ->
                entered.complete(Unit)
                proceed.await()
                persist()
            }
            assertEquals(SubmitOutcome.Committed("First valid answer"), res)
        }
        entered.await()
        secondOutcome = session.submitFirstResponse(nowMs = 2_100L)
        assertEquals(SubmitOutcome.DuplicateIgnored, secondOutcome)
        proceed.complete(Unit)
        firstJob.join()

        // 3. Duplicate callback after commit returns AlreadyCommitted and preserves original
        assertEquals(
            SubmitOutcome.AlreadyCommitted("First valid answer"),
            session.submitFirstResponse(nowMs = 3_000L),
        )

        // 4. Cross-store token is rejected
        val otherSettings = SettingsRepository(InMemoryPreferences())
        assertFalse(otherSettings.isActivationTokenLive(checkNotNull(settings.capturePrivatePreviewToken())))

        // 5. Blank and over-limit (2001 UTF-16 units) rejected
        val freshSession = checkNotNull(DurablePrivateFirstResponse.open(otherSettings, candidateId, revision))
        val tokenOther = checkNotNull(otherSettings.capturePrivatePreviewToken())
        val otherKey = LearningSlotKey.forCandidate(otherSettings.activeProfileId.first(), candidateId, revision)
        assertEquals(
            FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.INVALID_RESPONSE),
            otherSettings.commitFirstResponse(tokenOther, otherKey, "  \n ", 100L),
        )
        assertEquals(
            FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.INVALID_RESPONSE),
            otherSettings.commitFirstResponse(tokenOther, otherKey, "a".repeat(2001), 100L),
        )
        assertNotNull(freshSession)
    }
}
