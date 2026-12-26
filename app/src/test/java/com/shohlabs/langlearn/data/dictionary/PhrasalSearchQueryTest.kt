package com.shohlabs.langlearn.data.dictionary

import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.SearchOutcome
import com.shohlabs.langlearn.domain.model.SearchPhraseHit
import com.shohlabs.langlearn.domain.model.SearchResult
import org.junit.Assert.*
import org.junit.Test
import java.sql.DriverManager

class PhrasalSearchQueryTest {
    @Test fun distinctPhraseRowsShareOneBaseWithoutUsingBaseIdOrGloss() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { fixture ->
            fixture.createStatement().use { st ->
                st.executeUpdate("CREATE TABLE entries(id INTEGER PRIMARY KEY, lang TEXT)")
                st.executeUpdate("CREATE TABLE phrasal_expressions(id INTEGER PRIMARY KEY, base_entry_id INTEGER, phrase TEXT, search_key TEXT, pos TEXT, def_en TEXT, gloss_tg TEXT)")
                st.executeUpdate("CREATE INDEX idx_phrasal_key ON phrasal_expressions(search_key)")
                st.executeUpdate("INSERT INTO entries VALUES (99,'en'),(100,'ru')")
                st.executeUpdate("INSERT INTO phrasal_expressions VALUES " +
                    "(1,99,'try on','try on','phr','put on to test fit','wrong base gloss')," +
                    "(2,99,'try out','try out','phr','test by using','wrong base gloss')," +
                    "(3,99,'try outside','try outside','phr','fixture definition','wrong base gloss')," +
                    "(4,100,'try o','try o','phr','wrong language','wrong')," +
                    "(5,99,'try on','try on','phr','','wrong base gloss')," +
                    "(6,99,'mismatched','try oops','phr','wrong key','wrong')," +
                    "(7,99,'try o_percent','try o_percent','phr','literal key','wrong')")
            }
            fun search(key: String, limit: Int = 50): List<SearchPhraseHit> {
                val hits = mutableListOf<SearchPhraseHit>()
                fixture.prepareStatement(DictionaryRepository.englishPhrasalHitsSql(limit)).use { st ->
                    DictionaryRepository.englishPhrasalHitsArgs(key).forEachIndexed { i, text -> st.setString(i + 1, text) }
                    st.executeQuery().use { rs ->
                        while (rs.next()) {
                            DictionaryRepository.qualifyPhrasalHit(rs.getLong(1), rs.getString(2),
                                rs.getString(3), rs.getString(4), key)?.let(hits::add)
                        }
                    }
                }
                return hits
            }
            val exact = search("try out")
            assertEquals(listOf(2L, 3L), exact.map { it.phraseId })
            assertTrue(exact.first().matchedExactly)
            assertFalse(exact.last().matchedExactly)
            assertEquals("test by using", exact.first().definitionEn)
            val prefix = search("try o")
            assertTrue(prefix.any { it.phraseId == 1L } && prefix.any { it.phraseId == 2L })
            assertFalse(prefix.any { it.phraseId in 4L..6L })
            assertTrue(search("try o%").isEmpty()) // literal range, not LIKE wildcard
            assertEquals(1, search("try out", 1).size)
            assertTrue(DictionaryRepository.englishPhrasalHitsSql(999).endsWith("LIMIT 8"))

            val ordinary = SearchResult(99, Language.ENGLISH, "try", null, "ordinary")
            val outcome = SearchOutcome("try out", listOf(ordinary), setOf(Language.ENGLISH), null, phraseHits = exact)
            assertEquals(listOf(99L), outcome.results.map { it.id })
            assertEquals(listOf(2L, 3L), outcome.phraseHits.map { it.phraseId })
            assertTrue(outcome.copy(results = emptyList()).phraseHits.isNotEmpty())
        }
    }

    @Test fun rowAdmissionRejectsMalformedOrUnrelatedSpellingAndDefinition() {
        fun row(id: Long = 1L, phrase: String = "try out", def: String = "test by using",
                key: String = "try out", request: String = "try out") =
            DictionaryRepository.qualifyPhrasalHit(id, phrase, def, key, request)
        assertNotNull(row())
        assertNull(row(id = 0))
        assertNull(row(phrase = "try on"))
        assertNull(row(def = " "))
        assertNull(row(def = "x".repeat(2049)))
        assertNull(row(def = "text\u0000hidden"))
        assertNull(row(request = "try"))
        assertNull(row(request = "try on"))
        assertNull(row(phrase = "try\u0000 out"))
        assertFalse(DictionaryRepository.admitsPhrasalQuery("try out", 0))
        assertFalse(DictionaryRepository.admitsPhrasalQuery("x".repeat(257), 8))
    }
}
