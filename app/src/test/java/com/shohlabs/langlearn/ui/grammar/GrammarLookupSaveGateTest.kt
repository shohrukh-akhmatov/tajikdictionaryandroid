package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.SearchResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarLookupSaveGateTest {
    @Test fun modalAwayAndBackNeverReusesTheOriginalAuthority() {
        val first = GrammarLookupModal("word")
        assertTrue(first.isCurrent())
        first.revoke()
        val successor = GrammarLookupModal("word")
        assertFalse(first.isCurrent())
        assertTrue(successor.isCurrent())
    }

    @Test fun aModalCannotBorrowReplacementRouteAuthority() {
        val openedStep = Any()
        var currentStep = openedStep
        val first = GrammarLookupModal("word") { currentStep === openedStep }
        assertTrue(first.permitsParentWrite())
        currentStep = Any()
        assertFalse(first.permitsParentWrite())
        // Even if a callback later resembles the old source route, retirement
        // is permanent. A new visible tap must construct a new modal.
        currentStep = openedStep
        assertFalse(first.permitsParentWrite())
        val newModal = GrammarLookupModal("word") { currentStep === openedStep }
        assertTrue(newModal.permitsParentWrite())
        assertFalse(GrammarLookupModal("word").permitsParentWrite())
    }

    @Test fun oneWriteAtATimeAndRetirementDeniesOldAndNewRequests() {
        val gate = GrammarLookupSaveGate()
        val first = requireNotNull(gate.begin())
        assertTrue(gate.permits(first))
        assertNull(gate.begin())
        gate.finish(first)
        assertFalse(gate.permits(first))
        val second = requireNotNull(gate.begin())
        assertNotNull(second)
        gate.finish(first)
        assertTrue(gate.permits(second))
        gate.revoke()
        assertFalse(gate.permits(second))
        assertNull(gate.begin())
    }

    @Test fun originLossOrAwayAndBackPermanentlyRetiresThisModal() {
        val fence = GrammarLookupOriginFence<String>()
        assertNull(fence.observe(null))
        assertFalse(fence.permits("A"))
        assertTrue(fence.observe("A") == "A")
        assertTrue(fence.permits("A"))
        assertNull(fence.observe("B"))
        assertTrue(fence.isRetired())
        assertFalse(fence.permits("A"))
        assertNull(fence.observe("A"))

        val lost = GrammarLookupOriginFence<String>()
        assertTrue(lost.observe("same-mode/old-epoch") != null)
        assertNull(lost.observe(null))
        assertNull(lost.observe("same-mode/new-epoch"))
    }

    @Test fun proofMustMatchTheExactDisplayedEntryAndTranslationDirection() {
        val hit = SearchResult(7L, Language.ENGLISH, "word", null, "калима")
        fun matches(id: Long = 7L, lang: String = Language.ENGLISH.code,
                    word: String = "word", pos: String? = null, preview: String = "калима",
                    target: Language = Language.TAJIK, count: Int = 1) =
            grammarLookupProofMatches(hit, DictionaryMode.TJ_EN, id, lang, word, pos, preview, target, count)
        assertTrue(matches())
        assertFalse(matches(id = 8))
        assertFalse(matches(lang = Language.TAJIK.code))
        assertFalse(matches(word = "word phrase"))
        assertFalse(matches(pos = "n"))
        assertFalse(matches(preview = "дигар"))
        assertFalse(matches(target = Language.RUSSIAN))
        assertFalse(matches(count = 0))
    }
}
