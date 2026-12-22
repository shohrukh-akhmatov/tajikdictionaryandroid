package com.shohlabs.langlearn.ui.grammar

import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GrammarTopicReadControllerTest {
    @Test fun genuineNullIsMissingAndCannotAward() = runBlocking {
        val read = GrammarTopicReadController<String>()
        val attempt = read.state.value as GrammarTopicRead.Loading
        read.load(attempt) { null }
        assertTrue(read.state.value is GrammarTopicRead.Missing)
        assertFalse(read.canAward(GrammarTopicRead.Ready(attempt.ticket, "fake")))
    }

    @Test fun recoverableFailureRetriesWithFreshTicketAndOneLoadedAuthority() = runBlocking {
        val read = GrammarTopicReadController<String>()
        val first = read.state.value as GrammarTopicRead.Loading
        read.load(first) { throw IOException("fixture read failed") }
        val failure = read.state.value as GrammarTopicRead.Unavailable
        read.retry(failure)
        val retry = read.state.value as GrammarTopicRead.Loading
        assertNotSame(first.ticket, retry.ticket)
        read.retry(failure)
        assertSame(retry, read.state.value)
        read.load(first) { error("superseded loader must not run") }
        read.load(retry) { "loaded" }
        val ready = read.state.value as GrammarTopicRead.Ready<String>
        assertEquals("loaded", ready.detail)
        assertTrue(read.canAward(ready))
        assertFalse(read.canAward(GrammarTopicRead.Ready(first.ticket, "old")))
        read.close()
        assertFalse(read.canAward(ready))
    }

    @Test fun closeDuringLoadCannotPublish() = runBlocking {
        val read = GrammarTopicReadController<String>()
        val attempt = read.state.value as GrammarTopicRead.Loading
        read.load(attempt) {
            read.close()
            "late completion"
        }
        assertSame(attempt, read.state.value)
    }

    @Test fun cancellationPropagatesAndNeverBecomesRetry() = runBlocking {
        val read = GrammarTopicReadController<String>()
        val attempt = read.state.value as GrammarTopicRead.Loading
        val canceled = CancellationException("screen left")
        try {
            read.load(attempt) { throw canceled }
            fail("Expected cancellation")
        } catch (caught: CancellationException) {
            assertSame(canceled, caught)
        }
        assertSame(attempt, read.state.value)
    }

    @Test fun canceledJobWithNoncooperativeLoaderCannotPublish() = runBlocking {
        val read = GrammarTopicReadController<String>()
        val attempt = read.state.value as GrammarTopicRead.Loading
        val work = launch {
            read.load(attempt) {
                currentCoroutineContext().cancel()
                "late completion"
            }
        }
        work.join()
        assertTrue(work.isCancelled)
        assertSame(attempt, read.state.value)
    }

    @Test fun immutableMissingAndMalformedAreTerminalWithoutRetryOrAward() = runBlocking {
        for (failure in listOf(FileNotFoundException("asset missing"), IllegalArgumentException("malformed JSON"), IllegalStateException("unclassified"))) {
            val read = GrammarTopicReadController<String>()
            val attempt = read.state.value as GrammarTopicRead.Loading
            read.load(attempt) { throw failure }
            val unavailable = read.state.value
            assertTrue(unavailable is GrammarTopicRead.Missing)
            assertSame(attempt.ticket, unavailable.ticket)
            read.retry(GrammarTopicRead.Unavailable(attempt.ticket))
            assertSame(unavailable, read.state.value)
            assertFalse(read.canAward(GrammarTopicRead.Ready(attempt.ticket, "fabricated")))
        }
    }

    @Test fun closingRetryBeforeLoadRetiresItsCallback() = runBlocking {
        val read = GrammarTopicReadController<String>()
        val attempt = read.state.value as GrammarTopicRead.Loading
        read.load(attempt) { throw IOException("temporary") }
        val failure = read.state.value as GrammarTopicRead.Unavailable
        read.retry(failure)
        val retry = read.state.value as GrammarTopicRead.Loading
        read.close()
        read.load(retry) { error("closed retry must not load") }
        read.retry(failure)
        assertSame(retry, read.state.value)
        assertFalse(read.canAward(GrammarTopicRead.Ready(retry.ticket, "fabricated")))
    }
}
