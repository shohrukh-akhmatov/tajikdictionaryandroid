package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnAggregateSourceAdmissionTest {
    private val owner = PracticeOwnership(
        learner = SavedRowsOrigin("learner", "activation"),
        mode = DictionaryMode.TJ_EN, studyModeEpoch = "mode", kind = ProfileKind.ADULT,
        createdAtMs = 1L, registered = true, settingsIdentity = Any(),
    )
    private val frame = PracticePresentation()
    private val witness = Any()

    private fun admitted(rendered: PracticeOwnership? = owner,
                         source: PracticeOwnership = owner,
                         receipt: PracticeOwnership = owner,
                         shownFrame: PracticePresentation = frame,
                         actualFrame: PracticePresentation = frame,
                         observedWitness: Any? = witness,
                         actualWitness: Any? = witness,
                         attachment: Boolean = true, mount: Boolean = true): Boolean =
        admitsLearnSourcePresentation(rendered, source, receipt, shownFrame, actualFrame,
            witness, observedWitness, actualWitness, attachment, mount)

    @Test fun summaryAndOptionsRequireSameOwnerFrameAndPhysicalStore() {
        assertTrue(admitted())
        assertTrue(admitted(rendered = owner.copy()))
        assertFalse(admitted(rendered = null))
        assertFalse(admitted(source = owner.copy(learner = SavedRowsOrigin("other", "activation"))))
        assertFalse(admitted(receipt = owner.copy(learner = SavedRowsOrigin("learner", "restored"))))
        assertFalse(admitted(rendered = owner.copy(studyModeEpoch = "back-again")))
        assertFalse(admitted(source = owner.copy(settingsIdentity = Any())))
        assertFalse(admitted(actualFrame = PracticePresentation()))
        assertFalse(admitted(observedWitness = null))
        assertFalse(admitted(actualWitness = Any()))
        assertFalse(admitted(observedWitness = Any()))
        assertFalse(admitted(attachment = false))
        assertFalse(admitted(mount = false))
    }

    @Test fun newExplicitModeCanUseItsOwnFreshSourceButOldModeCannotFollow() {
        val changed = owner.copy(mode = DictionaryMode.UZ_EN, studyModeEpoch = "new-mode")
        val newFrame = PracticePresentation()
        assertFalse(admitted(rendered = changed, shownFrame = newFrame, actualFrame = newFrame))
        assertTrue(admitted(rendered = changed, source = changed, receipt = changed,
            shownFrame = newFrame, actualFrame = newFrame))
    }
}
