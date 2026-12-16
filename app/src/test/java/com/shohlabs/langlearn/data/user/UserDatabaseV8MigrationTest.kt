package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.core.json.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Plain-JVM test verifying `MIGRATION_7_8` ([UserDatabaseV8Schema]) creates `chunk_cards` and
 * `graded_story_progress` matching Room's generated `8.json` schema without touching existing data.
 */
class UserDatabaseV8MigrationTest {

    private fun schema8File(): File = listOf(
        "schemas/com.shohlabs.langlearn.data.user.UserDatabase/8.json",
        "app/schemas/com.shohlabs.langlearn.data.user.UserDatabase/8.json",
        "../app/schemas/com.shohlabs.langlearn.data.user.UserDatabase/8.json",
    ).map(::File).firstOrNull { it.exists() }
        ?: error("Room schema 8.json not found; run ./gradlew :app:kspDebugKotlin first")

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
    fun migration7To8MatchesRoomSchema() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { st ->
                UserDatabaseV8Schema.CREATE_TABLES_AND_INDICES.forEach(st::execute)
            }

            conn.createStatement().use { st ->
                st.executeUpdate(
                    "INSERT INTO `chunk_cards` (`id`, `phrase`, `normalizedKey`) VALUES ('c1', 'make a decision', 'make a decision')",
                )
                st.executeQuery("SELECT stabilityDays, reps FROM `chunk_cards` WHERE id = 'c1'").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(0.0, rs.getDouble(1), 0.001)
                    assertEquals(0, rs.getInt(2))
                }
            }

            val root = MiniJson.asObj(MiniJson.parse(schema8File().readText(Charsets.UTF_8)))
            val dbObj = MiniJson.asObj(root["database"])
            val entities = MiniJson.asArr(dbObj["entities"]).map { MiniJson.asObj(it) }
            val checkedTables = setOf("chunk_cards", "graded_story_progress")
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
