package com.shohlabs.langlearn.ui.ai

import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiReportUnavailableNoticeTest {
    private val owner = PracticeOwnership(
        learner = SavedRowsOrigin("learner", "current"),
        mode = DictionaryMode.TJ_EN,
        studyModeEpoch = "study-direction",
        kind = ProfileKind.ADULT,
        createdAtMs = 100L,
        registered = true,
        settingsIdentity = Any(),
    )
    private val frame = PracticePresentation(savedEpoch = "current")
    private val origin = DictionaryStudyOrigin(owner, DictionaryMode.TJ_EN, "dictionary-direction")

    @Test
    fun noticeRequiresOriginalCurrentRegisteredAdultWithLocalResponse() {
        assertTrue(admitsAiReportUnavailableNotice(origin, origin, frame, frame, frame, true, true, true))
        assertFalse(admitsAiReportUnavailableNotice(null, origin, frame, frame, frame, true, true, true))
        assertFalse(admitsAiReportUnavailableNotice(origin, null, frame, frame, frame, true, true, true))
        assertFalse(admitsAiReportUnavailableNotice(origin, origin.copy(dictionaryModeEpoch = "replacement"), frame, frame, frame, true, true, true))
        assertFalse(admitsAiReportUnavailableNotice(origin, origin, frame, frame, PracticePresentation(savedEpoch = "current"), true, true, true))
        assertFalse(admitsAiReportUnavailableNotice(origin, origin, frame, frame, frame, false, true, true))
        assertFalse(admitsAiReportUnavailableNotice(origin, origin, frame, frame, frame, true, false, true))
        assertFalse(admitsAiReportUnavailableNotice(origin, origin, frame, frame, frame, true, true, false))
        val child = origin.copy(owner = owner.copy(kind = ProfileKind.CHILD))
        assertFalse(admitsAiReportUnavailableNotice(child, child, frame, frame, frame, true, true, true))
        val guest = origin.copy(owner = owner.copy(registered = false))
        assertFalse(admitsAiReportUnavailableNotice(guest, guest, frame, frame, frame, true, true, true))
        val replacement = origin.copy(owner = owner.copy(learner = SavedRowsOrigin("learner", "replacement")))
        assertFalse(admitsAiReportUnavailableNotice(origin, replacement, frame, frame, frame, true, true, true))
    }
}
