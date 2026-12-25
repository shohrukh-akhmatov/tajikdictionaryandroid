package com.shohlabs.langlearn.data.dictionary

import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/** Synthetic schema only: no dependency on packaged dictionary contents. */
class FuzzySearchModePreviewTest {

    private fun fixture(block: (Connection) -> Unit) {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.createStatement().use { statement ->
                statement.executeUpdate(
                    "CREATE TABLE entries (id INTEGER PRIMARY KEY, lang TEXT, headword TEXT, " +
                        "pos TEXT, search_key TEXT, frequency INTEGER)",
                )
                statement.executeUpdate(
                    "CREATE TABLE translations (id INTEGER PRIMARY KEY, from_id INTEGER, to_id INTEGER, position INTEGER)",
                )
            }
            db.prepareStatement("INSERT INTO entries VALUES (?, ?, ?, 'n', 'dummy', ?)").use { statement ->
                Language.entries.forEachIndexed { index, language ->
                    statement.setInt(1, index + 1)
                    statement.setString(2, language.code)
                    statement.setString(3, "fixture-${language.code}")
                    statement.setInt(4, 100 - index)
                    statement.executeUpdate()
                }
            }
            db.prepareStatement("INSERT INTO translations (from_id, to_id, position) VALUES (?, ?, 1)").use { statement ->
                for (source in 1..Language.entries.size) {
                    for (target in 1..Language.entries.size) {
                        if (source != target) {
                            statement.setInt(1, source)
                            statement.setInt(2, target)
                            statement.executeUpdate()
                        }
                    }
                }
            }
            block(db)
        }
    }

    private fun rows(
        db: Connection,
        mode: DictionaryMode,
        languages: Set<Language>,
    ): List<Pair<Language, String?>> {
        val sql = DictionaryRepository.fuzzySearchSql(languages.size, 4, 6, mode.base.code)
        val args = DictionaryRepository.fuzzySearchArgs(languages, mode)
        return db.prepareStatement(sql).use { statement ->
            args.forEachIndexed { index, arg -> statement.setString(index + 1, arg) }
            statement.executeQuery().use { result ->
                buildList {
                    while (result.next()) {
                        add(Language.fromCode(result.getString(2)) to result.getString(7))
                    }
                }
            }
        }
    }

    @Test
    fun everyModePreviewsItsOppositeLanguageForBothSourceDirections() = fixture { db ->
        DictionaryMode.entries.forEach { mode ->
            val expected = mode.languages.sortedBy { it.ordinal }.map { source ->
                source to "fixture-${mode.translationTarget(source).code}"
            }
            assertEquals(mode.name, expected, rows(db, mode, mode.languages))
            mode.languages.forEach { source ->
                assertEquals(
                    listOf(source to "fixture-${mode.translationTarget(source).code}"),
                    rows(db, mode, setOf(source)),
                )
            }
        }
    }

    @Test
    fun absentSelectedTranslationDoesNotFallBackToAnotherLanguage() = fixture { db ->
        val mode = DictionaryMode.UZ_EN
        db.prepareStatement("DELETE FROM translations WHERE from_id = ? AND to_id = ?").use { statement ->
            statement.setInt(1, mode.base.ordinal + 1)
            statement.setInt(2, mode.partner.ordinal + 1)
            statement.executeUpdate()
        }
        val result = rows(db, mode, setOf(mode.base))
        assertEquals(1, result.size)
        assertEquals(mode.base, result.single().first)
        assertNull(result.single().second)
    }
}
