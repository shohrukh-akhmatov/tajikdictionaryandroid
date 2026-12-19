package com.shohlabs.langlearn.ui.grammar

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test

class GrammarRoadmapIndexTest {
    @Test
    fun transientReadFailureCanRecoverOnNextAttempt() {
        runBlocking {
            var reads = 0
            suspend fun read(): List<String> {
                if (++reads == 1) throw IOException("fake stream")
                return listOf("A0", "A1")
            }
            assertEquals(
                GrammarRoadmapIndexState.Unavailable,
                loadGrammarRoadmapIndex(List<String>::isNotEmpty, ::read),
            )
            assertEquals(
                GrammarRoadmapIndexState.Ready(listOf("A0", "A1")),
                loadGrammarRoadmapIndex(List<String>::isNotEmpty, ::read),
            )
            assertEquals(2, reads)
        }
    }

    @Test
    fun emptyParsedLevelsAreUnavailable() {
        runBlocking {
            assertEquals(
                GrammarRoadmapIndexState.Unavailable,
                loadGrammarRoadmapIndex(List<String>::isNotEmpty) { emptyList() },
            )
        }
    }

    @Test
    fun operationCancellationIsNotUnavailable() {
        runBlocking {
            val cancellation = CancellationException("fake cancellation")
            try {
                loadGrammarRoadmapIndex(List<String>::isNotEmpty) { throw cancellation }
                fail("Cancellation should escape")
            } catch (caught: CancellationException) {
                assertEquals(cancellation, caught)
            }
        }
    }

    @Test
    fun cancelledAttemptCannotPublishValueReturnedByNonCooperativeReader() {
        runBlocking {
            var reachedPublication = false
            launch {
                loadGrammarRoadmapIndex(List<String>::isNotEmpty) {
                    currentCoroutineContext().cancel()
                    listOf("stale")
                }
                reachedPublication = true
            }.join()
            assertFalse(reachedPublication)
        }
    }
}
