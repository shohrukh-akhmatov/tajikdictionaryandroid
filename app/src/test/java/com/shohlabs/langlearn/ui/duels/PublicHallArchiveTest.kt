package com.shohlabs.langlearn.ui.duels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

class PublicHallArchiveTest {
    private fun archive(raw: String, status: Int = 200, url: String? = PUBLIC_CHAMPIONS_JSON_URL) =
        PublicHallArchive.admit(raw.toByteArray(Charsets.UTF_8), status, url)

    @Test
    fun exactRevisionedPublicArchiveAndConfirmedEmpty() {
        val empty = requireNotNull(archive("""{"revision":1,"weeks":[]}"""))
        val rows = requireNotNull(archive("""{"revision":2,"weeks":[{"week":"2024-12-23","winners":["CD3"]},{"week":"2024-12-30","winners":["Learner1","Bob 2"]}]}"""))
        assertEquals(1L, empty.revision)
        assertTrue(empty.sortedWeeks.isEmpty())
        assertEquals(listOf("2024-12-30", "2024-12-23"), rows.sortedWeeks.map { it.week })
        assertEquals(listOf("Learner1", "Bob 2"), rows.sortedWeeks[0].winners)
        assertTrue(rows.follows(empty))
        assertTrue(rows.follows(rows))
        assertFalse(rows.copy(weeks = emptyList()).follows(rows))
        assertFalse(empty.follows(rows))
        assertTrue(PublicHallArchive.isCanonicalMonday("0001-01-01"))
        assertTrue(PublicHallArchive.isCanonicalMonday("2024-12-30"))
        assertFalse(PublicHallArchive.isCanonicalMonday("2024-02-30"))
        assertFalse(PublicHallArchive.isCanonicalMonday("2024-12-31"))
    }

    @Test
    fun malformedArchiveCannotBeConfirmedEmptyOrDisplayAnyRow() {
        val invalid = listOf(
            """{"weeks":[]}""",
            """{"revision":0,"weeks":[]}""",
            """{"revision":-1,"weeks":[]}""",
            """{"revision":true,"weeks":[]}""",
            """{"revision":1.0,"weeks":[]}""",
            """{"revision":1e0,"weeks":[]}""",
            """{"revision":01,"weeks":[]}""",
            """{"revision":9007199254740992,"weeks":[]}""",
            """{"revision":1,"revision":2,"weeks":[]}""",
            """{"revision":1,"rev\u0069sion":2,"weeks":[]}""",
            """{"revision":1,"weeks":[],"unknown":true}""",
            """{"revision":1,"weeks":[{"week":"2024-12-30","winners":[]}]}""",
            """{"revision":1,"weeks":[{"week":"2024-12-30","winners":["AA","BB","CC","DD"]}]}""",
            """{"revision":1,"weeks":[{"week":"2024-12-30","winners":["AA"]},{"week":"2024-12-30","winners":["BB"]}]}""",
            """{"revision":1,"weeks":[{"week":"2024-12-31","winners":["AA"]}]}""",
            """{"revision":1,"weeks":[{"week":"2024-12-30","winners":["A"]}]}""",
            """{"revision":1,"weeks":[{"week":"2024-12-30","winners":["AA  BB"]}]}""",
            """{"revision":1,"weeks":[{"week":"2024-12-30","winners":["AA"],"rank":1}]}""",
            """{"revision":1,"weeks":[{"week":"2024-12-30","winners":["AA"],"winners":["BB"]}]}""",
            """{"revision":1,"weeks":[]} {}""",
            """{"revision":1,"weeks":[{"week":"2024-12-30","winners":["Учитель"]}]}""",
        )
        invalid.forEach { assertNull(it, archive(it)) }
        assertNull(archive(" ".repeat(PublicHallArchive.MAX_BYTES + 1)))
        assertNull(PublicHallArchive.admit(byteArrayOf(0xC3.toByte(), 0x28), 200, PUBLIC_CHAMPIONS_JSON_URL))
        val extraWeeks = (0..104).joinToString(",") { i ->
            val day = java.time.LocalDate.of(2024, 1, 1).plusWeeks(i.toLong())
            """{"week":"$day","winners":["AA"]}"""
        }
        assertNull(archive("""{"revision":1,"weeks":[$extraWeeks]}"""))
    }

    @Test
    fun onlyExactStaticResponseUrlAndSuccessStatusAdmit() {
        val raw = """{"revision":1,"weeks":[]}"""
        assertNotNull(archive(raw))
        assertNull(archive(raw, 302))
        assertNull(archive(raw, 404))
        assertNull(archive(raw, url = "https://other.example/champions.json"))
        assertNull(archive(raw, url = PUBLIC_CHAMPIONS_JSON_URL + "?extra=1"))
        assertNull(archive(raw, url = null))
    }

    @Test
    fun dispatchRechecksOriginalVisitAndCookieBoundaryBeforeSend() = runBlocking {
        val original = Any()
        var current: Any = original
        var cookiesClear = true
        var operations = 0
        suspend fun step(expected: Any = original) = dispatchPublicHallRead(
            admit = { current === expected },
            cookiesClear = { cookiesClear },
            operation = { ++operations },
        )
        assertEquals(1, step()) // lazy connection creation
        current = Any() // retire original visit before actual responseCode/send
        assertNull(step())
        assertEquals(1, operations)
        val next = Any()
        current = next
        cookiesClear = false
        assertNull(step(next))
        assertEquals(1, operations)
        cookiesClear = true
        assertNull(step()) // fresh visit never reuses the retired original token
        assertEquals(2, step(next))
        val cancelled = runCatching {
            dispatchPublicHallRead<Int>(
                admit = { throw CancellationException("fixture retired") },
                cookiesClear = { true },
                operation = { ++operations },
            )
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(2, operations)
    }
}
