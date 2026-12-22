package com.shohlabs.langlearn.domain.model

/**
 * Durable owner-scoped Fluency Sprint checkpoint.
 *
 * A **Continue** CTA may be shown ONLY when a confirmed durable checkpoint exists for the
 * exact active `(ownerId, storeIncarnation)`.
 */
data class FluencySprintCheckpoint(
    val ownerId: String,
    val storeIncarnation: String,
    val stageIndex: Int,
    val completedIds: List<Long>,
    val updatedAtMs: Long,
) {
    fun isValid(): Boolean =
        ownerId.isNotBlank() &&
            storeIncarnation.isNotBlank() &&
            stageIndex >= 0 &&
            updatedAtMs > 0L &&
            completedIds.all { it > 0L }

    fun matchesScope(expectedOwnerId: String?, expectedStoreIncarnation: String?): Boolean =
        isValid() &&
            !expectedOwnerId.isNullOrBlank() &&
            !expectedStoreIncarnation.isNullOrBlank() &&
            ownerId == expectedOwnerId &&
            storeIncarnation == expectedStoreIncarnation
}

enum class FluencyCtaMode {
    START,
    CONTINUE,
}

interface FluencyCheckpointStore {
    fun loadConfirmed(ownerId: String, storeIncarnation: String): FluencySprintCheckpoint?
    fun saveConfirmed(checkpoint: FluencySprintCheckpoint): Boolean
    fun clear(ownerId: String, storeIncarnation: String)
}

/**
 * Pure-Kotlin validated JSON codec + store seam (no org.json/Android dependency so JVM unit tests
 * execute identically to runtime).
 */
object FluencyCheckpointJson {
    private val FIELD_KEYS = setOf("ownerId", "storeIncarnation", "stageIndex", "completedIds", "updatedAtMs")

    fun encode(checkpoint: FluencySprintCheckpoint): String {
        val ids = checkpoint.completedIds.joinToString(",")
        return """{"ownerId":"${escape(checkpoint.ownerId)}","storeIncarnation":"${escape(checkpoint.storeIncarnation)}","stageIndex":${checkpoint.stageIndex},"completedIds":[$ids],"updatedAtMs":${checkpoint.updatedAtMs}}"""
    }

    fun decodeValidated(raw: String?): FluencySprintCheckpoint? {
        if (raw.isNullOrBlank()) return null
        val parser = SimpleJsonParser(raw)
        val obj = runCatching { parser.parseObject() }.getOrNull() ?: return null
        if (!parser.isAtEnd()) return null
        if (obj.keys != FIELD_KEYS) return null

        val ownerId = obj["ownerId"] as? String ?: return null
        val storeIncarnation = obj["storeIncarnation"] as? String ?: return null
        val stageIndexLong = obj["stageIndex"] as? Long ?: return null
        val updatedAtMs = obj["updatedAtMs"] as? Long ?: return null
        val rawIds = obj["completedIds"] as? List<*> ?: return null
        if (stageIndexLong < 0L || stageIndexLong > Int.MAX_VALUE.toLong()) return null

        val completedIds = mutableListOf<Long>()
        for (item in rawIds) {
            val id = item as? Long ?: return null
            if (id <= 0L) return null
            completedIds += id
        }

        val cp = FluencySprintCheckpoint(
            ownerId = ownerId,
            storeIncarnation = storeIncarnation,
            stageIndex = stageIndexLong.toInt(),
            completedIds = completedIds,
            updatedAtMs = updatedAtMs,
        )
        return cp.takeIf { it.isValid() }
    }

    private fun escape(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private class SimpleJsonParser(private val input: String) {
        private var pos = 0

        fun isAtEnd(): Boolean {
            skipWhitespace()
            return pos == input.length
        }

        fun parseObject(): Map<String, Any> {
            skipWhitespace()
            expect('{')
            val map = linkedMapOf<String, Any>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                if (map.containsKey(key)) error("duplicate key")
                skipWhitespace()
                expect(':')
                skipWhitespace()
                val value: Any = when (peek()) {
                    '"' -> parseString()
                    '[' -> parseLongArray()
                    else -> parseLong()
                }
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> error("expected , or }")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) error("unterminated escape")
                        when (val esc = input[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            else -> error("unsupported escape")
                        }
                    }
                    else -> {
                        if (ch.code < 0x20) error("control char")
                        sb.append(ch)
                    }
                }
            }
            error("unterminated string")
        }

        private fun parseLongArray(): List<Long> {
            expect('[')
            val list = mutableListOf<Long>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                skipWhitespace()
                list += parseLong()
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> error("expected , or ]")
                }
            }
        }

        private fun parseLong(): Long {
            val start = pos
            if (peek() == '-') pos++
            while (pos < input.length && input[pos].isDigit()) pos++
            if (pos == start || (pos == start + 1 && input[start] == '-')) error("expected number")
            return input.substring(start, pos).toLong()
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? = if (pos < input.length) input[pos] else null

        private fun expect(expected: Char) {
            if (pos >= input.length || input[pos] != expected) error("expected $expected")
            pos++
        }
    }
}

/**
 * Validated JSON-backed [FluencyCheckpointStore] seam.
 * Any corrupt payload or scope mismatch returns null (fail closed to Start).
 */
class JsonFluencyCheckpointStore(
    private val readRaw: () -> String?,
    private val writeRaw: (String?) -> Boolean,
    private val isDurableConfirmed: () -> Boolean = { true },
) : FluencyCheckpointStore {

    override fun loadConfirmed(ownerId: String, storeIncarnation: String): FluencySprintCheckpoint? {
        if (!isDurableConfirmed()) return null
        val decoded = FluencyCheckpointJson.decodeValidated(readRaw()) ?: return null
        return decoded.takeIf { it.matchesScope(ownerId, storeIncarnation) }
    }

    override fun saveConfirmed(checkpoint: FluencySprintCheckpoint): Boolean {
        if (!checkpoint.isValid()) return false
        return writeRaw(FluencyCheckpointJson.encode(checkpoint))
    }

    override fun clear(ownerId: String, storeIncarnation: String) {
        val existing = FluencyCheckpointJson.decodeValidated(readRaw()) ?: return
        if (existing.matchesScope(ownerId, storeIncarnation)) {
            writeRaw(null)
        }
    }
}

object FluencyResumePolicy {
    fun ctaMode(
        checkpoint: FluencySprintCheckpoint?,
        currentOwnerId: String?,
        currentStoreIncarnation: String?,
        confirmedDurable: Boolean = true,
    ): FluencyCtaMode =
        if (confirmedDurable &&
            checkpoint != null &&
            checkpoint.matchesScope(currentOwnerId, currentStoreIncarnation)
        ) {
            FluencyCtaMode.CONTINUE
        } else {
            FluencyCtaMode.START
        }
}

data class TodayDueQueueState(
    val visibleDueCount: Int,
    val totalDueCount: Int,
    val overflowCount: Int,
    val dailyCap: Int,
    val completedTodayCount: Int,
    val showPost50RestCue: Boolean,
)

data class TodayHonestCounts(
    val knownCount: Int,
    val masteredCount: Int,
    val appLearnedCount: Int,
    val weeklyCompletedDays: Int,
    val weeklyGoalDays: Int,
    val weeklyDenominator: Int,
) {
    val weeklyRatioLabel: String get() = "$weeklyCompletedDays / $weeklyDenominator"
}

/**
 * Pure policy helpers for minimal Learn/Today screens:
 * - Due cap strictly bounded at 50 (7 in comeback mode).
 * - Post-50 rest cue shown once 50+ items are completed today (or when capped overflow remains after reaching cap).
 * - Honest Known / Mastered / app-learned counts and honest weekly denominator (no fake % or CEFR claims).
 */
object TodaySummaryPolicy {
    const val MAX_DAILY_DUE_CAP = 50

    fun evaluateDueQueue(
        totalDueCount: Int,
        completedTodayCount: Int,
        isComebackMode: Boolean = false,
        requestedDailyGoal: Int = ZeroWillpowerEngine.DEFAULT_DAILY_DUE_CAP,
    ): TodayDueQueueState {
        val safeTotal = totalDueCount.coerceAtLeast(0)
        val safeCompleted = completedTodayCount.coerceAtLeast(0)
        val effectiveCap = ZeroWillpowerEngine.effectiveDueCap(requestedDailyGoal, isComebackMode)
            .coerceAtMost(MAX_DAILY_DUE_CAP)
        val visible = minOf(safeTotal, effectiveCap)
        val overflow = (safeTotal - visible).coerceAtLeast(0)
        return TodayDueQueueState(
            visibleDueCount = visible,
            totalDueCount = safeTotal,
            overflowCount = overflow,
            dailyCap = effectiveCap,
            completedTodayCount = safeCompleted,
            showPost50RestCue = safeCompleted >= MAX_DAILY_DUE_CAP,
        )
    }

    fun computeHonestCounts(
        cards: List<WordProgressSnapshot>,
        weeklyCompletedDays: Int,
        weeklyGoalDays: Int,
    ): TodayHonestCounts {
        val safeGoal = weeklyGoalDays.coerceIn(1, 7)
        val knownCount = cards.count { it.isKnownSkipped || it.vocabState == VocabState.KNOWN.code }
        val masteredCount = cards.count { !it.isKnownSkipped && it.masteryStage >= 4 }
        val appLearnedCount = cards.count { !it.isKnownSkipped && it.lastReviewedAtMs != null }
        return TodayHonestCounts(
            knownCount = knownCount,
            masteredCount = masteredCount,
            appLearnedCount = appLearnedCount,
            weeklyCompletedDays = weeklyCompletedDays.coerceAtLeast(0),
            weeklyGoalDays = safeGoal,
            weeklyDenominator = safeGoal,
        )
    }
}
