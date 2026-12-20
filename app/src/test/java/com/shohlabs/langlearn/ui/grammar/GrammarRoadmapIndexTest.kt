package com.shohlabs.langlearn.ui.grammar

import com.shohlabs.langlearn.data.grammar.GrammarRepository
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarRoadmapIndexTest {
    private fun stream(json: String): InputStream = ByteArrayInputStream(json.toByteArray(Charsets.UTF_8))

    private fun course(level: String): InputStream =
        stream("""{"levels":[{"id":"$level","name":"Synthetic level"}],"units":[]}""")

    private fun repository(open: () -> InputStream) = GrammarRepository(openCourseStream = open, io = Dispatchers.Unconfined)

    private suspend fun attempt(grammar: GrammarRepository): GrammarRoadmapIndexState {
        var result: GrammarRoadmapIndexState? = null
        loadGrammarRoadmapIndex(grammar, isCurrent = { true }, publish = { result = it })
        return checkNotNull(result)
    }

    @Test
    fun transientOpenFailureRetriesTheRealRepositoryAndCachesOnlySuccessfulIndex() = runBlocking {
        var opens = 0
        val grammar = repository {
            if (++opens == 1) throw IOException("synthetic transient asset-open error")
            course("A1")
        }

        assertSame(GrammarRoadmapIndexState.RetryableReadFailure, attempt(grammar))
        val successful = attempt(grammar) as GrammarRoadmapIndexState.Ready
        assertEquals(listOf("A1"), successful.index.levels.map { it.id })
        assertSame(successful.index, (attempt(grammar) as GrammarRoadmapIndexState.Ready).index)
        assertEquals(2, opens)
    }

    @Test
    fun transientStreamReadFailureIsUncachedAndSecondRealParseReady() = runBlocking {
        var opens = 0
        val grammar = repository {
            if (++opens == 1) object : InputStream() {
                override fun read(): Int = throw IOException("synthetic stream-read interruption")
            } else course("A2")
        }

        assertSame(GrammarRoadmapIndexState.RetryableReadFailure, attempt(grammar))
        val successful = attempt(grammar) as GrammarRoadmapIndexState.Ready
        assertEquals(listOf("A2"), successful.index.levels.map { it.id })
        assertEquals(2, opens)
    }

    @Test
    fun successfulEmptyIsTerminalAndWouldNeverReopenEvenIfAnAttemptWereForced() = runBlocking {
        var opens = 0
        val grammar = repository {
            if (++opens == 1) stream("""{"levels":[],"units":[]}""") else course("A1")
        }

        assertSame(GrammarRoadmapIndexState.BundledUnavailable, attempt(grammar))
        // The screen does not offer a Retry for this state; verify the real cache, not a fake.
        assertSame(GrammarRoadmapIndexState.BundledUnavailable, attempt(grammar))
        assertEquals(1, opens)
    }

    @Test
    fun missingAssetAndMalformedAssetAreTerminal() = runBlocking {
        val missing = repository { throw FileNotFoundException("synthetic absent bundle") }
        val malformed = repository { stream("""{"levels":[}""") }
        assertSame(GrammarRoadmapIndexState.BundledUnavailable, attempt(missing))
        assertSame(GrammarRoadmapIndexState.BundledUnavailable, attempt(malformed))
    }

    @Test
    fun cancelledReaderPropagatesInsteadOfPublishingFailure() = runBlocking {
        val grammar = repository { throw CancellationException("synthetic cancellation") }
        val result = runCatching { attempt(grammar) }
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    @Test
    fun cancelledAttemptNeverPublishesEvenWhenRealParserCanFinish() = runBlocking {
        var enteredRead = false
        var published = false
        lateinit var readingJob: Job
        val grammar = repository {
            enteredRead = true
            readingJob.cancel()
            course("A0")
        }
        readingJob = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            loadGrammarRoadmapIndex(grammar, isCurrent = { true }, publish = { published = true })
        }
        readingJob.join()
        assertTrue(enteredRead)
        assertTrue(readingJob.isCancelled)
        assertFalse(published)
    }

    @Test
    fun replacedAttemptNeverPublishesLateRealParseAndOnlyCurrentAttemptGetsNewIndex() = runBlocking {
        val early = Any()
        val replacement = Any()
        var active = early
        var oldReads = 0
        val observed = mutableListOf<GrammarRoadmapIndexState>()
        val oldGrammar = repository {
            oldReads++
            active = replacement
            course("A0")
        }
        loadGrammarRoadmapIndex(oldGrammar, isCurrent = { active === early }, publish = { observed.add(it) })

        assertEquals(1, oldReads)
        assertTrue(observed.isEmpty())
        val currentGrammar = repository { course("A1") }
        loadGrammarRoadmapIndex(
            currentGrammar,
            isCurrent = { active === replacement },
            publish = { observed.add(it) },
        )
        val current = observed.single() as GrammarRoadmapIndexState.Ready
        assertEquals(listOf("A1"), current.index.levels.map { it.id })
    }
}
