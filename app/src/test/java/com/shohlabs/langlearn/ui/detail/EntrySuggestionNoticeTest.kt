package com.shohlabs.langlearn.ui.detail

import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntrySuggestionNoticeTest {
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
    fun unavailableNoticeRequiresOriginalRegisteredAdultAndExactRender() {
        assertTrue(admitsEntrySuggestionNotice(owner, origin, frame, frame, DictionaryMode.TJ_EN, true, true))
        assertFalse(admitsEntrySuggestionNotice(null, origin, frame, frame, DictionaryMode.TJ_EN, true, true))
        assertFalse(admitsEntrySuggestionNotice(owner, null, frame, frame, DictionaryMode.TJ_EN, true, true))
        assertFalse(admitsEntrySuggestionNotice(owner, origin, frame, PracticePresentation(savedEpoch = "current"), DictionaryMode.TJ_EN, true, true))
        assertFalse(admitsEntrySuggestionNotice(owner, origin, frame, frame, DictionaryMode.TJ_RU, true, true))
        assertFalse(admitsEntrySuggestionNotice(owner, origin, frame, frame, DictionaryMode.TJ_EN, false, true))
        assertFalse(admitsEntrySuggestionNotice(owner, origin, frame, frame, DictionaryMode.TJ_EN, true, false))
        val child = owner.copy(kind = ProfileKind.CHILD)
        assertFalse(admitsEntrySuggestionNotice(child, origin.copy(owner = child), frame, frame, DictionaryMode.TJ_EN, true, true))
        val guest = owner.copy(registered = false)
        assertFalse(admitsEntrySuggestionNotice(guest, origin.copy(owner = guest), frame, frame, DictionaryMode.TJ_EN, true, true))
        val replaced = owner.copy(learner = SavedRowsOrigin("learner", "replacement"))
        assertFalse(admitsEntrySuggestionNotice(owner, origin.copy(owner = replaced), frame, frame, DictionaryMode.TJ_EN, true, true))
    }
}
