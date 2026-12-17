package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.data.settings.DelayedTransferCommitResult
import com.shohlabs.langlearn.data.settings.DelayedTransferGuidedReplayResult
import com.shohlabs.langlearn.data.settings.DelayedTransferLoadResult
import com.shohlabs.langlearn.data.settings.DelayedTransferScheduleResult
import com.shohlabs.langlearn.data.settings.ProfileActivationToken
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DelayedTransfer
import com.shohlabs.langlearn.domain.model.hasTransferText
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class PrivateDelayedPresentation { Hidden, Checking, Unavailable, WaitingForDeadline, Transfer, Original }

/**
 * In-memory visibility state for the exact active route. Reopening the dialog does not reset it,
 * but another activation, profile, lesson, or revision receives a fresh latch.
 */
internal class PrivateDelayedDeadlineMemory {
    private data class Route(val token: ProfileActivationToken, val scope: DelayedTransfer.Scope)

    private var route: Route? = null
    private var latch = PrivateDelayedDeadlineLatch()

    fun forRoute(token: ProfileActivationToken, scope: DelayedTransfer.Scope): PrivateDelayedDeadlineLatch {
        val next = Route(token, scope)
        if (route != next) {
            route = next
            latch = PrivateDelayedDeadlineLatch()
        }
        return latch
    }
}

/** One-way visibility barrier, not a grant of clock eligibility or durable learning state. */
internal class PrivateDelayedDeadlineLatch {
    private var reached = false

    fun observeUnattestedDueAt(dueAt: Long?, nowMs: Long): Boolean {
        if (dueAt != null && nowMs >= dueAt) reached = true
        return reached
    }

    fun observe(transfer: PrivateDelayedTransfer.State?, nowMs: Long): Boolean {
        val dueAt = transfer?.dueAtEpochMs
        if (transfer != null && transfer.isScheduled && !transfer.isCompleted &&
            dueAt != null && (nowMs >= dueAt || transfer.isEligible)
        ) {
            reached = true
        }
        return reached
    }
}

/** Shared by composition and callbacks: published clock state can lag the current wall clock. */
internal fun privateDelayedPresentation(
    routeCurrent: Boolean,
    firstResponseLoaded: Boolean,
    firstResponseCorrupt: Boolean,
    transferRequired: Boolean,
    transfer: PrivateDelayedTransfer.State?,
    openFailed: Boolean,
    nowMs: Long,
    deadlineObserved: Boolean = false,
    missingEditorialProof: Boolean = false,
    unattestedDueAtMs: Long? = null,
    unattestedReadReady: Boolean = true,
    unattestedReadBlocked: Boolean = false,
): PrivateDelayedPresentation {
    if (!routeCurrent || transfer?.rejectedStale == true) return PrivateDelayedPresentation.Hidden
    if (firstResponseCorrupt) return PrivateDelayedPresentation.Unavailable
    if (!firstResponseLoaded) return PrivateDelayedPresentation.Checking
    if (missingEditorialProof) {
        if (!unattestedReadReady) return PrivateDelayedPresentation.Checking
        return if (unattestedReadBlocked || deadlineObserved || unattestedDueAtMs == null || nowMs >= unattestedDueAtMs) {
            PrivateDelayedPresentation.Unavailable
        } else {
            PrivateDelayedPresentation.Original
        }
    }
    if (!transferRequired) {
        return if (deadlineObserved) PrivateDelayedPresentation.Checking else PrivateDelayedPresentation.Original
    }
    if (openFailed || transfer?.corrupt == true) return PrivateDelayedPresentation.Unavailable
    if (transfer == null || !transfer.loaded) return PrivateDelayedPresentation.Checking
    val dueAt = transfer.dueAtEpochMs ?: return PrivateDelayedPresentation.Unavailable
    if (transfer.isCompleted) return PrivateDelayedPresentation.Original
    if (nowMs < dueAt && deadlineObserved) return PrivateDelayedPresentation.WaitingForDeadline
    if (nowMs >= dueAt) return PrivateDelayedPresentation.Transfer
    // Transfer writes can fail after a clock change. Do not expose the original during that write.
    return if (transfer.submitting || transfer.saveFailed || !transfer.isHiddenNotDue) {
        PrivateDelayedPresentation.Unavailable
    } else {
        PrivateDelayedPresentation.Original
    }
}

/**
 * Coordinates Debug-only seven-day delayed transfer (`LU-04`) behind [ProfileActivationToken]
 * fencing and commit-before-reveal barriers. Production/Release never constructs or activates this.
 */
internal class PrivateDelayedTransfer private constructor(
    private val settings: SettingsRepository,
    val scope: DelayedTransfer.Scope,
    private val originalContextId: String,
    private val probe: DelayedTransfer.VettedProbe,
    val capturedToken: ProfileActivationToken,
) {
    data class State(
        val loaded: Boolean = false,
        val corrupt: Boolean = false,
        val submitting: Boolean = false,
        val rejectedStale: Boolean = false,
        val saveFailed: Boolean = false,
        val dueAtEpochMs: Long? = null,
        val availability: DelayedTransfer.Availability? = null,
        val promptView: DelayedTransfer.PromptView? = null,
        val draft: PrivatePreviewDraft = PrivatePreviewDraft(),
        val committedEvidence: DelayedTransfer.Evidence? = null,
        val guidedReplays: List<DelayedTransfer.GuidedReplay> = emptyList(),
    ) {
        val isScheduled: Boolean
            get() = loaded && !corrupt && !rejectedStale && dueAtEpochMs != null

        val isHiddenNotDue: Boolean
            get() = availability is DelayedTransfer.Availability.HiddenNotDue

        val isEligible: Boolean
            get() = loaded && !corrupt && !rejectedStale &&
                committedEvidence == null && promptView != null

        val isCompleted: Boolean
            get() = loaded && !corrupt && !rejectedStale && committedEvidence != null

        val canEdit: Boolean
            get() = isEligible && !submitting

        val canSubmit: Boolean
            get() = canEdit && !draft.overLimit && draft.text.hasTransferText()
    }

    sealed interface SubmitOutcome {
        data class Committed(
            val evidence: DelayedTransfer.Evidence,
            val executedSideEffects: Set<DelayedTransfer.ForbiddenSideEffect> = emptySet(),
        ) : SubmitOutcome

        data class AlreadyCommitted(val existing: DelayedTransfer.Evidence) : SubmitOutcome
        data object DuplicateIgnored : SubmitOutcome
        data object GuidedNotIndependent : SubmitOutcome
        data object NotDue : SubmitOutcome
        data object Stale : SubmitOutcome
        data object StaleAfterWrite : SubmitOutcome
        data object Corrupt : SubmitOutcome
        data object Rejected : SubmitOutcome
        data class Failed(val cause: Throwable) : SubmitOutcome
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val inFlight = AtomicBoolean(false)
    private var currentTransfer: DelayedTransfer? = null

    private fun matchesApprovedRecord(transfer: DelayedTransfer): Boolean {
        val record = transfer.toRecord()
        return transfer.scope == scope && record.originalContextId == originalContextId &&
            record.unseenContextId == probe.unseenContextId && record.transferPrompt == probe.prompt
    }

    private fun applyTransfer(transfer: DelayedTransfer?, nowMs: Long, draft: PrivatePreviewDraft = _state.value.draft) {
        if (transfer != null && !matchesApprovedRecord(transfer)) {
            currentTransfer = null
            _state.value = State(loaded = true, corrupt = true)
            return
        }
        currentTransfer = transfer
        val availability = transfer?.availability(scope, nowMs)
        val promptView = (availability as? DelayedTransfer.Availability.Eligible)?.promptView
        val evidence = transfer?.committed(scope)
        val guided = transfer?.guidedReplays(scope).orEmpty()
        _state.value = State(
            loaded = true,
            corrupt = false,
            submitting = false,
            rejectedStale = false,
            saveFailed = false,
            dueAtEpochMs = transfer?.dueAtEpochMs,
            availability = availability,
            promptView = promptView,
            draft = if (evidence != null) PrivatePreviewDraft() else draft,
            committedEvidence = evidence,
            guidedReplays = guided,
        )
    }

    suspend fun loadOrSchedule(nowMs: Long): Boolean {
        if (!settings.isActivationTokenLive(capturedToken)) {
            _state.value = _state.value.copy(loaded = false, rejectedStale = true, promptView = null)
            return false
        }
        val status = settings.loadDelayedTransferStatus(scope, capturedToken)
        if (!settings.isActivationTokenLive(capturedToken)) {
            _state.value = _state.value.copy(loaded = false, rejectedStale = true, promptView = null)
            return false
        }
        return when (status) {
            DelayedTransferLoadResult.InactiveProfile -> {
                _state.value = _state.value.copy(loaded = false, rejectedStale = true, promptView = null)
                false
            }
            DelayedTransferLoadResult.Corrupt -> {
                _state.value = State(loaded = true, corrupt = true)
                true
            }
            is DelayedTransferLoadResult.Ready -> {
                applyTransfer(status.transfer, nowMs)
                true
            }
            DelayedTransferLoadResult.Absent -> {
                when (
                    val scheduled = settings.scheduleDelayedTransferFromSlot(
                        token = capturedToken,
                        scope = scope,
                        originalContextId = originalContextId,
                        probe = probe,
                    )
                ) {
                    is DelayedTransferScheduleResult.Scheduled -> {
                        applyTransfer(scheduled.transfer, nowMs)
                        true
                    }
                    is DelayedTransferScheduleResult.AlreadyScheduled -> {
                        applyTransfer(scheduled.existing, nowMs)
                        true
                    }
                    DelayedTransferScheduleResult.CorruptPayload -> {
                        _state.value = State(loaded = true, corrupt = true)
                        true
                    }
                    DelayedTransferScheduleResult.StaleAfterWrite -> {
                        _state.value = State(loaded = false, rejectedStale = true)
                        false
                    }
                    is DelayedTransferScheduleResult.Rejected -> {
                        when (scheduled.reason) {
                            DelayedTransferScheduleResult.RejectionReason.STALE_TOKEN,
                            DelayedTransferScheduleResult.RejectionReason.INELIGIBLE_PROFILE -> {
                                _state.value = State(loaded = false, rejectedStale = true)
                                false
                            }
                            DelayedTransferScheduleResult.RejectionReason.INVALID_EVIDENCE_OR_PROBE -> {
                                // No qualifying first attempt committed yet -> no D7 schedule.
                                applyTransfer(null, nowMs)
                                true
                            }
                        }
                    }
                    is DelayedTransferScheduleResult.WriteFailed -> {
                        _state.value = State(loaded = true, saveFailed = true)
                        true
                    }
                }
            }
        }
    }

    fun refreshClock(nowMs: Long) {
        val current = _state.value
        if (!current.loaded || current.corrupt || current.rejectedStale) return
        if (!settings.isActivationTokenLive(capturedToken)) {
            _state.value = current.copy(rejectedStale = true, promptView = null)
            return
        }
        val availability = currentTransfer?.availability(scope, nowMs)
        // Refreshing on resume/deadline must not clear an in-flight save or its error.
        _state.value = current.copy(
            availability = availability,
            promptView = (availability as? DelayedTransfer.Availability.Eligible)?.promptView,
        )
    }

    fun editDraft(candidate: String) {
        val current = _state.value
        if (!current.canEdit || !settings.isActivationTokenLive(capturedToken)) return
        _state.value = current.copy(draft = current.draft.edit(candidate), saveFailed = false)
    }

    suspend fun submitTransfer(
        nowMs: Long,
        wasUnaided: Boolean = true,
        persistenceHook: (suspend (suspend () -> Unit) -> Unit)? = null,
    ): SubmitOutcome {
        if (!inFlight.compareAndSet(false, true)) return SubmitOutcome.DuplicateIgnored
        try {
            val current = _state.value
            if (!current.loaded || current.corrupt || current.rejectedStale) {
                return SubmitOutcome.Rejected
            }
            if (!wasUnaided) {
                return SubmitOutcome.GuidedNotIndependent
            }
            current.committedEvidence?.let { existing ->
                return SubmitOutcome.AlreadyCommitted(existing)
            }
            if (!settings.isActivationTokenLive(capturedToken)) {
                _state.value = current.copy(rejectedStale = true, promptView = null)
                return SubmitOutcome.Stale
            }
            val transfer = currentTransfer ?: return SubmitOutcome.Rejected
            if (nowMs < transfer.dueAtEpochMs) {
                applyTransfer(transfer, nowMs, draft = current.draft)
                return SubmitOutcome.NotDue
            }
            if (current.draft.overLimit || !current.draft.text.hasTransferText()) {
                return SubmitOutcome.Rejected
            }

            val textToCommit = current.draft.text
            _state.value = current.copy(submitting = true, saveFailed = false)

            val result = settings.commitDelayedTransfer(
                token = capturedToken,
                scope = scope,
                response = textToCommit,
                nowMs = nowMs,
                wasUnaided = true,
                expectedTransfer = ::matchesApprovedRecord,
                persistenceHook = persistenceHook,
            )

            return when (result) {
                is DelayedTransferCommitResult.Committed -> {
                    if (!settings.isActivationTokenLive(capturedToken)) {
                        _state.value = _state.value.copy(submitting = false, rejectedStale = true, promptView = null)
                        SubmitOutcome.StaleAfterWrite
                    } else {
                        val updated = transfer.submit(scope, result.evidence.submittedAtMs, result.evidence.originalResponse, wasUnaided = true)
                        applyTransfer(updated, nowMs, draft = PrivatePreviewDraft())
                        SubmitOutcome.Committed(result.evidence, result.executedSideEffects)
                    }
                }
                DelayedTransferCommitResult.StaleAfterWrite -> {
                    _state.value = _state.value.copy(submitting = false, rejectedStale = true, promptView = null)
                    SubmitOutcome.StaleAfterWrite
                }
                is DelayedTransferCommitResult.AlreadyCommitted -> {
                    val reloaded = if (settings.isActivationTokenLive(capturedToken)) {
                        settings.loadDelayedTransferStatus(scope, capturedToken)
                    } else {
                        DelayedTransferLoadResult.InactiveProfile
                    }
                    when {
                        reloaded == DelayedTransferLoadResult.InactiveProfile ||
                            !settings.isActivationTokenLive(capturedToken) -> {
                            _state.value = _state.value.copy(submitting = false, rejectedStale = true, promptView = null)
                            SubmitOutcome.StaleAfterWrite
                        }
                        reloaded is DelayedTransferLoadResult.Ready &&
                            matchesApprovedRecord(reloaded.transfer) &&
                            reloaded.transfer.committed(scope) == result.existing -> {
                            applyTransfer(reloaded.transfer, nowMs, draft = PrivatePreviewDraft())
                            SubmitOutcome.AlreadyCommitted(result.existing)
                        }
                        else -> {
                            // Do not reconstruct visible evidence from a stale or unreadable record.
                            _state.value = _state.value.copy(submitting = false, corrupt = true, promptView = null)
                            SubmitOutcome.Corrupt
                        }
                    }
                }
                DelayedTransferCommitResult.CorruptPayload -> {
                    _state.value = _state.value.copy(submitting = false, corrupt = true, promptView = null)
                    SubmitOutcome.Corrupt
                }
                is DelayedTransferCommitResult.Rejected -> {
                    when (result.reason) {
                        DelayedTransferCommitResult.RejectionReason.STALE_TOKEN,
                        DelayedTransferCommitResult.RejectionReason.INELIGIBLE_PROFILE -> {
                            _state.value = _state.value.copy(submitting = false, rejectedStale = true, promptView = null)
                            SubmitOutcome.Stale
                        }
                        DelayedTransferCommitResult.RejectionReason.NOT_DUE -> {
                            applyTransfer(transfer, nowMs, draft = current.draft)
                            SubmitOutcome.NotDue
                        }
                        DelayedTransferCommitResult.RejectionReason.GUIDED_NOT_INDEPENDENT -> {
                            _state.value = _state.value.copy(submitting = false)
                            SubmitOutcome.GuidedNotIndependent
                        }
                        DelayedTransferCommitResult.RejectionReason.NOT_SCHEDULED,
                        DelayedTransferCommitResult.RejectionReason.INVALID_RESPONSE -> {
                            _state.value = _state.value.copy(submitting = false)
                            SubmitOutcome.Rejected
                        }
                    }
                }
                is DelayedTransferCommitResult.WriteFailed -> {
                    _state.value = _state.value.copy(submitting = false, saveFailed = true)
                    SubmitOutcome.Failed(result.cause)
                }
            }
        } catch (cancelled: CancellationException) {
            _state.value = _state.value.copy(submitting = false)
            throw cancelled
        } catch (failedRead: IOException) {
            // A commit preflight or acknowledgement read can fail before returning a typed result.
            // Keep the draft and transfer-only view; let the learner retry the same immutable write.
            val stale = !settings.isActivationTokenLive(capturedToken)
            _state.value = _state.value.copy(
                submitting = false,
                saveFailed = !stale,
                rejectedStale = stale,
                promptView = if (stale) null else _state.value.promptView,
            )
            return if (stale) SubmitOutcome.Stale else SubmitOutcome.Failed(failedRead)
        } finally {
            inFlight.set(false)
        }
    }

    suspend fun recordGuidedReplay(
        nowMs: Long,
        response: String,
        persistenceHook: (suspend (suspend () -> Unit) -> Unit)? = null,
    ): DelayedTransferGuidedReplayResult {
        val current = _state.value
        if (!current.loaded || current.corrupt || current.rejectedStale) {
            return DelayedTransferGuidedReplayResult.Rejected(
                DelayedTransferCommitResult.RejectionReason.NOT_SCHEDULED,
            )
        }
        val res = settings.recordGuidedDelayedTransferReplay(
            token = capturedToken,
            scope = scope,
            response = response,
            nowMs = nowMs,
            expectedTransfer = ::matchesApprovedRecord,
            persistenceHook = persistenceHook,
        )
        when (res) {
            is DelayedTransferGuidedReplayResult.Recorded -> {
                if (settings.isActivationTokenLive(capturedToken)) {
                    applyTransfer(res.transfer, nowMs, draft = current.draft)
                } else {
                    _state.value = _state.value.copy(rejectedStale = true, promptView = null)
                    return DelayedTransferGuidedReplayResult.StaleAfterWrite
                }
            }
            DelayedTransferGuidedReplayResult.StaleAfterWrite -> {
                _state.value = _state.value.copy(rejectedStale = true, promptView = null)
            }
            DelayedTransferGuidedReplayResult.CorruptPayload -> {
                _state.value = _state.value.copy(corrupt = true, promptView = null)
            }
            is DelayedTransferGuidedReplayResult.Rejected -> {
                if (res.reason == DelayedTransferCommitResult.RejectionReason.STALE_TOKEN ||
                    res.reason == DelayedTransferCommitResult.RejectionReason.INELIGIBLE_PROFILE
                ) {
                    _state.value = _state.value.copy(rejectedStale = true, promptView = null)
                }
            }
            is DelayedTransferGuidedReplayResult.WriteFailed -> Unit
        }
        return res
    }

    companion object {
        suspend fun open(
            settings: SettingsRepository,
            candidateId: String,
            revision: String,
            originalContextId: String,
            probe: DelayedTransfer.VettedProbe,
            nowMs: Long,
            expectedToken: ProfileActivationToken? = null,
        ): PrivateDelayedTransfer? {
            if (!candidateId.hasTransferText() || !revision.hasTransferText() || !originalContextId.hasTransferText()) {
                return null
            }
            val token = expectedToken ?: settings.capturePrivatePreviewToken() ?: return null
            if (!settings.isActivationTokenLive(token)) return null
            val scope = DelayedTransfer.Scope(token.profileId, candidateId, revision)
            if (probe.scope != scope || probe.unseenContextId == originalContextId || !probe.sameSkillAndUnseenReviewed) {
                return null
            }
            val coordinator = PrivateDelayedTransfer(settings, scope, originalContextId, probe, token)
            return if (coordinator.loadOrSchedule(nowMs)) coordinator else null
        }
    }
}
