package com.shohlabs.langlearn.data.dictionary

import com.shohlabs.langlearn.domain.model.Language
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDate

class WordImageCatalogTest {

    companion object {
        private lateinit var conn: Connection
        private lateinit var assetsDir: File
        private lateinit var catalog: WordImageCatalog

        @BeforeClass
        @JvmStatic
        fun setup() {
            val dbFile = listOf(
                "../shared/dist/dictionary.sqlite",
                "shared/dist/dictionary.sqlite",
            ).map(::File).first { it.exists() }
            conn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}?open_mode=1")

            assetsDir = listOf(
                "src/main/assets/word_images",
                "app/src/main/assets/word_images",
            ).map(::File).first { it.exists() }

            val manifestFile = File(assetsDir, "word_images.json")
            catalog = WordImageCatalog.fromJson(manifestFile.readText(Charsets.UTF_8))
        }

        @AfterClass
        @JvmStatic
        fun teardown() = conn.close()
    }

    @Test
    fun allReferencedWebpFilesExistAndPoolCoversFullYear() {
        assertTrue("Expected >= 365 daily words, got ${catalog.dailyPool.size}", catalog.dailyPool.size >= 365)
        assertEquals(catalog.dailyPool.size, catalog.dailyPool.distinct().size)

        val referencedKeys = Language.entries
            .flatMap { lang -> catalog.headwordsFor(lang).mapNotNull { catalog.imageKeyFor(lang, it) } }
            .toSet()
        assertTrue(referencedKeys.size >= 360)

        for (key in referencedKeys) {
            val file = File(assetsDir, "$key.webp")
            assertTrue("Missing asset ${file.path}", file.exists() && file.length() > 0L)
        }
    }

    @Test
    fun resolvesTajikRegionalVariantsAndCaseInsensitively() {
        assertEquals("bread_non", catalog.imageKeyFor(Language.TAJIK, "нон"))
        assertEquals("bread_non", catalog.imageKeyFor(Language.TAJIK, " Нон "))
        assertEquals("tea_piyola", catalog.imageKeyFor(Language.TAJIK, "чой"))
        assertEquals("apple", catalog.imageKeyFor(Language.ENGLISH, "Apple"))
        assertEquals("apple", catalog.imageKeyFor(Language.RUSSIAN, "яблоко"))
        assertNull(catalog.imageKeyFor(Language.TAJIK, "   "))
    }

    @Test
    fun everyDailyPoolHeadwordExistsInBundledSqlite() {
        conn.prepareStatement(
            "SELECT id, frequency FROM entries WHERE lang = 'tg' AND lower(headword) = lower(?) LIMIT 1",
        ).use { stmt ->
            for (headword in catalog.dailyPool) {
                stmt.setString(1, headword)
                stmt.executeQuery().use { rs ->
                    assertTrue("Missing Tajik entry for daily headword '$headword'", rs.next())
                    assertTrue("Expected freq >= 50 for '$headword'", rs.getInt(2) >= 50)
                }
            }
        }
        val d1 = catalog.dailyHeadwordFor(LocalDate.of(2026, 12, 11))
        val d2 = catalog.dailyHeadwordFor(LocalDate.of(2026, 12, 12))
        assertNotNull(d1)
        assertNotNull(d2)
        assertTrue(d1 != d2)
    }
}
