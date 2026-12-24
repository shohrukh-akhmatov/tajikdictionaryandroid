package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.GrammarItem
import com.shohlabs.langlearn.domain.model.GrammarItemType
import com.shohlabs.langlearn.domain.model.GrammarTest
import com.shohlabs.langlearn.domain.model.GrammarTopicDetail
import com.shohlabs.langlearn.domain.model.GrammarTopicIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class GrammarMasteryContinuationTest {
    private val topicID = "A0-U02-T01"
    private val testID = "$topicID-TEST"
    private val goodItem = GrammarItem("$testID-01", GrammarItemType.MCQ, "Choose the article.",
        options = listOf("a", "an"), answer = "an")
    private val validItems = listOf(
        goodItem, goodItem.copy(id = "$testID-02"),
        goodItem.copy(id = "$testID-03", type = GrammarItemType.TRUE_FALSE, boolAnswer = true),
        goodItem.copy(id = "$testID-04", type = GrammarItemType.TRUE_FALSE, boolAnswer = false),
        goodItem.copy(id = "$testID-05", type = GrammarItemType.GAP_FILL, blanks = listOf(listOf("an"))),
        goodItem.copy(id = "$testID-06", type = GrammarItemType.GAP_FILL, blanks = listOf(listOf("a"))),
    )
    private val validTest = GrammarTest(testID, "topic", topicID, 0.8, "", validItems)
    private fun topic(test: GrammarTest? = validTest) = GrammarTopicDetail(
        GrammarTopicIndex(topicID, "A0-U02", "A0", "Articles", "", emptyList(),
            emptyList(), emptyList(), 10, emptyList()), emptyMap(), emptyList(), test,
    )

    @Test fun exactTopicTestIdentityAndAnswerMetadataRequired() {
        assertEquals(topicID, grammarMasteryTarget(topic(), topicID))
        assertNull(grammarMasteryTarget(topic(), "A0-U02-T02"))
        assertNull(grammarMasteryTarget(topic(null), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(scope = "unit")), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(targetId = "other")), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(id = "different")), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(passMark = Double.NaN)), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(passMark = 0.79)), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(passMark = 0.81)), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(items = emptyList())), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(items = validItems.dropLast(1))), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(items = validItems.map {
            it.copy(type = GrammarItemType.MCQ, options = goodItem.options, answer = goodItem.answer)
        })), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(items = listOf(goodItem, goodItem) + validItems.drop(2))), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(items = listOf(goodItem.copy(answer = "the")) + validItems.drop(1))), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(items = listOf(goodItem.copy(type = GrammarItemType.FREE_WRITE)) + validItems.drop(1))), topicID))
        assertNull(grammarMasteryTarget(topic(validTest.copy(items = listOf(goodItem.copy(id = "unrelated")) + validItems.drop(1))), topicID))
    }

    @Test fun onlyConfirmedOwnPracticeResultAllowsFreshTestNavigation() {
        val ack = UserDataRepository.GrammarExerciseOutcome.Committed("attempt", null)
        fun qualifies(outcome: UserDataRepository.GrammarExerciseOutcome? = ack,
                      scope: String = "practice", practice: String = "$topicID-P2",
                      topic: String? = topicID, ownerAttempt: String? = "attempt") =
            grammarMasteryResultMatches(scope, practice, topic, ownerAttempt, outcome)
        assertTrue(qualifies())
        assertTrue(qualifies(practice = "$topicID-P4"))
        assertFalse(qualifies(outcome = null))
        assertFalse(qualifies(outcome = UserDataRepository.GrammarExerciseOutcome.Unknown))
        assertFalse(qualifies(outcome = UserDataRepository.GrammarExerciseOutcome.Denied))
        assertFalse(qualifies(outcome = ack.copy(passed = true)))
        assertFalse(qualifies(ownerAttempt = "replacement"))
        assertFalse(qualifies(ownerAttempt = null))
        assertFalse(qualifies(scope = "unit_review"))
        assertFalse(qualifies(practice = "$topicID-P5"))
        assertFalse(qualifies(topic = "A0-U02-T02"))
        assertFalse(qualifies(topic = null))
    }

    @Test fun actualPackagedTopicMasteryTestIsAvailable() = runBlocking {
        val course = listOf("../shared/dist/grammar_course.json", "shared/dist/grammar_course.json")
            .map(::File).first { it.exists() }
        val repo = GrammarRepository(openCourseStream = { course.inputStream() }, io = Dispatchers.IO)
        val actual = requireNotNull(repo.loadTopic(topicID))
        assertEquals(topicID, grammarMasteryTarget(actual, topicID))
        assertTrue(actual.practice.all { grammarPracticeMayNavigateToMastery("practice", it.id, topicID) })
    }
}
