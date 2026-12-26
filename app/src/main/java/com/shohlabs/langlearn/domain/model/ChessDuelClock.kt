package com.shohlabs.langlearn.domain.model

internal const val CHESS_DUEL_POLICY = "chess_30s"
internal const val CHESS_DUEL_45_POLICY = "chess_45s"
internal fun chessBankMs(policy: String): Long? = when (policy) {
    CHESS_DUEL_POLICY -> 30_000L
    CHESS_DUEL_45_POLICY -> 45_000L
    else -> null
}
internal enum class ChessDuelSide { PLAYER, BOT }

/** Immutable exact turn state. Only an accepted, current move may switch
 * the active bank. A timeout at the exact deadline is terminal. */
internal data class ChessDuelClock private constructor(
    val playerMs: Long,
    val botMs: Long,
    val active: ChessDuelSide?,
    val startedMs: Long,
    val timedOut: ChessDuelSide? = null,
) {
    fun remaining(side: ChessDuelSide, nowMs: Long): Long {
        val bank = if (side == ChessDuelSide.PLAYER) playerMs else botMs
        val elapsed = if (active == side && nowMs >= startedMs) nowMs - startedMs else 0
        return (bank - elapsed).coerceAtLeast(0L)
    }

    fun expire(nowMs: Long): ChessDuelClock {
        val side = active ?: return this
        return if (nowMs >= startedMs && remaining(side, nowMs) == 0L)
            freeze(nowMs).copy(timedOut = side) else this
    }

    /** Call only after the exact active side's word has been accepted. */
    fun accepted(side: ChessDuelSide, nowMs: Long): ChessDuelClock? {
        if (active != side || nowMs < startedMs) return null
        val charged = expire(nowMs)
        if (charged.timedOut != null) return charged
        return freeze(nowMs).copy(active = if (side == ChessDuelSide.PLAYER) ChessDuelSide.BOT else ChessDuelSide.PLAYER,
            startedMs = nowMs)
    }

    fun freeze(nowMs: Long): ChessDuelClock =
        copy(playerMs = remaining(ChessDuelSide.PLAYER, nowMs), botMs = remaining(ChessDuelSide.BOT, nowMs), active = null)

    companion object {
        fun start(nowMs: Long, policy: String = CHESS_DUEL_POLICY): ChessDuelClock {
            val bank = requireNotNull(chessBankMs(policy))
            return ChessDuelClock(bank, bank, ChessDuelSide.PLAYER, nowMs)
        }
    }
}

/** A delayed timer/bot callback cannot adopt a replacement turn or round. */
internal fun acceptChessMove(current: ChessDuelClock?, expected: ChessDuelClock?,
                             side: ChessDuelSide, nowMs: Long): ChessDuelClock? =
    current?.takeIf { it === expected }?.accepted(side, nowMs)

internal fun chessVisitAdmits(expected: Any?, current: Any?, resumed: Boolean, sameOwnerFrame: Boolean): Boolean =
    expected != null && expected === current && resumed && sameOwnerFrame
