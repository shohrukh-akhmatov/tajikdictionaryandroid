package com.shohlabs.langlearn.data.cloud

import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineGameplayHoldTest {
    /** Source wiring regression only; does not start Firebase or attest a device. */
    @Test
    fun bootstrapSuppressesPeriodicAppCheckButRetainsOnDemandToken() {
        val path = "java/com/shohlabs/langlearn/TajikDictionaryApp.kt"
        val source = listOf(File("src/main/$path"), File("app/src/main/$path"))
            .firstOrNull(File::isFile)?.readText()?.filterNot(Char::isWhitespace)
            ?: error("Missing App Check bootstrap source")
        assertTrue(source.contains("appCheck.installAppCheckProviderFactory(factory,false)"))
        assertTrue(source.contains("appCheck.installAppCheckProviderFactory(com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory.getInstance(),false,)"))
        val disableRefresh = "appCheck.setTokenAutoRefreshEnabled(false)"
        val firstDisable = source.indexOf(disableRefresh)
        val lastDisable = source.lastIndexOf(disableRefresh)
        val firstFactoryInstall = source.indexOf("appCheck.installAppCheckProviderFactory(")
        val lastFactoryInstall = source.lastIndexOf("appCheck.installAppCheckProviderFactory(")
        assertTrue(firstDisable >= 0 && firstDisable < firstFactoryInstall)
        assertTrue(lastFactoryInstall >= firstFactoryInstall && lastDisable > lastFactoryInstall)
        assertTrue(source.contains("appCheck.getAppCheckToken(false)"))
    }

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
