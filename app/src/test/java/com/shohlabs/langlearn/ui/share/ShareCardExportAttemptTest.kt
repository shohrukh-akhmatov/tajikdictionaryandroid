package com.shohlabs.langlearn.ui.share

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ShareCardExportAttemptTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun chooserRequiresSameActiveAttemptRenderCardOwnerAndPayload() {
        val render = Any()
        val image = Any()
        val attempt = ShareCardExportAttempt(render, image)
        assertTrue(attempt.admits(attempt, render, image, true, true))
        assertFalse(attempt.admits(null, render, image, true, true))
        assertFalse(attempt.admits(ShareCardExportAttempt(render, image), render, image, true, true))
        assertFalse(attempt.admits(attempt, Any(), image, true, true))
        assertFalse(attempt.admits(attempt, render, Any(), true, true))
        assertFalse(attempt.admits(attempt, render, null, true, true))
        assertFalse(attempt.admits(attempt, render, image, false, true))
        assertFalse(attempt.admits(attempt, render, image, true, false))
    }

    @Test fun retireBeforePreparationCompletesDiscardsOnlyItsFile() {
        val cache = folder.newFolder("late")
        val retained = requireNotNull(SharePayloadCache.write(cache) { it.write(42); true })
        val custody = SharePayloadCustody()
        custody.prepare(cache) {
            it.write(byteArrayOf(1, 2, 3))
            // Simulate retirement while a blocking encode finishes.
            custody.discardUnexposed()
            true
        }
        assertNull(custody.preparedFile())
        assertArrayEquals(byteArrayOf(42), retained.readBytes())
        assertEquals(listOf(retained.name), retained.parentFile!!.list()!!.toList())
    }

    @Test fun cancellationAfterIoDiscardsUnexposedButNeverAnEarlierHandedOffFile() {
        val cache = folder.newFolder("after-io")
        val handedOff = SharePayloadCustody()
        handedOff.prepare(cache) { it.write(99); true }
        val exposed = requireNotNull(handedOff.preparedFile())
        assertTrue(handedOff.markExposed(exposed))
        handedOff.discardUnexposed()
        assertTrue(exposed.exists())

        val stale = SharePayloadCustody()
        stale.prepare(cache) { it.write(5); true }
        val unexposed = requireNotNull(stale.preparedFile())
        stale.discardUnexposed()
        assertFalse(unexposed.exists())
        assertNull(stale.preparedFile())
        assertFalse(stale.markExposed(unexposed))
        assertArrayEquals(byteArrayOf(99), exposed.readBytes())
    }

    @Test fun oneCustodyCannotOverwriteOrExposeDifferentPreparedFile() {
        val cache = folder.newFolder("one-attempt")
        val custody = SharePayloadCustody()
        custody.prepare(cache) { it.write(7); true }
        val owned = requireNotNull(custody.preparedFile())
        var called = false
        custody.prepare(cache) { called = true; it.write(8); true }
        assertFalse(called)
        assertFalse(custody.markExposed(File(owned.path)))
        assertSame(owned, custody.preparedFile())
        assertTrue(custody.markExposed(owned))
        assertNull(custody.preparedFile())
        custody.discardUnexposed()
        assertArrayEquals(byteArrayOf(7), owned.readBytes())
    }

    @Test fun failedEncodingHasNoUnexposedPayload() {
        val cache = folder.newFolder("failed-encode")
        val custody = SharePayloadCustody()
        custody.prepare(cache) { it.write(9); false }
        assertNull(custody.preparedFile())
        custody.discardUnexposed()
        assertTrue(File(cache, "share/card-payload-v2").list().orEmpty().isEmpty())
    }
}
