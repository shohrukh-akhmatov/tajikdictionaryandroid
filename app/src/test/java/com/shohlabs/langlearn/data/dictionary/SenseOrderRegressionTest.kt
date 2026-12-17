package com.shohlabs.langlearn.data.dictionary

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/**
 * CORE-14 regression test (`ZAB-CORE14-ORDER-REGRESSION`):
 * Verifies [DictionaryRepository.fetchSenses] returns senses for the requested entry strictly in
 * `order_seq ASC` order even when rows are inserted out of order, and never mixes metadata from
 * other entries in the `senses` table.
 */
class SenseOrderRegressionTest {

    private lateinit var tempDbFile: File
    private lateinit var conn: Connection

    @Before
    fun setUp() {
        tempDbFile = Files.createTempFile("sense_order_regression_", ".sqlite").toFile()
        conn = DriverManager.getConnection("jdbc:sqlite:${tempDbFile.absolutePath}")
        conn.createStatement().use { st ->
            for (ddl in EXACT_SCHEMA_DDL) {
                st.execute(ddl)
            }
        }
    }

    @After
    fun tearDown() {
        conn.close()
        tempDbFile.delete()
    }

    private fun jdbcRunner(connection: Connection): DictionaryRepository.RawSqlRunner =
        object : DictionaryRepository.RawSqlRunner {
            override fun <T> query(
                sql: String,
                args: Array<String>,
                map: (Sequence<DictionaryRepository.RawRow>) -> T,
            ): T = connection.prepareStatement(sql).use { st ->
                args.forEachIndexed { idx, value -> st.setString(idx + 1, value) }
                st.executeQuery().use { rs ->
                    val row = object : DictionaryRepository.RawRow {
                        override fun long(index: Int): Long = rs.getLong(index + 1)
                        override fun int(index: Int): Int = rs.getInt(index + 1)
                        override fun stringOrNull(index: Int): String? = rs.getString(index + 1)
                    }
                    val rows = sequence {
                        while (rs.next()) yield(row)
                    }
                    map(rows)
                }
            }
        }

    @Test
    fun entrySensesAreReturnedStrictlyInOrderSeqAndIsolatedFromOtherEntries() {
        val entryAId = 101L
        val entryBId = 202L

        conn.prepareStatement(
            "INSERT INTO entries (id, lang, headword, search_key, pos, frequency) VALUES (?, ?, ?, ?, ?, ?)",
        ).use { st ->
            st.setLong(1, entryAId)
            st.setString(2, "tg")
            st.setString(3, "боз")
            st.setString(4, "боз")
            st.setString(5, "adv")
            st.setInt(6, 95)
            st.executeUpdate()

            st.setLong(1, entryBId)
            st.setString(2, "tg")
            st.setString(3, "дар")
            st.setString(4, "дар")
            st.setString(5, "prep")
            st.setInt(6, 98)
            st.executeUpdate()
        }

        // Insert Entry A's 3 synthetic senses intentionally out of order: order_seq 3, 1, 2.
        // Also insert Entry B's distinct sense metadata interleaved to ensure strict entry_id isolation.
        conn.prepareStatement(
            """
            INSERT INTO senses (id, entry_id, order_seq, pos, register, domain, cefr_level, def_en, grammar_pattern, source_status)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { st ->
            fun insertSense(
                id: Long,
                entryId: Long,
                orderSeq: Int,
                pos: String,
                cefr: String,
                defEn: String,
                pattern: String,
            ) {
                st.setLong(1, id)
                st.setLong(2, entryId)
                st.setInt(3, orderSeq)
                st.setString(4, pos)
                st.setString(5, "neutral")
                st.setString(6, "general")
                st.setString(7, cefr)
                st.setString(8, defEn)
                st.setString(9, pattern)
                st.setString(10, "verified")
                st.executeUpdate()
            }

            // Entry A sense 3 inserted first
            insertSense(1003L, entryAId, 3, "n", "B2", "Entry A sense three: falcon", "noun_A3")
            // Entry B sense inserted between Entry A rows
            insertSense(2001L, entryBId, 1, "prep", "C1", "Entry B sense one: inside/at", "prep_B1")
            // Entry A sense 1 inserted second
            insertSense(1001L, entryAId, 1, "adv", "A1", "Entry A sense one: again", "adv_A1")
            // Entry A sense 2 inserted last
            insertSense(1002L, entryAId, 2, "adj", "A2", "Entry A sense two: open", "adj_A2")
            // Another Entry B sense
            insertSense(2002L, entryBId, 2, "n", "B1", "Entry B sense two: door", "noun_B2")
        }

        val runner = jdbcRunner(conn)
        val entryASenses = DictionaryRepository.fetchSenses(entryAId, runner)

        assertEquals(3, entryASenses.size)
        assertEquals(listOf(1, 2, 3), entryASenses.map { it.order })
        assertEquals(listOf(1001L, 1002L, 1003L), entryASenses.map { it.id })
        assertEquals(listOf("adv", "adj", "n"), entryASenses.map { it.pos })
        assertEquals(listOf("A1", "A2", "B2"), entryASenses.map { it.cefrLevel })
        assertEquals(
            listOf(
                "Entry A sense one: again",
                "Entry A sense two: open",
                "Entry A sense three: falcon",
            ),
            entryASenses.map { it.defEn },
        )
        assertEquals(listOf("adv_A1", "adj_A2", "noun_A3"), entryASenses.map { it.grammarPattern })

        // Entry B metadata must never bleed into Entry A senses.
        val entryBIds = setOf(2001L, 2002L)
        assertFalse(entryASenses.any { it.id in entryBIds })
        assertFalse(entryASenses.any { it.defEn?.contains("Entry B") == true })
        assertFalse(entryASenses.any { it.grammarPattern in setOf("prep_B1", "noun_B2") })
        assertFalse(entryASenses.any { it.cefrLevel == "C1" })

        // Querying Entry B returns only Entry B's senses in order_seq order.
        val entryBSenses = DictionaryRepository.fetchSenses(entryBId, runner)
        assertEquals(listOf(1, 2), entryBSenses.map { it.order })
        assertEquals(listOf(2001L, 2002L), entryBSenses.map { it.id })
        assertTrue(entryBSenses.all { it.defEn?.startsWith("Entry B") == true })
    }

    @Test
    fun entryWithoutSensesReturnsEmptyList() {
        conn.prepareStatement(
            "INSERT INTO entries (id, lang, headword, search_key, pos, frequency) VALUES (?, ?, ?, ?, ?, ?)",
        ).use { st ->
            st.setLong(1, 303L)
            st.setString(2, "tg")
            st.setString(3, "китоб")
            st.setString(4, "китоб")
            st.setString(5, "n")
            st.setInt(6, 99)
            st.executeUpdate()
        }

        val senses = DictionaryRepository.fetchSenses(303L, jdbcRunner(conn))
        assertTrue(senses.isEmpty())
    }

    private companion object {
        // Exact DDL from shared/dist/dictionary.sqlite (.schema entries, .schema senses).
        val EXACT_SCHEMA_DDL = listOf(
            """
            CREATE TABLE entries (
                id                INTEGER PRIMARY KEY NOT NULL,
                lang              TEXT    NOT NULL,
                headword          TEXT    NOT NULL,
                search_key        TEXT    NOT NULL,
                pos               TEXT,
                frequency         INTEGER NOT NULL DEFAULT 0,
                topic             TEXT,
                rank              INTEGER,
                word_count        INTEGER NOT NULL DEFAULT 1,
                learn_rank_en     INTEGER,
                learn_rank_ru     INTEGER,
                learn_rank_uz     INTEGER,
                stressed_headword TEXT,
                cefr_level        TEXT,
                ipa               TEXT,
                exam_tag          TEXT
            )
            """.trimIndent(),
            "CREATE INDEX idx_entries_lang_key ON entries(lang, search_key)",
            "CREATE INDEX idx_entries_learn_en ON entries(learn_rank_en)",
            "CREATE INDEX idx_entries_learn_ru ON entries(learn_rank_ru)",
            "CREATE INDEX idx_entries_learn_uz ON entries(learn_rank_uz)",
            "CREATE INDEX idx_entries_exam_tag ON entries(exam_tag)",
            """
            CREATE TABLE senses (
                id              INTEGER PRIMARY KEY NOT NULL,
                entry_id        INTEGER NOT NULL REFERENCES entries(id),
                order_seq       INTEGER NOT NULL,
                pos             TEXT,
                register        TEXT,
                domain          TEXT,
                cefr_level      TEXT,
                def_en          TEXT,
                grammar_pattern TEXT,
                source_status   TEXT DEFAULT 'verified'
            )
            """.trimIndent(),
            "CREATE INDEX idx_senses_entry ON senses(entry_id, order_seq)",
        )
    }
}
