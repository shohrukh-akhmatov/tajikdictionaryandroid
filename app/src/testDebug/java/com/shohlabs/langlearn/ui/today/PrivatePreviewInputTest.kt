package com.shohlabs.langlearn.ui.today

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivatePreviewInputTest {
    @Test fun pendingAndResolvedAbsenceAreDistinct() {
        assertNotEquals(PrivatePreviewLoad.Loading, PrivatePreviewLoad.resolved<String>(null))
        assertEquals(PrivatePreviewLoad.Absent, PrivatePreviewLoad.resolved<String>(null))
        assertEquals(PrivatePreviewLoad.Available("loaded"), PrivatePreviewLoad.resolved("loaded"))
    }

    @Test fun overLimitPasteKeepsPreviousDraftAndSignalsRejection() {
        val atLimit = PrivatePreviewDraft().edit("😀".repeat(1000))
        assertFalse(atLimit.overLimit)
        assertEquals(2000, atLimit.text.length)
        val rejected = atLimit.edit(atLimit.text + "a")
        assertTrue(rejected.overLimit)
        assertEquals(atLimit.text, rejected.text)
        assertEquals(PrivatePreviewDraft("revised"), rejected.edit("revised"))
    }

    @Test fun onlyExactBytesAtOrBelowLimitPass() {
        val hashOfAbc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertArrayEquals("abc".toByteArray(), "abc".byteInputStream().readPrivatePreviewVerified(3, hashOfAbc))
        assertNull("abc".byteInputStream().readPrivatePreviewVerified(2, hashOfAbc))
        assertNull("ABC".byteInputStream().readPrivatePreviewVerified(3, hashOfAbc))
        assertNull("abc\n".byteInputStream().readPrivatePreviewVerified(8, hashOfAbc))
    }
}
