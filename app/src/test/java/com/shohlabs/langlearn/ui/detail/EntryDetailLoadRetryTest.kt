package com.shohlabs.langlearn.ui.detail

import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.*
import org.junit.Test

class EntryDetailLoadRetryTest {
    private val owner = PracticeOwnership(SavedRowsOrigin("default","incarnation"),
        DictionaryMode.TJ_EN, "study-1", ProfileKind.ADULT, 1000L, true, Any())
    private val origin = DictionaryStudyOrigin(owner, DictionaryMode.TJ_EN, "mode-1")
    private val frame = PracticePresentation()

    @Test fun retryRequiresExactOriginalModeOriginAndPresentation() {
        fun admits(mode: DictionaryMode? = DictionaryMode.TJ_EN, observed: DictionaryStudyOrigin? = origin,
                   presented: PracticePresentation = frame) =
            sameEntryDetailRetryContext(DictionaryMode.TJ_EN, mode, origin, observed, frame, presented)
        assertTrue(admits())
        assertFalse(admits(mode = DictionaryMode.TJ_RU))
        assertFalse(admits(observed = null))
        assertFalse(admits(observed = origin.copy(dictionaryModeEpoch = "mode-2")))
        assertFalse(admits(observed = origin.copy(owner = owner.copy(learner = SavedRowsOrigin("default","new-incarnation")))))
        assertFalse(admits(presented = PracticePresentation()))
    }

    @Test fun publicReadRetryDoesNotAdoptNewOwnerOrigin() {
        assertTrue(sameEntryDetailRetryContext(DictionaryMode.TJ_EN, DictionaryMode.TJ_EN,
            null, null, frame, frame))
        assertFalse(sameEntryDetailRetryContext(DictionaryMode.TJ_EN, DictionaryMode.TJ_EN,
            null, origin, frame, frame))
    }
}
