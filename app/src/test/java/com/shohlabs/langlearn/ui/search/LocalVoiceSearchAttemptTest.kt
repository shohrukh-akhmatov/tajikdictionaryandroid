package com.shohlabs.langlearn.ui.search

import com.shohlabs.langlearn.domain.model.DictionaryMode
import org.junit.Assert.*
import org.junit.Test

class LocalVoiceSearchAttemptTest {
    @Test fun onlyOriginalAttemptAndRenderedFrameCanPublish() {
        val slot = LocalVoiceAttemptSlot<String>()
        val rendered = slot.actionEpoch
        val old = requireNotNull(slot.begin("owner/mode/query A", rendered))
        assertTrue(slot.owns(old, "owner/mode/query A"))
        assertFalse(slot.owns(old, "owner/mode/query B"))
        assertFalse(slot.owns(old, null))
        assertNull(slot.begin("owner/mode/query A", rendered))
        assertTrue(slot.clear(old))
        assertNull(slot.begin("owner/mode/query A", rendered))
        val current = requireNotNull(slot.begin("owner/mode/query A", slot.actionEpoch))
        assertFalse(slot.owns(old, current.frame))
        assertFalse(slot.clear(old))
        assertTrue(slot.owns(current, current.frame))
    }

    @Test fun backgroundAndDisposedVisitCannotReuseOldRenderedAction() {
        val slot = LocalVoiceAttemptSlot<Int>()
        val epoch = slot.actionEpoch
        slot.invalidateRender()
        assertNull(slot.begin(1, epoch))
        val current = requireNotNull(slot.begin(1, slot.actionEpoch))
        slot.retire()
        assertFalse(slot.owns(current, 1))
        assertFalse(slot.clear(current))
        assertNull(slot.begin(1, slot.actionEpoch))
    }

    @Test fun finalDispatchRejectsOwnerChangedWhileWaitingAndSupportModalBeforeHardware() {
        val slot = LocalVoiceAttemptSlot<String>()
        val original = requireNotNull(slot.begin("owner/mode/query A", slot.actionEpoch))
        var owner = original.frame
        var supportVisible = false
        var permissionLaunches = 0
        var recognizerStarts = 0
        fun current() = slot.owns(original, owner) && !supportVisible
        assertTrue(current()) // original rendered admission
        owner = "owner/mode/query B"
        assertFalse(dispatchCurrentVoiceAction(::current) { permissionLaunches++ })
        owner = original.frame
        supportVisible = true
        assertFalse(dispatchCurrentVoiceAction(::current) { recognizerStarts++ })
        assertEquals(0, permissionLaunches)
        assertEquals(0, recognizerStarts)
        // Closing a modal does not remint the retired original action.
        assertTrue(slot.clear(original))
        supportVisible = false
        assertFalse(dispatchCurrentVoiceAction(::current) { permissionLaunches++ })
        val fresh = requireNotNull(slot.begin(owner, slot.actionEpoch))
        assertTrue(dispatchCurrentVoiceAction({ slot.owns(fresh, owner) && !supportVisible }) { recognizerStarts++ })
        assertEquals(1, recognizerStarts)
    }

    @Test fun supportedLanguageSelectionPreservesExistingPartnerPreference() {
        assertEquals("ru-RU", localVoiceLanguage(DictionaryMode.TJ_RU))
        assertEquals("en-US", localVoiceLanguage(DictionaryMode.TJ_EN))
        assertEquals("en-US", localVoiceLanguage(DictionaryMode.RU_EN))
        assertEquals("en-US", localVoiceLanguage(DictionaryMode.UZ_EN))
        assertEquals("ru-RU", localVoiceLanguage(DictionaryMode.UZ_RU))
    }
}
