package com.shohlabs.langlearn.ui.you

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordedPracticeLayoutTest {
    @Test fun standardPhoneUsesThreeEqualColumns() {
        assertEquals(RecordedPracticeLayout.COLUMNS, recordedPracticeLayout(296f, 1f, 28f))
        assertEquals(RecordedPracticeLayout.COLUMNS, recordedPracticeLayout(268f, 1f, 84f))
    }

    @Test fun narrowPhoneOrLargeFontUsesStackedMetrics() {
        assertEquals(RecordedPracticeLayout.STACKED, recordedPracticeLayout(267f, 1f, 28f))
        assertEquals(RecordedPracticeLayout.STACKED, recordedPracticeLayout(296f, 1.5f, 55f))
        assertEquals(RecordedPracticeLayout.COLUMNS, recordedPracticeLayout(420f, 1.5f, 55f))
    }

    @Test fun largeNumericValueCannotWrapInThreeColumns() {
        assertEquals(RecordedPracticeLayout.STACKED, recordedPracticeLayout(296f, 1f, 110f))
        assertEquals(RecordedPracticeLayout.COLUMNS, recordedPracticeLayout(346f, 1f, 110f))
        assertEquals(RecordedPracticeLayout.STACKED, recordedPracticeLayout(345f, 1f, 110f))
    }
}
