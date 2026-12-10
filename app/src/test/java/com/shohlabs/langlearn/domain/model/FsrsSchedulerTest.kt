package com.shohlabs.langlearn.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("UNCHECKED_CAST")
class FsrsSchedulerTest {
    private val vectors: Map<String, Any?> by lazy {
        WeeklyJson.parse(specFile("fsrs_vectors.json").readText()) as Map<String, Any?>
    }

    private fun arr(v: Any?): List<Any?> = v as List<Any?>
    private fun obj(v: Any?): Map<String, Any?> = v as Map<String, Any?>
    private fun num(v: Any?): Double = (v as Number).toDouble()
    private fun intVal(v: Any?): Int = (v as Number).toInt()

    @Test
    fun matchesSharedInitialCases() {
        val now = 1_700_000_000_000L
        for (raw in arr(vectors["initialCases"])) {
            val row = obj(raw)
            val ratingGrade = intVal(row["rating"])
            val rating = FsrsRating.entries.first { it.grade == ratingGrade }
            val exp = obj(row["expected"])

            val res = FsrsScheduler.review(FsrsState(), rating, elapsedDays = 0.0, nowMs = now)
            assertEquals(num(exp["stability"]), res.state.stabilityDays, 1e-4)
            assertEquals(num(exp["difficulty"]), res.state.difficulty, 1e-4)
            assertEquals(intVal(exp["reps"]), res.state.reps)
            assertEquals(intVal(exp["lapses"]), res.state.lapses)
            assertEquals(intVal(exp["intervalDays"]), res.intervalDays)
        }
    }

    @Test
    fun matchesSharedSequenceAndRetrievabilityCases() {
        val now = 1_700_000_000_000L
        for (raw in arr(vectors["sequenceCases"])) {
            val row = obj(raw)
            val inp = obj(row["input"])
            val exp = obj(row["expected"])
            val state = FsrsState(
                stabilityDays = num(inp["stability"]),
                difficulty = num(inp["difficulty"]),
                reps = intVal(inp["reps"]),
                lapses = intVal(inp["lapses"]),
            )
            val ratingGrade = intVal(row["rating"])
            val rating = FsrsRating.entries.first { it.grade == ratingGrade }
            val res = FsrsScheduler.review(state, rating, num(row["elapsedDays"]), now)
            assertEquals(num(exp["stability"]), res.state.stabilityDays, 1e-4)
            assertEquals(num(exp["difficulty"]), res.state.difficulty, 1e-4)
            assertEquals(intVal(exp["reps"]), res.state.reps)
            assertEquals(intVal(exp["lapses"]), res.state.lapses)
            assertEquals(intVal(exp["intervalDays"]), res.intervalDays)
        }

        for (raw in arr(vectors["retrievabilityCases"])) {
            val row = obj(raw)
            val actual = FsrsScheduler.retrievability(num(row["stability"]), num(row["elapsedDays"]))
            assertEquals(num(row["expected"]), actual, 1e-4)
        }
    }

    @Test
    fun legacySm2AndSkillBasedKnownGating() {
        val migrated = FsrsScheduler.fromLegacySm2(repetitions = 4, intervalDays = 18, easeFactor = 2.4, lapses = 0)
        assertEquals(18.0, migrated.stabilityDays, 1e-6)
        assertEquals(VocabState.REVIEW, migrated.vocabState)

        // Recognition alone does NOT promote to KNOWN even at high stability.
        val recogOnly = FsrsScheduler.review(
            current = FsrsState(stabilityDays = 25.0, difficulty = 2.0, reps = 2, lapses = 0, vocabState = VocabState.REVIEW),
            rating = FsrsRating.GOOD,
            elapsedDays = 20.0,
            nowMs = 1_700_000_000_000L,
            skill = LearningSkill.RECOGNITION,
        )
        assertTrue(recogOnly.state.stabilityDays >= 21.0)
        assertNotEquals(VocabState.KNOWN, recogOnly.state.vocabState)

        // Production or Context review with >= 21d stability promotes to KNOWN.
        val produced = FsrsScheduler.review(
            current = recogOnly.state,
            rating = FsrsRating.GOOD,
            elapsedDays = 20.0,
            nowMs = 1_700_000_000_000L,
            skill = LearningSkill.PRODUCTION,
        )
        assertEquals(VocabState.KNOWN, produced.state.vocabState)
    }
}
