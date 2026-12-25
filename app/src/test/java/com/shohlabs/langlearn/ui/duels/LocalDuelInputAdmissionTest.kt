package com.shohlabs.langlearn.ui.duels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDuelInputAdmissionTest {
    @Test fun rawOversizedInputNeverReachesTrimmingOrValidation() {
        val edge = "a".repeat(4_000)
        assertTrue(LocalDuelInputAdmission.canSubmit(edge))
        assertEquals(edge, LocalDuelInputAdmission.submittedWord(edge, "en"))
        assertFalse(LocalDuelInputAdmission.canSubmit(edge + " "))
        assertNull(LocalDuelInputAdmission.submittedWord(edge + " ", "en"))
        val multibyte = "ӯ".repeat(2_000)
        assertTrue(LocalDuelInputAdmission.canSubmit(multibyte))
        assertNull(LocalDuelInputAdmission.submittedWord(multibyte + " ", "tg"))
        assertFalse(LocalDuelInputAdmission.canSubmit(" ".repeat(4_001)))
        assertNull(LocalDuelInputAdmission.submittedWord(" ".repeat(4_001), "en"))
    }

    @Test fun normalEnglishAndOtherLanguageTrimRulesRemainUnchanged() {
        assertEquals("word", LocalDuelInputAdmission.submittedWord("word ", "en"))
        assertEquals("word  ", LocalDuelInputAdmission.submittedWord("word  ", "en"))
        assertEquals("калима", LocalDuelInputAdmission.submittedWord("  калима  ", "tg"))
        assertFalse(LocalDuelInputAdmission.canSubmit(" "))
        assertNull(LocalDuelInputAdmission.submittedWord(" ", "en"))
        assertTrue(LocalDuelInputAdmission.canSubmit("word"))
    }
}
