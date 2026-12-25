package com.shohlabs.langlearn.ui.quicklookup

import android.speech.tts.TextToSpeech
import com.shohlabs.langlearn.ui.components.InstalledTtsVoice
import com.shohlabs.langlearn.ui.components.chooseInstalledOfflineVoice
import com.shohlabs.langlearn.ui.components.confirmsInstalledOfflineVoice
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickLookupInstalledVoiceTest {
    private fun voice(name: String, features: Set<String>?, network: Boolean = false) =
        InstalledTtsVoice(name, name, Locale.US, network, quickLookupVoiceInstalled(features))

    @Test fun absentFeatureMetadataOrDownloadFlagNeverSelectsVoice() {
        val missing = voice("a", null)
        val download = voice("b", setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
        val online = voice("c", emptySet(), network = true)
        assertFalse(quickLookupVoiceInstalled(null))
        assertFalse(quickLookupVoiceInstalled(setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED, "other")))
        assertTrue(quickLookupVoiceInstalled(emptySet()))
        assertNull(chooseInstalledOfflineVoice(Locale.US, listOf(missing, download, online)))
        val installed = voice("d", setOf("other"))
        assertEquals(installed, chooseInstalledOfflineVoice(Locale.US, listOf(missing, download, online, installed)))
    }

    @Test fun readbackMustStillBeTheSameInstalledOfflineVoice() {
        val installed = voice("a", emptySet())
        assertTrue(confirmsInstalledOfflineVoice(installed, installed, Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(installed, voice("a", null), Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(installed, voice("a", setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)), Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(installed, voice("a", emptySet(), network = true), Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(installed, voice("other", emptySet()), Locale.US))
        assertFalse(confirmsInstalledOfflineVoice(installed, installed.copy(locale = Locale.UK), Locale.US))
    }
}
