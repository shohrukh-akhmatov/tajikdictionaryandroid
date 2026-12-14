package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.core.json.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Plain-JVM test verifying `MIGRATION_6_7` ([UserDatabaseV7Schema]) preserves v6 data, adds the
 * additive `flashcards` columns and 5 v3 tables, and matches Room's generated `7.json` schema.
 */
class UserDatabaseV7MigrationTest {

    private fun schema7File(): File = listOf(
        "schemas/com.shohlabs.langlearn.data.user.UserDatabase/7.json",
        "app/schemas/com.shohlabs.langlearn.data.user.UserDatabase/7.json",
        "../app/schemas/com.shohlabs.langlearn.data.user.UserDatabase/7.json",
    ).map(::File).firstOrNull { it.exists() }
        ?: error("Room schema 7.json not found; run ./gradlew :app:kspDebugKotlin first")

    private fun columnsOf(connection: Connection, table: String): Map<String, Pair<String, Boolean>> {
        val out = LinkedHashMap<String, Pair<String, Boolean>>()
        connection.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                while (rs.next()) {
                    out[rs.getString("name")] = rs.getString("type") to (rs.getInt("notnull") != 0)
                }
            }
        }
        return out
    }

    @Test
    fun migration6To7MatchesRoomSchemaAndPreservesExistingFlashcards() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { st ->
                st.execute(
                    """
                    CREATE TABLE IF NOT EXISTS `flashcards` (
                        `entryId` INTEGER NOT NULL, `lang` TEXT NOT NULL, `headword` TEXT NOT NULL,
                        `preview` TEXT NOT NULL, `repetitions` INTEGER NOT NULL, `intervalDays` INTEGER NOT NULL,
                        `easeFactor` REAL NOT NULL, `nextReviewAt` INTEGER NOT NULL, `masteryStage` INTEGER NOT NULL DEFAULT 0,
                        `stabilityDays` REAL NOT NULL DEFAULT 0.0, `lapses` INTEGER NOT NULL DEFAULT 0,
                        `lastReviewedAt` INTEGER, `isKnownSkipped` INTEGER NOT NULL DEFAULT 0,
                        `difficulty` REAL NOT NULL DEFAULT 5.0, `vocabState` TEXT NOT NULL DEFAULT 'LEARNING',
                        `recognitionReps` INTEGER NOT NULL DEFAULT 0, `productionReps` INTEGER NOT NULL DEFAULT 0,
                        `contextReps` INTEGER NOT NULL DEFAULT 0, `listeningReps` INTEGER NOT NULL DEFAULT 0,
                        `isSuspended` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`entryId`)
                    )
                    """.trimIndent(),
                )
                st.executeUpdate(
                    "INSERT INTO `flashcards` (`entryId`,`lang`,`headword`,`preview`,`repetitions`,`intervalDays`,`easeFactor`,`nextReviewAt`) " +
                        "VALUES (101, 'tg', 'китоб', 'book', 2, 4, 2.5, 1765000000000)",
                )
            }

            conn.createStatement().use { st ->
                UserDatabaseV7Schema.ALTER_FLASHCARDS.forEach(st::execute)
                UserDatabaseV7Schema.CREATE_TABLES_AND_INDICES.forEach(st::execute)
            }

            conn.createStatement().use { st ->
                st.executeQuery("SELECT formReps, collocationReps, calibratedGuesses, overconfidentErrors FROM `flashcards` WHERE entryId = 101").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(0, rs.getInt(1))
                    assertEquals(0, rs.getInt(2))
                    assertEquals(0, rs.getInt(3))
                    assertEquals(0, rs.getInt(4))
                }
            }

            val root = MiniJson.asObj(MiniJson.parse(schema7File().readText(Charsets.UTF_8)))
            val dbObj = MiniJson.asObj(root["database"])
            val entities = MiniJson.asArr(dbObj["entities"]).map { MiniJson.asObj(it) }
            val checkedTables = setOf(
                "flashcards",
                "grammar_topic_progress",
                "grammar_test_attempts",
                "error_events",
                "reader_documents",
                "media_lesson_progress",
            )
            for (entity in entities) {
                val tableName = MiniJson.asStr(entity["tableName"]).orEmpty()
                if (tableName !in checkedTables) continue
                val expectedCols = LinkedHashMap<String, Pair<String, Boolean>>()
                for (rawField in MiniJson.asArr(entity["fields"])) {
                    val f = MiniJson.asObj(rawField)
                    val col = MiniJson.asStr(f["columnName"]).orEmpty()
                    val affinity = MiniJson.asStr(f["affinity"]).orEmpty()
                    val notNull = MiniJson.asBool(f["notNull"]) ?: false
                    expectedCols[col] = affinity to notNull
                }
                assertEquals("Column mismatch for $tableName", expectedCols, columnsOf(conn, tableName))
            }
        }
    }
}
