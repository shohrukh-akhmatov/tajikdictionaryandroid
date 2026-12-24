package com.shohlabs.langlearn.ui.share

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SharePayloadCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun distinctExplicitSharesNeverOverwriteEarlierPayloadOrLegacyFiles() {
        val cache = folder.newFolder("cache")
        val legacy = File(cache, "share/jahon-share.png").apply {
            parentFile!!.mkdirs()
            writeText("legacy")
        }
        val first = requireNotNull(SharePayloadCache.write(cache) {
            it.write(byteArrayOf(1, 2, 3)); true
        })
        val second = requireNotNull(SharePayloadCache.write(cache) {
            it.write(byteArrayOf(4, 5, 6)); true
        })
        assertNotEquals(first.canonicalPath, second.canonicalPath)
        assertArrayEquals(byteArrayOf(1, 2, 3), first.readBytes())
        assertArrayEquals(byteArrayOf(4, 5, 6), second.readBytes())
        assertEquals("legacy", legacy.readText())
        assertEquals(first.parentFile, second.parentFile)
        assertEquals("card-payload-v2", first.parentFile!!.name)
    }

    @Test fun countAndByteCapacityFailClosedWithoutDeletingAHandedOffPayload() {
        val cache = folder.newFolder("bounded")
        val first = requireNotNull(SharePayloadCache.write(cache, maxFiles = 2, maxBytes = 5) {
            it.write(byteArrayOf(1, 2, 3)); true
        })
        val second = requireNotNull(SharePayloadCache.write(cache, maxFiles = 2, maxBytes = 5) {
            it.write(byteArrayOf(4, 5)); true
        })
        var called = false
        assertNull(SharePayloadCache.write(cache, maxFiles = 2, maxBytes = 5) {
            called = true; true
        })
        assertFalse(called)
        assertArrayEquals(byteArrayOf(1, 2, 3), first.readBytes())
        assertArrayEquals(byteArrayOf(4, 5), second.readBytes())

        val byteCap = folder.newFolder("byte-cap")
        val retained = requireNotNull(SharePayloadCache.write(byteCap, maxBytes = 4) {
            it.write(byteArrayOf(1, 2, 3)); true
        })
        assertNull(SharePayloadCache.write(byteCap, maxBytes = 4) {
            it.write(byteArrayOf(4, 5)); true
        })
        assertArrayEquals(byteArrayOf(1, 2, 3), retained.readBytes())
        assertEquals(listOf(retained.name), retained.parentFile!!.list()!!.toList())
    }

    @Test fun failedOrEmptyEncodingDoesNotExposeOrRetainNewFile() {
        val cache = folder.newFolder("failed")
        val first = requireNotNull(SharePayloadCache.write(cache, maxBytes = 5) {
            it.write(byteArrayOf(8)); true
        })
        assertNull(SharePayloadCache.write(cache, maxBytes = 5) {
            it.write(byteArrayOf(1, 2)); false
        })
        assertNull(SharePayloadCache.write(cache, maxBytes = 5) { true })
        assertNull(SharePayloadCache.write(cache, maxBytes = 5) {
            it.write(1); it.write(byteArrayOf(2, 3, 4, 5)); true
        })
        assertArrayEquals(byteArrayOf(8), first.readBytes())
        assertEquals(listOf(first.name), first.parentFile!!.list()!!.toList())
    }
}
