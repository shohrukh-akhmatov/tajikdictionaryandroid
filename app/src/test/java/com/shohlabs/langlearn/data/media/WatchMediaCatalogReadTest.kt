package com.shohlabs.langlearn.data.media

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchMediaCatalogReadTest {
    private val valid = """{"series":[{"id":"series"}],"lessons":[{"id":"lesson","series_id":"series"}]}"""
    private val empty = """{"series":[],"lessons":[]}"""

    @Test fun realCatalogAndAuthenticEmptyRetainExistingDecode() = runBlocking {
        val loaded = MediaCatalogRepository(openCatalogStream = { valid.byteInputStream() }).readWatchCatalog()
        assertEquals(listOf("lesson"), loaded.lessonsForSeries("series").map { it.id })
        assertTrue(MediaCatalogRepository(openCatalogStream = { empty.byteInputStream() })
            .readWatchCatalog().lessons.isEmpty())
    }

    @Test fun badStreamIsRetryableWithoutCachingFailure() = runBlocking {
        var reads = 0
        val repository = MediaCatalogRepository(openCatalogStream = {
            if (++reads == 1) throw IOException("fake bundle failure")
            valid.byteInputStream()
        })
        assertTrue(runCatching { repository.readWatchCatalog() }.exceptionOrNull() is IOException)
        assertEquals("lesson", repository.readWatchCatalog().lessons.single().id)
        assertEquals("lesson", repository.readWatchCatalog().lessons.single().id)
        assertEquals(2, reads)
    }

    @Test fun malformedEnvelopeOrUnknownParentIsNotARealEmptyCatalog() = runBlocking {
        for (bad in listOf("{", "{}", "$empty true", """{"series":[],"lessons":[{"id":"orphan","series_id":"unknown"}]}""")) {
            val repository = MediaCatalogRepository(openCatalogStream = { bad.byteInputStream() })
            assertTrue(runCatching { repository.readWatchCatalog() }.isFailure)
        }
        val legacy = MediaCatalogRepository(openCatalogStream = { "{}".byteInputStream() })
        assertEquals(MediaCatalog.Empty, legacy.loadCatalog())
        assertTrue(runCatching { legacy.readWatchCatalog() }.isFailure)
    }

    @Test fun strictReadRejectsMalformedFormsEvenAfterLegacyRead() = runBlocking {
        val duplicateEnvelope = """{"series":[],"lessons":[{"id":"orphan","series_id":"missing"}],"lessons":[]}"""
        val illegalEscape = """{"series":[{"id":"ser\qies"}],"lessons":[{"id":"lesson","series_id":"serqies"}]}"""
        val rawControl = """{"series":[{"id":"series","title":"before${0x01.toChar()}after"}],"lessons":[]}"""
        val badNumber = """{"schema_version":01,"series":[],"lessons":[]}"""
        for (bad in listOf(duplicateEnvelope, illegalEscape, rawControl, badNumber)) {
            val repository = MediaCatalogRepository(openCatalogStream = { bad.byteInputStream() })
            repository.loadCatalog()
            assertTrue(runCatching { repository.readWatchCatalog() }.isFailure)
        }
    }

    @Test fun strictReadRejectsMalformedUtf8InsteadOfInventingACatalog() = runBlocking {
        val bytes = """{"series":[],"lessons":[],"note":"x"}""".toByteArray()
        bytes[bytes.indexOf('x'.code.toByte())] = 0x80.toByte()
        val repository = MediaCatalogRepository(openCatalogStream = { bytes.inputStream() })
        assertTrue(runCatching { repository.readWatchCatalog() }.isFailure)
    }

    @Test fun operationCancellationIsNotConvertedToEmpty() = runBlocking {
        val repository = MediaCatalogRepository(openCatalogStream = { throw CancellationException("fake cancel") })
        assertTrue(runCatching { repository.readWatchCatalog() }.exceptionOrNull() is CancellationException)
    }
}
