package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.domain.model.DelayedTransfer

/** Explicit load status for an independent D7 delayed transfer record. */
internal sealed interface DelayedTransferLoadResult {
    data object Absent : DelayedTransferLoadResult
    data class Ready(val transfer: DelayedTransfer) : DelayedTransferLoadResult
    data object InactiveProfile : DelayedTransferLoadResult
    data object Corrupt : DelayedTransferLoadResult
}

/** Result of deduplicated D7 schedule creation from qualifying first-attempt evidence. */
internal sealed interface DelayedTransferScheduleResult {
    data class Scheduled(val transfer: DelayedTransfer) : DelayedTransferScheduleResult
    data class AlreadyScheduled(val existing: DelayedTransfer) : DelayedTransferScheduleResult
    data class Rejected(val reason: RejectionReason) : DelayedTransferScheduleResult
    data object StaleAfterWrite : DelayedTransferScheduleResult
    data object CorruptPayload : DelayedTransferScheduleResult
    data class WriteFailed(val cause: Throwable) : DelayedTransferScheduleResult

    enum class RejectionReason {
        INVALID_EVIDENCE_OR_PROBE,
        STALE_TOKEN,
        INELIGIBLE_PROFILE,
    }
}

/** Result of commit-before-reveal persistence for an independent unaided D7 transfer response. */
internal sealed interface DelayedTransferCommitResult {
    data class Committed(
        val evidence: DelayedTransfer.Evidence,
        val executedSideEffects: Set<DelayedTransfer.ForbiddenSideEffect> = emptySet(),
    ) : DelayedTransferCommitResult

    data class AlreadyCommitted(val existing: DelayedTransfer.Evidence) : DelayedTransferCommitResult
    data class Rejected(val reason: RejectionReason) : DelayedTransferCommitResult
    data object StaleAfterWrite : DelayedTransferCommitResult
    data object CorruptPayload : DelayedTransferCommitResult
    data class WriteFailed(val cause: Throwable) : DelayedTransferCommitResult

    enum class RejectionReason {
        NOT_SCHEDULED,
        NOT_DUE,
        INVALID_RESPONSE,
        GUIDED_NOT_INDEPENDENT,
        STALE_TOKEN,
        INELIGIBLE_PROFILE,
    }
}

/** Result of recording a separate guided replay (never independent evidence). */
internal sealed interface DelayedTransferGuidedReplayResult {
    data class Recorded(val transfer: DelayedTransfer) : DelayedTransferGuidedReplayResult
    data class Rejected(val reason: DelayedTransferCommitResult.RejectionReason) : DelayedTransferGuidedReplayResult
    data object StaleAfterWrite : DelayedTransferGuidedReplayResult
    data object CorruptPayload : DelayedTransferGuidedReplayResult
    data class WriteFailed(val cause: Throwable) : DelayedTransferGuidedReplayResult
}
