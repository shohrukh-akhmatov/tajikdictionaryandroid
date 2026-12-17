package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.domain.model.LearningSlotKey
import com.shohlabs.langlearn.domain.model.TodayLearningSlot
import org.junit.Test

class PreviewEditTest {
    @Test
    fun sameFrameTypingAndSubmissionUseLatestDraftAndRejectLateCallbacks() {
        val frame = TodayLearningSlot(LearningSlotKey("one", "sample"), "a", mapOf("text" to 1))
        val submitted = frame.previewEdit(frame) { it.edit("ab") }
            .previewEdit(frame) { it.edit(it.draft, it.answers + ("q0" to 1)) }
            .previewEdit(frame) { it.edit("abc") }
            .previewEdit(frame) { it.submitFirst(10) }
        check(submitted.submission == TodayLearningSlot.Submission("abc", 10))
        check(submitted.answers["q0"] == 1)
        check(submitted.previewEdit(frame) { it.edit("late") } == submitted)
        val checked = submitted.previewEdit(submitted) { it.selfCheck(1) }
        check(checked.previewEdit(submitted) { it.edit("late") } == checked)
        val other = frame.copy(key = frame.key.copy(profileId = "two"))
        check(other.previewEdit(frame) { it.submitFirst(11) } == other)
    }
}
