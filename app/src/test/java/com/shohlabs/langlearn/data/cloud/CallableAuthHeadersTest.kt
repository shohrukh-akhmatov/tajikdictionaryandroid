package com.shohlabs.langlearn.data.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallableAuthHeadersTest {
    @Test
    fun idRefreshComesBeforeAppCheckAndBothAreAdmitted() {
        val order = mutableListOf<String>()
        val result = SupabaseSyncClient.prepareCallableAuthHeaders(
            current = { order.add("current"); true },
            idTokenProvider = { order.add("id"); "id-token" },
            appCheckProvider = { order.add("appcheck"); "app-token" },
        )
        assertEquals(listOf("current", "id", "current", "appcheck", "current"), order)
        assertEquals("id-token", result?.idToken)
        assertEquals("app-token", result?.appCheckToken)
    }

    @Test
    fun staleOwnerOrConfigPreventsRefreshOrDispatch() {
        var current = false
        var appCheckCalls = 0
        var idCalls = 0
        fun prepare() = SupabaseSyncClient.prepareCallableAuthHeaders(
            current = { current },
            idTokenProvider = { idCalls++; current = false; "id-token" },
            appCheckProvider = { appCheckCalls++; "app-token" },
        )
        assertNull(prepare())
        assertEquals(0, idCalls)
        current = true
        assertNull(prepare())
        assertEquals(1, idCalls)
        assertEquals(0, appCheckCalls)
        current = true
        assertNull(SupabaseSyncClient.prepareCallableAuthHeaders(
            current = { current },
            idTokenProvider = { "id-token" },
            appCheckProvider = { current = false; "app-token" },
        ))
    }
}
