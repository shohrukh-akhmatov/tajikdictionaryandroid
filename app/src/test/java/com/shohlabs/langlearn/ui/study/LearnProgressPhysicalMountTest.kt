package com.shohlabs.langlearn.ui.study

import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.ProfileKind
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnProgressPhysicalMountTest {
    @Test
    fun equalLearnerAndRowsCannotAuthorizeReplacedPhysicalStore() {
        val owner = PracticeOwnership(
            learner = SavedRowsOrigin("learner", "activation"), mode = DictionaryMode.TJ_EN,
            studyModeEpoch = "mode", kind = ProfileKind.ADULT, createdAtMs = 1L,
            registered = true, settingsIdentity = Any(),
        )
        val sameOwner = owner.copy()
        val original = Any()
        val replacement = Any()
        assertTrue(sameProgressVisitOwner(owner, sameOwner))
        assertTrue(admitsProgressPhysicalMount(original, original, original, original, true, true))
        // Replacement may be visible to the direct accessor before a Flow emits,
        // or vice versa. Both orders must mask old personal summary.
        assertFalse(admitsProgressPhysicalMount(original, original, original, replacement, true, true))
        assertFalse(admitsProgressPhysicalMount(original, replacement, original, replacement, true, true))
        assertFalse(admitsProgressPhysicalMount(original, replacement, replacement, replacement, true, true))
        assertFalse(admitsProgressPhysicalMount(original, original, original, original, false, true))
        assertFalse(admitsProgressPhysicalMount(original, original, original, original, true, false))
        assertFalse(admitsProgressPhysicalMount(null, original, original, original, true, true))
        assertFalse(sameProgressVisitOwner(owner, owner.copy(learner = SavedRowsOrigin("learner", "restored"))))
        val restored = Any()
        assertFalse(admitsProgressPhysicalMount(original, restored, restored, restored, true, true))
        assertTrue(admitsProgressPhysicalMount(restored, restored, restored, restored, true, true))
    }

    @Test
    fun estimateLabelsExistInAllFourAppLocales() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val names = setOf("learn_progress_estimate_badge", "learn_progress_vocab_practice_estimate")
        for (locale in listOf("values", "values-ru", "values-tg", "values-uz")) {
            val file = File(res, "$locale/learn_progress_estimate.xml")
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val strings = document.getElementsByTagName("string")
            val values = (0 until strings.length).associate { index ->
                val node = strings.item(index)
                node.attributes.getNamedItem("name").nodeValue to node.textContent
            }
            assertEquals(names, values.keys)
            assertTrue(values.values.all { it.isNotBlank() })
        }
    }

    @Test
    fun settingsAdmissionDoesNotAuthorizeNavigationAfterPhysicalOrVisitRetirement() {
        assertTrue(admitsPostSettingsLearnAction(true, true, true, true))
        assertFalse(admitsPostSettingsLearnAction(false, true, true, true))
        assertFalse(admitsPostSettingsLearnAction(true, false, true, true))
        assertFalse(admitsPostSettingsLearnAction(true, true, false, true))
        // Same logical owner admitted by Settings, but Room was replaced
        // while unlocking. The actual post-unlock physical check is required.
        assertFalse(admitsPostSettingsLearnAction(true, true, true, false))
    }
}
