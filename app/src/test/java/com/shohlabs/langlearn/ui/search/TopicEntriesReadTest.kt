package com.shohlabs.langlearn.ui.search

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicEntriesReadTest {
    @Test fun successfulEmptyIsNotFailure() = runBlocking {
        val reads = TopicEntriesRead<String>()
        reads.load(reads.state.value as TopicEntriesReceipt.Loading) { emptyList() }
        assertTrue(reads.state.value is TopicEntriesReceipt.Empty)
    }

    @Test fun failedLoadRetriesOnceWithNewIdentityAndCannotPublishOldRows() = runBlocking {
        val reads = TopicEntriesRead<String>()
        val first = reads.state.value as TopicEntriesReceipt.Loading
        reads.load(first) { throw IOException("synthetic offline read") }
        val failed = reads.state.value as TopicEntriesReceipt.Failed
        reads.retry(failed)
        val retry = reads.state.value as TopicEntriesReceipt.Loading
        assertNotSame(first, retry)
        reads.retry(failed)
        assertSame(retry, reads.state.value)
        reads.load(first) { error("old attempt must not execute") }
        reads.load(retry) { listOf("fresh") }
        val ready = reads.state.value as TopicEntriesReceipt.Ready<String>
        assertEquals(listOf("fresh"), ready.rows)
        assertTrue(reads.canOpen(ready))
        assertFalse(reads.canOpen(TopicEntriesReceipt.Ready(listOf("fresh"))))
        reads.close()
        assertFalse(reads.canOpen(ready))
    }

    @Test fun closedScopeCannotPublishLateReceipt() = runBlocking {
        val reads = TopicEntriesRead<String>()
        val attempt = reads.state.value as TopicEntriesReceipt.Loading
        reads.load(attempt) {
            reads.close()
            listOf("stale")
        }
        assertSame(attempt, reads.state.value)
    }

    @Test fun cancellationNeverBecomesRetryableFailure() = runBlocking {
        val reads = TopicEntriesRead<String>()
        val attempt = reads.state.value as TopicEntriesReceipt.Loading
        val cancelled = CancellationException("synthetic cancellation")
        val failure = runCatching { reads.load(attempt) { throw cancelled } }.exceptionOrNull()
        assertSame(cancelled, failure)
        assertSame(attempt, reads.state.value)
    }

    @Test fun noncooperativeCanceledFetchCannotPublish() = runBlocking {
        val reads = TopicEntriesRead<String>()
        val attempt = reads.state.value as TopicEntriesReceipt.Loading
        val work = launch {
            reads.load(attempt) {
                currentCoroutineContext().cancel()
                listOf("stale")
            }
        }
        work.join()
        assertTrue(work.isCancelled)
        assertSame(attempt, reads.state.value)
    }
}
