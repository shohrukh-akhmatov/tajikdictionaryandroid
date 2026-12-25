package com.shohlabs.langlearn.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLanguageTest {

    @Test
    fun `english system language defaults to english`() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.defaultFromSystemLanguage("en"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.defaultFromSystemLanguage("en-US"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.defaultFromSystemLanguage("EN_GB"))
    }

    @Test
    fun `non-english system languages default to russian`() {
        for (tag in listOf("ru", "ru-RU", "tg", "tg-TJ", "uz", "uz-Latn-UZ", "fa", "de", "fr", "", null)) {
            assertEquals("Expected 'ru' for '$tag'", AppLanguage.RUSSIAN, AppLanguage.defaultFromSystemLanguage(tag))
        }
    }

    @Test
    fun `explicit russian override required for non-english non-russian locales`() {
        assertFalse(AppLanguage.requiresExplicitRussianOverride("en"))
        assertFalse(AppLanguage.requiresExplicitRussianOverride("en-US"))
        assertFalse(AppLanguage.requiresExplicitRussianOverride("ru"))
        assertFalse(AppLanguage.requiresExplicitRussianOverride("ru-RU"))
        assertTrue(AppLanguage.requiresExplicitRussianOverride("tg"))
        assertTrue(AppLanguage.requiresExplicitRussianOverride("uz"))
        assertTrue(AppLanguage.requiresExplicitRussianOverride("de"))
        assertTrue(AppLanguage.requiresExplicitRussianOverride(null))
    }

    @Test
    fun `resolveSupported supports russian tajik and english`() {
        assertEquals(AppLanguage.RUSSIAN, AppLanguage.resolveSupported("ru-RU"))
        assertEquals(AppLanguage.TAJIK, AppLanguage.resolveSupported("tg-TJ"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.resolveSupported("en-GB"))
        assertNull(AppLanguage.resolveSupported("de"))
    }

    @Test
    fun `invalidateCache is safe and idempotent`() {
        AppLanguage.invalidateCache()
        AppLanguage.invalidateCache()
    }
}
