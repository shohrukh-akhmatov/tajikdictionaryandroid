package com.shohlabs.langlearn.data.settings

import com.shohlabs.langlearn.domain.model.ProfileActivationToken
import com.shohlabs.langlearn.domain.model.TodayLearningSlot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * Per-store monotonic activation epoch and unique store instance identity.
 * Shared across independent [SettingsRepository] facades backed by the same `DataStore`.
 */
internal class StoreActivationEpoch private constructor() {
    val storeInstanceId: String = UUID.randomUUID().toString()
    private val generation = AtomicLong(1L)
    private val _generationFlow = MutableStateFlow(1L)
    val generationFlow: StateFlow<Long> = _generationFlow.asStateFlow()

    fun currentGeneration(): Long = generation.get()

    fun advance(): Long {
        val next = generation.incrementAndGet()
        _generationFlow.value = next
        return next
    }

    companion object {
        private val registry = mutableListOf<Pair<WeakReference<Any>, StoreActivationEpoch>>()

        fun forStore(store: Any): StoreActivationEpoch = synchronized(registry) {
            registry.removeAll { it.first.get() == null }
            registry.firstOrNull { it.first.get() === store }?.second
                ?: StoreActivationEpoch().also { registry += WeakReference(store) to it }
        }
    }
}

/** Explicit status for loading a profile-scoped learning slot without hiding corruption. */
internal sealed interface SlotLoadResult {
    data class Ready(val slot: TodayLearningSlot) : SlotLoadResult
    data object InactiveProfile : SlotLoadResult
    data object Corrupt : SlotLoadResult
}

/** Result of the commit-before-reveal barrier for durable first-response persistence. */
internal sealed interface FirstResponseCommitResult {
    /** Durable write succeeded AND post-write authorization recheck passed. */
    data class Committed(val submission: TodayLearningSlot.Submission) : FirstResponseCommitResult

    /** An immutable first attempt was already persisted; no overwrite and no fresh success. */
    data class AlreadyCommitted(val existing: TodayLearningSlot.Submission) : FirstResponseCommitResult

    /** Pre-write check rejected the write (blank/overlimit, stale token, or ineligible profile). */
    data class Rejected(val reason: RejectionReason) : FirstResponseCommitResult

    /** Durable write succeeded on disk, but post-write authorization recheck failed (refuse success). */
    data object StaleAfterWrite : FirstResponseCommitResult

    /** Existing stored slot payload is corrupt; fail closed without modifying storage. */
    data object CorruptPayload : FirstResponseCommitResult

    /** Underlying storage write threw an exception before completing. */
    data class WriteFailed(val cause: Throwable) : FirstResponseCommitResult

    enum class RejectionReason {
        INVALID_RESPONSE,
        STALE_TOKEN,
        INELIGIBLE_PROFILE,
    }
}
