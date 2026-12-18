package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.data.settings.FirstResponseCommitResult
import com.shohlabs.langlearn.data.settings.ProfileActivationToken
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.SlotLoadResult
import com.shohlabs.langlearn.domain.model.LearningSlotKey
import com.shohlabs.langlearn.data.today.CandidateSelfReview
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val MARKER_LESSON_ID = "zt07.en.a2.request.v1"
private const val MARKER_ARTIFACT_SHA =
    "b51feffc2911eb4e9e7eb2d67995bc6f352e380f975687321c04a5f6dc18e476"
private const val MARKER_NOTE_TG =
    "Пас аз “I’d like” калимаи “to”-ро илова кунед: “I’d like to leave”."
private const val OMITTED_MARKER_EXAMPLE =
    "i'd like leave early on tuesday because i have a class."
private val markerHorizontalSpace = Regex("[ \t\u00A0]+")
private val omittedMarkerWorkRequest =
    Regex("""i'd like leave work early on tuesday because i have an? [a-z]{1,32}\.""")

internal fun isPrivateA2MarkerOmission(attempt: String): Boolean {
    if (attempt.any { it !in ' '..'~' && it != '\t' && it != '\u00A0' && it != '\u2019' }) return false
    val normalized = attempt.replace('\u2019', '\'')
        .replace(markerHorizontalSpace, " ").trim(' ').lowercase()
    return normalized == OMITTED_MARKER_EXAMPLE || omittedMarkerWorkRequest.matches(normalized)
}

/**
 * Coordinates durable commit-before-reveal for one Debug private preview session (`LU-03`).
 *
 * Scopes storage by `(profileId, candidateId, revision)`, validates a captured
 * [ProfileActivationToken] before and immediately after durable persistence, and keeps the
 * explicit Review action locked until both durable commit and post-write recheck pass.
 */
internal class DurablePrivateFirstResponse private constructor(
    private val settings: SettingsRepository,
    val route: PrivateTodayRoute,
    val slotKey: LearningSlotKey,
    val capturedToken: ProfileActivationToken,
    val session: Any = Any(),
) {
    data class State(
        val loaded: Boolean = false,
        val corrupt: Boolean = false,
        val submitting: Boolean = false,
        val draft: PrivatePreviewDraft = PrivatePreviewDraft(),
        val response: PrivateFirstResponse = PrivateFirstResponse.empty(),
        val firstResponseProbeDueAtMs: Long? = null,
        val saveFailed: Boolean = false,
        val rejectedStale: Boolean = false,
    ) {
        val canEdit: Boolean
            get() = loaded && !corrupt && !submitting && !rejectedStale && response.submitted == null

        val canSubmit: Boolean
            get() = canEdit && !draft.overLimit && PrivateFirstResponse.canSubmit(draft.text)

        val canRequestReview: Boolean
            get() = loaded && !corrupt && !rejectedStale && response.submitted != null

        fun <T : Any> visibleReview(review: T?): T? =
            if (loaded && !corrupt && !rejectedStale) response.visibleReview(review) else null
    }

    sealed interface SubmitOutcome {
        /** Durable commit + post-write authorization recheck succeeded; Review is unlocked. */
        data class Committed(val firstAttempt: String) : SubmitOutcome

        /** Immutable first attempt was already persisted; no fresh commit or overwrite occurred. */
        data class AlreadyCommitted(val existingFirstAttempt: String) : SubmitOutcome

        /** Duplicate/concurrent callback ignored while a commit was already in flight. */
        data object DuplicateIgnored : SubmitOutcome

        /** Token was stale before write or profile is ineligible. */
        data object Stale : SubmitOutcome

        /** Durable write completed on disk, but post-write epoch recheck failed; Review stays locked. */
        data object StaleAfterWrite : SubmitOutcome

        /** Stored payload was corrupt; fail closed. */
        data object Corrupt : SubmitOutcome

        /** Blank, over-limit, or session not in editable state. */
        data object Rejected : SubmitOutcome

        /** Persistence threw an error before completing; Review stays locked. */
        data class Failed(val cause: Throwable) : SubmitOutcome
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val inFlight = AtomicBoolean(false)

    suspend fun load(): SlotLoadResult {
        if (!settings.isActivationTokenLive(capturedToken)) {
            _state.value = _state.value.copy(loaded = false, rejectedStale = true)
            return SlotLoadResult.InactiveProfile
        }
        val status = settings.loadSlotStatus(slotKey, capturedToken)
        if (!settings.isActivationTokenLive(capturedToken)) {
            _state.value = _state.value.copy(loaded = false, rejectedStale = true)
            return SlotLoadResult.InactiveProfile
        }
        when (status) {
            SlotLoadResult.InactiveProfile -> {
                _state.value = _state.value.copy(loaded = false, rejectedStale = true)
            }
            SlotLoadResult.Corrupt -> {
                _state.value = State(loaded = true, corrupt = true)
            }
            is SlotLoadResult.Ready -> {
                val persisted = status.slot.submission
                if (persisted != null) {
                    if (!PrivateFirstResponse.canSubmit(persisted.firstAttempt)) {
                        _state.value = State(loaded = true, corrupt = true)
                    } else {
                        _state.value = State(
                            loaded = true,
                            response = PrivateFirstResponse.empty().submit(persisted.firstAttempt),
                            firstResponseProbeDueAtMs = persisted.probeDueAt,
                        )
                    }
                } else {
                    _state.value = State(loaded = true)
                }
            }
        }
        return status
    }

    fun editDraft(candidate: String) {
        val current = _state.value
        if (!current.canEdit || !settings.isActivationTokenLive(capturedToken)) return
        _state.value = current.copy(draft = current.draft.edit(candidate), saveFailed = false)
    }

    suspend fun submitFirstResponse(
        nowMs: Long,
        persistenceHook: suspend (suspend () -> Unit) -> Unit = { persist -> persist() },
    ): SubmitOutcome {
        if (!inFlight.compareAndSet(false, true)) return SubmitOutcome.DuplicateIgnored
        try {
            val current = _state.value
            if (!current.loaded || current.corrupt || current.rejectedStale) {
                return SubmitOutcome.Rejected
            }
            current.response.submitted?.let { existing ->
                return SubmitOutcome.AlreadyCommitted(existing)
            }
            if (current.draft.overLimit || !PrivateFirstResponse.canSubmit(current.draft.text)) {
                return SubmitOutcome.Rejected
            }
            if (!settings.isActivationTokenLive(capturedToken)) {
                _state.value = current.copy(rejectedStale = true)
                return SubmitOutcome.Stale
            }

            val textToCommit = current.draft.text
            _state.value = current.copy(submitting = true, saveFailed = false)

            val result = settings.commitFirstResponse(
                token = capturedToken,
                key = slotKey,
                firstAttempt = textToCommit,
                nowMs = nowMs,
                maxUtf16Units = PrivateFirstResponse.MAX_UTF16_UNITS,
                persistenceHook = persistenceHook,
            )

            return when (result) {
                is FirstResponseCommitResult.Committed -> {
                    if (!settings.isActivationTokenLive(capturedToken)) {
                        _state.value = _state.value.copy(submitting = false, rejectedStale = true)
                        SubmitOutcome.StaleAfterWrite
                    } else {
                        _state.value = _state.value.copy(
                            submitting = false,
                            draft = PrivatePreviewDraft(),
                            response = _state.value.response.submit(result.submission.firstAttempt),
                            firstResponseProbeDueAtMs = result.submission.probeDueAt,
                            saveFailed = false,
                        )
                        SubmitOutcome.Committed(result.submission.firstAttempt)
                    }
                }
                FirstResponseCommitResult.StaleAfterWrite -> {
                    _state.value = _state.value.copy(submitting = false, rejectedStale = true)
                    SubmitOutcome.StaleAfterWrite
                }
                is FirstResponseCommitResult.AlreadyCommitted -> {
                    val existing = result.existing.firstAttempt
                    val updatedResponse = if (
                        settings.isActivationTokenLive(capturedToken) &&
                        PrivateFirstResponse.canSubmit(existing)
                    ) {
                        PrivateFirstResponse.empty().submit(existing)
                    } else {
                        _state.value.response
                    }
                    _state.value = _state.value.copy(
                        submitting = false,
                        draft = PrivatePreviewDraft(),
                        response = updatedResponse,
                        firstResponseProbeDueAtMs = result.existing.probeDueAt.takeIf {
                            updatedResponse.submitted == existing && settings.isActivationTokenLive(capturedToken)
                        },
                        saveFailed = false,
                    )
                    SubmitOutcome.AlreadyCommitted(existing)
                }
                FirstResponseCommitResult.CorruptPayload -> {
                    _state.value = _state.value.copy(submitting = false, corrupt = true)
                    SubmitOutcome.Corrupt
                }
                is FirstResponseCommitResult.Rejected -> {
                    if (result.reason == FirstResponseCommitResult.RejectionReason.STALE_TOKEN ||
                        result.reason == FirstResponseCommitResult.RejectionReason.INELIGIBLE_PROFILE
                    ) {
                        _state.value = _state.value.copy(submitting = false, rejectedStale = true)
                        SubmitOutcome.Stale
                    } else {
                        _state.value = _state.value.copy(submitting = false)
                        SubmitOutcome.Rejected
                    }
                }
                is FirstResponseCommitResult.WriteFailed -> {
                    _state.value = _state.value.copy(submitting = false, saveFailed = true)
                    SubmitOutcome.Failed(result.cause)
                }
            }
        } catch (cancelled: CancellationException) {
            _state.value = _state.value.copy(submitting = false)
            throw cancelled
        } finally {
            inFlight.set(false)
        }
    }

    internal fun visibleTargetMarkerNote(
        candidateId: String,
        verifiedRevision: String,
        review: CandidateSelfReview?,
    ): String? {
        if (candidateId != MARKER_LESSON_ID || verifiedRevision != MARKER_ARTIFACT_SHA ||
            slotKey != LearningSlotKey.forCandidate(capturedToken.profileId, candidateId, verifiedRevision) ||
            capturedToken.previewDictionaryModeToken == null || !settings.isActivationTokenLive(capturedToken)
        ) return null
        val current = _state.value
        if (current.submitting || current.visibleReview(review) == null) return null
        val original = current.response.submitted ?: return null
        return MARKER_NOTE_TG.takeIf { isPrivateA2MarkerOmission(original) }
    }

    fun <T : Any> requestReview(review: T?): Boolean {
        val current = _state.value
        if (!current.canRequestReview || review == null) return false
        if (!settings.isActivationTokenLive(capturedToken)) {
            _state.value = current.copy(rejectedStale = true)
            return false
        }
        val next = current.response.requestReview(review)
        if (next === current.response) return false
        _state.value = current.copy(response = next)
        return true
    }

    companion object {
        suspend fun open(
            settings: SettingsRepository,
            candidateId: String,
            revision: String,
            expectedToken: ProfileActivationToken? = null,
        ): DurablePrivateFirstResponse? {
            if (candidateId.isBlank() || revision.isBlank()) return null
            val token = expectedToken ?: settings.capturePrivatePreviewToken() ?: return null
            if (!settings.isActivationTokenLive(token)) return null
            val previewToken = token.previewToken ?: return null
            val route = PrivateTodayRoute(token.profileId, revision, previewToken)
            val key = LearningSlotKey.forCandidate(token.profileId, candidateId, revision)
            val session = DurablePrivateFirstResponse(settings, route, key, token)
            val loadResult = session.load()
            if (loadResult == SlotLoadResult.InactiveProfile || session.state.value.rejectedStale) {
                return null
            }
            return session
        }
    }
}
