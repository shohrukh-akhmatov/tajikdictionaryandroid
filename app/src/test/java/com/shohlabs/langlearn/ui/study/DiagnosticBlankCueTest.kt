package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.DiagnosticBlankSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiagnosticBlankCueTest {
    @Test
    fun longCueIsKeptEntireAndLocalizedCueIsPreferred() {
        val dc03Style = "Something worn on the back to carry school supplies"
        val blank = DiagnosticBlankSpec(
            role = "vocab", cueEn = dc03Style, cueTg = "Ҷузвдони мактабӣ", accepted = listOf("backpack"),
        )
        assertEquals(dc03Style, diagnosticBlankCue(blank, "en"))
        assertEquals(dc03Style, diagnosticBlankCue(blank, "ru"))
        assertEquals("Ҷузвдони мактабӣ", diagnosticBlankCue(blank, "tg"))
    }

    @Test
    fun leakedAcceptedVocabularyIsHiddenWithoutMaskingSubstringMatches() {
        val vocabulary = DiagnosticBlankSpec(
            role = "vocab", cueEn = "A patient may see a DOCTOR!", accepted = listOf("doctor"),
        )
        assertNull(diagnosticBlankCue(vocabulary, "en"))
        assertEquals("A doctoral program", diagnosticBlankCue(vocabulary.copy(cueEn = "A doctoral program"), "en"))
    }

    @Test
    fun missingCueRemainsAbsentAndGrammarCueKeepsItsExistingMeaning() {
        assertNull(diagnosticBlankCue(DiagnosticBlankSpec(role = "vocab"), "tg"))
        val grammar = DiagnosticBlankSpec(role = "grammar", cueEn = "be (plural)", accepted = listOf("be"))
        assertEquals("be (plural)", diagnosticBlankCue(grammar, "en"))
    }
}
