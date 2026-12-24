package com.shohlabs.langlearn.ui.quicklookup

import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Entry
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.PartOfSpeech
import com.shohlabs.langlearn.domain.model.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickLookupOriginGateTest {
    @Test fun inputIsBoundedAndNeverSilentlyTruncatedOrMalformed() {
        assertEquals("synthetic phrase", boundedQuickLookupText("  synthetic phrase  "))
        assertEquals("a".repeat(80), boundedQuickLookupText("a".repeat(80)))
        assertNull(boundedQuickLookupText("a".repeat(81)))
        assertNull(boundedQuickLookupText(" "))
        assertNull(boundedQuickLookupText("a\u0000b"))
        assertNull(boundedQuickLookupText("a\nb"))
        assertNull(boundedQuickLookupText(0xD800.toChar().toString()))
        assertEquals("😀", boundedQuickLookupText("😀"))
    }

    @Test fun exactOriginalInputOwnerFrameRepositoryAndPhysicalMountOnly() {
        val token = Any(); val frame = Any(); val repository = Any(); val witness = Any()
        val gate = QuickLookupOriginGate(token, "synthetic", "A", frame, repository, witness)
        assertTrue(gate.admits(token, "synthetic", "A", frame, repository, witness, true))
        assertFalse(gate.admits(Any(), "synthetic", "A", frame, repository, witness, true))
        assertFalse(gate.admits(token, "other", "A", frame, repository, witness, true))
        assertFalse(gate.admits(token, "synthetic", "B", frame, repository, witness, true))
        assertFalse(gate.admits(token, "synthetic", "A", Any(), repository, witness, true))
        assertFalse(gate.admits(token, "synthetic", "A", frame, Any(), witness, true))
        assertFalse(gate.admits(token, "synthetic", "A", frame, repository, Any(), true))
        assertFalse(gate.admits(token, "synthetic", "A", frame, repository, witness, false))
        gate.retire()
        assertFalse(gate.admits(token, "synthetic", "A", frame, repository, witness, true))
    }

    private data class IntakeOrigin(val owner: String, val dictionaryEpoch: String)

    @Test fun unknownColdIntakeCannotWaitToBorrowTheFirstLaterOwner() {
        val frame = Any(); val repo = Any(); val witness = Any()
        val owner = IntakeOrigin("A", "mode-1")
        assertNull(QuickLookupIntake.freeze<IntakeOrigin, Any, Any, Any>("synthetic", null, frame, repo, witness))
        assertNull(QuickLookupIntake.freeze<IntakeOrigin, Any, Any, Any>("synthetic", owner, frame, repo, null))
        assertNull(QuickLookupIntake.freeze<IntakeOrigin, Any, Any, Any>("synthetic", owner, null, repo, witness))
        assertNull(QuickLookupIntake.freeze<IntakeOrigin, Any, Any, Any>("synthetic", owner, frame, null, witness))
    }

    @Test fun preboundIntakeDeniesReplacementBeforeFirstCompositionAndSameOwnerModeAba() {
        val frame = Any(); val repo = Any(); val witness = Any()
        val original = IntakeOrigin("A", "mode-1")
        val intake = requireNotNull(QuickLookupIntake.freeze("synthetic", original, frame, repo, witness))
        // Same incoming token/text cannot be bound for the first time under a successor.
        assertFalse(intake.gate.admits(intake.token, intake.text, IntakeOrigin("B", "mode-1"), Any(), repo, Any(), true))
        assertFalse(intake.gate.admits(intake.token, intake.text, original.copy(dictionaryEpoch = "mode-2"), frame, repo, witness, true))
        assertFalse(intake.gate.admits(intake.token, intake.text, original, frame, repo, Any(), true))
        assertFalse(intake.gate.admits(intake.token, intake.text, original, frame, repo, witness, false))
        assertTrue(intake.gate.admits(intake.token, intake.text, original, frame, repo, witness, true))
        intake.gate.retire()
        assertFalse(intake.gate.admits(intake.token, intake.text, original, frame, repo, witness, true))
    }

    @Test fun delayedOldAttachmentRevocationCannotRetireSuccessorInput() {
        val firstInput = Any(); val firstSource = Any(); val firstReceipt = Any(); val firstAttachment = Any()
        fun retires(input: Any?, source: Any?, receipt: Any?, attachment: Any?, revoked: Boolean = true) =
            shouldRetireQuickLookupAttachment(firstInput, firstSource, firstReceipt, firstAttachment,
                input, source, receipt, attachment, revoked)
        assertTrue(retires(firstInput, firstSource, firstReceipt, firstAttachment))
        assertFalse(retires(firstInput, firstSource, firstReceipt, firstAttachment, revoked = false))
        // New intent arrived but has not yet bound its own active source.
        assertFalse(retires(Any(), null, null, null))
        // A new source has an independent receipt, even with a reused owner ID.
        assertFalse(retires(Any(), Any(), Any(), Any()))
        assertFalse(retires(Any(), firstSource, firstReceipt, firstAttachment))
        assertFalse(retires(firstInput, Any(), firstReceipt, firstAttachment))
        assertFalse(retires(firstInput, firstSource, Any(), firstAttachment))
        assertFalse(retires(firstInput, firstSource, firstReceipt, Any()))
    }

    @Test fun reusedNumberOrChangedMeaningSurfaceDoesNotMatchFreshSearchResult() {
        val row = SearchResult(7L, Language.ENGLISH, "synthetic", PartOfSpeech.NOUN, "fixture")
        val entry = Entry(7L, Language.ENGLISH, "synthetic", PartOfSpeech.NOUN, 1, null)
        val detail = EntryDetail(entry, emptyMap(), emptyList())
        assertTrue(quickLookupDetailMatches(row, detail, DictionaryMode.TJ_EN))
        assertFalse(quickLookupDetailMatches(row.copy(id = 8L), detail, DictionaryMode.TJ_EN))
        assertFalse(quickLookupDetailMatches(row.copy(headword = "other"), detail, DictionaryMode.TJ_EN))
        assertFalse(quickLookupDetailMatches(row.copy(language = Language.RUSSIAN), detail, DictionaryMode.TJ_EN))
        assertFalse(quickLookupDetailMatches(row.copy(pos = PartOfSpeech.VERB), detail, DictionaryMode.TJ_EN))
        assertFalse(quickLookupDetailMatches(row, detail, DictionaryMode.TJ_RU))
    }

    @Test fun noNetworkOrWrongLanguageVoiceMaySpeak() {
        assertTrue(quickLookupOfflineVoice("en", "en", false))
        assertFalse(quickLookupOfflineVoice("en", "en", true))
        assertFalse(quickLookupOfflineVoice("en", "ru", false))
    }
}
