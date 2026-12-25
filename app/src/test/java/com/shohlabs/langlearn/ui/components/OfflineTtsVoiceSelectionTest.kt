package com.shohlabs.langlearn.ui.components

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTtsVoiceSelectionTest {
    private fun voice(name: String, tag: String, network: Boolean = false, installed: Boolean = true) =
        InstalledTtsVoice(name, name, Locale.forLanguageTag(tag), network, installed)

    @Test fun sameLanguageAndInstalledOfflineOnly() {
        val wrong = voice("wrong", "ru-RU")
        val network = voice("net", "en-US", network = true)
        val unavailable = voice("download", "en-US", installed = false)
        assertNull(chooseInstalledOfflineVoice(Locale.US, listOf(wrong, network, unavailable)))
        val matching = voice("offline", "en-GB")
        assertEquals(matching, chooseInstalledOfflineVoice(Locale.US, listOf(wrong, network, unavailable, matching)))
        assertNull(chooseInstalledOfflineVoice(Locale.forLanguageTag("tg"), listOf(wrong, matching)))
        assertNull(chooseInstalledOfflineVoice(Locale.ROOT, listOf(matching)))
    }

    @Test fun exactLocaleThenStableLocaleAndNameRatherThanInputOrder() {
        val usB = voice("b", "en-US")
        val usA = voice("a", "en-US")
        val gb = voice("gb", "en-GB")
        for (order in listOf(listOf(gb, usB, usA), listOf(usA, gb, usB), listOf(usB, usA, gb))) {
            assertEquals(usA, chooseInstalledOfflineVoice(Locale.US, order))
        }
        val au = voice("au", "en-AU")
        assertEquals(au, chooseInstalledOfflineVoice(Locale.US, listOf(gb, au)))
        assertEquals(au, chooseInstalledOfflineVoice(Locale.US, listOf(au, gb)))
    }

    @Test fun settingVoiceMustBeConfirmedByExactCurrentOfflineVoice() {
        val chosen = voice("en", "en-US")
        assertTrue(confirmsInstalledOfflineVoice(chosen, chosen, Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(chosen, null, Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(chosen, voice("en", "en-US", network = true), Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(chosen, voice("en", "en-US", installed = false), Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(chosen, voice("other", "en-US"), Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(chosen, voice("en", "en-GB"), Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(chosen, voice("en", "ru-RU"), Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(chosen, chosen, Locale.forLanguageTag("tg")))
    }
}
