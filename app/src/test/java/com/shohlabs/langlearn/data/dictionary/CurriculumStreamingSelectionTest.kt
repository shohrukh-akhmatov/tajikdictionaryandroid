package com.shohlabs.langlearn.data.dictionary

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class CurriculumStreamingSelectionTest {
    // Frozen reference of the old list-based selection, deliberately independent
    // of the new streaming implementation.
    private fun oldSelect(
        ordered: List<CurriculumMeta>, excludingIds: Set<Long>, offset: Int,
        limit: Int, preferCloze: Boolean,
    ): List<CurriculumMeta> {
        if (limit <= 0) return emptyList()
        val unexcluded = if (excludingIds.isEmpty()) ordered else ordered.filter { it.id !in excludingIds }
        if (offset <= 0) return unexcluded.take(limit)
        fun rotate(rows: List<CurriculumMeta>): List<CurriculumMeta> =
            rows.filter { it.curriculumRank > offset } + rows.filter { it.curriculumRank <= offset }
        return if (preferCloze) (rotate(unexcluded.filter { it.hasCloze }) +
            rotate(unexcluded.filterNot { it.hasCloze })).take(limit)
        else rotate(unexcluded).take(limit)
    }

    @Test fun deterministicRandomizedOrdersAndLimitsMatchOldSelection() {
        val random = Random(87431)
        repeat(3000) {
            val rows = List(random.nextInt(0, 120)) {
                val rank = random.nextInt(-2, 50)
                CurriculumMeta(random.nextLong(1L, 60L), rank, random.nextBoolean(), rank, random.nextBoolean())
            }
            val ordered = when (random.nextInt(3)) {
                0 -> rows.sortedBy { it.curriculumRank }
                1 -> rows.sortedWith(compareByDescending<CurriculumMeta> { it.hasCloze }.thenBy { it.curriculumRank })
                else -> rows
            }
            val excluded = (1L..60L).filter { random.nextInt(4) == 0 }.toSet()
            val offset = listOf(Int.MIN_VALUE, -1, 0, 1, 25, 49, Int.MAX_VALUE, random.nextInt(0, 55)).random(random)
            val limit = listOf(-1, 0, 1, 3, 10, 50, 200, Int.MAX_VALUE).random(random)
            for (cloze in listOf(false, true)) {
                val expected = oldSelect(ordered, excluded, offset, limit, cloze)
                assertEquals(expected, DictionaryRepository.selectCurriculumStream(
                    ordered.asSequence(), excluded, offset, limit, cloze))
                assertEquals(expected, DictionaryRepository.selectCurriculum(ordered, excluded, offset, limit, cloze))
            }
        }
    }

    @Test fun zeroLimitNeverConsumesCursorAndZeroOffsetStopsAtChosenPrefix() {
        var read = 0
        fun source() = generateSequence(1L) { it + 1L }.take(10_000).map {
            read++
            CurriculumMeta(it, it.toInt(), true, it.toInt(), false)
        }
        assertTrue(DictionaryRepository.selectCurriculumStream(source(), emptySet(), 0, 0).isEmpty())
        assertEquals(0, read)
        assertEquals(listOf(3L, 4L, 5L), DictionaryRepository.selectCurriculumStream(
            source(), setOf(1L, 2L), 0, 3).map { it.id })
        assertEquals(5, read)
    }

    @Test fun priorityBucketFullStopsBeforeLowerPriorityRows() {
        var read = 0
        val source = generateSequence(1L) { it + 1L }.take(10_000).map {
            read++
            CurriculumMeta(it, it.toInt(), true, it.toInt(), true)
        }
        assertEquals(listOf(21L, 22L, 23L), DictionaryRepository.selectCurriculumStream(
            source, emptySet(), 20, 3, preferCloze = true).map { it.id })
        assertEquals(23, read)
    }
}
