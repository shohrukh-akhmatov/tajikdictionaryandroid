package com.shohlabs.langlearn.ui.share

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareCardRenderRecoveryTest {
    @Test fun optionalPreviewErrorIsNotLoadingAndExplicitRetryCanSucceed() = runBlocking {
        var calls = 0
        val failed = resolveShareCardRender<String> {
            calls++
            throw IllegalStateException("synthetic raster or renderer failure")
        }
        assertSame(ShareCardRenderState.Failed, failed)
        assertEquals(1, calls)
        val ready = resolveShareCardRender {
            calls++
            "rendered"
        }
        assertEquals(ShareCardRenderState.Ready("rendered"), ready)
        assertEquals(2, calls)
    }

    @Test fun boundedPreviewAllocationFailureAllowsRetry() = runBlocking {
        val failed = resolveShareCardRender<String> { throw OutOfMemoryError("synthetic") }
        assertSame(ShareCardRenderState.Failed, failed)
        assertEquals(ShareCardRenderState.Ready("retry"), resolveShareCardRender { "retry" })
    }

    @Test fun cancellationIsNotReportedAsFailedOrReady() = runBlocking {
        var canceled = false
        try {
            resolveShareCardRender<String> { throw CancellationException("retired") }
        } catch (_: CancellationException) {
            canceled = true
        }
        assertTrue(canceled)

        var published = false
        val work = launch {
            resolveShareCardRender {
                cancel()
                "stale"
            }
            published = true
        }
        work.join()
        assertTrue(work.isCancelled)
        assertFalse(published)
    }
}
