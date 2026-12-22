package com.shohlabs.langlearn.widget

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shohlabs.langlearn.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InteractiveWidgetOpenIntentTest {
    @Test
    fun neutralIntentHasDistinctFilterIdentityEvenWhenRequestCodesCoincide() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val neutral = neutralInteractiveWidgetOpenIntent(context)
        val oldInteractive = Intent(context, MainActivity::class.java)
            .putExtra(WordOfTheDayWidget.EXTRA_ENTRY_ID, 12L)
        val publicWordOfDay = Intent(context, MainActivity::class.java)
            .putExtra(WordOfTheDayWidget.EXTRA_ENTRY_ID, 34L)
        // Android filter identity ignores the entry extra.
        assertTrue(oldInteractive.filterEquals(publicWordOfDay))
        assertFalse(neutral.filterEquals(oldInteractive))
        assertFalse(neutral.filterEquals(publicWordOfDay))
        assertTrue(neutral.filterEquals(neutralInteractiveWidgetOpenIntent(context)))
        assertEquals(oldInteractive.component, neutral.component)
        assertEquals(InteractiveFlashcardWidget.ACTION_OPEN_APP, neutral.action)
        assertFalse(neutral.action == Intent.ACTION_VIEW)
        assertNull(neutral.data)
        assertNull(neutral.extras)
        assertFalse(isLegacyInteractiveWidgetAction(requireNotNull(neutral.action)))
    }
}
