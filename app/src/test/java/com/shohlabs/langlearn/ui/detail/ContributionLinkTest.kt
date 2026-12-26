package com.shohlabs.langlearn.ui.detail
import org.junit.Assert.*
import org.junit.Test

class ContributionLinkTest {
    @Test fun chosenUiLanguageIsIndependentOfDictionaryDirectionAndStrictlyAllowlisted() {
        for (locale in listOf("en", "ru", "tg", "uz")) {
            assertEquals("https://jahon.web.app/contributions/?lang=$locale", ContributionLink.blankUrl(locale))
            assertEquals("https://jahon.web.app/contributions/?lang=$locale#word=try&source=en&target=tg",
                ContributionLink.url("try", "en", "tg", locale))
        }
        for (locale in listOf("", "fr", "ru&private=1", "en#word=wrong", "EN", "en-US")) {
            assertEquals("https://jahon.web.app/contributions/?lang=ru", ContributionLink.blankUrl(locale))
            assertEquals("https://jahon.web.app/contributions/?lang=ru#word=try&source=en&target=tg",
                ContributionLink.url("try", "en", "tg", locale))
        }
    }

    @Test fun webManifestKeepsDeclaredRouteBoundariesWithoutClaimingContributions() {
        val manifest = listOf(java.io.File("src/main/AndroidManifest.xml"),
            java.io.File("app/src/main/AndroidManifest.xml")).first { it.isFile }
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val xml = factory.newDocumentBuilder().parse(manifest)
        val namespace = "http://schemas.android.com/apk/res/android"
        val expected = mapOf(
            "jahon.web.app" to setOf("/duel", "/r", "/c", "/w", "/download", "/champions", "/grammar", "/watch", "/lookup"),
            "zabonomuz.app" to setOf("/grammar", "/watch", "/duel", "/r", "/c", "/lookup"),
            "shohrukh-akhmatov.github.io" to setOf("/tajikdictionary/download"),
        )
        val allData = xml.getElementsByTagName("data")
        for ((host, routes) in expected) {
            val data = (0 until allData.length).map { allData.item(it) as org.w3c.dom.Element }
                .filter { it.getAttributeNS(namespace, "host") == host }
            val exact = data.map { it.getAttributeNS(namespace, "path") }.filter { it.isNotEmpty() }.toSet()
            val prefixes = data.map { it.getAttributeNS(namespace, "pathPrefix") }.filter { it.isNotEmpty() }.toSet()
            assertEquals(routes, exact)
            assertEquals(routes.map { "$it/" }.toSet(), prefixes)
            assertFalse("/contributions/" in exact || prefixes.any { "/contributions/".startsWith(it) })
        }
    }

    @Test fun exactPublicWordOnly() {
        assertEquals("https://jahon.web.app/contributions/?lang=ru#word=to%20try&source=en&target=tg", ContributionLink.url("to try", "en", "tg", "ru"))
        assertEquals("https://jahon.web.app/contributions/?lang=uz#word=%D0%BE%D0%B1&source=tg&target=en", ContributionLink.url("об", "tg", "en", "uz"))
    }
    @Test fun invalidPrefillMustNotEnterURL() {
        for (word in listOf(" ", "a&target=ru", "a#x", "https://a", "a@b", "a1", "a\n", "a\u202E", "a".repeat(121), "e\u0301")) {
            assertNull(ContributionLink.url(word, "en", "tg", "en"))
        }
        assertNull(ContributionLink.url("try", "en", "en", "ru"))
        assertNull(ContributionLink.url("try", "fr", "tg", "ru"))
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
        assertNotNull(ContributionLink.url("l‘amour", "en", "tg", "tg"))
        assertNotNull(ContributionLink.url("oʻzbek", "uz", "en", "uz"))
        for (word in listOf("a\u034F", "a\uFE0F", "ʻ", "ʼa", "aʼ", "a  b", "-a", "a—b")) {
            assertNull(ContributionLink.url(word, "en", "tg", "en"))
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
