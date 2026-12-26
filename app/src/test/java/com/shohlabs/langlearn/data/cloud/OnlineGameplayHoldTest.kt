package com.shohlabs.langlearn.data.cloud

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineGameplayHoldTest {
    @Test
    fun heldDirectOnlineTransportReturnsNoMatchOrSyntheticRevision() = runBlocking {
        assertFalse(FirebaseOnlineIdentityCoordinator.onlineGameplayAvailable())
        assertNull(SupabaseSyncClient.duelRawMatchmake(JSONObject().put("action", "enqueue")))
        val state = SupabaseSyncClient.duelFetchMatchStateEnvelope("untrusted-match")
        assertNull(state.match)
        assertNull(state.lastMove)
        assertNull(state.serverGeneration)
        assertNull(state.serverRevision)
        assertNull(state.latestRevision)
    }
}
