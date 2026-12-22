package com.shohlabs.langlearn.data.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WatchQuestionIdentityAdmissionTest {
    private fun question(idJson: String) =
        """{"id":$idJson,"sequence_no":1,"question_type":"mcq","prompt":"Door open?","options":["Open","Closed"],"answer":"Open"}"""

    private fun lesson(id: String, questionMember: String = "") =
        """{"id":"$id","series_id":"series"$questionMember}"""

    private fun catalog(vararg lessons: String) =
        """{"schema_version":1,"series":[{"id":"series"}],"lessons":[${lessons.joinToString(",")}]}"""

    private fun repository(json: String) =
        MediaCatalogRepository(openCatalogStream = { json.byteInputStream() }, io = Dispatchers.Unconfined)

    private suspend fun assertStrictRejects(repo: MediaCatalogRepository) {
        try {
            repo.readWatchCatalog()
            fail("Malformed question identity must never enter the strict Watch catalog")
        } catch (_: IllegalArgumentException) {
            // The actual strict Watch reader reports malformed/unavailable.
        }
    }

    @Test fun strictRejectsDuplicateQuestionIdAndLegacyCacheCannotBypassIt() = runBlocking {
        val q = question("\"same\"")
        val json = catalog(lesson("lesson", ""","questions":[$q,$q]"""))
        val repo = repository(json)
        // Existing permissive behavior is unchanged; it is not a Watch admission.
        assertEquals(listOf("same", "same"), repo.loadCatalog().lessons.single().questions.map { it.id })
        assertStrictRejects(repo)
        assertStrictRejects(repo)
    }

    @Test fun strictRejectsBlankMalformedAndMissingQuestionIdentifiers() = runBlocking {
        val invalidIds = listOf(
            "\"\"", "\"  \"", "\"\\u0085\\u00a0\"", "\"bad\\u0000id\"", "\"\\uD800\"",
            "42", "null", "{}",
        )
        for (id in invalidIds) {
            assertStrictRejects(repository(catalog(lesson("lesson", ""","questions":[${question(id)}]"""))))
        }
        for (invalidMember in listOf(
            ""","questions":[{"prompt":"No ID"}]""",
            ""","questions":[7]""",
            ""","questions":null""",
            ""","questions":{}""",
        )) {
            assertStrictRejects(repository(catalog(lesson("lesson", invalidMember))))
        }
    }

    @Test fun strictRejectsCanonicalEquivalentIdsWithoutRewritingValidRawIds() = runBlocking {
        val composed = "caf\u00e9"
        val decomposed = "cafe\u0301"
        val first = question("\"$composed\"")
        val second = question("\"$decomposed\"")
        assertStrictRejects(repository(catalog(lesson("lesson", ""","questions":[$first,$second]"""))))
        val valid = repository(catalog(lesson("lesson", ""","questions":[$second]"""))).readWatchCatalog()
        assertEquals(decomposed, valid.lessons.single().questions.single().id)
        assertTrue(!valid.lessons.single().questions.single().id.equals(composed))
    }

    @Test fun validEmptyQuestionListsAndSameQuestionIdAcrossIndependentLessonsRemainAvailable() = runBlocking {
        val q = question("\"stable\"")
        val repo = repository(catalog(
            lesson("one", ""","questions":[$q]"""),
            lesson("two", ""","questions":[$q]"""),
            lesson("empty", ""","questions":[]"""),
            lesson("omitted"),
        ))
        val actual = repo.readWatchCatalog()
        assertEquals(4, actual.lessons.size)
        assertEquals("stable", actual.findLesson("one")!!.questions.single().id)
        assertEquals("stable", actual.findLesson("two")!!.questions.single().id)
        assertTrue(actual.findLesson("empty")!!.questions.isEmpty())
        assertTrue(actual.findLesson("omitted")!!.questions.isEmpty())
    }
}
