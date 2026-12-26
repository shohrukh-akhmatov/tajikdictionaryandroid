package com.shohlabs.langlearn.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardBringIntoViewRectTest {
    @Test fun waitsForMeasurementAndVisibleKeyboard() {
        assertNull(keyboardBringIntoViewRect(true, 300, IntSize.Zero, 96f))
        assertNull(keyboardBringIntoViewRect(false, 300, IntSize(100, 60), 96f))
        assertNull(keyboardBringIntoViewRect(true, 0, IntSize(100, 60), 96f))
    }

    @Test fun growingFieldAndChangedMarginUseLatestMeasuredRect() {
        assertEquals(Rect(0f, 0f, 100f, 156f),
            keyboardBringIntoViewRect(true, 300, IntSize(100, 60), 96f))
        assertEquals(Rect(0f, 0f, 100f, 216f),
            keyboardBringIntoViewRect(true, 300, IntSize(100, 120), 96f))
        assertEquals(Rect(0f, 0f, 120f, 168f),
            keyboardBringIntoViewRect(true, 300, IntSize(120, 120), 48f))
        assertEquals(Rect(0f, 0f, 100f, 120f),
            keyboardBringIntoViewRect(true, 300, IntSize(100, 120), Float.NaN))
    }
}
