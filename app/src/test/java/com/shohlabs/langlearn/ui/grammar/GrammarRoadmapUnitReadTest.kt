package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.domain.model.GrammarUnitDetail
import com.shohlabs.langlearn.domain.model.GrammarUnitIndex
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarRoadmapUnitReadTest {
    private fun detail(id: String) = GrammarUnitDetail(
        index = GrammarUnitIndex(id, "A0", "Unit", "", emptyList(), 10, emptyList()),
        overviewMd = "", reviewMd = "", checklistMd = "Checklist",
        topics = emptyList(), review = null, unitTest = null,
    )

    @Test fun transientReadCanRetryAndPublishExactUnit() = runBlocking {
        var state: GrammarRoadmapUnitState? = null
        loadGrammarRoadmapUnit("A0-U1", { throw IOException("fixture") }, { true }) { state = it }
        assertEquals(GrammarRoadmapUnitState.RetryableReadFailure, state)
        val actual = detail("A0-U1")
        loadGrammarRoadmapUnit("A0-U1", { actual }, { true }) { state = it }
        assertEquals(GrammarRoadmapUnitState.Ready(actual), state)
    }

    @Test fun missingMismatchedOrMalformedBundledContentIsNotAnEndlessRetry() = runBlocking {
        val reads: List<suspend () -> GrammarUnitDetail?> = listOf(
            { null }, { detail("A0-U2") },
            { throw FileNotFoundException("fixture") },
            { throw IllegalArgumentException("fixture") },
        )
        for (read in reads) {
            var state: GrammarRoadmapUnitState? = null
            loadGrammarRoadmapUnit("A0-U1", read, { true }) { state = it }
            assertEquals(GrammarRoadmapUnitState.BundledUnavailable, state)
        }
    }

    @Test fun departedUnitAndCanceledLoadCannotPublishIntoReplacement() = runBlocking {
        var current = false
        var attempted = false
        var state: GrammarRoadmapUnitState? = null
        loadGrammarRoadmapUnit("A0-U1", { attempted = true; detail("A0-U1") }, { current }) { state = it }
        assertFalse(attempted)
        assertNull(state)

        current = true
        loadGrammarRoadmapUnit("A0-U1", { current = false; detail("A0-U1") }, { current }) { state = it }
        assertNull(state)

        current = true
        var canceled = false
        try {
            loadGrammarRoadmapUnit("A0-U1", { throw CancellationException("fixture") }, { current }) { state = it }
        } catch (_: CancellationException) { canceled = true }
        assertTrue(canceled)
        assertNull(state)
    }
}
