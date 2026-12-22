package com.shohlabs.langlearn.data.settings

import java.time.LocalDate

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
) {
    fun record(today: LocalDate, now: Long, id: Long, unaided: Boolean, target: Int): PracticeMilestones {
        if (today < day || now <= 0 || now > Long.MAX_VALUE - DAY_MS || id <= 0 || target <= 0) return this
        val fresh = today > day
        if (!fresh && (id in items || items.size >= 50)) return this
        val sameWeek = today.minusDays(today.dayOfWeek.value - 1L) == day.minusDays(day.dayOfWeek.value - 1L)
        val priorDays = if (sameWeek) weekDays else 0
        val days = priorDays + if (fresh || items.isEmpty()) 1 else 0
        val ids = (if (fresh) emptySet() else items) + id
        val earned = (days == 3 && priorDays < 3) || ids.size == 50
        val history = when {
            target != goal || today.toEpochDay() - day.toEpochDay() > 1 -> emptyList()
            fresh && items.isNotEmpty() -> (previous + (items.size to independent)).takeLast(2)
            else -> previous
        }
        return PracticeMilestones(today, days, if (earned) maxOf(untilMs, now + DAY_MS) else untilMs,
            ids, (if (fresh) 0 else independent) + if (unaided) 1 else 0, target, history)
    }

    fun suggestion(today: LocalDate, target: Int): Int? {
        if (today != day || target != goal || previous.size != 2 || items.isEmpty()) return null
        val days = previous + (items.size to independent)
        val count = days.sumOf { it.first }
        val correct = days.sumOf { it.second }
        val ladder = listOf(5, 10, 15, 25, 35, 50)
        return when {
            days.all { it.first >= goal } && correct * 100 >= count * 80 -> ladder.firstOrNull { it > goal }
            days.all { it.first < goal } || correct * 100 < count * 65 -> ladder.lastOrNull { it < goal }
            else -> null
        }
    }

    fun encode() = listOf(day, weekDays, untilMs, independent, goal,
        previous.joinToString(",") { "${it.first}:${it.second}" }, items.sorted().joinToString(",")).joinToString("|")

    companion object {
        const val DAY_MS = 86_400_000L
        fun empty(day: LocalDate, goal: Int) = PracticeMilestones(day, 0, 0, emptySet(), 0, goal, emptyList())

        fun decode(raw: String): PracticeMilestones? = runCatching {
            require(raw.length in 1..1200)
            val parts = raw.split('|')
            require(parts.size == 7)
            val prior = parts[5].split(',').filter { it.isNotEmpty() }.map {
                it.substringBefore(':').toInt() to it.substringAfter(':').toInt()
            }
            val value = PracticeMilestones(LocalDate.parse(parts[0]), parts[1].toInt(), parts[2].toLong(),
                parts[6].split(',').map { it.toLong() }.toSet(), parts[3].toInt(), parts[4].toInt(), prior)
            require(value.day.year in 1..9999 && value.weekDays in 1..value.day.dayOfWeek.value &&
                value.untilMs >= 0 && value.goal > 0 && value.items.size in 1..50 && value.items.all { it > 0 } &&
                value.independent in 0..value.items.size && prior.size <= 2 &&
                prior.all { it.first in 1..50 && it.second in 0..it.first } && value.encode() == raw)
            value
        }.getOrNull()
    }
}
