package com.shohlabs.langlearn.data.dictionary

import org.junit.Assert.*
import org.junit.Test

class DictionarySchemaProbeRetryTest {
    @Test fun transientOpenFailureIsNotCachedAsLegacyAbsence() {
        var calls = 0
        val probe = retryableDictionarySchemaProbe {
            calls += 1
            if (calls == 1) throw IllegalStateException("synthetic transient open")
            true
        }
        assertTrue(runCatching { probe.value }.isFailure)
        assertFalse(probe.isInitialized())
        assertTrue(probe.value)
        assertTrue(probe.isInitialized())
        assertTrue(probe.value)
        assertEquals(2, calls)
    }

    @Test fun confirmedOldSchemaAbsenceIsCachedWithoutRepeatedIo() {
        var calls = 0
        val probe = retryableDictionarySchemaProbe {
            calls += 1
            false
        }
        assertFalse(probe.value)
        assertTrue(probe.isInitialized())
        assertFalse(probe.value)
        assertEquals(1, calls)
    }

    @Test fun repeatedFailuresRemainFailuresNotNegativeSchemaObservations() {
        var calls = 0
        val probe = retryableDictionarySchemaProbe {
            calls += 1
            throw IllegalStateException("synthetic SQL read failure")
        }
        repeat(3) {
            assertTrue(runCatching { probe.value }.isFailure)
            assertFalse(probe.isInitialized())
        }
        assertEquals(3, calls)
    }
}
