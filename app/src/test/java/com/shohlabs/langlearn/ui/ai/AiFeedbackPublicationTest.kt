package com.shohlabs.langlearn.ui.ai

import com.shohlabs.langlearn.domain.model.WritingStudioAnalysisBudget
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiFeedbackPublicationTest {
    @Test fun onlyExactRevisionAndCurrentOwnerAndContextCanPublish() {
        val first = Any()
        val afterAwayAndBack = Any()
        assertTrue(admitsAiFeedbackPublication(first, first, true, true))
        assertFalse(admitsAiFeedbackPublication(first, afterAwayAndBack, true, true))
        assertFalse(admitsAiFeedbackPublication(first, first, false, true))
        assertFalse(admitsAiFeedbackPublication(first, first, true, false))
    }
    @Test fun multibyteOversizedReplyIsRejectedWithoutTruncation() {
        val reply = "é".repeat(2001)
        assertFalse(WritingStudioAnalysisBudget.admits(reply))
        assertTrue(WritingStudioAnalysisBudget.admits(reply.dropLast(1)))
    }
}
