package com.shohlabs.langlearn.ui.duels

import com.shohlabs.langlearn.domain.model.DictionaryMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuelGlossRequestTest {
    @Test fun sameSizeReplacementChangesUsedIdsAndRejectsOldGloss() {
        assertEquals(setOf(7L), duelCurrentLemmaIds(listOf(7L, null)))
        assertEquals(setOf(9L), duelCurrentLemmaIds(listOf(9L, null)))
        assertEquals(setOf(9L, 11L), duelCurrentLemmaIds(listOf(9L, 11L, 9L)))
        val dictionary = Any()
        val original = DuelGlossRequest(dictionary, DictionaryMode.TJ_EN, false, 0, null, listOf(7L))
        val changed = original.copy(visibleIds = listOf(9L))
        assertTrue(original.admits(original, 7L))
        assertFalse(original.admits(changed, 7L))
        assertFalse(changed.admits(changed, 7L))
        assertTrue(changed.admits(changed, 9L))
    }

    @Test fun oldDirectionRoundOrRepositoryCannotPublishAfterReplacement() {
        val dictionary = Any()
        val original = DuelGlossRequest(dictionary, DictionaryMode.TJ_EN, false, 0, null, listOf(7L, 9L))
        for (changed in listOf(
            original.copy(mode = DictionaryMode.UZ_EN),
            original.copy(localRound = 1),
            original.copy(dictionary = Any()),
            original.copy(online = true, matchId = "match"),
            original.copy(visibleIds = listOf(7L, 11L)),
        )) assertFalse(original.admits(changed, 7L))
        val online = original.copy(online = true, matchId = "first")
        assertFalse(online.admits(online.copy(matchId = "replaced"), 7L))
        assertFalse(original.admits(original, 0L))
        assertFalse(original.admits(original, -1L))
        assertFalse(original.admits(original, 11L))
    }
}
