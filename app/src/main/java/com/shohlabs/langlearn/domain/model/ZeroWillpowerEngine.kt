package com.shohlabs.langlearn.domain.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class RoutineAnchor(val code: String, val defaultHour: Int, val defaultMinute: Int) {
    MORNING_TEA("morning_tea", 8, 30),
    COMMUTE("commute", 9, 0),
    LUNCH("lunch", 13, 0),
    EVENING("evening", 20, 0);

    companion object {
        fun fromCode(code: String?): RoutineAnchor =
            entries.firstOrNull { it.code == code } ?: EVENING
    }
}

enum class NotificationCadence(val code: String, val intervalDays: Int) {
    DAILY("daily", 1),
    EVERY_TWO_DAYS("every_two_days", 2),
    WEEKLY_SUMMARY("weekly_summary", 7);

    companion object {
        fun fromCode(code: String?): NotificationCadence =
            entries.firstOrNull { it.code == code } ?: DAILY
    }
}

enum class ProgressiveHintTier(val tier: Int, val coinCost: Int) {
    CATEGORY(1, 0),
    COLLOCATION(2, 5),
    FORM(3, 5),
}

data class WeeklyHabitProgress(
    val weekKey: String,
    val goalDays: Int,
    val completedDaysThisWeek: Int,
    val weeklyStreakWeeks: Int,
    val isPausedThisWeek: Boolean,
    val restWeeksRemainingQuarter: Int,
) {
    val fraction: Float get() = (completedDaysThisWeek.toFloat() / max(1, goalDays)).coerceIn(0f, 1f)
    val goalMetThisWeek: Boolean get() = completedDaysThisWeek >= goalDays
}

data class ComebackPlan(
    val daysAway: Int,
    val retainedPercentEstimate: Int,
    val cardIds: List<Long>,
)

data class RealWorldMilestone(
    val id: String,
    val titleKey: String,
    val targetKnownWords: Int,
    val currentKnownWords: Int,
    val unlocked: Boolean,
) {
    val progress: Float get() = (currentKnownWords.toFloat() / max(1, targetKnownWords)).coerceIn(0f, 1f)
}

data class SkillBreakdown(
    val recognitionCount: Int,
    val recallAndContextCount: Int,
    val productionCount: Int,
    val listeningCount: Int,
    val knownCount: Int,
)

data class CoinBalanceSummary(
    val balance: Int,
    val earnedToday: Int,
    val dailyCap: Int,
)

data class ErrorEventSnapshot(
    val category: String,
    val sessionId: String,
    val createdAtMs: Long,
)

data class RecurringErrorPattern(
    val category: String,
    val errorCount: Int,
    val distinctSessions: Int,
    val latestEpochMs: Long,
)

/**
 * Pure domain logic for ZABONOMUZ's zero-willpower habits, comeback mode, backlog cap,
 * auto-capture, progressive hints, and adaptive notification cadence.
 */
object ZeroWillpowerEngine {
    const val DEFAULT_WEEKLY_GOAL_DAYS = 3
    const val DEFAULT_DAILY_DUE_CAP = 25
    const val COMEBACK_THRESHOLD_DAYS = 3
    const val DEFAULT_DAILY_COIN_CAP = 50
    const val REST_WEEKS_PER_QUARTER = 2
    const val QUIET_START_HOUR = 22
    const val QUIET_END_HOUR = 8

    fun isoWeekKey(date: LocalDate): String {
        val week = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        val year = date.get(IsoFields.WEEK_BASED_YEAR)
        return String.format(java.util.Locale.US, "%04d-W%02d", year, week)
    }

    /**
     * Computes weekly goal progress and a forgiving, pausing weekly streak.
     * Any day with >= 1 reviewed prompt counts as a valid learning day.
     */
    fun computeWeeklyHabit(
        logs: List<DailyStudySnapshot>,
        goalDays: Int = DEFAULT_WEEKLY_GOAL_DAYS,
        today: LocalDate = LocalDate.now(),
    ): WeeklyHabitProgress {
        val safeGoal = goalDays.coerceIn(1, 7)
        val activeDates = logs.filter { it.wordsReviewed > 0 || it.roundsCompleted > 0 }
            .mapNotNull { runCatching { LocalDate.parse(it.dateKey) }.getOrNull() }
            .toSet()

        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val thisWeekDays = activeDates.count { !it.isBefore(weekStart) && !it.isAfter(today) }

        val daysByWeek = activeDates.groupBy { isoWeekKey(it) }.mapValues { it.value.size }
        val earliestWeekStart = activeDates.minOrNull()?.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        var streakWeeks = 0
        var restUsed = 0
        var pausedThisWeek = false

        if (thisWeekDays >= safeGoal) {
            streakWeeks += 1
        }
        var cursor = weekStart.minusWeeks(1)
        for (i in 0 until 52) {
            if (earliestWeekStart == null || cursor.isBefore(earliestWeekStart)) break
            val wk = isoWeekKey(cursor)
            val cnt = daysByWeek[wk] ?: 0
            if (cnt >= safeGoal) {
                streakWeeks += 1
            } else if (i < 13 && restUsed < REST_WEEKS_PER_QUARTER) {
                // Automatic rest week pauses the streak instead of resetting it to zero.
                restUsed += 1
                if (i == 0) pausedThisWeek = true
            } else {
                break
            }
            cursor = cursor.minusWeeks(1)
        }

        return WeeklyHabitProgress(
            weekKey = isoWeekKey(today),
            goalDays = safeGoal,
            completedDaysThisWeek = thisWeekDays,
            weeklyStreakWeeks = streakWeeks,
            isPausedThisWeek = pausedThisWeek && thisWeekDays == 0,
            restWeeksRemainingQuarter = max(0, REST_WEEKS_PER_QUARTER - restUsed),
        )
    }

    /**
     * Detects a >= 3-day absence and builds a low-friction 7-card Comeback deck
     * (up to 5 confidence wins + 2 high-value due words) with an honest retention estimate.
     */
    fun buildComebackPlan(
        cards: List<WordProgressSnapshot>,
        logs: List<DailyStudySnapshot>,
        nowMs: Long,
        today: LocalDate = LocalDate.now(),
    ): ComebackPlan? {
        val latestDate = logs.filter { it.wordsReviewed > 0 }
            .mapNotNull { runCatching { LocalDate.parse(it.dateKey) }.getOrNull() }
            .maxOrNull() ?: return null

        val daysAway = (today.toEpochDay() - latestDate.toEpochDay()).toInt()
        if (daysAway < COMEBACK_THRESHOLD_DAYS) return null

        val activeCards = cards.filter { !it.isKnownSkipped && it.lastReviewedAtMs != null }
        if (activeCards.isEmpty()) {
            return ComebackPlan(daysAway = daysAway, retainedPercentEstimate = 85, cardIds = emptyList())
        }

        val retentions = activeCards.map { snap ->
            val lastMs = snap.lastReviewedAtMs!!
            val elapsed = max(0.0, (nowMs - lastMs).toDouble() / FsrsScheduler.DAY_MS)
            val r = FsrsScheduler.retrievability(max(1.0, snap.stabilityDays), elapsed)
            snap to r
        }
        val avgRetentionPct = (retentions.map { it.second }.average() * 100.0).roundToInt().coerceIn(55, 99)

        val easyWins = retentions.sortedByDescending { it.second }.take(5).map { it.first.entryId }
        val dueReviews = retentions.filter { it.first.nextReviewAtMs <= nowMs && it.first.entryId !in easyWins }
            .sortedBy { it.second }
            .take(2)
            .map { it.first.entryId }

        return ComebackPlan(
            daysAway = daysAway,
            retainedPercentEstimate = avgRetentionPct,
            cardIds = (easyWins + dueReviews).distinct().take(7),
        )
    }

    fun effectiveDueCap(dailyGoal: Int, isComebackMode: Boolean): Int =
        if (isComebackMode) 7 else dailyGoal.coerceIn(DEFAULT_DAILY_DUE_CAP, 50)

    fun capVisibleDueQueue(
        cards: List<WordProgressSnapshot>,
        logs: List<DailyStudySnapshot>,
        dailyGoal: Int,
        nowMs: Long,
        today: LocalDate = LocalDate.now(),
    ): List<WordProgressSnapshot> {
        val isComebackMode = buildComebackPlan(cards, logs, nowMs, today) != null
        return capVisibleDueQueue(cards, nowMs, cap = effectiveDueCap(dailyGoal, isComebackMode))
    }

    /** Caps visible due reviews so returning learners never see an intimidating backlog wall. */
    fun capVisibleDueQueue(
        cards: List<WordProgressSnapshot>,
        nowMs: Long,
        cap: Int = DEFAULT_DAILY_DUE_CAP,
    ): List<WordProgressSnapshot> {
        val safeCap = max(1, cap)
        return cards
            .filter { !it.isKnownSkipped && it.lastReviewedAtMs != null && it.nextReviewAtMs <= nowMs }
            .sortedBy { snap ->
                val lastMs = snap.lastReviewedAtMs!!
                val elapsed = max(0.0, (nowMs - lastMs).toDouble() / FsrsScheduler.DAY_MS)
                FsrsScheduler.retrievability(max(0.5, snap.stabilityDays), elapsed)
            }
            .take(safeCap)
    }

    /** Surfaces words looked up >= 2 times (or >= 1 when autoLearnAll is true) not yet in flashcards. */
    fun autoCaptureCandidateIds(
        lookupCountsByEntryId: Map<Long, Int>,
        existingFlashcardIds: Set<Long>,
        autoLearnAll: Boolean = false,
        limit: Int = 10,
    ): List<Long> {
        val threshold = if (autoLearnAll) 1 else 2
        return lookupCountsByEntryId.entries
            .filter { (id, count) -> count >= threshold && id !in existingFlashcardIds }
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
    }

    /** Progressive 3-tier hint builder: Tier 1 is always free; Tiers 2 & 3 are optional coin perks. */
    fun buildProgressiveHint(
        tier: ProgressiveHintTier,
        posLabel: String?,
        topic: String?,
        contextSentence: String?,
        targetAnswer: String,
    ): String = when (tier) {
        ProgressiveHintTier.CATEGORY -> listOfNotNull(posLabel?.takeIf { it.isNotBlank() }, topic?.takeIf { it.isNotBlank() })
            .joinToString(" · ")
            .ifBlank { "Core vocabulary" }
        ProgressiveHintTier.COLLOCATION -> contextSentence?.takeIf { it.isNotBlank() }
            ?: "Think of how \"${targetAnswer.length}-letter\" word fits the phrase."
        ProgressiveHintTier.FORM -> {
            val clean = targetAnswer.trim()
            if (clean.isEmpty()) "" else "${clean.first()}${"·".repeat(max(1, clean.length - 1))} (${clean.length})"
        }
    }

    fun realWorldMilestones(estimatedKnownWords: Int): List<RealWorldMilestone> = listOf(
        RealWorldMilestone("greetings", "milestone_greetings", 100, estimatedKnownWords, estimatedKnownWords >= 100),
        RealWorldMilestone("cafe", "milestone_cafe", 350, estimatedKnownWords, estimatedKnownWords >= 350),
        RealWorldMilestone("travel", "milestone_travel", 800, estimatedKnownWords, estimatedKnownWords >= 800),
        RealWorldMilestone("work", "milestone_work", 1600, estimatedKnownWords, estimatedKnownWords >= 1600),
        RealWorldMilestone("media", "milestone_media", 3000, estimatedKnownWords, estimatedKnownWords >= 3000),
    )

    fun nextNotificationCadence(
        current: NotificationCadence,
        ignoredStreakCount: Int,
        hadPositiveEngagement: Boolean,
    ): NotificationCadence = when {
        hadPositiveEngagement -> NotificationCadence.DAILY
        ignoredStreakCount >= 7 -> NotificationCadence.WEEKLY_SUMMARY
        ignoredStreakCount >= 3 -> NotificationCadence.EVERY_TWO_DAYS
        else -> current
    }

    fun isQuietHour(hourOfDay: Int): Boolean =
        hourOfDay >= QUIET_START_HOUR || hourOfDay < QUIET_END_HOUR

    fun computeSkillBreakdown(cards: List<WordProgressSnapshot>): SkillBreakdown {
        val active = cards.filter { !it.isKnownSkipped }
        return SkillBreakdown(
            recognitionCount = active.count { it.repetitions >= 1 },
            recallAndContextCount = active.count { it.masteryStage >= 2 || it.stabilityDays >= 4.0 },
            productionCount = active.count { it.masteryStage >= 3 || it.stabilityDays >= 14.0 },
            listeningCount = active.count { it.masteryStage >= 2 },
            knownCount = active.count { it.stabilityDays >= 21.0 },
        )
    }

    fun detectRecurringErrorPatterns(
        events: List<ErrorEventSnapshot>,
        minErrors: Int = 4,
        minSessions: Int = 2,
    ): List<RecurringErrorPattern> {
        if (events.isEmpty()) return emptyList()
        return events
            .filter { it.category.isNotBlank() && it.sessionId.isNotBlank() }
            .groupBy { it.category.trim() }
            .mapNotNull { (category, items) ->
                val distinctSessions = items.map { it.sessionId }.distinct().size
                if (items.size >= minErrors && distinctSessions >= minSessions) {
                    RecurringErrorPattern(
                        category = category,
                        errorCount = items.size,
                        distinctSessions = distinctSessions,
                        latestEpochMs = items.maxOf { it.createdAtMs },
                    )
                } else {
                    null
                }
            }
            .sortedWith(compareByDescending<RecurringErrorPattern> { it.errorCount }.thenByDescending { it.latestEpochMs })
    }
}
