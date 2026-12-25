package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.domain.model.TopicCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class LearnTopicsReadTest {
    @Test fun cleanReadFailureIsRetryableAndSuccessfulEmptyIsNotFakeFailure() = runBlocking {
        val states = mutableListOf<LearnTopicsReadState>()
        readLearnTopics({ throw IOException("unavailable dictionary") }, { true }, { states += it })
        assertEquals(listOf(LearnTopicsReadState.Unavailable), states)
        readLearnTopics({ emptyList() }, { true }, { states += it })
        assertEquals(LearnTopicsReadState.Ready(emptyList()), states.last())
        val current = listOf(TopicCount("travel", 2))
        readLearnTopics({ current }, { true }, { states += it })
        assertEquals(LearnTopicsReadState.Ready(current), states.last())
    }

    @Test fun retiredModeReadNeverPublishesToSuccessorEvenIfItEventuallyCompletes() = runBlocking {
        var current = true
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val states = mutableListOf<LearnTopicsReadState>()
        val old = launch {
            readLearnTopics(
                { started.complete(Unit); release.await(); listOf(TopicCount("old", 1)) },
                { current }, { states += it },
            )
        }
        started.await()
        current = false
        release.complete(Unit)
        old.join()
        assertTrue(states.isEmpty())
        readLearnTopics({ listOf(TopicCount("new", 1)) }, { true }, { states += it })
        assertEquals(listOf(LearnTopicsReadState.Ready(listOf(TopicCount("new", 1)))), states)
    }

    @Test fun cancellationAndCorruptTopicRowsDoNotPublishStaleOrInventedTopics() = runBlocking {
        val states = mutableListOf<LearnTopicsReadState>()
        val cancelled = runCatching {
            readLearnTopics({ throw CancellationException("retired") }, { true }, { states += it })
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertTrue(states.isEmpty())
        for (rows in listOf(listOf(TopicCount("", 1)), listOf(TopicCount("bad", 0)),
            listOf(TopicCount("duplicate", 1), TopicCount("duplicate", 2)))) {
            readLearnTopics({ rows }, { true }, { states += it })
            assertEquals(LearnTopicsReadState.Unavailable, states.last())
        }
    }

    @Test fun onlyCurrentCatalogAllowsSpecificTopicAndOtherDecksRemainAvailable() {
        val selected = GameDeckSource.Topic("travel")
        val ready = LearnTopicsReadState.Ready(listOf(TopicCount("travel", 4)))
        assertTrue(learnTopicOffered(ready, "travel"))
        assertEquals(selected, learnEffectiveDeck(selected, ready))
        for (state in listOf(LearnTopicsReadState.Loading, LearnTopicsReadState.Unavailable,
            LearnTopicsReadState.Ready(listOf(TopicCount("new", 1))))) {
            assertFalse(learnTopicOffered(state, "travel"))
            assertEquals(GameDeckSource.SmartMix, learnEffectiveDeck(selected, state))
            assertEquals(GameDeckSource.DueReviews, learnEffectiveDeck(GameDeckSource.DueReviews, state))
            assertEquals(GameDeckSource.Saved, learnEffectiveDeck(GameDeckSource.Saved, state))
        }
    }
}
