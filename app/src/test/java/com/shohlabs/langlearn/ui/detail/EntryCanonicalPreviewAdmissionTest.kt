package com.shohlabs.langlearn.ui.detail

import com.shohlabs.langlearn.data.dictionary.DictionaryIdentityEntry
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Entry
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.PartOfSpeech
import com.shohlabs.langlearn.domain.model.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryCanonicalPreviewAdmissionTest {
    private val owner = PracticeOwnership(
        learner = SavedRowsOrigin("fixture", "activation"),
        mode = DictionaryMode.TJ_EN,
        studyModeEpoch = "study",
        kind = ProfileKind.ADULT,
        createdAtMs = 42L,
        registered = true,
        settingsIdentity = Any(),
    )
    private val origin = DictionaryStudyOrigin(owner, DictionaryMode.TJ_EN, "dictionary-1")
    private val entry = Entry(42L, Language.TAJIK, "café", PartOfSpeech.NOUN, 1, null)
    private val detail = EntryDetail(entry, emptyMap(), emptyList())

    @Test fun targetsAreOnlyTheActualOppositeLanguageInCurrentPair() {
        for (mode in DictionaryMode.entries) {
            assertEquals(mode.partner, canonicalPreviewTarget(mode.base, mode))
            assertEquals(mode.base, canonicalPreviewTarget(mode.partner, mode))
            for (language in Language.entries.filter { it !in mode.languages }) {
                assertNull(canonicalPreviewTarget(language, mode))
            }
        }
    }

    @Test fun exactRawRenderedEntryRequiresIdLanguageHeadwordAndRawPos() {
        val raw = DictionaryIdentityEntry(42L, "tg", "café", "n")
        assertTrue(matchesCanonicalPreviewEntry(entry, raw))
        assertFalse(matchesCanonicalPreviewEntry(entry, raw.copy(id = 43L)))
        assertFalse(matchesCanonicalPreviewEntry(entry, raw.copy(lang = "ru")))
        assertFalse(matchesCanonicalPreviewEntry(entry, raw.copy(headword = "cafe\u0301")))
        assertFalse(matchesCanonicalPreviewEntry(entry, raw.copy(pos = "v")))
        assertFalse(matchesCanonicalPreviewEntry(entry, raw.copy(pos = null)))
        assertFalse(matchesCanonicalPreviewEntry(entry.copy(pos = null), raw.copy(pos = "unknown")))
    }

    @Test fun mountedLearnerCannotRemintOnRestoreRoleOrRepositoryChange() {
        assertTrue(sameEntryPreviewVisitOwner(owner, owner.copy(mode = DictionaryMode.TJ_RU)))
        assertFalse(sameEntryPreviewVisitOwner(owner, owner.copy(learner = SavedRowsOrigin("fixture", "restore"))))
        assertFalse(sameEntryPreviewVisitOwner(owner, owner.copy(learner = SavedRowsOrigin("other", "activation"))))
        assertFalse(sameEntryPreviewVisitOwner(owner, owner.copy(kind = ProfileKind.CHILD)))
        assertFalse(sameEntryPreviewVisitOwner(owner, owner.copy(createdAtMs = 43L)))
        assertFalse(sameEntryPreviewVisitOwner(owner, owner.copy(registered = false)))
        assertFalse(sameEntryPreviewVisitOwner(owner, owner.copy(settingsIdentity = Any())))
    }

    @Test fun currentReceiptDeniesModeAbaFrameReplacementDetailReplacementAndOldGeneration() {
        val frame = PracticePresentation()
        fun current(observed: DictionaryStudyOrigin? = origin, observedFrame: PracticePresentation = frame,
                    observedDetail: EntryDetail? = detail, observedGeneration: Long = 1L): Boolean =
            currentEntryPreviewRequest(origin, observed, frame, observedFrame, detail, observedDetail, 1L, observedGeneration)

        assertTrue(current())
        assertFalse(current(observed = null))
        assertFalse(current(observed = origin.copy(dictionaryMode = DictionaryMode.TJ_RU)))
        assertFalse(current(observed = origin.copy(dictionaryModeEpoch = "dictionary-2")))
        assertFalse(current(observed = origin.copy(owner = owner.copy(studyModeEpoch = "study-2"))))
        assertFalse(current(observed = origin.copy(owner = owner.copy(learner = SavedRowsOrigin("fixture", "restore")))))
        assertFalse(current(observedFrame = PracticePresentation()))
        assertFalse(current(observedDetail = null))
        assertFalse(current(observedDetail = detail.copy()))
        assertFalse(current(observedGeneration = 2L))
    }
}
