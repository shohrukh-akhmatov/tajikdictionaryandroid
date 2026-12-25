package com.shohlabs.langlearn.ui.study

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningTypedAnswerAdmissionTest {
    @Test fun rawByteLimitPrecedesWhitespaceOrGrading() {
        assertTrue(listeningTypedAnswerAdmitted("a".repeat(4_000)))
        assertFalse(listeningTypedAnswerAdmitted("a".repeat(4_001)))
        assertFalse(listeningTypedAnswerAdmitted(" ".repeat(4_000)))
        assertFalse(listeningTypedAnswerAdmitted(" ".repeat(4_001) + "a"))
    }

    @Test fun shorteningMultibyteDraftRestoresAdmissionWithoutSubstitutingAnAnswer() {
        val raw = "é".repeat(2_001)
        assertFalse(listeningTypedAnswerAdmitted(raw))
        assertTrue(listeningTypedAnswerAdmitted(raw.dropLast(1)))
        assertFalse(listeningTypedAnswerAdmitted(""))
    }
}
