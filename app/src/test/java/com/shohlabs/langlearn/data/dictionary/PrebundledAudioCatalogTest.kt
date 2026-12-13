package com.shohlabs.langlearn.data.dictionary

import com.shohlabs.langlearn.domain.model.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrebundledAudioCatalogTest {

    @Test
    fun testFromJsonParsingAndResolution() {
        val json = """
            {
                "tg": {
                    "салом": "audio/tg_salom.mp3",
                    "чой хӯред": "audio/tg_choy.mp3"
                },
                "en": {
                    "hello": "audio/en_hello.mp3"
                },
                "entries": {
                    "101": "audio/tg_101.mp3",
                    "202": "audio/en_202.mp3"
                }
            }
        """.trimIndent()

        val catalog = PrebundledAudioCatalog.fromJson(json)

        assertEquals("audio/tg_salom.mp3", catalog.audioAssetFor(Language.TAJIK, "салом"))
        assertEquals("audio/tg_salom.mp3", catalog.audioAssetFor(Language.TAJIK, "  Салом  "))
        assertEquals("audio/en_hello.mp3", catalog.audioAssetFor(Language.ENGLISH, "HELLO"))
        assertNull(catalog.audioAssetFor(Language.TAJIK, "мисол"))

        assertEquals("audio/tg_101.mp3", catalog.audioAssetForEntry(101L))
        assertEquals("audio/en_202.mp3", catalog.audioAssetForEntry(202L))
        assertNull(catalog.audioAssetForEntry(999L))

        assertTrue(catalog.hasAudioFor(Language.TAJIK, "салом"))
    }
}
