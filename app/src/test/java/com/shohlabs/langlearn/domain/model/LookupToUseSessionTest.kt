package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AUTHORED / UNRUN (source-only worktree; Gradle execution prohibited in this wave).
 */
class LookupToUseSessionTest {

    private val lessonKey = LookupToUseLessonKey(
        direction = "tj_en",
        sense = "polite_request_1",
        lessonVersion = "v1",
        phraseId = "phrase_001",
    )

    private val approvedManifest = LookupToUseManifest(
        active = true,
        state = "approved",
        releaseAuthority = true,
        key = lessonKey,
        day7DelayDays = 7,
        day7PreAttemptHints = false,
        draftSha256 = "abc123def456",
    )

    private class FakeAttemptStore(
        var ackMode: AckMode = AckMode.CONFIRM,
    ) : LookupToUseAttemptStore {
        enum class AckMode { CONFIRM, REJECT, UNCONFIRMED }

        val stored = mutableListOf<LookupToUseAttemptRecord>()
        var persistCalls = 0

        override fun readRecords(
            ownerId: String,
            storeIncarnation: String,
            lessonKey: LookupToUseLessonKey,
        ): List<LookupToUseAttemptRecord> =
            stored.filter {
                it.ownerId == ownerId &&
                    it.storeIncarnation == storeIncarnation &&
                    it.lessonKey == lessonKey
            }

        override fun persistAttempt(record: LookupToUseAttemptRecord): LookupToUsePersistAck {
            persistCalls += 1
            return when (ackMode) {
                AckMode.CONFIRM -> {
                    stored += record
                    LookupToUsePersistAck.Confirmed(record)
                }
                AckMode.REJECT -> LookupToUsePersistAck.Rejected("store_rejected")
                AckMode.UNCONFIRMED -> LookupToUsePersistAck.Unconfirmed("ack_timeout")
            }
        }
    }

    private fun validReceipt(
        ownerId: String = "owner-a",
        incarnation: String = "inc-1",
        confirmed: Boolean = true,
        key: LookupToUseLessonKey = lessonKey,
    ) = LookupToUseSaveReceipt(
        ownerId = ownerId,
        storeIncarnation = incarnation,
        lessonKey = key,
        confirmed = confirmed,
        savedAtMs = 1_700_000_000_000L,
    )

    @Test
    fun editorialHoldRejectsInactivePrivateCandidateAndMissingAuthorityInProduction() {
        val inactive = approvedManifest.copy(active = false)
        assertTrue(LookupToUseLoader.admitForProduction(inactive) is LookupToUseAdmissionResult.Rejected)

        val privateCandidate = approvedManifest.copy(state = "private_candidate")
        assertTrue(LookupToUseLoader.admitForProduction(privateCandidate) is LookupToUseAdmissionResult.Rejected)

        val noAuthority = approvedManifest.copy(releaseAuthority = false)
        assertTrue(LookupToUseLoader.admitForProduction(noAuthority) is LookupToUseAdmissionResult.Rejected)

        val wrongDay7Delay = approvedManifest.copy(day7DelayDays = 3)
        assertTrue(LookupToUseLoader.admitForProduction(wrongDay7Delay) is LookupToUseAdmissionResult.Rejected)

        val hintsAllowed = approvedManifest.copy(day7PreAttemptHints = true)
        assertTrue(LookupToUseLoader.admitForProduction(hintsAllowed) is LookupToUseAdmissionResult.Rejected)

        val missingSha = approvedManifest.copy(draftSha256 = "  ")
        assertTrue(LookupToUseLoader.admitForProduction(missingSha) is LookupToUseAdmissionResult.Rejected)

        val admitted = LookupToUseLoader.admitForProduction(approvedManifest)
        assertTrue(admitted is LookupToUseAdmissionResult.Admitted)
        assertFalse((admitted as LookupToUseAdmissionResult.Admitted).lesson.isPreview)

        // Preview seam explicitly badges private candidates as preview.
        val preview = LookupToUseLoader.admitForPreview(privateCandidate.copy(active = false, releaseAuthority = false))
        assertTrue(preview.isPreview)
    }

    @Test
    fun saveAndLearnHandoffRejectsWrongOwnerUnconfirmedAndAbaReplacement() {
        val admitted = (LookupToUseLoader.admitForProduction(approvedManifest) as LookupToUseAdmissionResult.Admitted).lesson
        val store = FakeAttemptStore()

        val missing = LookupToUseSessionController(admitted, "owner-a", "inc-1", null, store)
        assertEquals(LookupToUsePhase.UNAVAILABLE, missing.state.phase)

        val unconfirmed = LookupToUseSessionController(admitted, "owner-a", "inc-1", validReceipt(confirmed = false), store)
        assertEquals(LookupToUsePhase.UNAVAILABLE, unconfirmed.state.phase)

        val wrongOwner = LookupToUseSessionController(admitted, "owner-b", "inc-1", validReceipt(ownerId = "owner-a"), store)
        assertEquals(LookupToUsePhase.UNAVAILABLE, wrongOwner.state.phase)

        val wrongIncarnation = LookupToUseSessionController(admitted, "owner-a", "inc-2", validReceipt(incarnation = "inc-1"), store)
        assertEquals(LookupToUsePhase.UNAVAILABLE, wrongIncarnation.state.phase)

        // Valid open for owner-a / inc-1, then A->B->A replacement yields owner-a / inc-3.
        val valid = LookupToUseSessionController(admitted, "owner-a", "inc-1", validReceipt(ownerId = "owner-a", incarnation = "inc-1"), store)
        assertEquals(LookupToUsePhase.READY, valid.state.phase)

        val afterAba = valid.revalidate(currentOwnerId = "owner-a", currentStoreIncarnation = "inc-3")
        assertEquals(LookupToUsePhase.UNAVAILABLE, afterAba.phase)
    }

    @Test
    fun startLaterAndSkipStateTransitionsWorkWithoutGrantingCredit() {
        val admitted = (LookupToUseLoader.admitForProduction(approvedManifest) as LookupToUseAdmissionResult.Admitted).lesson
        val store = FakeAttemptStore()
        val controller = LookupToUseSessionController(admitted, "owner-a", "inc-1", validReceipt(), store)

        assertEquals(LookupToUsePhase.READY, controller.state.phase)
        controller.dispatch(LookupToUseAction.LATER)
        assertEquals(LookupToUsePhase.DEFERRED, controller.state.phase)
        assertEquals(0, controller.state.guidedExposureCreditCount)

        controller.dispatch(LookupToUseAction.START)
        assertEquals(LookupToUsePhase.FIRST_ATTEMPT_ACTIVE, controller.state.phase)
        assertFalse(controller.state.visibleDuringFirstAttempt)
        assertFalse(controller.state.showModelAnswer)

        controller.dispatch(LookupToUseAction.SKIP)
        assertEquals(LookupToUsePhase.SKIPPED, controller.state.phase)
        assertEquals(0, controller.state.guidedExposureCreditCount)
        assertEquals(0, controller.state.day7TransferCreditCount)
        assertEquals(0, store.persistCalls)
    }

    @Test
    fun immutableFirstAttemptPersistsOnceAndRejectsUnconfirmedOrRepeatedCredit() {
        val admitted = (LookupToUseLoader.admitForProduction(approvedManifest) as LookupToUseAdmissionResult.Admitted).lesson
        val store = FakeAttemptStore(ackMode = FakeAttemptStore.AckMode.UNCONFIRMED)
        val t0 = 1_700_000_010_000L
        val controller = LookupToUseSessionController(
            admittedLesson = admitted,
            ownerId = "owner-a",
            storeIncarnation = "inc-1",
            saveReceipt = validReceipt(),
            attemptStore = store,
            modelAnswer = "May I have some tea, please?",
            acceptedVariants = listOf("Can I have tea please"),
            nowMs = { t0 },
        )

        controller.dispatch(LookupToUseAction.START)
        // Unconfirmed ACK must NOT grant credit, record attempt, or reveal model answer.
        controller.dispatch(LookupToUseAction.SUBMIT_FIRST_ATTEMPT, "May I have some tea, please?", timestampMs = t0)
        assertEquals(LookupToUsePhase.FIRST_ATTEMPT_ACTIVE, controller.state.phase)
        assertNull(controller.state.firstAttempt)
        assertFalse(controller.state.showModelAnswer)
        assertEquals(0, controller.state.guidedExposureCreditCount)
        assertNotNull(controller.state.lastPersistError)

        // Rejected ACK also grants zero credit.
        store.ackMode = FakeAttemptStore.AckMode.REJECT
        controller.dispatch(LookupToUseAction.SUBMIT_FIRST_ATTEMPT, "May I have some tea, please?", timestampMs = t0 + 100L)
        assertEquals(0, controller.state.guidedExposureCreditCount)
        assertNull(controller.state.firstAttempt)

        // Confirmed ACK persists immutable first attempt exactly once.
        store.ackMode = FakeAttemptStore.AckMode.CONFIRM
        val firstTs = t0 + 200L
        controller.dispatch(LookupToUseAction.SUBMIT_FIRST_ATTEMPT, "May I have some tea, please?", timestampMs = firstTs)
        assertEquals(LookupToUsePhase.FIRST_ATTEMPT_RECORDED, controller.state.phase)
        assertEquals(1, controller.state.guidedExposureCreditCount)
        assertEquals(0, controller.state.day7TransferCreditCount)
        assertTrue(controller.state.showModelAnswer)
        val persistCallsAfterFirst = store.persistCalls

        // Repeated submit never overwrites or duplicates credit.
        controller.dispatch(LookupToUseAction.SUBMIT_FIRST_ATTEMPT, "Different answer", timestampMs = firstTs + 5_000L)
        assertEquals(persistCallsAfterFirst, store.persistCalls)
        assertEquals("May I have some tea, please?", controller.state.firstAttempt?.responseText)
        assertEquals(firstTs, controller.state.firstAttempt?.submittedAtMs)
        assertEquals(1, controller.state.guidedExposureCreditCount)

        // Simulated restart restores immutable first attempt without duplicating credit.
        val restarted = LookupToUseSessionController(
            admittedLesson = admitted,
            ownerId = "owner-a",
            storeIncarnation = "inc-1",
            saveReceipt = validReceipt(),
            attemptStore = store,
            modelAnswer = "May I have some tea, please?",
            nowMs = { firstTs + 10_000L },
        )
        assertEquals(LookupToUsePhase.FIRST_ATTEMPT_RECORDED, restarted.state.phase)
        assertEquals(1, restarted.state.guidedExposureCreditCount)
        assertEquals(firstTs, restarted.state.firstAttempt?.submittedAtMs)
    }

    @Test
    fun modelHiddenDuringFirstAttemptAndAcceptedVariantsGiveConciseFeedback() {
        val admitted = (LookupToUseLoader.admitForProduction(approvedManifest) as LookupToUseAdmissionResult.Admitted).lesson
        val store = FakeAttemptStore()
        val controller = LookupToUseSessionController(
            admittedLesson = admitted,
            ownerId = "owner-a",
            storeIncarnation = "inc-1",
            saveReceipt = validReceipt(),
            attemptStore = store,
            modelAnswer = "Could I get the bill, please?",
            validAlternativeEn = listOf("May I have the check, please?"),
            acceptedVariants = listOf("The bill please"),
        )

        controller.dispatch(LookupToUseAction.START)
        assertFalse(controller.state.visibleDuringFirstAttempt)
        assertFalse(controller.state.showModelAnswer)

        val exactFb = controller.evaluateResponse("could i get the bill please!")
        assertEquals(LookupToUseFeedbackKind.EXACT_MATCH, exactFb.kind)
        assertTrue(exactFb.isAccepted)

        val altFb = controller.evaluateResponse("May I have the check, please?")
        assertEquals(LookupToUseFeedbackKind.VALID_ALTERNATIVE_EN, altFb.kind)
        assertTrue(altFb.isAccepted)

        val politeOpenFb = controller.evaluateResponse("Could you bring water please")
        assertEquals(LookupToUseFeedbackKind.VALID_ALTERNATIVE_EN, politeOpenFb.kind)
        assertTrue(politeOpenFb.isAccepted)

        val variantFb = controller.evaluateResponse("the bill, please.")
        assertEquals(LookupToUseFeedbackKind.ACCEPTED_VARIANT, variantFb.kind)
        assertTrue(variantFb.isAccepted)

        val retryFb = controller.evaluateResponse("bill")
        assertEquals(LookupToUseFeedbackKind.RETRY_SUGGESTED, retryFb.kind)
        assertFalse(retryFb.isAccepted)
    }

    @Test
    fun day7UnaidedTransferSchedulesAtExactPlus7DaysWithNoHintsAndDistinctCredit() {
        val admitted = (LookupToUseLoader.admitForProduction(approvedManifest) as LookupToUseAdmissionResult.Admitted).lesson
        val store = FakeAttemptStore()
        val firstTs = 1_700_000_000_000L
        val exactDay7Ms = firstTs + 7L * 86_400_000L

        val controller = LookupToUseSessionController(
            admittedLesson = admitted,
            ownerId = "owner-a",
            storeIncarnation = "inc-1",
            saveReceipt = validReceipt(),
            attemptStore = store,
            modelAnswer = "May I have some tea, please?",
            nowMs = { firstTs },
        )

        controller.dispatch(LookupToUseAction.START)
        controller.dispatch(
            LookupToUseAction.SUBMIT_FIRST_ATTEMPT,
            "May I have some tea, please?",
            hintsShownBeforeAttempt = true,
            timestampMs = firstTs,
        )
        val schedule = requireNotNull(controller.state.day7Schedule)
        assertEquals(exactDay7Ms, schedule.dueAtMs)
        assertFalse(schedule.preAttemptHints)
        assertEquals(1, controller.state.guidedExposureCreditCount)
        assertEquals(0, controller.state.day7TransferCreditCount)

        // Before Day 7 is due, Day 7 transfer cannot open or record.
        controller.openDay7IfDue(exactDay7Ms - 1L)
        assertEquals(LookupToUsePhase.FIRST_ATTEMPT_RECORDED, controller.state.phase)
        controller.dispatch(LookupToUseAction.SUBMIT_DAY7_TRANSFER, "May I have some tea, please?", timestampMs = exactDay7Ms - 1L)
        assertEquals(0, controller.state.day7TransferCreditCount)

        // At exact +7 days, Day 7 unaided transfer opens with NO pre-attempt hints.
        controller.openDay7IfDue(exactDay7Ms)
        assertEquals(LookupToUsePhase.DAY7_TRANSFER_ACTIVE, controller.state.phase)
        assertFalse(controller.state.preAttemptHintsAllowed)
        assertFalse(controller.state.showModelAnswer)
        assertFalse(controller.state.visibleDuringFirstAttempt)

        controller.dispatch(LookupToUseAction.SUBMIT_DAY7_TRANSFER, "Could I have some tea please?", timestampMs = exactDay7Ms)
        assertEquals(LookupToUsePhase.COMPLETED, controller.state.phase)
        assertEquals(1, controller.state.guidedExposureCreditCount)
        assertEquals(1, controller.state.day7TransferCreditCount)
        assertTrue(controller.state.day7Attempt?.isDay7Transfer == true)
        assertFalse(controller.state.day7Attempt?.hintsShownBeforeAttempt == true)
        assertFalse(controller.state.firstAttempt?.isDay7Transfer == true)
        assertTrue(controller.state.firstAttempt?.hintsShownBeforeAttempt == true)
    }
}
