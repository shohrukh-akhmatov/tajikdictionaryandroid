package com.shohlabs.langlearn.ui.mywords

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class SavedWordsPanePracticePolicyTest {
    @Test fun onlyWholeSavedListCanLaunchSavedPractice() {
        assertEquals(listOf(MyWordsFilter.SAVED, MyWordsFilter.LEARNING, MyWordsFilter.KNOWN), MyWordsFilter.entries)
        assertTrue(permitsWholeSavedPractice(MyWordsFilter.SAVED, " ", true))
        assertFalse(permitsWholeSavedPractice(MyWordsFilter.SAVED, "word", true))
        assertFalse(permitsWholeSavedPractice(MyWordsFilter.SAVED, "", false))
        assertFalse(permitsWholeSavedPractice(MyWordsFilter.LEARNING, "", true))
        assertFalse(permitsWholeSavedPractice(MyWordsFilter.KNOWN, "", true))
    }
}
