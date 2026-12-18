package com.shohlabs.langlearn.data.user

import com.shohlabs.langlearn.core.json.MiniJson
import com.shohlabs.langlearn.data.settings.InMemoryPreferences
import com.shohlabs.langlearn.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDatabaseV9MigrationTest {
    private fun entities(version: Int): Map<String, Map<String, Any?>> {
        val name = "schemas/com.shohlabs.langlearn.data.user.UserDatabase/$version.json"
        val file = listOf(name, "app/$name", "../app/$name")
            .map(::File).firstOrNull { it.isFile }
            ?: error("Room schema $version.json missing; run :app:kspDebugKotlin")
        val database = MiniJson.asObj(MiniJson.asObj(MiniJson.parse(file.readText()))["database"])
        assertEquals(version, MiniJson.asInt(database["version"]))
        return MiniJson.asArr(database["entities"]).map(MiniJson::asObj)
            .associateBy { checkNotNull(MiniJson.asStr(it["tableName"])) }
    }

    private fun columns(entity: Map<String, Any?>): Map<String, Pair<String, Boolean>> =
        MiniJson.asArr(entity["fields"]).map(MiniJson::asObj).associate {
            checkNotNull(MiniJson.asStr(it["columnName"])) to
                (checkNotNull(MiniJson.asStr(it["affinity"])) to (it["notNull"]?.let { value -> checkNotNull(MiniJson.asBool(value)) } ?: false))
        }

    private fun row(conn: Connection, table: String, names: Set<String>): List<Any?> {
        val projection = names.joinToString(",") { "`$it`" }
        return conn.createStatement().use { stmt ->
            stmt.executeQuery("SELECT $projection FROM `$table`").use { rs ->
                assertTrue(rs.next())
                val values = names.map { rs.getObject(it) }
                assertFalse(rs.next())
                values
            }
        }
    }

    @Test
    fun migration8To9PreservesLegacySaveAndProgressWithoutCertifyingThem() {
        // v8 only adds new tables; these two tables retain the checked-in v7 DDL.
        val prior = entities(7)
        val next = entities(9)
        val receipts = mapOf("favorites" to "savedSourceReceipt", "flashcards" to "canonicalReviewReceipt")
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { stmt ->
                for (table in receipts.keys) {
                    val create = checkNotNull(MiniJson.asStr(prior.getValue(table)["createSql"]))
                    stmt.execute(create.replace("\${TABLE_NAME}", table))
                }
                stmt.executeUpdate("INSERT INTO favorites VALUES (41, 'en', 'water', 'об', 1765000000000)")
                stmt.executeUpdate(
                    "INSERT INTO flashcards VALUES (161, 'tg', 'об', 'water', 2, 4, 2.5, " +
                        "1765000000010, 3, 2.2, 1, 1765000000000, 1, 4.5, 'LEARNING', " +
                        "1, 2, 3, 4, 0, 5, 6, 7, 8)",
                )
            }
            val before = receipts.keys.associateWith { table -> row(conn, table, columns(prior.getValue(table)).keys) }
            conn.createStatement().use { stmt -> UserDatabaseV9Schema.ADD_RECEIPT_COLUMNS.forEach(stmt::execute) }
            for ((table, receipt) in receipts) {
                val oldColumns = columns(prior.getValue(table))
                val expected = oldColumns + (receipt to ("TEXT" to false))
                assertEquals(expected, columns(next.getValue(table)))
                val migrated = linkedMapOf<String, Pair<String, Boolean>>()
                conn.createStatement().use { stmt ->
                    stmt.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                        while (rs.next()) {
                            migrated[rs.getString("name")] = rs.getString("type") to (rs.getInt("notnull") != 0)
                        }
                    }
                }
                assertEquals(expected, migrated)
                assertEquals(before.getValue(table), row(conn, table, oldColumns.keys))
                assertNull(row(conn, table, setOf(receipt)).single())
            }
        }
    }

    @Test
    fun savedPracticeInsertSqlPreservesLegacyRowAndProfileFenceRejectsAwayBack() = runBlocking<Unit> {
        val settings = SettingsRepository(InMemoryPreferences())
        assertTrue(settings.syncCode.first().isEmpty())
        assertTrue(settings.linkedBuddyCode.first().isEmpty())
        val origin = settings.savedRowsOrigin.first()
        val create = checkNotNull(MiniJson.asStr(entities(9).getValue("favorites")["createSql"]))
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { st ->
                st.execute(create.replace("\${TABLE_NAME}", "favorites"))
                st.executeUpdate("INSERT INTO favorites VALUES (41, 'en', 'bank', 'river shore', 99, NULL)")
            }
            fun legacy(): List<String> = conn.createStatement().use { st ->
                st.executeQuery(
                    "SELECT quote(entryId), quote(lang), quote(headword), quote(preview), " +
                        "quote(addedAt), quote(savedSourceReceipt) FROM favorites WHERE entryId = 41",
                ).use { rs ->
                    assertTrue(rs.next())
                    (1..6).map(rs::getString)
                }
            }
            val old = legacy()
            suspend fun attempt(id: Long): Int {
                var changed = 0
                settings.withCurrentSavedRows(origin) {
                    conn.prepareStatement(INSERT_FRESH_WITNESSED_FAVORITE).use { stmt ->
                        stmt.setLong(1, id)
                        stmt.setString(2, "en")
                        stmt.setString(3, "bank")
                        stmt.setString(4, "financial institution")
                        stmt.setLong(5, 123)
                        stmt.setString(6, "dictionary-entry:v1:${"a".repeat(64)}:$id")
                        changed = stmt.executeUpdate()
                    }
                }
                return changed
            }
            assertEquals(0, attempt(41))
            assertEquals(old, legacy())
            assertEquals(1, attempt(73))
            assertEquals(0, attempt(73))
            conn.createStatement().use { st ->
                st.executeQuery("SELECT savedSourceReceipt FROM favorites WHERE entryId = 73").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("dictionary-entry:v1:${"a".repeat(64)}:73", rs.getString(1))
                }
            }
            assertTrue(settings.addProfile("Other", "", "", nowMs = 42) != null)
            assertEquals(0, attempt(82))
            settings.switchProfile(origin.profileId, nowMs = 42)
            assertEquals(origin.profileId, settings.savedRowsOrigin.first().profileId)
            assertEquals(0, attempt(83))
            assertEquals(old, legacy())
            conn.createStatement().use { st ->
                st.executeQuery("SELECT entryId FROM favorites ORDER BY entryId").use { rs ->
                    assertTrue(rs.next()); assertEquals(41L, rs.getLong(1))
                    assertTrue(rs.next()); assertEquals(73L, rs.getLong(1))
                    assertFalse(rs.next())
                }
            }
        }
    }
}
