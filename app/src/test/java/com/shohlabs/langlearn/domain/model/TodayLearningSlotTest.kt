package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.domain.model.TodayLearningSlot.Next
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TodayLearningSlotTest {
    private val key = LearningSlotKey("alpha", "sample")
    private val start = 1234L
    private val due = start + 604_800_000L

    @Test
    fun pendingDraftIsScopedToProfileAndFixture() {
        val selections = mutableMapOf("question" to 1)
        val pending = TodayLearningSlot(key).edit("partial", selections)
        selections.clear()
        val records = mapOf(key to pending)
        check(records[key.copy(profileId = "beta")] == null)
        check(records[key.copy(fixtureId = "other")] == null)
        check(pending.answers["question"] == 1 && pending.draft == "partial")
        check(pending.next(due) == Next.RESUME)
        check(pending.submitProbe("early", due) == pending)
        check(!pending.edit(" ").submitFirst(start).canReview)
        for (invalid in listOf(-1, 3)) {
            check(runCatching { pending.submitFirst(start).selfCheck(invalid) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun revisionBeforeSelfCheckCannotReplaceFirstSubmission() {
        val draft = TodayLearningSlot(key).edit("unaided")
        check(!draft.canReview && draft.selfCheck(1) == draft)
        val submitted = draft.submitFirst(start)
        check(submitted.canReview && submitted.score == null)
        check(submitted.next(due) == Next.RESUME)
        val revised = submitted.edit("revised").submitFirst(start + 100)
        val checked = revised.selfCheck(1).submitFirst(start + 200).selfCheck(2)
        check(checked.draft == "revised")
        check(checked.submission == TodayLearningSlot.Submission("unaided", start))
        check(checked.next(due - 1) == Next.RETRY)
        check(checked.next(due) == Next.RETRIEVE)
    }

    @Test
    fun explicitScoreControlsRecommendationUntilExactlySevenDays() {
        listOf(Next.GUIDED, Next.RETRY, Next.CONTINUE).forEachIndexed { score, expected ->
            val checked = TodayLearningSlot(key).edit("first").submitFirst(start).selfCheck(score)
            val edited = checked.edit("revision").selfCheck((score + 1) % 3)
            check(edited.draft == "revision")
            check(edited.submission == TodayLearningSlot.Submission("first", start))
            check(edited.submission?.probeDueAt == due)
            check(edited.next(due - 1) == expected)
            check(edited.submitProbe("early", due - 1) == edited)
            check(edited.next(due) == Next.RETRIEVE)
            check(edited.next(due + 1) == Next.RETRIEVE)
            check(edited.submitProbe(" ", due) == edited)
            val done = edited.submitProbe("response", due)
            check(done.probeResponse == "response")
            check(done.submitProbe("duplicate", due + 1) == done)
            check(done.edit("later").selfCheck(0).next(due + 604_800_000L) == Next.CONTINUE)
        }
    }

    @Test
    fun candidateSlotKeyScopesUnambiguouslyByProfileCandidateAndRevision() {
        val k1 = LearningSlotKey.forCandidate("p1", "a:b", "c")
        val k2 = LearningSlotKey.forCandidate("p1", "a", "b:c")
        val k3 = LearningSlotKey.forCandidate("p2", "a:b", "c")
        assertNotEquals(k1, k2)
        assertNotEquals(k1, k3)
        check(runCatching { LearningSlotKey.forCandidate(" ", "cand", "rev") }.exceptionOrNull() is IllegalArgumentException)
        check(runCatching { LearningSlotKey.forCandidate("p1", " ", "rev") }.exceptionOrNull() is IllegalArgumentException)
        check(runCatching { LearningSlotKey.forCandidate("p1", "cand", " ") }.exceptionOrNull() is IllegalArgumentException)
    }
}
