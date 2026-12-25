package com.shohlabs.langlearn.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WordGameLaunchFeedbackTest {
    @Test fun currentDefaultFailureShowsOnlyAnUnavailableNotice() {
        assertEquals(WordGameLaunchFeedback.UNAVAILABLE,
            wordGameLaunchFeedback(false, true, false, true))
    }

    @Test fun retiredRouteOrReplacedMountDoesNotShowDefaultNotice() {
        assertEquals(WordGameLaunchFeedback.SILENT,
            wordGameLaunchFeedback(false, false, false, true))
        assertEquals(WordGameLaunchFeedback.SILENT,
            wordGameLaunchFeedback(false, true, false, false))
    }

    @Test fun explicitCallbackKeepsCompletionSemanticsWithoutDuplicateToast() {
        assertEquals(WordGameLaunchFeedback.CALLBACK,
            wordGameLaunchFeedback(false, true, true, true))
        assertEquals(WordGameLaunchFeedback.CALLBACK,
            wordGameLaunchFeedback(false, true, true, false))
        assertEquals(WordGameLaunchFeedback.SILENT,
            wordGameLaunchFeedback(false, false, true, true))
        assertEquals(WordGameLaunchFeedback.CALLBACK,
            wordGameLaunchFeedback(true, false, true, false))
    }

    @Test fun successfulDefaultLaunchDoesNotShowAnyNotice() {
        assertEquals(WordGameLaunchFeedback.SILENT,
            wordGameLaunchFeedback(true, true, false, true))
    }
}
