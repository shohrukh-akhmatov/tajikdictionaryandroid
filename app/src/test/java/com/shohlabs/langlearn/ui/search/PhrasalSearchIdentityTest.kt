package com.shohlabs.langlearn.ui.search

import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.SearchOutcome
import com.shohlabs.langlearn.domain.model.SearchPhraseHit
import org.junit.Assert.*
import org.junit.Test

class PhrasalSearchIdentityTest {
    @Test fun lifecycleAndExplicitRetirementNeverRevalidateOldVisit() {
        val visit = SearchPhraseVisit()
        val cold = visit.generation
        assertFalse(visit.admits(cold))
        visit.setForeground(true)
        val first = visit.generation
        assertTrue(visit.admits(first))
        assertFalse(visit.admits(cold))
        visit.retire() // e.g. segment/filter/dialog A -> B -> A
        val second = visit.generation
        visit.retire()
        val latest = visit.generation
        assertFalse(visit.admits(first))
        assertFalse(visit.admits(second))
        assertTrue(visit.admits(latest))
        visit.setForeground(false)
        assertFalse(visit.admits(latest))
        visit.setForeground(true)
        assertTrue(visit.admits(visit.generation))
        assertFalse(visit.admits(latest))
    }

    @Test fun exactRenderedReadOnlyRowRequiresCurrentVisitAndReferentialIdentity() {
        val hit = SearchPhraseHit(1, "try out", "test by using", true)
        val another = SearchPhraseHit(2, "try outside", "fixture", false)
        val frame = CompletedSearchFrame(SearchRequestTicket("try out", DictionaryMode.TJ_EN, Any(), "epoch"),
            SearchOutcome("try out", emptyList(), setOf(Language.ENGLISH), null, phraseHits = listOf(hit, another)))
        assertTrue(admitsSearchPhraseSelection(frame, hit, true))
        assertTrue(admitsSearchPhraseSelection(frame, another, true))
        assertFalse(admitsSearchPhraseSelection(frame, hit, false))
        assertFalse(admitsSearchPhraseSelection(frame, hit.copy(), true))
        assertFalse(admitsSearchPhraseSelection(frame, hit.copy(phraseId = 99), true))
        assertFalse(admitsSearchPhraseSelection(null, hit, true))
        val returned = frame.copy(request = frame.request.copy(generation = Any()),
            outcome = frame.outcome?.copy(phraseHits = listOf(hit.copy())))
        assertFalse(admitsSearchPhraseSelection(returned, hit, true))
    }
}
