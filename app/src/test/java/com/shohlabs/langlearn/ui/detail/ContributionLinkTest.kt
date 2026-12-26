GitHub API error 404: {"message":"Not Found","documentation_url":"https://docs.github.com/rest/git/blobs#get-a-blob","status":"404"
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
}
