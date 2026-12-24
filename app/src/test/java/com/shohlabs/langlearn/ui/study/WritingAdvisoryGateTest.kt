package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.user.FlashcardEntity
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.WritingAnalyzer
import com.shohlabs.langlearn.domain.model.WritingTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    private fun stored(id: Long, word: String, due: Long = 6_000L) = FlashcardEntity(
        entryId = id, lang = "en", headword = word, preview = "synthetic preview never used",
        repetitions = 2, intervalDays = 3, easeFactor = 2.5, nextReviewAt = due,
        stabilityDays = 3.0, lastReviewedAt = 1_000L, vocabState = "REVIEW",
    )

    @Test
    fun selectsOnlyTwoOrThreeDistinctGenuineStableDueEnglishRows() {
        val first = stored(1L, "decision", 4_000L)
        val second = stored(2L, "improve", 5_000L)
        val third = stored(3L, "although", 6_000L)
        val fourth = stored(4L, "library", 7_000L)
        val excluded = listOf(
            stored(5L, "future", 20_000L),
            stored(6L, "learning").copy(vocabState = "LEARNING"),
            stored(7L, "new").copy(vocabState = "NEW"),
            stored(8L, "known").copy(vocabState = "KNOWN"),
            stored(9L, "paused").copy(isSuspended = 1),
            stored(10L, "skip").copy(isKnownSkipped = true),
            stored(11L, "weak").copy(stabilityDays = 2.99),
            stored(12L, "unknown").copy(lastReviewedAt = null),
            stored(13L, "invalid").copy(repetitions = 0),
            stored(14L, "nonenglish").copy(lang = "tg", preview = "never guess from preview"),
            stored(15L, "futureReview").copy(lastReviewedAt = 11_000L),
            stored(16L, "unstable").copy(stabilityDays = Double.NaN),
        )
        val rows = excluded + fourth + third + second + first
        assertEquals(listOf(first, second, third), storedWritingTargets(rows, DictionaryMode.TJ_EN, 10_000L))
        assertEquals(listOf(first, second), storedWritingTargets(listOf(first, second) + excluded, DictionaryMode.RU_EN, 10_000L))
        assertTrue(storedWritingTargets(listOf(first) + excluded, DictionaryMode.TJ_EN, 10_000L).isEmpty())
        assertTrue(storedWritingTargets(rows, DictionaryMode.TJ_RU, 10_000L).isEmpty())
    }

    @Test
    fun duplicateSpellingOrDuplicateIdCannotPretendToBeDifferentTargets() {
        val first = stored(1L, "Decision")
        val second = stored(2L, "improve")
        val ambiguousStored = stored(3L, " decision ").copy(vocabState = "KNOWN")
        assertTrue(storedWritingTargets(listOf(first, second, ambiguousStored), DictionaryMode.TJ_EN, 10_000L).isEmpty())
        assertTrue(storedWritingTargets(listOf(first, second, stored(2L, "other")), DictionaryMode.TJ_EN, 10_000L).isEmpty())
        val third = stored(4L, "although")
        assertEquals(listOf(second, third),
            storedWritingTargets(listOf(first, second, ambiguousStored, third), DictionaryMode.TJ_EN, 10_000L))
    }

    @Test
    fun ordinaryFallbackHasNoInventedTargetsAndNoTimerClaim() {
        assertTrue(storedWritingTargets(emptyList(), DictionaryMode.TJ_EN, 10_000L).isEmpty())
        assertEquals(WritingTrack.DUE_WORDS, WritingAnalyzer.GENERAL_WRITING_PROMPT.track)
        assertFalse(WritingTrack.DUE_WORDS.label.contains("60"))
        assertFalse(WritingAnalyzer.GENERAL_WRITING_PROMPT.prompt.contains("target words", ignoreCase = true))
    }

    @Test
    fun onlyExactDeniedPendingOrCompletedCheckMayRetireItsRound() {
        val gate = WritingAdvisoryGate<Input>()
        gate.mount()
        val exact = input()
        val previous = requireNotNull(gate.begin(exact))
        assertTrue(gate.mayRetireDenied(previous, exact, pending = true))
        assertFalse(gate.mayRetireDenied(previous, exact.copy(draft = "different"), pending = true))
        assertTrue(gate.finish(previous))
        assertTrue(gate.mayRetireDenied(previous, exact, pending = false))
        gate.invalidate()
        val successor = requireNotNull(gate.begin(exact))
        assertFalse(gate.mayRetireDenied(previous, exact, pending = false))
        assertFalse(gate.mayRetireDenied(previous, exact, pending = true))
        assertTrue(gate.mayRetireDenied(successor, exact, pending = true))
        gate.unmount()
        assertFalse(gate.mayRetireDenied(successor, exact, pending = true))
    }

    @Test
    fun monotonicTimerPausesResumesAndRotatesGenerationAtTimeUp() {
        val fresh = WritingRoundTimer.fresh()
        assertEquals(60, fresh.displaySeconds)
        val active = requireNotNull(fresh.start(1_000L))
        assertTrue(active.running)
        assertFalse(active.generation === fresh.generation)
        assertNull(active.start(2_000L))
        val elapsed = requireNotNull(active.update(13_250L))
        assertEquals(47_750L, elapsed.remainingMs)
        assertEquals(48, elapsed.displaySeconds)
        assertNull(elapsed.update(13_249L))
        val paused = requireNotNull(elapsed.pause(13_300L))
        assertFalse(paused.running)
        assertEquals(47_700L, paused.remainingMs)
        assertFalse(paused.generation === active.generation)
        val resumed = requireNotNull(paused.start(900_000L))
        assertEquals(947_700L, requireNotNull(resumed.deadlineMs))
        val ended = requireNotNull(resumed.update(950_000L))
        assertEquals(0, ended.displaySeconds)
        assertFalse(ended.running)
        assertFalse(ended.generation === resumed.generation)
        assertNull(ended.start(Long.MAX_VALUE))
        val again = requireNotNull(ended.start(950_001L))
        assertEquals(60, again.displaySeconds)
    }

    @Test
    fun failedFreshSnapshotCanRetryOnlyUnderSameMountedVisitAndRequest() {
        val gate = WritingAdvisoryGate<Input>()
        val mounted = gate.mount()
        val firstRequest = Any()
        assertTrue(gate.mayRetryUnavailable(mounted, firstRequest, firstRequest, true, true))
        // Explicit Retry consumes this rendered request before the next read.
        val nextRequest = Any()
        assertFalse(gate.mayRetryUnavailable(mounted, firstRequest, nextRequest, false, true))
        assertFalse(gate.mayRetryUnavailable(mounted, firstRequest, nextRequest, true, true))
        // A second real failure may expose a new explicit Retry.
        assertTrue(gate.mayRetryUnavailable(mounted, nextRequest, nextRequest, true, true))
        assertFalse(gate.mayRetryUnavailable(mounted, nextRequest, nextRequest, true, false))
        assertFalse(gate.mayRetryUnavailable(mounted, nextRequest, nextRequest, false, true))
        gate.unmount()
        assertFalse(gate.mayRetryUnavailable(mounted, nextRequest, nextRequest, true, true))
        val successor = gate.mount()
        assertFalse(gate.mayRetryUnavailable(mounted, nextRequest, nextRequest, true, true))
        assertTrue(gate.mayRetryUnavailable(successor, nextRequest, nextRequest, true, true))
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
