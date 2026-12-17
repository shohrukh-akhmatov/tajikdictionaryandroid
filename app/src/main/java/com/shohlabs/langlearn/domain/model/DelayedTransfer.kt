package com.shohlabs.langlearn.domain.model

/**
 * Host-testable delayed transfer, not a persistence or reward layer. The caller must supply
 * vetted qualifying evidence (never an ephemeral Debug answer) and commit state atomically.
 */
internal class DelayedTransfer private constructor(
    private val first: VettedFirst,
    private val probe: VettedProbe,
    private val dueAtMs: Long,
    private val result: Evidence?,
) {
    data class Scope(val profileId: String, val requestId: String, val revision: String) {
        internal fun valid(): Boolean = profileId.hasTransferText() && requestId.hasTransferText() && revision.hasTransferText()
    }

    data class VettedFirst(
        val scope: Scope,
        val attemptId: String,
        val originalContextId: String,
        val submittedAtMs: Long,
    )

    data class VettedProbe(
        val scope: Scope,
        val unseenContextId: String,
        val prompt: String,
        val sameSkillAndUnseenReviewed: Boolean,
    )

    data class Evidence(
        val scope: Scope,
        val firstAttemptId: String,
        val unseenContextId: String,
        val originalResponse: String,
        val submittedAtMs: Long,
    )

    fun prompt(currentScope: Scope, nowMs: Long): String? =
        probe.prompt.takeIf { currentScope == first.scope && result == null && nowMs >= dueAtMs }

    fun submit(currentScope: Scope, nowMs: Long, response: String, wasUnaided: Boolean): DelayedTransfer =
        if (!wasUnaided || !response.hasTransferText() || response.length > 2_000 || prompt(currentScope, nowMs) == null) this
        else DelayedTransfer(
            first, probe, dueAtMs,
            Evidence(first.scope, first.attemptId, probe.unseenContextId, response, nowMs),
        )

    fun committed(currentScope: Scope): Evidence? =
        result.takeIf { currentScope == first.scope }

    companion object {
        internal const val SEVEN_DAYS_MS = 604_800_000L

        fun schedule(first: VettedFirst, probe: VettedProbe): DelayedTransfer? {
            if (!first.scope.valid() || first.scope != probe.scope || !first.attemptId.hasTransferText() ||
                !first.originalContextId.hasTransferText() || !probe.unseenContextId.hasTransferText() ||
                first.originalContextId == probe.unseenContextId || !probe.prompt.hasTransferText() ||
                !probe.sameSkillAndUnseenReviewed || first.submittedAtMs <= 0 ||
                first.submittedAtMs > Long.MAX_VALUE - SEVEN_DAYS_MS
            ) return null
            return DelayedTransfer(first, probe, first.submittedAtMs + SEVEN_DAYS_MS, null)
        }
    }
}

// Unicode White_Space, shared with iOS; all members are in the BMP.
private fun String.hasTransferText(): Boolean = any { char ->
    when (char) {
        in '\u0009'..'\u000D', '\u0020', '\u0085', '\u00A0', '\u1680',
        in '\u2000'..'\u200A', '\u2028', '\u2029', '\u202F', '\u205F', '\u3000' -> false
        else -> true
    }
}
