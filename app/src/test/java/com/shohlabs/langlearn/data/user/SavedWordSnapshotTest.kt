package com.shohlabs.langlearn.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedWordSnapshotTest {
    @Test
    fun storedMeaningIgnoresReusedIdAndOverlappingGloss() {
        val origin = SavedRowsOrigin("learner", "activation")
        val row = FavoriteEntity(77, "tg", "бар", "fruit; yield", 1L)
        val differentRow = FavoriteEntity(77, "tg", "бар", "fruit; bring", 2L)
        val original = ScopedSavedWord(origin, row.toSavedWordSnapshot())

        assertEquals(SavedWordSnapshot("tg", "бар", "fruit; yield"), original.forOrigin(origin))
        assertEquals("fruit; bring", differentRow.toSavedWordSnapshot().preview)
        assertEquals("fruit; yield", original.forOrigin(origin)?.preview)
    }

    @Test
    fun staleSelectionStaysHiddenForAnotherProfileAnotherActivationOrNoAuthorization() {
        val origin = SavedRowsOrigin("a", "a-first")
        val row = FavoriteEntity(77, "tg", "бар", "saved meaning", 1L)
        val selection = ScopedSavedWord(origin, row.toSavedWordSnapshot())
        assertNull(selection.forOrigin(SavedRowsOrigin("b", "b-first")))
        assertNull(selection.forOrigin(SavedRowsOrigin("a", "a-return")))
        assertNull(selection.forOrigin(null))
    }
}
