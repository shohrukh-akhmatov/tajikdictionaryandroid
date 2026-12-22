package com.shohlabs.langlearn.domain.model

/**
 * Host-testable seven-day delayed transfer domain model (`LU-04`), separate from original
 * learning evidence and reward/FSRS state. Callers must supply vetted qualifying evidence
 * (never an ephemeral Debug answer) and persist transitions atomically.
 */
internal class DelayedTransfer private constructor(
    private val first: VettedFirst,
    private val probe: VettedProbe,
    private val dueAtMs: Long,
    private val result: Evidence?,
    private val guidedReplayLog: List<GuidedReplay> = emptyList(),
) {
    /** Profile-, candidate-, and revision-isolated key for a single delayed transfer track. */
    data class Scope(val profileId: String, val requestId: String, val revision: String) {
        internal fun valid(): Boolean =
            profileId.hasTransferText() && requestId.hasTransferText() && revision.hasTransferText()

        internal fun toLearningSlotKey(): LearningSlotKey {
            require(valid())
            return LearningSlotKey.forCandidate(profileId, requestId, revision)
        }
    }

    /** Vetted qualifying first-attempt evidence that anchored the 7-day transfer timer. */
    data class VettedFirst(
        val scope: Scope,
        val attemptId: String,
        val originalContextId: String,
        val submittedAtMs: Long,
    ) {
        companion object {
            /**
             * Builds [VettedFirst] from a durable [TodayLearningSlot.Submission] only when the
             * response is qualifying (non-blank Unicode transfer text within UTF-16 bounds and a
             * positive timestamp that will not overflow the 7-day deadline).
             */
            fun fromSubmission(
                scope: Scope,
                submission: TodayLearningSlot.Submission,
                originalContextId: String,
                attemptId: String = defaultAttemptId(scope, submission),
                maxUtf16Units: Int = MAX_RESPONSE_UTF16_UNITS,
            ): VettedFirst? {
                if (!scope.valid() || !originalContextId.hasTransferText() || !attemptId.hasTransferText()) {
                    return null
                }
                if (!submission.firstAttempt.hasTransferText() || submission.firstAttempt.length > maxUtf16Units) {
                    return null
                }
                if (submission.submittedAt <= 0L || submission.submittedAt > Long.MAX_VALUE - SEVEN_DAYS_MS) {
                    return null
                }
                return VettedFirst(
                    scope = scope,
                    attemptId = attemptId,
                    originalContextId = originalContextId,
                    submittedAtMs = submission.submittedAt,
                )
            }

            fun defaultAttemptId(scope: Scope, submission: TodayLearningSlot.Submission): String =
                "${scope.requestId}:${scope.revision}:${submission.submittedAt}"
        }
    }

    /** Vetted unseen transfer probe sharing the target skill in a distinct context without hints. */
    data class VettedProbe(
        val scope: Scope,
        val unseenContextId: String,
        val prompt: String,
        val sameSkillAndUnseenReviewed: Boolean,
    )

    /**
     * Minimal transfer presentation shown when eligible. Deliberately omits original answer,
     * target model, hints, and feedback so nothing leaks before transfer commit.
     */
    data class PromptView(
        val transferPromptId: String,
        val prompt: String,
        val isOverdue: Boolean,
        val missedDayPenalty: Int = 0,
    )

    /** Sealed availability state for a scope and wall-clock instant. */
    sealed interface Availability {
        /** Current profile/candidate/revision does not match this schedule. */
        data object ScopeMismatch : Availability

        /** Before [dueAtMs]; unseen prompt stays hidden. */
        data class HiddenNotDue(val dueAtMs: Long) : Availability

        /** At or after [dueAtMs] (including overdue with zero penalty) and not yet completed. */
        data class Eligible(val promptView: PromptView) : Availability

        /** Independent unaided delayed transfer committed; never reopens. */
        data class Completed(val evidence: Evidence) : Availability
    }

    /** Independent unaided delayed transfer evidence, persisted separately from [VettedFirst]. */
    data class Evidence(
        val scope: Scope,
        val firstAttemptId: String,
        val unseenContextId: String,
        val originalResponse: String,
        val submittedAtMs: Long,
    )

    /** Guided replay record; explicitly distinct and never counts as independent D7 evidence. */
    data class GuidedReplay(
        val scope: Scope,
        val unseenContextId: String,
        val response: String,
        val recordedAtMs: Long,
    ) {
        val isIndependentEvidence: Boolean get() = false
    }

    /** Side effects that D7 scheduling, display, commit, or replay must never execute. */
    enum class ForbiddenSideEffect {
        WRITE_ORIGINAL_EVIDENCE,
        GRANT_XP,
        WRITE_FSRS,
        ADVANCE_STREAK,
        CLAIM_MASTERY,
        GRANT_AUDIO_CREDIT,
    }

    val scope: Scope get() = first.scope
    val firstAttemptId: String get() = first.attemptId
    val originalContextId: String get() = first.originalContextId
    val initialQualifyingAtMs: Long get() = first.submittedAtMs
    val dueAtEpochMs: Long get() = dueAtMs
    val transferPromptId: String get() = probe.unseenContextId
    val firstDetails: VettedFirst get() = first
    val probeDetails: VettedProbe get() = probe

    fun availability(currentScope: Scope, nowMs: Long): Availability {
        if (currentScope != first.scope) return Availability.ScopeMismatch
        if (result != null) return Availability.Completed(result)
        if (nowMs < dueAtMs) return Availability.HiddenNotDue(dueAtMs)
        val overdue = nowMs - dueAtMs >= ONE_DAY_MS
        return Availability.Eligible(
            PromptView(
                transferPromptId = probe.unseenContextId,
                prompt = probe.prompt,
                isOverdue = overdue,
                missedDayPenalty = 0,
            ),
        )
    }

    fun promptView(currentScope: Scope, nowMs: Long): PromptView? =
        (availability(currentScope, nowMs) as? Availability.Eligible)?.promptView

    fun prompt(currentScope: Scope, nowMs: Long): String? =
        promptView(currentScope, nowMs)?.prompt

    fun submit(currentScope: Scope, nowMs: Long, response: String, wasUnaided: Boolean): DelayedTransfer =
        if (!wasUnaided || !response.hasTransferText() || response.length > MAX_RESPONSE_UTF16_UNITS ||
            prompt(currentScope, nowMs) == null
        ) {
            this
        } else {
            DelayedTransfer(
                first = first,
                probe = probe,
                dueAtMs = dueAtMs,
                result = Evidence(first.scope, first.attemptId, probe.unseenContextId, response, nowMs),
                guidedReplayLog = guidedReplayLog,
            )
        }

    /**
     * Records a guided replay separately from independent unaided delayed transfer evidence.
     * Leaves [committed] untouched (stays `null` if unaided hasn't been committed yet, or
     * preserves the original unaided [Evidence]).
     */
    fun recordGuidedReplay(currentScope: Scope, nowMs: Long, response: String): DelayedTransfer {
        if (currentScope != first.scope || nowMs < dueAtMs || !response.hasTransferText() ||
            response.length > MAX_RESPONSE_UTF16_UNITS
        ) {
            return this
        }
        val entry = GuidedReplay(first.scope, probe.unseenContextId, response, nowMs)
        return DelayedTransfer(
            first = first,
            probe = probe,
            dueAtMs = dueAtMs,
            result = result,
            guidedReplayLog = guidedReplayLog + entry,
        )
    }

    fun committed(currentScope: Scope): Evidence? =
        result.takeIf { currentScope == first.scope }

    fun guidedReplays(currentScope: Scope): List<GuidedReplay> =
        if (currentScope == first.scope) guidedReplayLog else emptyList()

    internal fun toRecord(): DelayedTransferRecord = DelayedTransferRecord(
        scope = first.scope,
        firstAttemptId = first.attemptId,
        originalContextId = first.originalContextId,
        initialQualifyingAtMs = first.submittedAtMs,
        dueAtEpochMs = dueAtMs,
        unseenContextId = probe.unseenContextId,
        transferPrompt = probe.prompt,
        sameSkillAndUnseenReviewed = probe.sameSkillAndUnseenReviewed,
        evidence = result,
        guidedReplays = guidedReplayLog,
    )

    companion object {
        internal const val SEVEN_DAYS_MS = 604_800_000L
        internal const val ONE_DAY_MS = 86_400_000L
        internal const val MAX_RESPONSE_UTF16_UNITS = 2_000

        fun schedule(first: VettedFirst, probe: VettedProbe): DelayedTransfer? {
            if (!isValidScheduleInput(first, probe)) return null
            return DelayedTransfer(
                first = first,
                probe = probe,
                dueAtMs = first.submittedAtMs + SEVEN_DAYS_MS,
                result = null,
            )
        }

        /**
         * Deduplicates D7 scheduling per scope/attempt: if [existing] already exists for the same
         * [VettedFirst.scope], returns [existing] untouched so retries never overwrite
         * `initialQualifyingAtMs` or `dueAtEpochMs`.
         */
        fun scheduleIfAbsent(
            existing: DelayedTransfer?,
            first: VettedFirst,
            probe: VettedProbe,
        ): DelayedTransfer? {
            if (existing != null) {
                return existing.takeIf { it.first.scope == first.scope }
            }
            return schedule(first, probe)
        }

        internal fun fromRecord(record: DelayedTransferRecord): DelayedTransfer? {
            val first = VettedFirst(
                scope = record.scope,
                attemptId = record.firstAttemptId,
                originalContextId = record.originalContextId,
                submittedAtMs = record.initialQualifyingAtMs,
            )
            val probe = VettedProbe(
                scope = record.scope,
                unseenContextId = record.unseenContextId,
                prompt = record.transferPrompt,
                sameSkillAndUnseenReviewed = record.sameSkillAndUnseenReviewed,
            )
            if (!isValidScheduleInput(first, probe)) return null
            val expectedDue = try {
                Math.addExact(record.initialQualifyingAtMs, SEVEN_DAYS_MS)
            } catch (_: ArithmeticException) {
                return null
            }
            if (record.dueAtEpochMs != expectedDue) return null
            record.evidence?.let { ev ->
                if (ev.scope != record.scope ||
                    ev.firstAttemptId != record.firstAttemptId ||
                    ev.unseenContextId != record.unseenContextId ||
                    !ev.originalResponse.hasTransferText() ||
                    ev.originalResponse.length > MAX_RESPONSE_UTF16_UNITS ||
                    ev.submittedAtMs < expectedDue
                ) {
                    return null
                }
            }
            for (replay in record.guidedReplays) {
                if (replay.scope != record.scope ||
                    replay.unseenContextId != record.unseenContextId ||
                    !replay.response.hasTransferText() ||
                    replay.response.length > MAX_RESPONSE_UTF16_UNITS ||
                    replay.recordedAtMs < expectedDue
                ) {
                    return null
                }
            }
            return DelayedTransfer(
                first = first,
                probe = probe,
                dueAtMs = expectedDue,
                result = record.evidence,
                guidedReplayLog = record.guidedReplays.toList(),
            )
        }

        private fun isValidScheduleInput(first: VettedFirst, probe: VettedProbe): Boolean =
            first.scope.valid() &&
                first.scope == probe.scope &&
                first.attemptId.hasTransferText() &&
                first.originalContextId.hasTransferText() &&
                probe.unseenContextId.hasTransferText() &&
                first.originalContextId != probe.unseenContextId &&
                probe.prompt.hasTransferText() &&
                probe.sameSkillAndUnseenReviewed &&
                first.submittedAtMs > 0L &&
                first.submittedAtMs <= Long.MAX_VALUE - SEVEN_DAYS_MS
    }
}

/** Durable snapshot of one independent D7 transfer record. */
internal data class DelayedTransferRecord(
    val scope: DelayedTransfer.Scope,
    val firstAttemptId: String,
    val originalContextId: String,
    val initialQualifyingAtMs: Long,
    val dueAtEpochMs: Long,
    val unseenContextId: String,
    val transferPrompt: String,
    val sameSkillAndUnseenReviewed: Boolean,
    val evidence: DelayedTransfer.Evidence? = null,
    val guidedReplays: List<DelayedTransfer.GuidedReplay> = emptyList(),
)

// Unicode White_Space, shared with iOS; all members are in the BMP.
internal fun String.hasTransferText(): Boolean = any { char ->
    when (char) {
        in '\u0009'..'\u000D', '\u0020', '\u0085', '\u00A0', '\u1680',
        in '\u2000'..'\u200A', '\u2028', '\u2029', '\u202F', '\u205F', '\u3000' -> false
        else -> true
    }
}
