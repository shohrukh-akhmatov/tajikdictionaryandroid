package com.shohlabs.langlearn.domain.model

internal data class LocalPlayerTimeout(
    val remainingLives: Int,
    val nextDeadlineMs: Long,
    val ended: Boolean,
)

/** Same inclusive grace for both timer ticks and submit admission. Only the
 * active local player's timed turn can lose a life; callers consume the
 * returned deadline/lives synchronously before any subsequent event. */
internal fun adjudicateLocalPlayerDeadline(
    nowMs: Long,
    deadlineMs: Long,
    isOnline: Boolean,
    openingReady: Boolean,
    isMyTurn: Boolean,
    isBotThinking: Boolean,
    ended: Boolean,
    matchFormat: String,
    nextDurationMs: Long,
    remainingLives: Int,
): LocalPlayerTimeout? {
    if (isOnline || !openingReady || !isMyTurn || isBotThinking || ended ||
        deadlineMs <= 0L || nextDurationMs <= 0L || nowMs <= deadlineMs ||
        nowMs - deadlineMs <= 850L
    ) return null

    if (matchFormat != "three_lives") return LocalPlayerTimeout(remainingLives, 0L, ended = true)
    val left = (remainingLives.coerceAtLeast(0) - 1).coerceAtLeast(0)
    if (left == 0) return LocalPlayerTimeout(0, 0L, ended = true)
    val newDeadline = if (nowMs <= Long.MAX_VALUE - nextDurationMs) nowMs + nextDurationMs else Long.MAX_VALUE
    return LocalPlayerTimeout(left, newDeadline, ended = false)
}
