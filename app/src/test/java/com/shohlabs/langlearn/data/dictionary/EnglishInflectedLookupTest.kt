package com.shohlabs.langlearn.data.dictionary

import com.shohlabs.langlearn.core.text.WordStemmer
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.PartOfSpeech
import com.shohlabs.langlearn.domain.model.SearchResult
import org.junit.Assert.*
import org.junit.Test
import java.sql.DriverManager

class EnglishInflectedLookupTest {
    @Test fun rawCandidateRequiresConsonantIedAndAtLeastThreeLetterRoot() {
        mapOf("tried" to "try", "CRIED" to "cry", "Studied" to "study",
              "applied" to "apply", "fried" to "fry", "carried" to "carry").forEach { (raw, root) ->
            assertEquals(root, WordStemmer.englishConsonantIedRoot(raw))
        }
        listOf("tied", "lied", "died", "tried ", " tried", "I tried", "tried!",
            "tr\u0131ed", "tried\n", "studied2", "field", "a".repeat(64) + "tried",
            "shoied", "tríed").forEach { assertNull(it, WordStemmer.englishConsonantIedRoot(it)) }
    }

    @Test fun exactEnglishVerbQueryExcludesWrongLanguagePosAndAlias() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { fixture ->
            fixture.createStatement().use { st ->
                st.executeUpdate("CREATE TABLE entries(id INTEGER PRIMARY KEY, lang TEXT, headword TEXT, pos TEXT, search_key TEXT, frequency INTEGER)")
                st.executeUpdate("CREATE INDEX entries_search ON entries(lang, search_key)")
                st.executeUpdate("CREATE TABLE translations(id INTEGER PRIMARY KEY, from_id INTEGER, to_id INTEGER, position INTEGER)")
                st.executeUpdate("INSERT INTO entries VALUES (1,'en','try','v','try',10),(2,'en','tried','adj','tried',50)," +
                    "(3,'en','try','n','try',90),(4,'ru','try','v','try',100),(5,'en','trick','v','try',200)," +
                    "(6,'tg','attempt','n','attempt',1),(7,'tg','test','n','test',1)," +
                    "(8,'en','to try','v','try',8),(9,'en','to  try','v','try',900),(10,'en','try!','v','try',800)")
                st.executeUpdate("INSERT INTO translations VALUES (10,1,6,2),(11,1,7,1),(12,1,7,3)")
            }
            val mode = DictionaryMode.TJ_EN
            fixture.prepareStatement(DictionaryRepository.englishPastVerbMatchesSql(100, mode.base.code)).use { st ->
                DictionaryRepository.englishPastVerbMatchesArgs("try", mode).forEachIndexed { i, arg -> st.setString(i+1, arg) }
                st.executeQuery().use { rs ->
                    assertTrue(rs.next())
                    assertEquals(1L, rs.getLong(1))
                    assertEquals("try", rs.getString(3))
                    assertEquals("v", rs.getString(4))
                    assertEquals("test, attempt", rs.getString(5))
                    assertTrue(rs.next())
                    assertEquals(8L, rs.getLong(1))
                    assertEquals("to try", rs.getString(3))
                    assertFalse(rs.next())
                }
            }
            assertTrue(DictionaryRepository.englishPastVerbMatchesSql(999, mode.base.code).endsWith("LIMIT 8"))
        }
    }

    @Test fun mergePreservesExactSurfaceAndKeepsCanonicalLemmaFirstWithinLimit() {
        fun row(id: Long, word: String, pos: PartOfSpeech, language: Language = Language.ENGLISH) =
            SearchResult(id, language, word, pos, "preview")
        val verb = row(1L, "try", PartOfSpeech.VERB)
        val surface = row(2L, "tried", PartOfSpeech.ADJECTIVE)
        val noun = row(3L, "try", PartOfSpeech.NOUN)
        val prefix = row(4L, "triedness", PartOfSpeech.NOUN)
        val anotherVerb = row(5L, "to try", PartOfSpeech.VERB)
        val wrongLanguage = row(6L, "try", PartOfSpeech.VERB, Language.RUSSIAN)
        val alias = row(7L, "trick", PartOfSpeech.VERB)
        val malformed = row(8L, "to  try", PartOfSpeech.VERB)
        val roots = listOf(noun, alias, wrongLanguage, malformed, verb, anotherVerb, verb)
        val otherSurface = row(9L, "tried", PartOfSpeech.NOUN, Language.RUSSIAN)
        val direct = listOf(prefix, otherSurface, surface, surface)
        fun merge(limit: Int) = DictionaryRepository.prioritizeEnglishPastVerb("try", "tried", roots, direct, limit)
        assertEquals(listOf(verb), merge(1))
        assertEquals(listOf(verb, surface), merge(2))
        assertEquals(listOf(anotherVerb, surface), DictionaryRepository.prioritizeEnglishPastVerb("try", "tried", listOf(anotherVerb), direct, 2))
        assertEquals(listOf(verb, surface, otherSurface, anotherVerb, prefix), merge(5))
        assertNull(DictionaryRepository.prioritizeEnglishPastVerb("try", "tried", listOf(noun, alias, wrongLanguage, malformed), direct, 10))
    }
}
