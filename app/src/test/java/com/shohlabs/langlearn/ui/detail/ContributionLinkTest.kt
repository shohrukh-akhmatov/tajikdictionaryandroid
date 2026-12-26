package com.shohlabs.langlearn.ui.detail
import org.junit.Assert.*
import org.junit.Test

class ContributionLinkTest {
    @Test fun exactPublicWordOnly() {
        assertEquals("https://jahon.web.app/contributions/#word=to%20try&source=en&target=tg", ContributionLink.url("to try", "en", "tg"))
        assertEquals("https://jahon.web.app/contributions/#word=%D0%BE%D0%B1&source=tg&target=en", ContributionLink.url("об", "tg", "en"))
        assertFalse(ContributionLink.enabled)
    }
    @Test fun invalidPrefillMustNotEnterURL() {
        for (word in listOf(" ", "a&target=ru", "a#x", "https://a", "a@b", "a1", "a\n", "a\u202E", "a".repeat(121), "e\u0301")) {
            assertNull(ContributionLink.url(word, "en", "tg"))
        }
        assertNull(ContributionLink.url("try", "en", "en"))
        assertNull(ContributionLink.url("try", "fr", "tg"))
    }
}
