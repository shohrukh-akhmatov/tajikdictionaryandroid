package com.shohlabs.langlearn.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import com.shohlabs.langlearn.domain.model.arr
import com.shohlabs.langlearn.domain.model.int
import com.shohlabs.langlearn.domain.model.obj
import com.shohlabs.langlearn.domain.model.str
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Plain-JVM test for the `4 -> 5` Weekly Challenges migration (spec §7): executes the exact
 * `CREATE TABLE` statements used by `MIGRATION_4_5` through sqlite-jdbc and checks the resulting
 * columns/constraints. When the Room-generated `5.json` artifact is present (it is produced by
 * `:app:compileDebugKotlin` and is gitignored in this repo), the SQL text is also compared with it
 * so a migration/schema drift fails in unit tests instead of at runtime on a device.
 */
class WeeklyChallengeMigrationTest {

    private data class ColumnInfo(
        val name: String,
        val affinity: String,
        val notNull: Boolean,
        val primaryKey: Boolean,
    )

    private fun schemaFile(): File = listOf(
        "schemas/com.shohlabs.langlearn.data.user.UserDatabase/5.json",
        "app/schemas/com.shohlabs.langlearn.data.user.UserDatabase/5.json",
        "../app/schemas/com.shohlabs.langlearn.data.user.UserDatabase/5.json",
    ).map(::File).firstOrNull { it.exists() }
        ?: error("Room schema 5.json not found; run ./gradlew :app:compileDebugKotlin first")

    private fun openDatabase(): Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    private fun columnsOf(connection: Connection, table: String): List<ColumnInfo> {
        val out = ArrayList<ColumnInfo>()
        connection.createStatement().use { statement ->
            statement.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                while (rs.next()) {
                    out.add(
                        ColumnInfo(
                            name = rs.getString("name"),
                            affinity = rs.getString("type"),
                            notNull = rs.getInt("notnull") != 0,
                            primaryKey = rs.getInt("pk") != 0,
                        ),
                    )
                }
            }
        }
        return out
    }

    private fun notNull(name: String, affinity: String, primaryKey: Boolean = false) =
        ColumnInfo(name, affinity, notNull = true, primaryKey = primaryKey)

    @Test
    fun migrationCreatesBothTablesWithTheSpecColumns() {
        openDatabase().use { connection ->
            // Simulate an existing v4 learning database: one favorites row that must survive.
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    """
                    CREATE TABLE IF NOT EXISTS `favorites` (
                        `entryId` INTEGER NOT NULL, `lang` TEXT NOT NULL, `headword` TEXT NOT NULL,
                        `preview` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`entryId`)
                    )
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    "INSERT INTO `favorites` VALUES (42, 'tg', 'китоб', 'книга', 1731000000000)",
                )
            }

            connection.createStatement().use { statement ->
                statement.execute(WeeklyChallengeSchema.CREATE_WEEKLY_CHALLENGES)
                statement.execute(WeeklyChallengeSchema.CREATE_LEADERBOARD_PEERS)
                // Re-running a migration must be safe (IF NOT EXISTS).
                statement.execute(WeeklyChallengeSchema.CREATE_WEEKLY_CHALLENGES)
                statement.execute(WeeklyChallengeSchema.CREATE_LEADERBOARD_PEERS)
            }

            // The migration must not alter or clear existing tables (spec §7: only create tables).
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT COUNT(*) FROM `favorites`").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(1, rs.getInt(1))
                }
            }

            assertEquals(
                listOf(
                    notNull("weekKey", "TEXT", primaryKey = true),
                    notNull("bestScore", "INTEGER"),
                    notNull("bestAccuracy", "INTEGER"),
                    notNull("attempts", "INTEGER"),
                    notNull("bestStreakDays", "INTEGER"),
                    notNull("bestWeeklyXp", "INTEGER"),
                    notNull("lastPlayedAtMs", "INTEGER"),
                    notNull("sprintXpClaimed", "INTEGER"),
                    notNull("explorerXpClaimed", "INTEGER"),
                    notNull("habitXpClaimed", "INTEGER"),
                    notNull("shieldGranted", "INTEGER"),
                ),
                columnsOf(connection, "weekly_challenges"),
            )
            assertEquals(
                listOf(
                    notNull("senderTag", "INTEGER", primaryKey = true),
                    ColumnInfo("name", "TEXT", notNull = false, primaryKey = false),
                    notNull("avatarIndex", "INTEGER"),
                    notNull("weekKey", "TEXT"),
                    notNull("weekIndex", "INTEGER"),
                    notNull("score", "INTEGER"),
                    notNull("accuracy", "INTEGER"),
                    notNull("streakDays", "INTEGER"),
                    notNull("weeklyXp", "INTEGER"),
                    notNull("platform", "TEXT"),
                    notNull("importedAtMs", "INTEGER"),
                ),
                columnsOf(connection, "leaderboard_peers"),
            )

            // Columns accept the entity values: booleans are INTEGER NOT NULL, the peer name is nullable.
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    """
                    INSERT INTO `weekly_challenges` VALUES (
                        '2026-W50', 860, 92, 2, 12, 340, 1765000000000, 1, 1, 0, 0
                    )
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    INSERT INTO `leaderboard_peers` VALUES (
                        123456, NULL, 7, '2026-W50', 4, 910, 98, 15, 400, 'ios', 1765000000000
                    )
                    """.trimIndent(),
                )
                statement.executeQuery("SELECT weekKey, attempts, shieldGranted FROM `weekly_challenges`").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("2026-W50", rs.getString(1))
                    assertEquals(2, rs.getInt(2))
                    assertEquals(0, rs.getInt(3))
                }
                statement.executeQuery("SELECT name, platform FROM `leaderboard_peers`").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(null, rs.getString(1))
                    assertEquals("ios", rs.getString(2))
                }
            }
        }
    }

    @Test
    fun migrationStatementTextMatchesGeneratedRoomSchema() {
        val file = schemaFile()
        assumeTrue("$file is a generated artifact; run :app:compileDebugKotlin", file.exists())

        val database = com.shohlabs.langlearn.domain.model.WeeklyJson.parse(file.readText()).obj()["database"].obj()
        assertEquals("the weekly tables must ship in Room version 5", 5, database["version"].int())
        val schema = database["entities"].arr().map { it.obj() }.associateBy { it["tableName"].str() }

        val expectedByTable = mapOf(
            "weekly_challenges" to WeeklyChallengeSchema.CREATE_WEEKLY_CHALLENGES,
            "leaderboard_peers" to WeeklyChallengeSchema.CREATE_LEADERBOARD_PEERS,
        )
        assertEquals(expectedByTable.keys, schema.keys.intersect(expectedByTable.keys))

        for ((table, expected) in expectedByTable) {
            val createSql = schema.getValue(table)["createSql"].str().replace("\${TABLE_NAME}", table)
            assertEquals(
                "MIGRATION_4_5 SQL drifted from the Room schema for `$table`",
                normalizeSql(expected),
                normalizeSql(createSql),
            )
        }
    }

    private fun normalizeSql(sql: String): String = sql.replace(Regex("\\s+"), " ").trim()
}
