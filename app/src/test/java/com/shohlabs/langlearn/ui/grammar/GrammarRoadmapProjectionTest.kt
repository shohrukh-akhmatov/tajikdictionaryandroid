package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.data.user.GrammarRoadmapTopicProgress
import com.shohlabs.langlearn.domain.model.GrammarCourseIndex
import com.shohlabs.langlearn.domain.model.GrammarTopicIndex
import com.shohlabs.langlearn.domain.model.GrammarUnitIndex
import org.junit.Assert.*
import org.junit.Test

class GrammarRoadmapProjectionTest {
    private val topic = GrammarTopicIndex("topic", "unit", "A1", "title", "goal",
        emptyList(), emptyList(), emptyList(), 10, emptyList())
    private val unit = GrammarUnitIndex("unit", "A1", "title", "theme", emptyList(), 10, listOf(topic))
    private val course = GrammarCourseIndex(1, "course", emptyList(), listOf(unit), 1, 1)
    private val row = GrammarRoadmapTopicProgress("topic", "unit", "A1", 1, 80, true, 25L)

    @Test fun confirmedEmptyIsDistinctFromConflictingKnownTopic() {
        assertEquals(emptyMap<String, GrammarRoadmapTopicProgress>(), roadmapProgressForCourse(course, emptyList()))
        assertEquals(mapOf("topic" to row), roadmapProgressForCourse(course, listOf(row)))
        assertNull(roadmapProgressForCourse(course, listOf(row.copy(unitId = "other"))))
        assertNull(roadmapProgressForCourse(course, listOf(row.copy(levelId = "B1"))))
        assertNull(roadmapProgressForCourse(course, listOf(row, row)))
        assertNull(roadmapProgressForCourse(course, listOf(row.copy(bestScorePct = 101))))
        assertNull(roadmapProgressForCourse(course, listOf(row.copy(nextReviewAtMs = -1L))))
    }

    @Test fun historicalUnknownTopicIsNotReassignedToCurrentCurriculum() {
        assertEquals(mapOf("topic" to row),
            roadmapProgressForCourse(course, listOf(row.copy(topicId = "old"), row)))
    }
}
