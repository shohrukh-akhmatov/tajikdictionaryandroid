package com.shohlabs.langlearn.data.user

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileExportCardinalityTest {
    @Test fun eachTableAcceptsItsLowerBoundBoundaryAndRejectsOneMore() {
        for (row in FavoritesBackup.ProfileExportRow.entries) {
            val max = minOf(500_000L / row.values, QualifiedFavoriteBackup.MAX_BYTES.toLong() / row.bytes)
            val budget = FavoritesBackup.ProfileExportBudget()
            assertTrue(row.name, budget.consume(row, max))
            assertFalse(row.name, budget.consume(row, 1))
        }
    }

    @Test fun cumulativeCountsAcrossProfilesCannotIndependentlySpendTheSameBudget() {
        val row = FavoritesBackup.ProfileExportRow.FLASHCARDS
        val max = minOf(500_000L / row.values, QualifiedFavoriteBackup.MAX_BYTES.toLong() / row.bytes)
        val budget = FavoritesBackup.ProfileExportBudget()
        assertTrue(budget.consume(row, max / 2))
        assertTrue(budget.consume(row, max - max / 2))
        assertFalse(budget.consume(row, 1))
    }

    @Test fun hugeAndInvalidCountsRejectWithoutOverflowOrChangingBudget() {
        val row = FavoritesBackup.ProfileExportRow.FAVORITES
        val budget = FavoritesBackup.ProfileExportBudget()
        assertFalse(budget.consume(row, Long.MAX_VALUE))
        assertFalse(budget.consume(row, -1))
        assertTrue(budget.consume(row, 1))
        assertTrue(budget.consume(row, 0))
    }
}
