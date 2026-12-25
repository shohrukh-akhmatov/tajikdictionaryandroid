package com.shohlabs.langlearn.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SupportComposerLaunchTest {
    @Test fun successfulLaunchDismissesOnce() {
        val events = mutableListOf<String>()
        openSupportComposer({ events += "launch" }, { events += "dismiss" }, { events += "unavailable" })
        assertEquals(listOf("launch", "dismiss"), events)
    }

    @Test fun failureLeavesPreviewAndRetryCanDismiss() {
        val events = mutableListOf<String>()
        openSupportComposer({ events += "launch"; throw IllegalStateException("no composer") },
            { events += "dismiss" }, { events += "unavailable" })
        assertEquals(listOf("launch", "unavailable"), events)
        openSupportComposer({ events += "retry" }, { events += "dismiss" }, { events += "unavailable" })
        assertEquals(listOf("launch", "unavailable", "retry", "dismiss"), events)
    }

    @Test fun deniedLaunchDoesNotDismiss() {
        val events = mutableListOf<String>()
        openSupportComposer({ throw SecurityException("denied") }, { events += "dismiss" }, { events += "unavailable" })
        assertEquals(listOf("unavailable"), events)
    }
}
