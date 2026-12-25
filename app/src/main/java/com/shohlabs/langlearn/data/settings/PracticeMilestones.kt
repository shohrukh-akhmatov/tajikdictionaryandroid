package com.shohlabs.langlearn.data.settings

import java.time.LocalDate

internal enum class QualifiedPracticeActivity(val wireName: String) {
    WORD_GAME("word_game"),
    LOOKUP_TO_USE("lookup_to_use"),
    GRAMMAR("grammar"),
    FLUENCY("fluency");

    companion object {
        fun fromWire(value: String): QualifiedPracticeActivity? =
            entries.firstOrNull { it.wireName == value }
    }
}

/**
 * Durable qualified practice receipt emitted ONLY after a committed
 * learning transaction or verified activity persistence. Never constructed
 * from unconfirmed UI callbacks or imported/legacy totals.
 */
internal data class QualifiedPracticeReceipt(
    val receiptId: String,
    val activityKind: QualifiedPracticeActivity,
    val ownerId: String,
    val itemId: Long,
    val unaided: Boolean,
    val completedAtEpochMs: Long,
    val localDayKey: String,
    val isoWeekKey: String,
    val verifiedDurable: Boolean = true,
) {
    fun isValidFor(expectedOwnerId: String): Boolean {
        val validId = receiptId.isNotEmpty() && receiptId.length <= 128 &&
            receiptId.none { it == '|' || it == ',' || it == ';' || it == '\n' || it == '\r' }
        val day = runCatching { LocalDate.parse(localDayKey) }.getOrNull() ?: return false
        val validDay = day.year in 1..9999 && day.toString() == localDayKey
        val validWeek = validDay && isoWeekKey == isoWeekKeyOf(day)
        return verifiedDurable && validId && ownerId == expectedOwnerId &&
            validPendingPracticeOwnerId(ownerId) && itemId > 0L && completedAtEpochMs > 0L &&
            validDay && validWeek
    }

    fun encode(): String = listOf(
        receiptId,
        activityKind.wireName,
        ownerId,
        itemId.toString(),
        if (unaided) "1" else "0",
        completedAtEpochMs.toString(),
        localDayKey,
        isoWeekKey,
    ).joinToString(";")

    companion object {
        fun isoWeekKeyOf(day: LocalDate): String {
            val thursday = day.plusDays((4 - day.dayOfWeek.value).toLong())
            val weekYear = thursday.year
            val week = ((thursday.dayOfYear - 1) / 7) + 1
            return String.format(java.util.Locale.ROOT, "%04d-W%02d", weekYear, week)
        }

        fun decode(raw: String): QualifiedPracticeReceipt? = runCatching {
            val parts = raw.split(';')
            require(parts.size == 8)
            val activity = QualifiedPracticeActivity.fromWire(parts[1]) ?: return null
            val unaided = when (parts[4]) {
                "1" -> true
                "0" -> false
                else -> return null
            }
            val receipt = QualifiedPracticeReceipt(
                receiptId = parts[0],
                activityKind = activity,
                ownerId = parts[2],
                itemId = parts[3].toLong(),
                unaided = unaided,
                completedAtEpochMs = parts[5].toLong(),
                localDayKey = parts[6],
                isoWeekKey = parts[7],
                verifiedDurable = true,
            )
            require(receipt.isValidFor(receipt.ownerId) && receipt.encode() == raw)
            receipt
        }.getOrNull()
    }
}

/** Only acknowledged completions enter this local record. Never infer a grant from an
 * imported aggregate, exposure, or an unanswered prompt. Retain at most 50 IDs today. */
internal data class PracticeMilestones(
    val day: LocalDate,
    val weekDays: Int,
    val untilMs: Long,
    val items: Set<Long>,
    val independent: Int,
    val goal: Int,
    val previous: List<Pair<Int, Int>>,
    val lastObservedEpochMs: Long = 0L,
    val missedSessions: Int = 0,
    val missedDays: Int = 0,
    val appliedReceiptIds: Set<String> = emptySet(),
) {
    fun record(today: LocalDate, now: Long, id: Long, unaided: Boolean, target: Int): PracticeMilestones {
        if (today < day || now <= 0 || now > Long.MAX_VALUE - DAY_MS || id <= 0 || target <= 0) return this
        // Backward clock manipulation floor: never let a rolled-back clock re-grant or extend expiry.
        if (lastObservedEpochMs > 0L && now < lastObservedEpochMs) return this
        val fresh = today > day
        if (!fresh && (id in items || items.size >= 50)) return this
        val sameWeek = today.minusDays(today.dayOfWeek.value - 1L) == day.minusDays(day.dayOfWeek.value - 1L)
        val priorDays = if (sameWeek) weekDays else 0
        val days = priorDays + if (fresh || items.isEmpty()) 1 else 0
        val ids = (if (fresh) emptySet() else items) + id
        val earned = (days == 3 && priorDays < 3) || ids.size == 50
        val dayGap = (today.toEpochDay() - day.toEpochDay()).toInt()
        val history = when {
            target != goal || dayGap > 1 -> emptyList()
            fresh && items.isNotEmpty() -> (previous + (items.size to independent)).takeLast(2)
            else -> previous
        }
        val nextMissedDays = if (dayGap > 1) missedDays + (dayGap - 1) else missedDays
        val nextFloor = maxOf(lastObservedEpochMs, now)
        return PracticeMilestones(
            day = today,
            weekDays = days,
            untilMs = if (earned) maxOf(untilMs, now + DAY_MS) else untilMs,
            items = ids,
            independent = (if (fresh) 0 else independent) + if (unaided) 1 else 0,
            goal = target,
            previous = history,
            lastObservedEpochMs = nextFloor,
            missedSessions = missedSessions,
            missedDays = nextMissedDays,
            appliedReceiptIds = appliedReceiptIds,
        )
    }

    /**
     * Applies a verified durable receipt exactly once (idempotent by receiptId).
     * Rejects unverified callbacks, wrong owners, and rolled-back timestamps.
     */
    fun applyQualifiedReceipt(
        receipt: QualifiedPracticeReceipt,
        expectedOwnerId: String,
        target: Int,
    ): PracticeMilestones {
        if (!receipt.isValidFor(expectedOwnerId)) return this
        if (receipt.receiptId in appliedReceiptIds) return this
        val receiptDay = runCatching { LocalDate.parse(receipt.localDayKey) }.getOrNull() ?: return this
        if (receipt.isoWeekKey != QualifiedPracticeReceipt.isoWeekKeyOf(receiptDay)) return this
        if (lastObservedEpochMs > 0L && receipt.completedAtEpochMs < lastObservedEpochMs) return this
        val updated = record(receiptDay, receipt.completedAtEpochMs, receipt.itemId, receipt.unaided, target)
        // An unchanged projection is not a positive receipt application:
        // raw item-ID collisions, the daily cap, and rejected clock/date/goal
        // must not add a receipt marker or reset engagement state.
        if (updated === this) return this
        val boundedApplied = (updated.appliedReceiptIds + receipt.receiptId).toList().takeLast(MAX_APPLIED_RECEIPTS).toSet()
        return updated.copy(
            lastObservedEpochMs = maxOf(updated.lastObservedEpochMs, receipt.completedAtEpochMs),
            missedSessions = 0, // Completing a verified session resets consecutive missed sessions only.
            appliedReceiptIds = boundedApplied,
        )
    }

    /** Advances the monotonic clock floor without altering day progress or grants. */
    fun observeClock(nowEpochMs: Long): PracticeMilestones {
        if (nowEpochMs <= 0L || nowEpochMs <= lastObservedEpochMs) return this
        return copy(lastObservedEpochMs = nowEpochMs)
    }

    /** Tracks a genuinely missed planned session (distinct from calendar-day gaps). Never resets progress. */
    fun recordMissedPlannedSession(nowEpochMs: Long): PracticeMilestones {
        if (nowEpochMs <= 0L || (lastObservedEpochMs > 0L && nowEpochMs < lastObservedEpochMs)) return this
        return copy(
            lastObservedEpochMs = maxOf(lastObservedEpochMs, nowEpochMs),
            missedSessions = (missedSessions + 1).coerceAtMost(99),
        )
    }

    /** Tracks calendar days elapsed without practice without incrementing missedSessions or resetting progress. */
    fun observeCalendarDays(today: LocalDate, nowEpochMs: Long): PracticeMilestones {
        if (today <= day || nowEpochMs <= 0L || (lastObservedEpochMs > 0L && nowEpochMs < lastObservedEpochMs)) return this
        if (nowEpochMs == lastObservedEpochMs) return this
        val lastObsDay = if (lastObservedEpochMs > 0L) {
            java.time.Instant.ofEpochMilli(lastObservedEpochMs)
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
        } else {
            day
        }
        val baseDay = if (lastObsDay > day && lastObsDay <= today) lastObsDay else day
        val gap = (today.toEpochDay() - baseDay.toEpochDay()).toInt()
        return copy(
            lastObservedEpochMs = maxOf(lastObservedEpochMs, nowEpochMs),
            missedDays = if (gap > 0) (missedDays + gap).coerceAtMost(3650) else missedDays,
        )
    }

    /** Consent-gated lower-goal suggestion strictly for 3+ consecutive missed planned sessions. */
    fun missedSessionsSuggestion(): Int? {
        if (missedSessions < 3) return null
        return GOAL_LADDER.lastOrNull { it < goal }
    }

    /** Applies a goal change ONLY on explicit user consent and ONLY to a valid ladder step. */
    fun applyConsentedGoalChange(requestedGoal: Int, userConsented: Boolean): PracticeMilestones {
        if (!userConsented || requestedGoal !in GOAL_LADDER) return this
        return copy(goal = requestedGoal, missedSessions = 0, previous = emptyList())
    }

    /** Exact 24h grant active check using monotonic floor (backward clock skew cannot extend expiry). */
    fun isGrantActive(nowEpochMs: Long): Boolean {
        val effectiveNow = maxOf(nowEpochMs, lastObservedEpochMs)
        return untilMs > 0L && effectiveNow < untilMs
    }

    /** Effective ad-free state: child profiles always remain ad-free without milestone gating. */
    fun isEffectiveAdFree(nowEpochMs: Long, isChild: Boolean, hasPaidAdFree: Boolean): Boolean =
        isChild || hasPaidAdFree || isGrantActive(nowEpochMs)

    fun suggestion(today: LocalDate, target: Int): Int? {
        if (today != day || target != goal || previous.size != 2 || items.isEmpty()) return null
        val days = previous + (items.size to independent)
        val count = days.sumOf { it.first }
        val correct = days.sumOf { it.second }
        return when {
            days.all { it.first >= goal } && correct * 100 >= count * 80 -> GOAL_LADDER.firstOrNull { it > goal }
            days.all { it.first < goal } || correct * 100 < count * 65 -> GOAL_LADDER.lastOrNull { it < goal }
            else -> null
        }
    }

    fun encode(): String {
        val base = listOf(
            day, weekDays, untilMs, independent, goal,
            previous.joinToString(",") { "${it.first}:${it.second}" },
            items.sorted().joinToString(","),
        )
        val hasExtended = lastObservedEpochMs > 0L || missedSessions > 0 || missedDays > 0 || appliedReceiptIds.isNotEmpty()
        return if (!hasExtended) {
            base.joinToString("|")
        } else {
            (base + listOf(
                lastObservedEpochMs,
                missedSessions,
                missedDays,
                appliedReceiptIds.sorted().joinToString(","),
            )).joinToString("|")
        }
    }

    companion object {
        const val DAY_MS = 86_400_000L
        const val MAX_APPLIED_RECEIPTS = 64
        val GOAL_LADDER = listOf(5, 10, 15, 25, 35, 50)

        fun clampToLadder(goal: Int): Int =
            GOAL_LADDER.minByOrNull { kotlin.math.abs(it - goal) } ?: 5

        fun empty(day: LocalDate, goal: Int) = PracticeMilestones(day, 0, 0, emptySet(), 0, goal, emptyList())

        fun decode(raw: String): PracticeMilestones? = runCatching {
            require(raw.length in 1..16_384)
            val parts = raw.split('|')
            require(parts.size == 7 || parts.size == 11)
            val prior = parts[5].split(',').filter { it.isNotEmpty() }.map {
                it.substringBefore(':').toInt() to it.substringAfter(':').toInt()
            }
            val lastObserved = if (parts.size == 11) parts[7].toLong() else 0L
            val missedSess = if (parts.size == 11) parts[8].toInt() else 0
            val missedDayCount = if (parts.size == 11) parts[9].toInt() else 0
            val applied = if (parts.size == 11) {
                parts[10].split(',').filter { it.isNotEmpty() }.toSet()
            } else emptySet()
            val value = PracticeMilestones(
                day = LocalDate.parse(parts[0]),
                weekDays = parts[1].toInt(),
                untilMs = parts[2].toLong(),
                items = parts[6].split(',').map { it.toLong() }.toSet(),
                independent = parts[3].toInt(),
                goal = parts[4].toInt(),
                previous = prior,
                lastObservedEpochMs = lastObserved,
                missedSessions = missedSess,
                missedDays = missedDayCount,
                appliedReceiptIds = applied,
            )
            require(
                value.day.year in 1..9999 && value.weekDays in 1..value.day.dayOfWeek.value &&
                    value.untilMs >= 0 && value.goal > 0 && value.items.size in 1..50 && value.items.all { it > 0 } &&
                    value.independent in 0..value.items.size && prior.size <= 2 &&
                    prior.all { it.first in 1..50 && it.second in 0..it.first } &&
                    value.lastObservedEpochMs >= 0L && value.missedSessions in 0..99 &&
                    value.missedDays in 0..3650 && value.appliedReceiptIds.size <= MAX_APPLIED_RECEIPTS &&
                    value.appliedReceiptIds.all { it.isNotEmpty() && it.length <= 128 && it.none { c -> c == '|' || c == ',' } } &&
                    value.encode() == raw,
            )
            value
        }.getOrNull()
    }
}

/** Delimiters are part of the existing journal/receipt wire format. */
private fun validPendingPracticeOwnerId(value: String): Boolean =
    value.isNotBlank() && value.none { it == ';' || it == '\n' || it == '\r' }

internal enum class PendingPracticeAdmission {
    ADDED, EXACT_ALREADY_PENDING, CONFLICT, FULL, INVALID,
}

internal data class PendingPracticeEnqueue(
    val disposition: PendingPracticeAdmission,
    val journal: PendingPracticeReceiptJournal,
)

/** Outcome of the local journal transaction, not a grade or reward acknowledgment. */
internal enum class PracticeJournalWrite {
    CONFIRMED, FULL, CONFLICT, INVALID, MALFORMED, HELD, UNCONFIRMED,
}

/**
 * Owner-scoped pending receipts awaiting the separate milestone projection.
 * A full, malformed, or unadmitted journal is held for explicit recovery.
 * This does not itself close the earlier grade-to-journal crash window.
 */
internal data class PendingPracticeReceiptJournal(
    val ownerId: String,
    val pending: List<QualifiedPracticeReceipt> = emptyList(),
) {
    private fun canonical(): Boolean =
        validPendingPracticeOwnerId(ownerId) && pending.size <= MAX_PENDING &&
            pending.all { it.isValidFor(ownerId) } &&
            pending.map { it.receiptId }.toSet().size == pending.size

    fun admit(receipt: QualifiedPracticeReceipt): PendingPracticeEnqueue {
        if (!canonical() || !receipt.isValidFor(ownerId)) {
            return PendingPracticeEnqueue(PendingPracticeAdmission.INVALID, this)
        }
        val existing = pending.singleOrNull { it.receiptId == receipt.receiptId }
        if (existing != null) {
            val disposition = if (existing == receipt) PendingPracticeAdmission.EXACT_ALREADY_PENDING
                else PendingPracticeAdmission.CONFLICT
            return PendingPracticeEnqueue(disposition, this)
        }
        if (pending.size >= MAX_PENDING) {
            return PendingPracticeEnqueue(PendingPracticeAdmission.FULL, this)
        }
        return PendingPracticeEnqueue(PendingPracticeAdmission.ADDED, copy(pending = pending + receipt))
    }

    /**
     * A newly generated WordGame receipt cannot contribute another item to this
     * exact current-day, already-counted/capped local benefit projection.
     * This is NOT proof that an existing pending receipt was applied, or that
     * two numeric item IDs describe equivalent activity. Never retire prior
     * journal rows here. Only the immediate new admission may be skipped.
     */
    fun skipsNewWordGameBenefit(
        receipt: QualifiedPracticeReceipt,
        milestones: PracticeMilestones,
        target: Int,
        observedDay: LocalDate,
        observedAtMs: Long,
    ): Boolean =
        canonical() && receipt.activityKind == QualifiedPracticeActivity.WORD_GAME &&
            receipt.isValidFor(ownerId) && pending.none { it.receiptId == receipt.receiptId } &&
            receipt.localDayKey == observedDay.toString() && milestones.day == observedDay &&
            receipt.completedAtEpochMs == observedAtMs &&
            observedAtMs in 1L..(Long.MAX_VALUE - PracticeMilestones.DAY_MS) &&
            observedAtMs >= milestones.lastObservedEpochMs && target > 0 &&
            (receipt.itemId in milestones.items || milestones.items.size == 50)

    /** Compatibility convenience only; actual storage callers use explicit admit(). */
    fun enqueue(receipt: QualifiedPracticeReceipt): PendingPracticeReceiptJournal = admit(receipt).journal

    /**
     * Plans an atomic projection + pending journal update. Only a positively
     * applied exact receipt can leave the journal. A bounded historical ID
     * marker is not an exact payload proof; an unchanged numeric item count
     * is not proof of an equivalent activity. Keep these, old-day receipts,
     * future-clock receipts and other refused rows, without retroactive grants.
     *
     * The caller must commit BOTH results together; a false confirmation
     * returns the original values unchanged.
     */
    fun replayOnto(
        milestones: PracticeMilestones,
        target: Int,
        persistConfirmed: Boolean,
        observedDay: LocalDate,
        observedAtMs: Long,
    ): Pair<PracticeMilestones, PendingPracticeReceiptJournal> {
        if (!persistConfirmed || !canonical() || observedAtMs <= 0L ||
            observedDay.year !in 1..9999) return milestones to this
        var current = milestones
        val retained = mutableListOf<QualifiedPracticeReceipt>()
        for (receipt in pending) {
            if (receipt.localDayKey != observedDay.toString() ||
                receipt.completedAtEpochMs > observedAtMs) {
                retained += receipt
                continue
            }
            val next = current.applyQualifiedReceipt(receipt, ownerId, target)
            if (next === current || receipt.receiptId !in next.appliedReceiptIds) {
                retained += receipt
            } else {
                current = next
            }
        }
        return current to if (retained == pending) this else copy(pending = retained)
    }

    fun encode(): String = (listOf(ownerId) + pending.map { it.encode() }).joinToString("\n")

    companion object {
        const val MAX_PENDING = 64

        fun decode(raw: String, expectedOwnerId: String): PendingPracticeReceiptJournal? = runCatching {
            require(validPendingPracticeOwnerId(expectedOwnerId))
            // Bound work before split; exact receipt ID, owner and fixed wire fields.
            val maxLength = expectedOwnerId.length.toLong() +
                MAX_PENDING.toLong() * (expectedOwnerId.length.toLong() + 256L)
            require(raw.length.toLong() <= maxLength)
            val lines = raw.split('\n')
            require(lines.size in 1..(MAX_PENDING + 1) && lines[0] == expectedOwnerId)
            val receipts = lines.drop(1).map { line ->
                QualifiedPracticeReceipt.decode(line) ?: return null
            }
            val journal = PendingPracticeReceiptJournal(expectedOwnerId, receipts)
            require(journal.canonical() && journal.encode() == raw)
            journal
        }.getOrNull()
    }
}
