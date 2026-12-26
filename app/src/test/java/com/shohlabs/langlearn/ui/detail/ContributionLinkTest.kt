package com.shohlabs.langlearn.ui.detail
import org.junit.Assert.*
import org.junit.Test

class ContributionLinkTest {
    @Test fun exactPublicWordOnly() {
        assertEquals("https://jahon.web.app/contributions/#word=to%20try&source=en&target=tg", ContributionLink.url("to try", "en", "tg"))
        assertEquals("https://jahon.web.app/contributions/#word=%D0%BE%D0%B1&source=tg&target=en", ContributionLink.url("об", "tg", "en"))
    }
    @Test fun invalidPrefillMustNotEnterURL() {
        for (word in listOf(" ", "a&target=ru", "a#x", "https://a", "a@b", "a1", "a\n", "a\u202E", "a".repeat(121), "e\u0301")) {
            assertNull(ContributionLink.url(word, "en", "tg"))
        }
        assertNull(ContributionLink.url("try", "en", "en"))
        assertNull(ContributionLink.url("try", "fr", "tg"))
    }
    @Test fun publicRouteNeedsNoLearningOwnerButRejectsStaleVisit() {
        val visit = Any()
        val frame = Any()
        assertTrue(ContributionLink.admitsPublicRoute(visit, visit, frame, frame, true, true))
        assertFalse(ContributionLink.admitsPublicRoute(visit, Any(), frame, frame, true, true))
        assertFalse(ContributionLink.admitsPublicRoute(visit, visit, frame, Any(), true, true))
        assertFalse(ContributionLink.admitsPublicRoute(visit, visit, frame, frame, false, true))
        assertFalse(ContributionLink.admitsPublicRoute(visit, visit, frame, frame, true, false))
        assertFalse(ContributionLink.admitsPublicRoute(null, null, frame, frame, true, true))
    }
    @Test fun strictLexicalPrefill() {
        assertNotNull(ContributionLink.url("l‘amour", "en", "tg"))
        assertNotNull(ContributionLink.url("oʻzbek", "uz", "en"))
        for (word in listOf("a\u034F", "a\uFE0F", "ʻ", "ʼa", "aʼ", "a  b", "-a", "a—b")) {
            assertNull(ContributionLink.url(word, "en", "tg"))
        }
    }
    @Test fun exactOriginalPublicReadCannotBeRemintedAfterAwayAndBack() {
        val originalFrame = Any()
        val afterAwayAndBackFrame = Any()
        val detail = String(charArrayOf('w'))
        val equalButNewDetail = String(charArrayOf('w'))
        assertEquals(detail, equalButNewDetail)
        assertTrue(publicContributionReadMatches(originalFrame, originalFrame, detail, detail, true, false, true))
        assertFalse(publicContributionReadMatches(originalFrame, afterAwayAndBackFrame, detail, detail, true, false, true))
        assertFalse(publicContributionReadMatches(originalFrame, originalFrame, detail, equalButNewDetail, true, false, true))
        assertFalse(publicContributionReadMatches(originalFrame, originalFrame, detail, detail, false, false, true))
        assertFalse(publicContributionReadMatches(originalFrame, originalFrame, detail, detail, true, true, true))
        assertFalse(publicContributionReadMatches(originalFrame, originalFrame, detail, detail, true, false, false))
        assertTrue(publicContributionReadMatches(afterAwayAndBackFrame, afterAwayAndBackFrame, equalButNewDetail, equalButNewDetail, true, false, true))
    }
}
