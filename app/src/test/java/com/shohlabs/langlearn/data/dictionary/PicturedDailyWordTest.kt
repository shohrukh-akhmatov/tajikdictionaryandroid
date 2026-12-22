package com.shohlabs.langlearn.data.dictionary

import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PicturedDailyWordTest {
    private val epoch = LocalDate.ofEpochDay(0)
    private data class Entry(val id: Int, val headword: String, val imageKey: String?)

    @Test
    fun `matches the decoded picture to the exact resolved entry`() {
        runBlocking {
            val entries = listOf(
                Entry(4, "дар", "door"),
                Entry(9, "китоб", "book"),
            ).associateBy(Entry::headword)
            val loaded = mutableListOf<String>()
            val result = selectPicturedDailyWord(
                pool = listOf("дар", "китоб"),
                date = epoch.plusDays(1),
                lookupWord = entries::get,
                imageKeyFor = Entry::imageKey,
                loadPicture = { key -> loaded += key; "decoded:$key" },
            )
            assertEquals(PicturedDailyWord(entries.getValue("китоб"), "decoded:book"), result)
            assertEquals(listOf("book"), loaded)
        }
    }

    @Test
    fun `skips missing entries unmatched keys and decode failures without losing the pair`() {
        runBlocking {
            val entries = mapOf(
                "no-key" to Entry(7, "no-key", null),
                "bad-file" to Entry(8, "bad-file", "corrupt"),
                "good" to Entry(9, "good", "apple"),
            )
            val loaded = mutableListOf<String>()
            val result = selectPicturedDailyWord(
                pool = listOf("absent", "no-key", "bad-file", "good"),
                date = epoch,
                lookupWord = entries::get,
                imageKeyFor = Entry::imageKey,
                loadPicture = { key -> loaded += key; if (key == "apple") "pixels" else null },
            )
            assertEquals(PicturedDailyWord(entries.getValue("good"), "pixels"), result)
            assertEquals(listOf("corrupt", "apple"), loaded)
        }
    }

    @Test
    fun `caps probes and wraps from a negative civil epoch day deterministically`() {
        runBlocking {
            val pool = (0..9).map(Int::toString)
            val lookedUp = mutableListOf<String>()
            val result = selectPicturedDailyWord(
                pool = pool,
                date = epoch.minusDays(1),
                lookupWord = { headword ->
                    lookedUp += headword
                    Entry(headword.toInt(), headword, headword)
                },
                imageKeyFor = Entry::imageKey,
                loadPicture = { key -> if (key == "7") "not probed" else null },
            )
            assertNull(result)
            assertEquals(listOf("9", "0", "1", "2", "3", "4", "5", "6"), lookedUp)
        }
    }

    @Test
    fun `empty and entirely undecodable pools return no Home card`() {
        runBlocking {
            val empty = selectPicturedDailyWord<Entry, String>(
                pool = emptyList(),
                date = epoch,
                lookupWord = { error("no lookup for empty pool") },
                imageKeyFor = { error("no key for empty pool") },
                loadPicture = { error("no decode for empty pool") },
            )
            val failed = selectPicturedDailyWord<Entry, String>(
                pool = listOf("word"),
                date = epoch,
                lookupWord = { Entry(12, it, "missing-local-file") },
                imageKeyFor = Entry::imageKey,
                loadPicture = { null },
            )
            assertNull(empty)
            assertNull(failed)
        }
    }
    @Test
    fun `keeps Support and Bridge meaning and exposes only English in true Immersion`() {
        assertTrue(allowsPicturedDailyPreview("SUPPORT", "tg"))
        assertTrue(allowsPicturedDailyPreview("BRIDGE", "ru"))
        assertTrue(allowsPicturedDailyPreview("IMMERSION", "en"))
        assertFalse(allowsPicturedDailyPreview("IMMERSION", "tg"))
        assertFalse(allowsPicturedDailyPreview("IMMERSION", "ru"))
        assertFalse(allowsPicturedDailyPreview("", "en"))
        assertFalse(allowsPicturedDailyPreview("unknown", "uz"))
    }
}
