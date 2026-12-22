package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.WritingAnalyzer
import com.shohlabs.langlearn.domain.model.WritingTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WritingAdvisoryGateTest {
    private data class Input(
        val owner: Any,
        val store: Any,
        val mode: String,
        val track: WritingTrack,
        val prompt: String,
        val draft: String,
        val targets: List<String>,
        val dueIdentity: List<Long>,
    )
    private fun input() = Input(Any(), Any(), "TJ_EN", WritingTrack.DUE_WORDS,
        "due_synthesis", "I make a decision because it matters.", listOf("decision"), listOf(7))

    @Test
    fun actualAsyncAnalyzerReturnsOnlyToCurrentRenderedInput() = runBlocking {
        val gate = WritingAdvisoryGate<Input>()
        gate.mount()
        val current = input()
        val check = requireNotNull(gate.begin(current))
        val result = WritingAnalyzer.analyzeAsync(current.draft, current.targets, 15, 80)
        assertTrue(gate.admits(check, current))
        assertTrue(result.usedTargetWords.contains("decision"))
        assertFalse(gate.admits(check, current.copy(draft = current.draft + "x")))
        assertFalse(gate.admits(check, current.copy(track = WritingTrack.DAILY_NOTES)))
        assertFalse(gate.admits(check, current.copy(prompt = "another")))
        assertFalse(gate.admits(check, current.copy(targets = listOf("different"))))
        assertFalse(gate.admits(check, current.copy(dueIdentity = listOf(8))))
        assertFalse(gate.admits(check, current.copy(owner = Any())))
        assertFalse(gate.admits(check, current.copy(store = Any())))
        assertFalse(gate.admits(check, current.copy(mode = "TJ_RU")))
        assertTrue(gate.finish(check))
        assertTrue(gate.isCurrent(check, current))
        val successor = requireNotNull(gate.begin(current))
        assertFalse(gate.isCurrent(check, current))
        assertTrue(gate.admits(successor, current))
    }

    @Test
    fun editUndoRetiresGenerationAndOldCompletionCannotClearNewerCheck() = runBlocking {
        val gate = WritingAdvisoryGate<Input>()
        gate.mount()
        val current = input()
        val old = requireNotNull(gate.begin(current))
        val release = CompletableDeferred<Unit>()
        val delayed = async {
            release.await()
            WritingAnalyzer.analyzeAsync(current.draft, current.targets, 15, 80)
            gate.admits(old, current) to gate.finish(old)
        }
        gate.invalidate() // edit
        gate.invalidate() // undo, same exact text
        val newer = requireNotNull(gate.begin(current))
        release.complete(Unit)
        val oldResult = delayed.await()
        assertFalse(oldResult.first)
        assertFalse(oldResult.second)
        assertTrue(gate.admits(newer, current))
        assertTrue(gate.finish(newer))
    }

    @Test
    fun leavingAndReturningCannotRevivePreviousVisitOrAdvisory() {
        val gate = WritingAdvisoryGate<Input>()
        val first = gate.mount()
        val current = input()
        val previous = requireNotNull(gate.begin(current))
        assertNull(gate.begin(current))
        gate.unmount()
        assertFalse(gate.isCurrent(previous, current))
        assertNull(gate.begin(current))
        val next = gate.mount()
        assertTrue(first !== next)
        val currentCheck = requireNotNull(gate.begin(current))
        assertFalse(gate.admits(previous, current))
        assertFalse(gate.finish(previous))
        assertTrue(gate.admits(currentCheck, current))
        assertTrue(gate.finish(currentCheck))
        assertNotNull(gate.visit)
    }
}
