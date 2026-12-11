package com.shohlabs.langlearn.data.dictionary

import com.shohlabs.langlearn.domain.model.DictionaryMode
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

class MultiPairAndExamPackTest {

    companion object {
        private lateinit var conn: Connection

        @BeforeClass
        @JvmStatic
        fun open() {
            val db = listOf(
                "../shared/dist/dictionary.sqlite",
                "shared/dist/dictionary.sqlite",
            ).map(::File).first { it.exists() }
            conn = DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}?open_mode=1")
        }

        @AfterClass
        @JvmStatic
        fun close() = conn.close()
    }

    @Test
    fun ruToEnCurriculumHasThousandsOfDirectEntries() {
        val sql = DictionaryRepository.curriculumCandidatesSql(
            topic = null,
            maxFrequency = 100,
            mode = DictionaryMode.RU_EN,
        )
        var count = 0
        conn.prepareStatement(sql).use { st ->
            st.executeQuery().use { rs ->
                while (rs.next()) count += 1
            }
        }
        assertTrue("Expected > 5000 direct RU->EN curriculum entries, got $count", count > 5000)
    }

    @Test
    fun uzToEnCurriculumHasDirectEntries() {
        val sql = DictionaryRepository.curriculumCandidatesSql(
            topic = null,
            maxFrequency = 100,
            mode = DictionaryMode.UZ_EN,
        )
        var count = 0
        conn.prepareStatement(sql).use { st ->
            st.executeQuery().use { rs ->
                while (rs.next()) count += 1
            }
        }
        assertTrue("Expected > 1000 direct UZ->EN curriculum entries, got $count", count > 1000)
    }

    @Test
    fun bundledDatabaseHasIpaAndExamPacks() {
        val ipaCount = conn.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM entries WHERE ipa IS NOT NULL AND ipa != ''").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
        assertTrue("Expected >= 400 IPA entries, got $ipaCount", ipaCount >= 400)

        for (tag in listOf("ielts", "toefl", "torfl_patent")) {
            val cnt = conn.prepareStatement("SELECT COUNT(*) FROM entries WHERE exam_tag = ?").use { st ->
                st.setString(1, tag)
                st.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
            }
            assertTrue("Expected >= 100 entries for exam_tag=$tag, got $cnt", cnt >= 100)
        }
    }
}
