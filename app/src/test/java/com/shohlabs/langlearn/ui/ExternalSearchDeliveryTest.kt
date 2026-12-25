package com.shohlabs.langlearn.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalSearchDeliveryTest {
    @Test fun freshColdQueryOnlyDeliveredOnceAndDoesNotReplayOnReentry() {
        val delivery = ExternalSearchDelivery()
        val cold = LaunchRequest(query = "water", seq = 1)
        // The child effect may run before the root observation.
        assertEquals("water", delivery.take(cold, cold, dictionaryCurrent = true))
        delivery.observe(cold)
        assertNull(delivery.take(cold, cold, dictionaryCurrent = true))
        assertNull(delivery.take(cold, cold, dictionaryCurrent = true)) // later tab/recomposition
        val newIntent = LaunchRequest(query = "river", seq = 2)
        assertEquals("river", delivery.take(newIntent, newIntent, dictionaryCurrent = true))
        assertNull(delivery.take(newIntent, newIntent, dictionaryCurrent = true))
    }

    @Test fun onlyCurrentMountedDictionaryMayConsumePendingQuery() {
        val delivery = ExternalSearchDelivery()
        val request = LaunchRequest(query = "test", seq = 4)
        delivery.observe(request)
        assertNull(delivery.take(request, request, dictionaryCurrent = false))
        assertEquals("test", delivery.take(request, request, dictionaryCurrent = true))
        assertNull(delivery.take(request, request, dictionaryCurrent = true))
    }

    @Test fun newerIntentRetiresOldPendingAndConflictingSameSequenceCannotRemint() {
        val delivery = ExternalSearchDelivery()
        val first = LaunchRequest(query = "first", seq = 1)
        val newer = LaunchRequest(query = "newer", seq = 2)
        delivery.observe(first)
        assertNull(delivery.take(first, newer, dictionaryCurrent = true))
        assertNull(delivery.take(first, first, dictionaryCurrent = true))
        assertNull(delivery.take(newer, newer.copy(query = "conflict"), dictionaryCurrent = true))
        assertNull(delivery.take(newer, newer, dictionaryCurrent = true))
        val last = LaunchRequest(query = "last", seq = 3)
        assertEquals("last", delivery.take(last, last, dictionaryCurrent = true))
    }

    @Test fun restoredSequenceZeroAndNonSearchRoutesNeverInjectOldQuery() {
        val delivery = ExternalSearchDelivery()
        val restored = LaunchRequest(query = "old intent", seq = 0)
        delivery.observe(restored)
        assertNull(delivery.take(restored, restored, dictionaryCurrent = true))
        val firstNewIntent = LaunchRequest(query = "fresh", seq = 1)
        delivery.observe(firstNewIntent)
        val entry = LaunchRequest(query = "not this route", entryId = 7, seq = 2)
        delivery.observe(entry)
        assertNull(delivery.take(entry, entry, dictionaryCurrent = true))
        assertNull(delivery.take(firstNewIntent, firstNewIntent, dictionaryCurrent = true))
        val practice = LaunchRequest(query = "not this route", openPractice = true, seq = 3)
        assertNull(delivery.take(practice, practice, dictionaryCurrent = true))
        val social = LaunchRequest(query = "not this route", challengeCode = "deferred", seq = 4)
        assertNull(delivery.take(social, social, dictionaryCurrent = true))
        val sameTextExplicitlyResent = LaunchRequest(query = "old intent", seq = 5)
        assertEquals("old intent", delivery.take(sameTextExplicitlyResent, sameTextExplicitlyResent, dictionaryCurrent = true))
    }
}
