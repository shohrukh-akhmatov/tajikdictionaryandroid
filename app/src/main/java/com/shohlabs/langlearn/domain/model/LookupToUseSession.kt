package com.shohlabs.langlearn.domain.model

/**
 * Stable identity for a Lookup-to-Use micro-lesson (LU-01–05).
 */
data class LookupToUseLessonKey(
    val direction: String,
    val sense: String,
    val lessonVersion: String,
    val phraseId: String,
) {
    fun isValid(): Boolean =
        direction.isNotBlank() &&
            sense.isNotBlank() &&
            lessonVersion.isNotBlank() &&
            phraseId.isNotBlank()
}

/**
 * Editorial release gate manifest for a Lookup-to-Use lesson.
 *
 * EDITORIAL HOLD: Production admission requires:
 * - active == true
 * - state == "approved"
 * - releaseAuthority == true
 * - day7DelayDays == 7
 * - day7PreAttemptHints == false
 * - valid lesson key & non-blank draftSha256
 */
data class LookupToUseManifest(
    val active: Boolean,
    val state: String,
    val releaseAuthority: Boolean,
    val key: LookupToUseLessonKey,
    val day7DelayDays: Int,
    val day7PreAttemptHints: Boolean,
    val draftSha256: String,
)

data class AdmittedLookupToUseLesson(
    val manifest: LookupToUseManifest,
    val isPreview: Boolean,
)

sealed interface LookupToUseAdmissionResult {
    data class Admitted(val lesson: AdmittedLookupToUseLesson) : LookupToUseAdmissionResult
    data class Rejected(val reasons: List<String>) : LookupToUseAdmissionResult
}

object LookupToUseLoader {
    const val APPROVED_STATE = "approved"
    const val PRIVATE_CANDIDATE_STATE = "private_candidate"
    const val REQUIRED_DAY7_DELAY_DAYS = 7

    /**
     * Strictly enforces editorial HOLD for production builds.
     * Unapproved, inactive, private_candidate, or authority-lacking manifests are rejected.
     */
    fun admitForProduction(manifest: LookupToUseManifest): LookupToUseAdmissionResult {
        val reasons = mutableListOf<String>()
        if (!manifest.active) {
            reasons += "inactive"
        }
        if (manifest.state != APPROVED_STATE) {
            reasons += "state_not_approved:${manifest.state}"
        }
        if (!manifest.releaseAuthority) {
            reasons += "missing_release_authority"
        }
        if (manifest.day7DelayDays != REQUIRED_DAY7_DELAY_DAYS) {
            reasons += "invalid_day7_delay:${manifest.day7DelayDays}"
        }
        if (manifest.day7PreAttemptHints) {
            reasons += "day7_pre_attempt_hints_not_allowed"
        }
        if (!manifest.key.isValid()) {
            reasons += "invalid_lesson_key"
        }
        if (manifest.draftSha256.isBlank()) {
            reasons += "missing_draft_sha256"
        }
        return if (reasons.isEmpty()) {
            LookupToUseAdmissionResult.Admitted(
                AdmittedLookupToUseLesson(manifest = manifest, isPreview = false),
            )
        } else {
            LookupToUseAdmissionResult.Rejected(reasons)
        }
    }

    /**
     * Explicit preview/test-only seam. Never used by default production Today flows.
     * Always badges the returned lesson with [AdmittedLookupToUseLesson.isPreview] == true.
     */
    fun admitForPreview(manifest: LookupToUseManifest): AdmittedLookupToUseLesson =
        AdmittedLookupToUseLesson(manifest = manifest, isPreview = true)
}

enum class LookupToUseAction {
    START,
    LATER,
    SKIP,
    SUBMIT_FIRST_ATTEMPT,
    SUBMIT_DAY7_TRANSFER,
}

/**
 * Confirmed Save & Learn handoff receipt scoped to an exact learner owner and store incarnation.
 */
data class LookupToUseSaveReceipt(
    val ownerId: String,
    val storeIncarnation: String,
    val lessonKey: LookupToUseLessonKey,
    val confirmed: Boolean,
    val savedAtMs: Long,
) {
    fun matches(
        expectedOwnerId: String,
        expectedStoreIncarnation: String,
        expectedLessonKey: LookupToUseLessonKey,
    ): Boolean =
        confirmed &&
            expectedOwnerId.isNotBlank() &&
            expectedStoreIncarnation.isNotBlank() &&
            ownerId == expectedOwnerId &&
            storeIncarnation == expectedStoreIncarnation &&
            lessonKey == expectedLessonKey
}

/**
 * Durable attempt record. First attempts (`isDay7Transfer == false`) are strictly immutable.
 * Day 7 unaided transfer attempts (`isDay7Transfer == true`) are stored and credited distinctly.
 */
data class LookupToUseAttemptRecord(
    val ownerId: String,
    val storeIncarnation: String,
    val lessonKey: LookupToUseLessonKey,
    val responseText: String,
    val submittedAtMs: Long,
    val isDay7Transfer: Boolean,
    val hintsShownBeforeAttempt: Boolean,
    val matchedVariant: String?,
)

sealed interface LookupToUsePersistAck {
    data class Confirmed(val record: LookupToUseAttemptRecord) : LookupToUsePersistAck
    data class Rejected(val reason: String) : LookupToUsePersistAck
    data class Unconfirmed(val reason: String) : LookupToUsePersistAck
}

interface LookupToUseAttemptStore {
    fun readRecords(
        ownerId: String,
        storeIncarnation: String,
        lessonKey: LookupToUseLessonKey,
    ): List<LookupToUseAttemptRecord>

    fun persistAttempt(record: LookupToUseAttemptRecord): LookupToUsePersistAck
}

data class LookupToUseDay7Schedule(
    val ownerId: String,
    val storeIncarnation: String,
    val lessonKey: LookupToUseLessonKey,
    val firstAttemptAtMs: Long,
    val dueAtMs: Long,
    val preAttemptHints: Boolean = false,
    val completedRecord: LookupToUseAttemptRecord? = null,
) {
    fun isDue(nowMs: Long): Boolean = completedRecord == null && nowMs >= dueAtMs

    companion object {
        const val DAY_7_DELAY_MS: Long = 7L * 86_400_000L

        fun fromFirstAttempt(record: LookupToUseAttemptRecord): LookupToUseDay7Schedule =
            LookupToUseDay7Schedule(
                ownerId = record.ownerId,
                storeIncarnation = record.storeIncarnation,
                lessonKey = record.lessonKey,
                firstAttemptAtMs = record.submittedAtMs,
                dueAtMs = record.submittedAtMs + DAY_7_DELAY_MS,
                preAttemptHints = false,
            )
    }
}

enum class LookupToUseFeedbackKind {
    EXACT_MATCH,
    VALID_ALTERNATIVE_EN,
    ACCEPTED_VARIANT,
    RETRY_SUGGESTED,
}

enum class LookupToUseFeedbackMessage {
    EMPTY_RESPONSE,
    EXACT_MATCH,
    POLITE_ALTERNATIVE,
    ACCEPTED_VARIANT,
    POLITE_REQUEST,
    COMPARE_MODEL,
}

data class LookupToUseFeedback(
    val kind: LookupToUseFeedbackKind,
    val matchedVariant: String?,
    val message: String,
    val isAccepted: Boolean,
    val displayMessage: LookupToUseFeedbackMessage = when (kind) {
        LookupToUseFeedbackKind.EXACT_MATCH -> LookupToUseFeedbackMessage.EXACT_MATCH
        LookupToUseFeedbackKind.VALID_ALTERNATIVE_EN -> if (matchedVariant == "valid_alternative_en")
            LookupToUseFeedbackMessage.POLITE_REQUEST else LookupToUseFeedbackMessage.POLITE_ALTERNATIVE
        LookupToUseFeedbackKind.ACCEPTED_VARIANT -> LookupToUseFeedbackMessage.ACCEPTED_VARIANT
        LookupToUseFeedbackKind.RETRY_SUGGESTED -> LookupToUseFeedbackMessage.COMPARE_MODEL
    },
)

enum class LookupToUsePhase {
    UNAVAILABLE,
    READY,
    DEFERRED,
    SKIPPED,
    FIRST_ATTEMPT_ACTIVE,
    FIRST_ATTEMPT_RECORDED,
    DAY7_TRANSFER_ACTIVE,
    COMPLETED,
}

data class LookupToUseSessionState(
    val phase: LookupToUsePhase,
    val isPreview: Boolean,
    val lessonKey: LookupToUseLessonKey?,
    val visibleDuringFirstAttempt: Boolean = false,
    val showModelAnswer: Boolean = false,
    val preAttemptHintsAllowed: Boolean = true,
    val firstAttempt: LookupToUseAttemptRecord? = null,
    val day7Schedule: LookupToUseDay7Schedule? = null,
    val day7Attempt: LookupToUseAttemptRecord? = null,
    val lastFeedback: LookupToUseFeedback? = null,
    val guidedExposureCreditCount: Int = 0,
    val day7TransferCreditCount: Int = 0,
    val rejectReason: String? = null,
    val lastPersistError: String? = null,
)

/**
 * Pure state machine for a single Lookup-to-Use session handoff from Save & Learn to Today.
 *
 * Guarantees:
 * - Rejects stale, unconfirmed, wrong-owner, or A->B->A replaced receipts before opening.
 * - Keeps the model answer hidden during the first attempt (`visibleDuringFirstAttempt == false`).
 * - Persists the first attempt at most once via [attemptStore]; repeated taps, restart,
 *   or unconfirmed/rejected ACKs never overwrite it or duplicate credit.
 * - Schedules an unaided Day 7 transfer (`+7 * 86_400_000L`, `preAttemptHints = false`)
 *   and tracks Day 7 transfer credit separately from initial guided exposure credit.
 */
class LookupToUseSessionController(
    private val admittedLesson: AdmittedLookupToUseLesson,
    private val ownerId: String,
    private val storeIncarnation: String,
    private val saveReceipt: LookupToUseSaveReceipt?,
    private val attemptStore: LookupToUseAttemptStore,
    private val modelAnswer: String = "",
    private val acceptedVariants: List<String> = emptyList(),
    private val validAlternativeEn: List<String> = emptyList(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lessonKey: LookupToUseLessonKey = admittedLesson.manifest.key

    var state: LookupToUseSessionState = openInternal(nowMs())
        private set

    private fun isReceiptValid(currentOwnerId: String, currentStoreIncarnation: String): Boolean =
        saveReceipt != null && saveReceipt.matches(
            expectedOwnerId = currentOwnerId,
            expectedStoreIncarnation = currentStoreIncarnation,
            expectedLessonKey = lessonKey,
        )

    private fun openInternal(currentTimeMs: Long): LookupToUseSessionState {
        if (ownerId.isBlank() || storeIncarnation.isBlank()) {
            return LookupToUseSessionState(
                phase = LookupToUsePhase.UNAVAILABLE,
                isPreview = admittedLesson.isPreview,
                lessonKey = lessonKey,
                rejectReason = "missing_owner_scope",
            )
        }
        val receipt = saveReceipt
        if (receipt == null) {
            return LookupToUseSessionState(
                phase = LookupToUsePhase.UNAVAILABLE,
                isPreview = admittedLesson.isPreview,
                lessonKey = lessonKey,
                rejectReason = "missing_save_receipt",
            )
        }
        if (!receipt.confirmed) {
            return LookupToUseSessionState(
                phase = LookupToUsePhase.UNAVAILABLE,
                isPreview = admittedLesson.isPreview,
                lessonKey = lessonKey,
                rejectReason = "unconfirmed_save_receipt",
            )
        }
        if (!isReceiptValid(ownerId, storeIncarnation)) {
            return LookupToUseSessionState(
                phase = LookupToUsePhase.UNAVAILABLE,
                isPreview = admittedLesson.isPreview,
                lessonKey = lessonKey,
                rejectReason = "owner_or_incarnation_mismatch",
            )
        }

        val persisted = attemptStore.readRecords(ownerId, storeIncarnation, lessonKey)
            .filter {
                it.ownerId == ownerId &&
                    it.storeIncarnation == storeIncarnation &&
                    it.lessonKey == lessonKey
            }

        val existingFirst = persisted
            .filter { !it.isDay7Transfer }
            .minByOrNull { it.submittedAtMs }
        val existingDay7 = persisted
            .filter { it.isDay7Transfer }
            .minByOrNull { it.submittedAtMs }

        if (existingFirst == null) {
            return LookupToUseSessionState(
                phase = LookupToUsePhase.READY,
                isPreview = admittedLesson.isPreview,
                lessonKey = lessonKey,
                visibleDuringFirstAttempt = false,
                showModelAnswer = false,
                preAttemptHintsAllowed = true,
            )
        }

        val schedule = LookupToUseDay7Schedule.fromFirstAttempt(existingFirst)
            .copy(completedRecord = existingDay7)
        val feedback = evaluateResponse(existingFirst.responseText)

        if (existingDay7 != null) {
            return LookupToUseSessionState(
                phase = LookupToUsePhase.COMPLETED,
                isPreview = admittedLesson.isPreview,
                lessonKey = lessonKey,
                visibleDuringFirstAttempt = false,
                showModelAnswer = true,
                preAttemptHintsAllowed = false,
                firstAttempt = existingFirst,
                day7Schedule = schedule,
                day7Attempt = existingDay7,
                lastFeedback = evaluateResponse(existingDay7.responseText),
                guidedExposureCreditCount = 1,
                day7TransferCreditCount = 1,
            )
        }

        val isDay7Due = schedule.isDue(currentTimeMs)
        return LookupToUseSessionState(
            phase = if (isDay7Due) LookupToUsePhase.DAY7_TRANSFER_ACTIVE else LookupToUsePhase.FIRST_ATTEMPT_RECORDED,
            isPreview = admittedLesson.isPreview,
            lessonKey = lessonKey,
            visibleDuringFirstAttempt = false,
            showModelAnswer = !isDay7Due,
            preAttemptHintsAllowed = !isDay7Due,
            firstAttempt = existingFirst,
            day7Schedule = schedule,
            lastFeedback = feedback,
            guidedExposureCreditCount = 1,
            day7TransferCreditCount = 0,
        )
    }

    /**
     * Revalidates the open session against the currently active `(ownerId, storeIncarnation)`.
     * If a profile switch or A->B->A replacement invalidated the receipt, fails closed to UNAVAILABLE.
     */
    fun revalidate(
        currentOwnerId: String,
        currentStoreIncarnation: String,
        currentTimeMs: Long = nowMs(),
    ): LookupToUseSessionState {
        if (!isReceiptValid(currentOwnerId, currentStoreIncarnation)) {
            state = LookupToUseSessionState(
                phase = LookupToUsePhase.UNAVAILABLE,
                isPreview = admittedLesson.isPreview,
                lessonKey = lessonKey,
                visibleDuringFirstAttempt = false,
                showModelAnswer = false,
                preAttemptHintsAllowed = false,
                rejectReason = "owner_or_incarnation_replaced",
            )
            return state
        }
        val schedule = state.day7Schedule
        if (state.phase == LookupToUsePhase.FIRST_ATTEMPT_RECORDED &&
            schedule != null &&
            schedule.isDue(currentTimeMs)
        ) {
            state = state.copy(
                phase = LookupToUsePhase.DAY7_TRANSFER_ACTIVE,
                visibleDuringFirstAttempt = false,
                showModelAnswer = false,
                preAttemptHintsAllowed = false,
                lastPersistError = null,
            )
        }
        return state
    }

    fun openDay7IfDue(currentTimeMs: Long = nowMs()): LookupToUseSessionState {
        val schedule = state.day7Schedule ?: return state
        if (state.firstAttempt == null || state.day7Attempt != null) return state
        if (!schedule.isDue(currentTimeMs)) return state
        state = state.copy(
            phase = LookupToUsePhase.DAY7_TRANSFER_ACTIVE,
            visibleDuringFirstAttempt = false,
            showModelAnswer = false,
            preAttemptHintsAllowed = false,
            lastPersistError = null,
        )
        return state
    }

    fun dispatch(
        action: LookupToUseAction,
        responseText: String = "",
        hintsShownBeforeAttempt: Boolean = false,
        timestampMs: Long = nowMs(),
        currentOwnerId: String = ownerId,
        currentStoreIncarnation: String = storeIncarnation,
    ): LookupToUseSessionState {
        if (!isReceiptValid(currentOwnerId, currentStoreIncarnation)) {
            state = LookupToUseSessionState(
                phase = LookupToUsePhase.UNAVAILABLE,
                isPreview = admittedLesson.isPreview,
                lessonKey = lessonKey,
                visibleDuringFirstAttempt = false,
                showModelAnswer = false,
                preAttemptHintsAllowed = false,
                rejectReason = "owner_or_incarnation_replaced",
            )
            return state
        }

        if (state.phase == LookupToUsePhase.UNAVAILABLE) return state

        return when (action) {
            LookupToUseAction.START -> handleStart()
            LookupToUseAction.LATER -> handleLater()
            LookupToUseAction.SKIP -> handleSkip()
            LookupToUseAction.SUBMIT_FIRST_ATTEMPT ->
                handleSubmitFirstAttempt(responseText, hintsShownBeforeAttempt, timestampMs)
            LookupToUseAction.SUBMIT_DAY7_TRANSFER ->
                handleSubmitDay7Transfer(responseText, timestampMs)
        }
    }

    private fun handleStart(): LookupToUseSessionState {
        if (state.phase == LookupToUsePhase.READY || state.phase == LookupToUsePhase.DEFERRED) {
            state = state.copy(
                phase = LookupToUsePhase.FIRST_ATTEMPT_ACTIVE,
                visibleDuringFirstAttempt = false,
                showModelAnswer = false,
                lastPersistError = null,
            )
        }
        return state
    }

    private fun handleLater(): LookupToUseSessionState {
        if (state.phase == LookupToUsePhase.READY || state.phase == LookupToUsePhase.FIRST_ATTEMPT_ACTIVE) {
            state = state.copy(
                phase = LookupToUsePhase.DEFERRED,
                visibleDuringFirstAttempt = false,
                showModelAnswer = false,
                lastPersistError = null,
            )
        }
        return state
    }

    private fun handleSkip(): LookupToUseSessionState {
        if (state.phase == LookupToUsePhase.READY ||
            state.phase == LookupToUsePhase.DEFERRED ||
            state.phase == LookupToUsePhase.FIRST_ATTEMPT_ACTIVE
        ) {
            state = state.copy(
                phase = LookupToUsePhase.SKIPPED,
                visibleDuringFirstAttempt = false,
                showModelAnswer = false,
                lastPersistError = null,
            )
        }
        return state
    }

    private fun handleSubmitFirstAttempt(
        responseText: String,
        hintsShownBeforeAttempt: Boolean,
        timestampMs: Long,
    ): LookupToUseSessionState {
        // First attempt is strictly immutable — repeated taps never overwrite or duplicate credit.
        if (state.firstAttempt != null) return state
        if (state.phase != LookupToUsePhase.FIRST_ATTEMPT_ACTIVE && state.phase != LookupToUsePhase.READY) {
            return state
        }

        val cleaned = responseText.trim()
        if (cleaned.isEmpty()) {
            state = state.copy(
                phase = LookupToUsePhase.FIRST_ATTEMPT_ACTIVE,
                visibleDuringFirstAttempt = false,
                showModelAnswer = false,
                lastFeedback = LookupToUseFeedback(
                    kind = LookupToUseFeedbackKind.RETRY_SUGGESTED,
                    matchedVariant = null,
                    message = "Write a short phrase before checking.",
                    isAccepted = false,
                    displayMessage = LookupToUseFeedbackMessage.EMPTY_RESPONSE,
                ),
            )
            return state
        }

        val feedback = evaluateResponse(cleaned)
        val record = LookupToUseAttemptRecord(
            ownerId = ownerId,
            storeIncarnation = storeIncarnation,
            lessonKey = lessonKey,
            responseText = cleaned,
            submittedAtMs = timestampMs,
            isDay7Transfer = false,
            hintsShownBeforeAttempt = hintsShownBeforeAttempt,
            matchedVariant = feedback.matchedVariant,
        )

        return when (val ack = attemptStore.persistAttempt(record)) {
            is LookupToUsePersistAck.Confirmed -> {
                val confirmed = ack.record
                val schedule = LookupToUseDay7Schedule.fromFirstAttempt(confirmed)
                state = state.copy(
                    phase = LookupToUsePhase.FIRST_ATTEMPT_RECORDED,
                    visibleDuringFirstAttempt = false,
                    showModelAnswer = true,
                    firstAttempt = confirmed,
                    day7Schedule = schedule,
                    lastFeedback = feedback,
                    guidedExposureCreditCount = 1,
                    day7TransferCreditCount = 0,
                    lastPersistError = null,
                )
                state
            }
            is LookupToUsePersistAck.Rejected -> {
                state = state.copy(
                    phase = LookupToUsePhase.FIRST_ATTEMPT_ACTIVE,
                    visibleDuringFirstAttempt = false,
                    showModelAnswer = false,
                    lastPersistError = ack.reason,
                )
                state
            }
            is LookupToUsePersistAck.Unconfirmed -> {
                state = state.copy(
                    phase = LookupToUsePhase.FIRST_ATTEMPT_ACTIVE,
                    visibleDuringFirstAttempt = false,
                    showModelAnswer = false,
                    lastPersistError = ack.reason,
                )
                state
            }
        }
    }

    private fun handleSubmitDay7Transfer(
        responseText: String,
        timestampMs: Long,
    ): LookupToUseSessionState {
        // Day 7 transfer credit is distinct and recorded at most once.
        if (state.firstAttempt == null || state.day7Attempt != null) return state
        val schedule = state.day7Schedule ?: return state
        if (timestampMs < schedule.dueAtMs) return state

        val cleaned = responseText.trim()
        if (cleaned.isEmpty()) {
            state = state.copy(
                phase = LookupToUsePhase.DAY7_TRANSFER_ACTIVE,
                visibleDuringFirstAttempt = false,
                showModelAnswer = false,
                preAttemptHintsAllowed = false,
                lastFeedback = LookupToUseFeedback(
                    kind = LookupToUseFeedbackKind.RETRY_SUGGESTED,
                    matchedVariant = null,
                    message = "Write a short phrase before checking.",
                    isAccepted = false,
                    displayMessage = LookupToUseFeedbackMessage.EMPTY_RESPONSE,
                ),
            )
            return state
        }

        val feedback = evaluateResponse(cleaned)
        // Unaided transfer strictly records hintsShownBeforeAttempt = false.
        val record = LookupToUseAttemptRecord(
            ownerId = ownerId,
            storeIncarnation = storeIncarnation,
            lessonKey = lessonKey,
            responseText = cleaned,
            submittedAtMs = timestampMs,
            isDay7Transfer = true,
            hintsShownBeforeAttempt = false,
            matchedVariant = feedback.matchedVariant,
        )

        return when (val ack = attemptStore.persistAttempt(record)) {
            is LookupToUsePersistAck.Confirmed -> {
                val confirmed = ack.record
                state = state.copy(
                    phase = LookupToUsePhase.COMPLETED,
                    visibleDuringFirstAttempt = false,
                    showModelAnswer = true,
                    preAttemptHintsAllowed = false,
                    day7Schedule = schedule.copy(completedRecord = confirmed, preAttemptHints = false),
                    day7Attempt = confirmed,
                    lastFeedback = feedback,
                    guidedExposureCreditCount = 1,
                    day7TransferCreditCount = 1,
                    lastPersistError = null,
                )
                state
            }
            is LookupToUsePersistAck.Rejected -> {
                state = state.copy(
                    phase = LookupToUsePhase.DAY7_TRANSFER_ACTIVE,
                    visibleDuringFirstAttempt = false,
                    showModelAnswer = false,
                    preAttemptHintsAllowed = false,
                    lastPersistError = ack.reason,
                )
                state
            }
            is LookupToUsePersistAck.Unconfirmed -> {
                state = state.copy(
                    phase = LookupToUsePhase.DAY7_TRANSFER_ACTIVE,
                    visibleDuringFirstAttempt = false,
                    showModelAnswer = false,
                    preAttemptHintsAllowed = false,
                    lastPersistError = ack.reason,
                )
                state
            }
        }
    }

    /**
     * Gentle variant evaluation using normalization (never grading raw examples as strict regexes).
     */
    fun evaluateResponse(rawResponse: String): LookupToUseFeedback {
        val normalized = normalizePhrase(rawResponse)
        val normalizedModel = normalizePhrase(modelAnswer)

        if (normalizedModel.isNotEmpty() && normalized == normalizedModel) {
            return LookupToUseFeedback(
                kind = LookupToUseFeedbackKind.EXACT_MATCH,
                matchedVariant = modelAnswer,
                message = "Clear, natural phrasing.",
                isAccepted = true,
            )
        }

        validAlternativeEn.firstOrNull { normalizePhrase(it) == normalized && normalized.isNotEmpty() }?.let { match ->
            return LookupToUseFeedback(
                kind = LookupToUseFeedbackKind.VALID_ALTERNATIVE_EN,
                matchedVariant = match,
                message = "Good polite alternative.",
                isAccepted = true,
            )
        }

        acceptedVariants.firstOrNull { normalizePhrase(it) == normalized && normalized.isNotEmpty() }?.let { match ->
            return LookupToUseFeedback(
                kind = LookupToUseFeedbackKind.ACCEPTED_VARIANT,
                matchedVariant = match,
                message = "Accepted phrasing.",
                isAccepted = true,
            )
        }

        // Polite English request recognition without rigid regexes against raw examples.
        if (isPoliteEnglishRequest(normalized)) {
            return LookupToUseFeedback(
                kind = LookupToUseFeedbackKind.VALID_ALTERNATIVE_EN,
                matchedVariant = "valid_alternative_en",
                message = "Good polite request — compare with the model phrasing.",
                isAccepted = true,
            )
        }

        return LookupToUseFeedback(
            kind = LookupToUseFeedbackKind.RETRY_SUGGESTED,
            matchedVariant = null,
            message = "Saved. Compare your phrasing with the model answer.",
            isAccepted = false,
        )
    }

    private fun isPoliteEnglishRequest(normalized: String): Boolean {
        if (normalized.length < 10) return false
        val politeOpeners = listOf(
            "could i ",
            "could you ",
            "may i ",
            "would you ",
            "can i please ",
            "can you please ",
            "please ",
        )
        return politeOpeners.any { normalized.startsWith(it) } &&
            (normalized.contains(" please") || normalized.startsWith("could ") || normalized.startsWith("may ") || normalized.startsWith("would "))
    }

    companion object {
        internal fun normalizePhrase(raw: String): String {
            val sb = StringBuilder(raw.length)
            var lastWasSpace = true
            for (ch in raw.lowercase()) {
                val mapped = when (ch) {
                    '’', '‘', 'ʼ' -> '\''
                    '“', '”' -> '"'
                    '.', '!', '?', ',', ';', ':' -> ' '
                    else -> if (ch.isWhitespace()) ' ' else ch
                }
                if (mapped == ' ') {
                    if (!lastWasSpace) {
                        sb.append(' ')
                        lastWasSpace = true
                    }
                } else {
                    sb.append(mapped)
                    lastWasSpace = false
                }
            }
            return sb.toString().trim()
        }
    }
}
