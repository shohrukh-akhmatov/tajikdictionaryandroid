package com.shohlabs.langlearn.data.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaCatalogRepositoryTest {

    private fun seedFile(): File = listOf(
        "../shared/dist/media_catalog_seed.json",
        "shared/dist/media_catalog_seed.json",
    ).map(::File).first { it.exists() }

    @Test
    fun loadsSeedMediaCatalogWithSeriesCuesAndQuestions() = runBlocking {
        val file = seedFile()
        val repo = MediaCatalogRepository(openCatalogStream = { file.inputStream() }, io = Dispatchers.IO)
        val catalog = repo.loadCatalog()
        assertTrue("Expected at least 3 series, got ${catalog.series.size}", catalog.series.size >= 3)
        assertTrue("Expected at least 12 lessons, got ${catalog.lessons.size}", catalog.lessons.size >= 12)
        assertTrue(catalog.lessons.all { it.cues.isNotEmpty() && it.questions.isNotEmpty() })
    }
}
