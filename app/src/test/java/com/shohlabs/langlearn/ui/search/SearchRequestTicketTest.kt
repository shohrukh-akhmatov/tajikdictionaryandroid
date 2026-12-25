package com.shohlabs.langlearn.ui.search

import com.shohlabs.langlearn.domain.model.DictionaryMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRequestTicketTest {
    @Test fun staleQueryAndQueryABARequireAnotherGeneration() {
        val generationA = Any()
        val ticket = SearchRequestTicket("book", DictionaryMode.TJ_EN, generationA, "mode-a")
        assertTrue(ticket.matches("book", DictionaryMode.TJ_EN, generationA, "mode-a"))
        assertFalse(ticket.matches("house", DictionaryMode.TJ_EN, Any(), "mode-a"))
        assertFalse(ticket.matches("book", DictionaryMode.TJ_EN, Any(), "mode-a"))
    }

    @Test fun modeChangeAndPersistedModeABAInvalidateOldTicket() {
        val generationA = Any()
        val ticket = SearchRequestTicket("book", DictionaryMode.TJ_EN, generationA, "mode-a")
        assertFalse(ticket.matches("book", DictionaryMode.UZ_EN, generationA, "mode-b"))
        assertFalse(ticket.matches("book", DictionaryMode.TJ_EN, generationA, "mode-c"))
    }

    @Test fun accountlessLookupStillAcceptsMatchingNullEpoch() {
        val generation = Any()
        val ticket = SearchRequestTicket("book", DictionaryMode.TJ_EN, generation, null)
        assertTrue(ticket.matches("book", DictionaryMode.TJ_EN, generation, null))
        assertFalse(ticket.matches("book", DictionaryMode.TJ_EN, generation, "new-mode"))
    }
    @Test fun rapidInputCallbacksCompareLiveValueBeforeRecomposition() {
        // Both callbacks may share the old rendered query "book".
        var liveQuery = "book"
        for (next in listOf("house", "book")) {
            if (shouldDispatchSearchText(liveQuery, next)) liveQuery = next
        }
        org.junit.Assert.assertEquals("book", liveQuery)
        assertFalse(shouldDispatchSearchText(liveQuery, "book"))
    }

    @Test fun pendingModeABAIsNotComparedAgainstLaggingPersistedMode() {
        val persisted = DictionaryMode.TJ_EN
        val first = requireNotNull(newPendingSearchMode(persisted, null, DictionaryMode.UZ_EN))
        val second = requireNotNull(newPendingSearchMode(persisted, first, DictionaryMode.TJ_EN))
        val third = requireNotNull(newPendingSearchMode(persisted, second, DictionaryMode.UZ_EN))
        org.junit.Assert.assertEquals(DictionaryMode.TJ_EN, second.mode)
        org.junit.Assert.assertEquals(first.mode, third.mode)
        assertFalse(ownsPendingModeCompletion(third, first))
        assertFalse(ownsPendingModeCompletion(third, second))
        assertTrue(ownsPendingModeCompletion(third, third))
        org.junit.Assert.assertNull(newPendingSearchMode(persisted, third, DictionaryMode.UZ_EN))
    }
    @Test fun unconfirmedModeCannotClearPendingUntilObservedOrSuperseded() {
        val first = PendingSearchMode(DictionaryMode.UZ_EN)
        val successor = PendingSearchMode(DictionaryMode.TJ_EN)
        assertFalse(confirmsPendingMode(first, first, DictionaryMode.TJ_EN, DictionaryMode.TJ_EN))
        assertFalse(confirmsPendingMode(first, first, DictionaryMode.UZ_EN, DictionaryMode.TJ_EN))
        assertTrue(confirmsPendingMode(first, first, DictionaryMode.UZ_EN, DictionaryMode.UZ_EN))
        assertTrue(confirmsPendingMode(first, first, DictionaryMode.UZ_EN, null))
        assertFalse(confirmsPendingMode(successor, first, DictionaryMode.UZ_EN, DictionaryMode.UZ_EN))
    }

    @Test fun exploreHistoryShortcutNeedsOnlyCurrentBlankExploreSurface() {
        val explore = DictionarySegment.EXPLORE
        assertTrue(canOpenExploreHistoryShortcut(explore, explore, "", "", ""))
        assertTrue(canOpenExploreHistoryShortcut(explore, explore, " ", " ", " "))
        assertFalse(canOpenExploreHistoryShortcut(explore, DictionarySegment.HISTORY, "", "", ""))
        assertFalse(canOpenExploreHistoryShortcut(explore, DictionarySegment.SAVED, "", "", ""))
        assertFalse(canOpenExploreHistoryShortcut(DictionarySegment.HISTORY, DictionarySegment.HISTORY, "", "", ""))
    }

    @Test fun lateExploreHistoryShortcutDoesNotReplaceAnInProgressSearch() {
        val explore = DictionarySegment.EXPLORE
        // Query/editor updates may precede recomposition in either order.
        assertFalse(canOpenExploreHistoryShortcut(explore, explore, "", "book", ""))
        assertFalse(canOpenExploreHistoryShortcut(explore, explore, "", "", "book"))
        assertFalse(canOpenExploreHistoryShortcut(explore, explore, "", "book", "book"))
        assertFalse(canOpenExploreHistoryShortcut(explore, explore, "book", "book", "book"))
    }
}
