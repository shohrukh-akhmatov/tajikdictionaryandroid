package com.shohlabs.langlearn.data.cloud

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallableEnvelopeTest {
    @Test
    fun onlyExactResultObjectIsAccepted() {
        val parsed = SupabaseSyncClient.parseCallableResult("""{"result":{"ok":true}}""")
        assertEquals(true, JSONObject(parsed!!).opt("ok"))
        assertEquals("{}", SupabaseSyncClient.parseCallableResult(""" {"result":{}} """))
        for (bad in listOf(
            "", "{}", """{"ok":true}""", """{"result":null}""", """{"result":[] }""",
            """{"result":"{}"}""", """{"result":true}""", """{"result":{},"error":{}}""",
            """{"result":{},"extra":1}""", """{"result":{},"result":{}}""",
            """{"result":{"ok":true,"ok":false}}""", """{"result":{}}garbage""",
            """{"result":{}}{}""", """{result:{}}""", "{'result':{}}",
            """{"result":{/*bad*/}}""", """{"result":{}}""" + '\u0000',
            """{"result":{"deep":""" + "[".repeat(33) + "0" + "]".repeat(33) + "}}",
        )) {
            assertNull(bad, SupabaseSyncClient.parseCallableResult(bad))
        }
    }
}
