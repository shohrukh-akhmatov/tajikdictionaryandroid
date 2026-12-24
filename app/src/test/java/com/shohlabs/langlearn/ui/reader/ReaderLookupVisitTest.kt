package com.shohlabs.langlearn.ui.reader

import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.*
import org.junit.Test

class ReaderLookupVisitTest {
    @Test fun staleRouteOwnerAndTextOrModeCannotReuseLookup() {
        val identity = Any()
        val owner = PracticeOwnership(SavedRowsOrigin("a", "first"), DictionaryMode.TJ_EN,
            "study", ProfileKind.ADULT, 1L, true, identity)
        val origin = DictionaryStudyOrigin(owner, DictionaryMode.TJ_EN, "lookup")
        val frame = PracticePresentation()
        val route = Any()
        val witness = Any()
        val visit = ReaderLookupVisit(route, origin, frame, witness, owner, "text", DictionaryMode.TJ_EN, DictionaryMode.TJ_EN, null)
        fun matches(routeNow: Any = route, originNow: DictionaryStudyOrigin? = origin,
                    frameNow: PracticePresentation = frame, witnessNow: Any? = witness,
                    mountedNow: PracticeOwnership? = owner, textNow: String = "text",
                    readerMode: DictionaryMode = DictionaryMode.TJ_EN,
                    studyMode: DictionaryMode = DictionaryMode.TJ_EN, storyId: String? = null) =
            visit.matches(routeNow, originNow, frameNow, witnessNow, mountedNow, textNow, readerMode, studyMode, storyId)
        assertTrue(matches())
        assertFalse(matches(routeNow = Any())) // source A→B→A still has a different visit
        assertFalse(matches(originNow = origin.copy(dictionaryModeEpoch = "fresh")))
        assertFalse(matches(originNow = origin.copy(owner = owner.copy(createdAtMs = 2L))))
        assertFalse(matches(frameNow = PracticePresentation()))
        assertFalse(matches(witnessNow = Any()))
        assertFalse(matches(witnessNow = null))
        assertFalse(matches(mountedNow = owner.copy(learner = SavedRowsOrigin("b", "second"))))
        assertFalse(matches(originNow = origin.copy(owner = owner.copy(learner = SavedRowsOrigin("b", "second")))))
        assertFalse(matches(textNow = "other"))
        assertFalse(matches(readerMode = DictionaryMode.TJ_RU))
        assertFalse(matches(studyMode = DictionaryMode.TJ_RU))
        assertFalse(matches(storyId = "story"))
        assertNotSame(visit.freshTap(), visit.freshTap())
    }

    @Test fun privateSourceRejectsReplacedPhysicalStoreAndLearnerButNotModeOnlyChanges() {
        val identity = Any()
        val owner = PracticeOwnership(SavedRowsOrigin("a", "first"), DictionaryMode.TJ_EN,
            "study", ProfileKind.ADULT, 1L, true, identity)
        val witness = Any()
        assertTrue(readerPrivateSourceMatches(owner, owner, witness, witness))
        assertTrue(readerPrivateSourceMatches(owner, owner.copy(mode = DictionaryMode.TJ_RU,
            studyModeEpoch = "mode-change"), witness, witness))
        assertFalse(readerPrivateSourceMatches(owner, owner, witness, Any()))
        assertFalse(readerPrivateSourceMatches(owner, owner, witness, null))
        assertFalse(readerPrivateSourceMatches(owner, owner.copy(learner = SavedRowsOrigin("a", "restored")), witness, witness))
        assertFalse(readerPrivateSourceMatches(owner, owner.copy(createdAtMs = 2L), witness, witness))
        assertFalse(readerPrivateSourceMatches(owner, owner.copy(registered = false), witness, witness))
        assertFalse(readerPrivateSourceMatches(owner, owner.copy(settingsIdentity = Any()), witness, witness))
    }

    @Test fun privateTextClearsOnlyOnPositiveReplacement() {
        val identity = Any()
        val owner = PracticeOwnership(SavedRowsOrigin("a", "first"), DictionaryMode.TJ_EN,
            "study", ProfileKind.ADULT, 1L, true, identity)
        val witness = Any()
        assertFalse(readerPrivateSourceReplaced(owner, null, witness, null))
        assertFalse(readerPrivateSourceReplaced(owner, null, witness, witness))
        assertFalse(readerPrivateSourceReplaced(owner, owner, witness, null))
        assertFalse(readerPrivateSourceReplaced(owner, owner.copy(mode = DictionaryMode.TJ_RU), witness, witness))
        assertTrue(readerPrivateSourceReplaced(owner, null, witness, Any()))
        assertTrue(readerPrivateSourceReplaced(owner, owner.copy(learner = SavedRowsOrigin("a", "restored")), witness, null))
    }
}
